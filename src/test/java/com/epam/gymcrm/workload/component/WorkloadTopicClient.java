package com.epam.gymcrm.workload.component;

import com.epam.gymcrm.workload.infrastructure.messaging.WorkloadMessageListener;
import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.springframework.kafka.core.DefaultKafkaConsumerFactory;
import org.springframework.kafka.core.DefaultKafkaProducerFactory;
import org.springframework.kafka.core.KafkaTemplate;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * The Kafka side of the scenarios. It plays Gym CRM: writes a record to the workload topic as Gym CRM writes it
 * (the trainer's username as key, JSON text as value, the transaction id as a header). It also opens readers of the
 * dead-letter topic, where the service moves the records it cannot process.
 */
public class WorkloadTopicClient implements AutoCloseable {

    private static final Duration SEND_TIMEOUT = Duration.ofSeconds(10);

    private final String brokers;
    private final String topic;
    private final String deadLetterTopic;
    private final DefaultKafkaProducerFactory<String, String> producerFactory;
    private final KafkaTemplate<String, String> producer;

    public WorkloadTopicClient(String brokers, String topic, String deadLetterTopic) {
        this.brokers = brokers;
        this.topic = topic;
        this.deadLetterTopic = deadLetterTopic;
        this.producerFactory = new DefaultKafkaProducerFactory<>(
                Map.of(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, brokers),
                new StringSerializer(), new StringSerializer());
        this.producer = new KafkaTemplate<>(producerFactory);
    }

    /** Writes one record and waits until the broker has it. */
    public void send(String key, String json, String transactionId) {
        ProducerRecord<String, String> producerRecord = new ProducerRecord<>(topic, key, json);
        producerRecord.headers().add(WorkloadMessageListener.TRANSACTION_ID_HEADER,
                transactionId.getBytes(StandardCharsets.UTF_8));
        try {
            producer.send(producerRecord).get(SEND_TIMEOUT.toMillis(), TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while sending to " + topic, e);
        } catch (ExecutionException | TimeoutException e) {
            throw new IllegalStateException("Could not send a record to " + topic, e);
        }
    }

    /** A reader of the dead-letter topic that sees only the records moved there from now on. */
    public DeadLetterReader openDeadLetterReader() {
        return new DeadLetterReader();
    }

    @Override
    public void close() {
        producerFactory.destroy();
    }

    /**
     * Reads the dead-letter topic from the position it had when the reader was opened, so a scenario never sees the
     * records of an earlier scenario. Used by one test thread only.
     */
    public final class DeadLetterReader implements AutoCloseable {

        private static final Duration POLL = Duration.ofMillis(200);

        private final Consumer<String, String> consumer;
        private final List<ConsumerRecord<String, String>> received = new ArrayList<>();

        private DeadLetterReader() {
            Map<String, Object> props = Map.of(
                    ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, brokers,
                    ConsumerConfig.GROUP_ID_CONFIG, "component-test-dlt-" + UUID.randomUUID(),
                    ConsumerConfig.ENABLE_AUTO_COMMIT_CONFIG, false);
            consumer = new DefaultKafkaConsumerFactory<>(props, new StringDeserializer(), new StringDeserializer())
                    .createConsumer();
            List<TopicPartition> partitions = consumer.partitionsFor(deadLetterTopic).stream()
                    .map(info -> new TopicPartition(deadLetterTopic, info.partition()))
                    .toList();
            consumer.assign(partitions);
            consumer.seekToEnd(partitions);
            // seekToEnd is lazy: asking for the position fixes the start now, before the scenario sends anything
            partitions.forEach(consumer::position);
        }

        /**
         * The first dead letter with the given key, waiting for it up to the timeout.
         *
         * @throws AssertionError if no such record arrives in time
         */
        public ConsumerRecord<String, String> awaitRecord(String key, Duration timeout) {
            long deadline = System.nanoTime() + timeout.toNanos();
            while (true) {
                Optional<ConsumerRecord<String, String>> found = received.stream()
                        .filter(deadLetter -> key.equals(deadLetter.key()))
                        .findFirst();
                if (found.isPresent()) {
                    return found.get();
                }
                if (System.nanoTime() > deadline) {
                    throw new AssertionError("No record with key " + key + " in " + deadLetterTopic
                            + " within " + timeout);
                }
                consumer.poll(POLL).forEach(received::add);
            }
        }

        @Override
        public void close() {
            consumer.close();
        }
    }
}

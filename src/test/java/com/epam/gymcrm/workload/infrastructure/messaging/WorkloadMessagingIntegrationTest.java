package com.epam.gymcrm.workload.infrastructure.messaging;

import com.epam.gymcrm.workload.application.service.WorkloadService;
import com.epam.gymcrm.workload.application.service.WorkloadUpdate;
import com.epam.gymcrm.workload.infrastructure.persistence.InMemoryRepositoryTestConfig;
import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.header.Header;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.kafka.core.DefaultKafkaConsumerFactory;
import org.springframework.kafka.core.DefaultKafkaProducerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.KafkaHeaders;
import org.springframework.kafka.test.EmbeddedKafkaBroker;
import org.springframework.kafka.test.context.EmbeddedKafka;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

/**
 * The whole asynchronous flow with a real Kafka broker started inside the test JVM ({@code @EmbeddedKafka}):
 * a record is written to the workload topic exactly as Gym CRM writes it (the trainer as key, JSON text as value,
 * the transaction id as a header), the service's listener reads it, and the test waits for the result with
 * Awaitility (it polls until the condition holds or the time is up, instead of a fixed Thread.sleep).
 * <p>
 * The workloads are kept by an in-memory fake instead of MongoDB (see {@link InMemoryRepositoryTestConfig}), so the
 * test needs only the embedded broker.
 * <p>
 * {@link WorkloadService} is a spy: the real service, but a test can make one call fail. Every test uses its own
 * trainer, so the tests do not see each other's records. The pause between tries is 100 ms here, so a record
 * that always fails reaches the dead-letter topic quickly; it is tried 3 times (the first try and 2 retries).
 */
@SpringBootTest(properties = {"eureka.client.enabled=false",
        "spring.kafka.bootstrap-servers=${spring.embedded.kafka.brokers}",
        "spring.data.mongodb.auto-index-creation=false",
        "management.health.mongo.enabled=false",
        "workload.messaging.retry.interval=100ms"})
@EmbeddedKafka(partitions = 1)
@Import(InMemoryRepositoryTestConfig.class)
class WorkloadMessagingIntegrationTest {

    private static final String TOPIC = "trainer-workload";
    private static final String DLT = "trainer-workload-dlt";
    private static final Duration WAIT = Duration.ofSeconds(20);
    private static final YearMonth DECEMBER = YearMonth.of(2026, 12);

    @Autowired
    private EmbeddedKafkaBroker broker;
    @MockitoSpyBean
    private WorkloadService workloadService;

    private KafkaTemplate<String, String> producer;
    private Consumer<String, String> deadLetterReader;
    private final List<ConsumerRecord<String, String>> deadLetters = new ArrayList<>();

    @BeforeEach
    void setUp() {
        Map<String, Object> producerProps = Map.of(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, broker.getBrokersAsString());
        producer = new KafkaTemplate<>(new DefaultKafkaProducerFactory<>(producerProps,
                new StringSerializer(), new StringSerializer()));
        Map<String, Object> consumerProps = Map.of(
                ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, broker.getBrokersAsString(),
                ConsumerConfig.GROUP_ID_CONFIG, "dlt-reader-" + UUID.randomUUID(),
                ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        deadLetterReader = new DefaultKafkaConsumerFactory<>(consumerProps,
                new StringDeserializer(), new StringDeserializer()).createConsumer();
        deadLetterReader.subscribe(List.of(DLT));
    }

    @AfterEach
    void tearDown() {
        deadLetterReader.close();
        producer.destroy();
    }

    /** Writes the record the way Gym CRM does: key = trainer, value = JSON text, the transaction id header. */
    private void send(String username, String json, String transactionId) throws Exception {
        ProducerRecord<String, String> producerRecord = new ProducerRecord<>(TOPIC, username, json);
        producerRecord.headers().add(WorkloadMessageListener.TRANSACTION_ID_HEADER,
                transactionId.getBytes(StandardCharsets.UTF_8));
        producer.send(producerRecord).get();
    }

    private static String json(String username, String action, int minutes) {
        return """
                {"trainerUsername": "%s", "trainerFirstName": "Ivan", "trainerLastName": "Petrov", "isActive": true,
                 "trainingDate": "2026-12-05", "trainingDuration": %d, "actionType": "%s"}
                """.formatted(username, minutes, action);
    }

    private void awaitMinutes(String username, int expected) {
        await().atMost(WAIT).ignoreExceptions().untilAsserted(() ->
                assertThat(workloadService.getMonthlyMinutes(username, DECEMBER)).isEqualTo(expected));
    }

    /** Waits for the record with the given key in the dead-letter topic. */
    private ConsumerRecord<String, String> deadLetter(String key) {
        await().atMost(WAIT).until(() -> {
            deadLetterReader.poll(Duration.ofMillis(200)).forEach(deadLetters::add);
            return deadLetters.stream().anyMatch(r -> key.equals(r.key()));
        });
        return deadLetters.stream().filter(r -> key.equals(r.key())).findFirst().orElseThrow();
    }

    private static String header(ConsumerRecord<?, ?> consumerRecord, String name) {
        Header header = consumerRecord.headers().lastHeader(name);
        return header == null ? null : new String(header.value(), StandardCharsets.UTF_8);
    }

    private static WorkloadUpdate forTrainer(String username) {
        return argThat(update -> update != null && username.equals(update.username()));
    }

    @Test
    void recordsOfOneTrainerAreAppliedInTheOrderTheyWereSent() throws Exception {
        send("msg.ordered", json("msg.ordered", "ADD", 60), "tx-order-1");
        send("msg.ordered", json("msg.ordered", "ADD", 30), "tx-order-2");
        send("msg.ordered", json("msg.ordered", "DELETE", 60), "tx-order-3");

        awaitMinutes("msg.ordered", 30);
    }

    @Test
    void invalidMessageGoesToTheDeadLetterTopicAtOnceWithTheReason() throws Exception {
        String noFirstName = json("msg.invalid", "ADD", 60).replace("\"trainerFirstName\": \"Ivan\", ", "");

        send("msg.invalid", noFirstName, "tx-invalid");

        ConsumerRecord<String, String> dead = deadLetter("msg.invalid");
        assertThat(dead.value()).isEqualTo(noFirstName);
        assertThat(header(dead, KafkaConfig.DLT_REASON_HEADER)).startsWith("trainerFirstName: ");
        assertThat(header(dead, KafkaHeaders.DLT_ORIGINAL_TOPIC)).isEqualTo(TOPIC);
        assertThat(header(dead, WorkloadMessageListener.TRANSACTION_ID_HEADER)).isEqualTo("tx-invalid");
        verify(workloadService, never()).update(forTrainer("msg.invalid"));
    }

    @Test
    void unknownActionGoesToTheDeadLetterTopic() throws Exception {
        send("msg.move", json("msg.move", "MOVE", 60), "tx-move");

        assertThat(header(deadLetter("msg.move"), KafkaConfig.DLT_REASON_HEADER))
                .isEqualTo("actionType: must be ADD or DELETE");
    }

    @Test
    void brokenJsonGoesToTheDeadLetterTopicWithoutNewTries() throws Exception {
        send("msg.broken", "{\"trainerUsername\": ", "tx-broken");

        ConsumerRecord<String, String> dead = deadLetter("msg.broken");
        assertThat(dead.value()).isEqualTo("{\"trainerUsername\": ");
        verify(workloadService, never()).update(forTrainer("msg.broken"));
    }

    @Test
    void temporaryFailureIsTriedAgainAndThenProcessed() throws Exception {
        doThrow(new IllegalStateException("storage unavailable for a moment"))
                .doCallRealMethod()
                .when(workloadService).update(forTrainer("msg.flaky"));

        send("msg.flaky", json("msg.flaky", "ADD", 45), "tx-flaky");

        awaitMinutes("msg.flaky", 45);
        verify(workloadService, times(2)).update(forTrainer("msg.flaky"));
    }

    @Test
    void recordThatAlwaysFailsGoesToTheDeadLetterTopicAfterTheLastTry() throws Exception {
        doThrow(new IllegalStateException("bug"))
                .when(workloadService).update(forTrainer("msg.poison"));

        send("msg.poison", json("msg.poison", "ADD", 60), "tx-poison");

        ConsumerRecord<String, String> dead = deadLetter("msg.poison");
        assertThat(header(dead, KafkaConfig.DLT_REASON_HEADER)).isEqualTo("IllegalStateException");
        verify(workloadService, times(3)).update(forTrainer("msg.poison"));
    }

    @Test
    void theNextRecordOfThePartitionIsProcessedAfterAFailedOne() throws Exception {
        send("msg.next", json("msg.next", "MOVE", 60), "tx-next-1");
        send("msg.next", json("msg.next", "ADD", 15), "tx-next-2");

        awaitMinutes("msg.next", 15);
    }
}

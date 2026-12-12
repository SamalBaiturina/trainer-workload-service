package com.epam.gymcrm.workload.infrastructure.messaging;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * Settings of the workload topic and of its listener, from {@code workload.messaging.*}. The address of Kafka
 * itself and the consumer group are configured by Spring Boot under {@code spring.kafka.*}.
 * The application does not start with a missing or impossible value.
 *
 * @param topic           the topic Gym CRM writes the workload records to
 * @param deadLetterTopic where records that cannot be processed end up
 * @param partitions      partitions of both topics; the dead-letter topic has as many, so a failed record
 *                        goes to the partition with the same number
 * @param replicas        copies of every partition: 1 on a single local broker, 3 in production
 * @param concurrency     consumers of the topic in one instance of the service; more than the partitions
 *                        would stay idle
 * @param retry           how a failed record is tried again
 */
@ConfigurationProperties("workload.messaging")
public record WorkloadMessagingProperties(String topic, String deadLetterTopic, int partitions, int replicas,
                                          int concurrency, Retry retry) {

    /**
     * New tries of a record whose processing failed with a temporary error.
     *
     * @param attempts how many more times the record is tried before it goes to the dead-letter topic
     * @param interval the pause before each new try
     */
    public record Retry(long attempts, Duration interval) {

        public Retry {
            if (attempts < 0) {
                throw new IllegalStateException("workload.messaging.retry.attempts must not be negative");
            }
            if (interval == null || interval.isNegative()) {
                throw new IllegalStateException("workload.messaging.retry.interval must be set");
            }
        }
    }

    public WorkloadMessagingProperties {
        requireText(topic, "workload.messaging.topic");
        requireText(deadLetterTopic, "workload.messaging.dead-letter-topic");
        if (partitions < 1) {
            throw new IllegalStateException("workload.messaging.partitions must be at least 1");
        }
        if (replicas < 1) {
            throw new IllegalStateException("workload.messaging.replicas must be at least 1");
        }
        if (concurrency < 1 || concurrency > partitions) {
            throw new IllegalStateException("workload.messaging.concurrency must be between 1 and the partitions");
        }
        if (retry == null) {
            throw new IllegalStateException("workload.messaging.retry must be set");
        }
    }

    private static void requireText(String value, String name) {
        if (value == null || value.isBlank()) {
            throw new IllegalStateException(name + " must be set");
        }
    }
}

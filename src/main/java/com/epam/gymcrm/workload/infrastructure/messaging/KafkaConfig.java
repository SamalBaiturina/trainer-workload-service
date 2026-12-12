package com.epam.gymcrm.workload.infrastructure.messaging;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.epam.gymcrm.workload.infrastructure.web.logging.TransactionIdFilter;
import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.header.Header;
import org.apache.kafka.common.header.Headers;
import org.apache.kafka.common.header.internals.RecordHeaders;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.kafka.core.KafkaOperations;
import org.springframework.kafka.listener.CommonErrorHandler;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.kafka.support.converter.JsonMessageConverter;
import org.springframework.kafka.support.converter.RecordMessageConverter;
import org.springframework.util.backoff.FixedBackOff;

import java.nio.charset.StandardCharsets;

/**
 * Kafka settings of the Trainer Workload service. Spring Boot creates the consumer, the listener containers and a
 * {@code KafkaTemplate} from {@code spring.kafka.*}, and plugs the converter and the error handler declared here
 * into every {@code @KafkaListener}.
 * <ul>
 *   <li>The record's value is read as text; {@link JsonMessageConverter} turns it into the listener's parameter
 *       type, {@link WorkloadMessage}. JSON that cannot be read becomes a {@code MessageConversionException}.</li>
 *   <li>The error handler decides what happens to a record whose processing threw. Kafka itself never delivers
 *       a record again: the handler seeks back and the listener gets it again in the next poll.</li>
 * </ul>
 */
@Configuration
@EnableConfigurationProperties(WorkloadMessagingProperties.class)
public class KafkaConfig {

    /** Record header with the reason why a record was moved to the dead-letter topic. */
    public static final String DLT_REASON_HEADER = "dlt-reason";

    private static final Logger log = LoggerFactory.getLogger(KafkaConfig.class);

    /** The workload topic, the same as Gym CRM declares, so either service may start first. */
    @Bean
    public NewTopic workloadTopic(WorkloadMessagingProperties properties) {
        return TopicBuilder.name(properties.topic())
                .partitions(properties.partitions())
                .replicas(properties.replicas())
                .build();
    }

    /** The dead-letter topic, with as many partitions as the workload topic. */
    @Bean
    public NewTopic workloadDeadLetterTopic(WorkloadMessagingProperties properties) {
        return TopicBuilder.name(properties.deadLetterTopic())
                .partitions(properties.partitions())
                .replicas(properties.replicas())
                .build();
    }

    /** JSON text to the listener's parameter type, with Spring Boot's ObjectMapper (dates as "2026-12-05"). */
    @Bean
    public RecordMessageConverter jsonMessageConverter(ObjectMapper objectMapper) {
        return new JsonMessageConverter(objectMapper);
    }

    /**
     * What happens to a record whose processing failed:
     * <ul>
     *   <li>a temporary error: the record is tried again {@code retry.attempts} more times, {@code retry.interval}
     *       apart; if it still fails, it goes to the dead-letter topic;</li>
     *   <li>an invalid message ({@link InvalidWorkloadMessageException}) or JSON that cannot be read: a permanent
     *       error, the record goes to the dead-letter topic at once, without new tries.</li>
     * </ul>
     * The record is published to the dead-letter topic as it came (key and text value) into the partition with the
     * same number, with Spring's exception headers and {@value #DLT_REASON_HEADER}. Then its offset is committed
     * and the partition goes on with the next record. The move is logged at WARN with the record's transaction id.
     */
    @Bean
    public CommonErrorHandler workloadErrorHandler(KafkaOperations<?, ?> kafkaTemplate,
                                                   WorkloadMessagingProperties properties) {
        DeadLetterPublishingRecoverer deadLetters = new DeadLetterPublishingRecoverer(kafkaTemplate,
                (failed, exception) -> new TopicPartition(properties.deadLetterTopic(), failed.partition()));
        deadLetters.setHeadersFunction(KafkaConfig::reasonHeader);

        DefaultErrorHandler handler = new DefaultErrorHandler((failed, exception) -> {
            logMovedRecord(failed, exception, properties.deadLetterTopic());
            deadLetters.accept(failed, exception);
        }, new FixedBackOff(properties.retry().interval().toMillis(), properties.retry().attempts()));
        handler.addNotRetryableExceptions(InvalidWorkloadMessageException.class);
        return handler;
    }

    /**
     * Logs that a record goes to the dead-letter topic. The error handler runs after the listener has cleared the
     * logging context, so the record's {@code transactionId} header is put into the MDC again for this line;
     * the caller's MDC value is restored afterwards. The record's value (the trainer's name) is never logged.
     */
    static void logMovedRecord(ConsumerRecord<?, ?> failed, Exception exception, String deadLetterTopic) {
        String previous = MDC.get(TransactionIdFilter.MDC_KEY);
        String transactionId = transactionIdOf(failed);
        if (transactionId != null) {
            MDC.put(TransactionIdFilter.MDC_KEY, transactionId);
        }
        try {
            log.warn("Workload record key={} from partition {} at offset {} moved to {}: {}", failed.key(),
                    failed.partition(), failed.offset(), deadLetterTopic, reason(exception));
        } finally {
            if (previous == null) {
                MDC.remove(TransactionIdFilter.MDC_KEY);
            } else {
                MDC.put(TransactionIdFilter.MDC_KEY, previous);
            }
        }
    }

    /**
     * The transaction id sent by Gym CRM in the record's header, checked the same way as in the listener;
     * {@code null} when the record has no such header.
     */
    static String transactionIdOf(ConsumerRecord<?, ?> consumerRecord) {
        Header header = consumerRecord.headers().lastHeader(WorkloadMessageListener.TRANSACTION_ID_HEADER);
        if (header == null || header.value() == null) {
            return null;
        }
        return TransactionIdFilter.validOrNew(new String(header.value(), StandardCharsets.UTF_8));
    }

    private static Headers reasonHeader(ConsumerRecord<?, ?> failed, Exception exception) {
        return new RecordHeaders().add(DLT_REASON_HEADER, reason(exception).getBytes(StandardCharsets.UTF_8));
    }

    /**
     * Why the record failed, safe for a log line and a header: the text of an invalid-message error (field names
     * only), otherwise just the class of the deepest cause, because a JSON parser's text may quote the record's
     * personal data.
     */
    static String reason(Exception exception) {
        Throwable cause = exception;
        while (cause != null) {
            if (cause instanceof InvalidWorkloadMessageException invalid) {
                return invalid.getMessage();
            }
            cause = cause.getCause();
        }
        return NestedExceptionUtils.getMostSpecificCause(exception).getClass().getSimpleName();
    }
}

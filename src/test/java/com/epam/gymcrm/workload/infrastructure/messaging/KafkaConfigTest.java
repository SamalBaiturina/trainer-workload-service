package com.epam.gymcrm.workload.infrastructure.messaging;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.fasterxml.jackson.core.JsonParseException;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.kafka.listener.ListenerExecutionFailedException;
import org.springframework.messaging.converter.MessageConversionException;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The reason written to the logs and to the dead-letter header never quotes the record's data, and the WARN line
 * about a moved record carries the record's transaction id.
 */
class KafkaConfigTest {

    private static final String DLT = "trainer-workload-dlt";
    private static final String VALUE = "{\"trainerFirstName\": \"Ivan\"}";

    private final ListAppender<ILoggingEvent> logs = new ListAppender<>();
    private Logger logger;

    @BeforeEach
    void attachLogs() {
        logger = (Logger) LoggerFactory.getLogger(KafkaConfig.class);
        logs.start();
        logger.addAppender(logs);
    }

    @AfterEach
    void detachLogs() {
        logger.detachAppender(logs);
        MDC.clear();
    }

    private static ConsumerRecord<String, String> record(String transactionId) {
        ConsumerRecord<String, String> consumerRecord = new ConsumerRecord<>("trainer-workload", 2, 7L,
                "ivan.petrov", VALUE);
        if (transactionId != null) {
            consumerRecord.headers().add(WorkloadMessageListener.TRANSACTION_ID_HEADER,
                    transactionId.getBytes(StandardCharsets.UTF_8));
        }
        return consumerRecord;
    }

    private static Exception invalid() {
        return new ListenerExecutionFailedException("Listener failed",
                new InvalidWorkloadMessageException("trainerLastName: must not be blank"));
    }

    @Test
    void invalidMessageGivesItsOwnText() {
        assertThat(KafkaConfig.reason(invalid())).isEqualTo("trainerLastName: must not be blank");
    }

    @Test
    void otherFailureGivesOnlyTheClassOfTheDeepestCause() {
        Exception failure = new ListenerExecutionFailedException("Listener failed",
                new MessageConversionException("Failed to convert",
                        new JsonParseException(null, "Unexpected end-of-input: {\"trainerFirstName\": \"Ivan")));

        assertThat(KafkaConfig.reason(failure)).isEqualTo("JsonParseException").doesNotContain("Ivan");
    }

    @Test
    void movedRecordIsLoggedWithItsTransactionIdAndWithoutItsValue() {
        KafkaConfig.logMovedRecord(record("tx-dlt-1"), invalid(), DLT);

        ILoggingEvent event = logs.list.get(0);
        assertThat(event.getLevel()).isEqualTo(Level.WARN);
        assertThat(event.getMDCPropertyMap()).containsEntry("transactionId", "tx-dlt-1");
        assertThat(event.getFormattedMessage())
                .isEqualTo("Workload record key=ivan.petrov from partition 2 at offset 7 moved to "
                        + "trainer-workload-dlt: trainerLastName: must not be blank")
                .doesNotContain("Ivan");
        assertThat(MDC.get("transactionId")).isNull();
    }

    @Test
    void movedRecordWithoutTheHeaderIsLoggedWithoutATransactionId() {
        KafkaConfig.logMovedRecord(record(null), invalid(), DLT);

        assertThat(logs.list.get(0).getMDCPropertyMap()).doesNotContainKey("transactionId");
    }

    @Test
    void theCallersTransactionIdIsKeptAfterTheLogLine() {
        MDC.put("transactionId", "caller-id");

        KafkaConfig.logMovedRecord(record("tx-dlt-2"), invalid(), DLT);

        assertThat(logs.list.get(0).getMDCPropertyMap()).containsEntry("transactionId", "tx-dlt-2");
        assertThat(MDC.get("transactionId")).isEqualTo("caller-id");
    }

    @Test
    void transactionIdIsTakenFromTheHeaderAndUnsafeOnesAreReplaced() {
        assertThat(KafkaConfig.transactionIdOf(record("tx-3"))).isEqualTo("tx-3");
        assertThat(KafkaConfig.transactionIdOf(record("bad id\n"))).matches("[0-9a-f-]{36}");
        assertThat(KafkaConfig.transactionIdOf(record(null))).isNull();
    }
}

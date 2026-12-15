package com.epam.gymcrm.workload.infrastructure.messaging;

import com.epam.gymcrm.workload.infrastructure.messaging.WorkloadMessagingProperties.Retry;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class WorkloadMessagingPropertiesTest {

    private static final Retry RETRY = new Retry(2, Duration.ofSeconds(1));

    @Test
    void keepsTheSettings() {
        WorkloadMessagingProperties properties =
                new WorkloadMessagingProperties("trainer-workload", "trainer-workload-dlt", 3, 1, 2, RETRY);

        assertThat(properties.topic()).isEqualTo("trainer-workload");
        assertThat(properties.deadLetterTopic()).isEqualTo("trainer-workload-dlt");
        assertThat(properties.partitions()).isEqualTo(3);
        assertThat(properties.replicas()).isEqualTo(1);
        assertThat(properties.concurrency()).isEqualTo(2);
        assertThat(properties.retry()).isEqualTo(RETRY);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = " ")
    void missingTopicStopsTheStart(String topic) {
        assertThatThrownBy(() -> new WorkloadMessagingProperties(topic, "dlt", 3, 1, 1, RETRY))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("workload.messaging.topic");
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = " ")
    void missingDeadLetterTopicStopsTheStart(String deadLetterTopic) {
        assertThatThrownBy(() -> new WorkloadMessagingProperties("topic", deadLetterTopic, 3, 1, 1, RETRY))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("dead-letter-topic");
    }

    @Test
    void noPartitionsStopsTheStart() {
        assertThatThrownBy(() -> new WorkloadMessagingProperties("topic", "dlt", 0, 1, 1, RETRY))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("partitions");
    }

    @Test
    void noReplicasStopsTheStart() {
        assertThatThrownBy(() -> new WorkloadMessagingProperties("topic", "dlt", 3, 0, 1, RETRY))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("replicas");
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 4})
    void concurrencyOutsideOneToThePartitionsStopsTheStart(int concurrency) {
        assertThatThrownBy(() -> new WorkloadMessagingProperties("topic", "dlt", 3, 1, concurrency, RETRY))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("concurrency");
    }

    @Test
    void missingRetryStopsTheStart() {
        assertThatThrownBy(() -> new WorkloadMessagingProperties("topic", "dlt", 3, 1, 1, null))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("retry");
    }

    @Test
    void negativeRetryAttemptsStopTheStart() {
        assertThatThrownBy(() -> new Retry(-1, Duration.ofSeconds(1)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("attempts");
    }

    @Test
    void missingOrNegativeRetryIntervalStopsTheStart() {
        assertThatThrownBy(() -> new Retry(2, null)).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> new Retry(2, Duration.ofSeconds(-1))).isInstanceOf(IllegalStateException.class);
    }
}

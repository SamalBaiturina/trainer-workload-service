package com.epam.gymcrm.workload.infrastructure.messaging;

import com.epam.gymcrm.workload.application.service.WorkloadService;
import com.epam.gymcrm.workload.application.service.WorkloadUpdate;
import com.epam.gymcrm.workload.domain.exception.ValidationException;
import com.epam.gymcrm.workload.domain.model.ActionType;
import jakarta.validation.Validation;
import jakarta.validation.ValidatorFactory;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.slf4j.MDC;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * The listener's decisions with a mocked service and a real Bean Validation validator: a valid message updates
 * the workload, an invalid one becomes {@link InvalidWorkloadMessageException} (straight to the dead-letter topic),
 * any other failure is thrown as it is (tried again). {@code WorkloadMessagingIntegrationTest} checks the same
 * with a real Kafka.
 */
@ExtendWith(MockitoExtension.class)
class WorkloadMessageListenerTest {

    private static final ValidatorFactory VALIDATION = Validation.buildDefaultValidatorFactory();
    private static final WorkloadMessage VALID = new WorkloadMessage("ivan.petrov", "Ivan", "Petrov", true,
            LocalDate.of(2026, 12, 5), 60, "ADD");

    @Mock
    private WorkloadService workloadService;

    private WorkloadMessageListener listener;

    @BeforeEach
    void setUp() {
        listener = new WorkloadMessageListener(workloadService, VALIDATION.getValidator());
    }

    @AfterAll
    static void closeValidation() {
        VALIDATION.close();
    }

    private static byte[] id(String value) {
        return value.getBytes(StandardCharsets.UTF_8);
    }

    @Test
    void validMessageUpdatesTheWorkload() {
        listener.onMessage(VALID, id("tx-1"), 0, 5L);

        verify(workloadService).update(new WorkloadUpdate("ivan.petrov", "Ivan", "Petrov", true,
                LocalDate.of(2026, 12, 5), 60, ActionType.ADD));
    }

    @Test
    void messageWithoutRequiredFieldsIsInvalidWithEveryProblemNamed() {
        WorkloadMessage empty = new WorkloadMessage(null, null, null, null, null, null, null);

        assertThatThrownBy(() -> listener.onMessage(empty, id("tx-2"), 0, 6L))
                .isInstanceOf(InvalidWorkloadMessageException.class)
                .hasMessageContaining("trainerUsername")
                .hasMessageContaining("trainerFirstName")
                .hasMessageContaining("trainerLastName")
                .hasMessageContaining("isActive")
                .hasMessageContaining("trainingDate")
                .hasMessageContaining("trainingDuration")
                .hasMessageContaining("actionType");
        verifyNoInteractions(workloadService);
    }

    @Test
    void unknownActionIsInvalid() {
        WorkloadMessage move = new WorkloadMessage("ivan.petrov", "Ivan", "Petrov", true,
                LocalDate.of(2026, 12, 5), 60, "MOVE");

        assertThatThrownBy(() -> listener.onMessage(move, id("tx-3"), 1, 7L))
                .isInstanceOf(InvalidWorkloadMessageException.class)
                .hasMessage("actionType: must be ADD or DELETE");
        verifyNoInteractions(workloadService);
    }

    @Test
    void nonPositiveDurationIsInvalid() {
        WorkloadMessage zero = new WorkloadMessage("ivan.petrov", "Ivan", "Petrov", true,
                LocalDate.of(2026, 12, 5), 0, "ADD");

        assertThatThrownBy(() -> listener.onMessage(zero, id("tx-4"), 1, 8L))
                .isInstanceOf(InvalidWorkloadMessageException.class)
                .hasMessageStartingWith("trainingDuration: ");
        verifyNoInteractions(workloadService);
    }

    @Test
    void ruleBrokenInTheServiceIsInvalidToo() {
        when(workloadService.update(any())).thenThrow(new ValidationException("firstName is required"));

        assertThatThrownBy(() -> listener.onMessage(VALID, id("tx-5"), 0, 9L))
                .isInstanceOf(InvalidWorkloadMessageException.class)
                .hasMessage("firstName is required");
    }

    @Test
    void otherFailureIsThrownAsItIsSoTheRecordIsTriedAgain() {
        when(workloadService.update(any())).thenThrow(new IllegalStateException("storage unavailable"));

        assertThatThrownBy(() -> listener.onMessage(VALID, id("tx-6"), 2, 10L))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("storage unavailable");
    }

    @Test
    void transactionIdFromTheHeaderIsInTheLogsWhileTheRecordIsProcessed() {
        AtomicReference<String> seen = new AtomicReference<>();
        doAnswer(invocation -> {
            seen.set(MDC.get("transactionId"));
            return null;
        }).when(workloadService).update(any());

        listener.onMessage(VALID, id("tx-7"), 0, 11L);

        assertThat(seen.get()).isEqualTo("tx-7");
        assertThat(MDC.get("transactionId")).isNull();
    }

    @Test
    void missingOrUnsafeTransactionIdIsReplacedWithANewOne() {
        AtomicReference<String> seen = new AtomicReference<>();
        doAnswer(invocation -> {
            seen.set(MDC.get("transactionId"));
            return null;
        }).when(workloadService).update(any());

        listener.onMessage(VALID, null, 0, 12L);
        assertThat(seen.get()).matches("[0-9a-f-]{36}");

        listener.onMessage(VALID, id("bad id\n"), 0, 13L);
        assertThat(seen.get()).matches("[0-9a-f-]{36}");
    }
}

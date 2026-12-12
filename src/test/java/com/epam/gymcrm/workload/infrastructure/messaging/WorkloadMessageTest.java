package com.epam.gymcrm.workload.infrastructure.messaging;

import com.epam.gymcrm.workload.application.service.WorkloadUpdate;
import com.epam.gymcrm.workload.domain.model.ActionType;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;

class WorkloadMessageTest {

    private static final WorkloadMessage DELETE = new WorkloadMessage("ivan.petrov", "Ivan", "Petrov", false,
            LocalDate.of(2026, 12, 5), 45, "DELETE");

    @Test
    void toUpdateTakesEveryField() {
        assertThat(DELETE.toUpdate()).isEqualTo(new WorkloadUpdate("ivan.petrov", "Ivan", "Petrov", false,
                LocalDate.of(2026, 12, 5), 45, ActionType.DELETE));
    }

    @Test
    void toStringLeavesOutTheTrainersName() {
        assertThat(DELETE.toString())
                .contains("ivan.petrov", "2026-12-05", "45", "DELETE")
                .doesNotContain("Ivan,", "Petrov,", "trainerFirstName");
    }
}

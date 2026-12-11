package com.epam.gymcrm.workload.application.service;

import com.epam.gymcrm.workload.domain.exception.NotFoundException;
import com.epam.gymcrm.workload.domain.exception.ValidationException;
import com.epam.gymcrm.workload.domain.model.ActionType;
import com.epam.gymcrm.workload.domain.model.TrainerWorkload;
import com.epam.gymcrm.workload.infrastructure.persistence.InMemoryTrainerWorkloadRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.YearMonth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Runs the service with the real in-memory repository: both are plain Java, so no mocks are needed. */
class WorkloadServiceTest {

    private static final LocalDate DECEMBER_5 = LocalDate.of(2026, 12, 5);
    private static final YearMonth DECEMBER_2026 = YearMonth.of(2026, 12);

    private WorkloadService service;

    @BeforeEach
    void setUp() {
        service = new WorkloadService(new InMemoryTrainerWorkloadRepository());
    }

    private static WorkloadUpdate update(int minutes, ActionType action) {
        return new WorkloadUpdate("ivan.petrov", "Ivan", "Petrov", true, DECEMBER_5, minutes, action);
    }

    @Test
    void addCreatesTheTrainerWithTheMinutesOfTheMonth() {
        TrainerWorkload saved = service.update(update(60, ActionType.ADD));

        assertThat(saved.username()).isEqualTo("ivan.petrov");
        assertThat(saved.firstName()).isEqualTo("Ivan");
        assertThat(saved.minutesIn(DECEMBER_2026)).isEqualTo(60);
        assertThat(service.getMonthlyMinutes("ivan.petrov", DECEMBER_2026)).isEqualTo(60);
    }

    @Test
    void addAndDeleteChangeTheSameMonth() {
        service.update(update(60, ActionType.ADD));
        service.update(update(45, ActionType.ADD));
        service.update(update(60, ActionType.DELETE));

        assertThat(service.getMonthlyMinutes("ivan.petrov", DECEMBER_2026)).isEqualTo(45);
    }

    @Test
    void deleteOfMoreThanRecordedSetsTheMonthToZero() {
        service.update(update(30, ActionType.ADD));

        TrainerWorkload saved = service.update(update(60, ActionType.DELETE));

        assertThat(saved.minutesIn(DECEMBER_2026)).isZero();
    }

    @Test
    void deleteForAnUnknownTrainerCreatesHimWithZeroMinutes() {
        TrainerWorkload saved = service.update(update(60, ActionType.DELETE));

        assertThat(saved.years()).isEmpty();
        assertThat(service.getWorkload("ivan.petrov").lastName()).isEqualTo("Petrov");
    }

    @Test
    void updateRefreshesNameAndStatus() {
        service.update(update(60, ActionType.ADD));

        service.update(new WorkloadUpdate("ivan.petrov", "Ivan", "Sidorov", false, DECEMBER_5, 30, ActionType.ADD));

        TrainerWorkload workload = service.getWorkload("ivan.petrov");
        assertThat(workload.lastName()).isEqualTo("Sidorov");
        assertThat(workload.active()).isFalse();
        assertThat(workload.minutesIn(DECEMBER_2026)).isEqualTo(90);
    }

    @Test
    void monthWithoutTrainingsHasZeroMinutes() {
        service.update(update(60, ActionType.ADD));

        assertThat(service.getMonthlyMinutes("ivan.petrov", YearMonth.of(2026, 11))).isZero();
    }

    @Test
    void unknownTrainerIsNotFound() {
        assertThatThrownBy(() -> service.getWorkload("nobody"))
                .isInstanceOf(NotFoundException.class)
                .hasMessageContaining("nobody");
        assertThatThrownBy(() -> service.getMonthlyMinutes("nobody", DECEMBER_2026))
                .isInstanceOf(NotFoundException.class);
    }

    @Test
    void readsRejectAMissingUsernameOrMonth() {
        assertThatThrownBy(() -> service.getWorkload(" "))
                .isInstanceOf(ValidationException.class);
        assertThatThrownBy(() -> service.getMonthlyMinutes("ivan.petrov", null))
                .isInstanceOf(ValidationException.class)
                .hasMessageContaining("month");
    }

    @Test
    void updateRejectsAMissingUpdate() {
        assertThatThrownBy(() -> service.update(null))
                .isInstanceOf(ValidationException.class);
    }

    @Test
    void updateRejectsMissingTrainerFields() {
        assertThatThrownBy(() -> service.update(
                new WorkloadUpdate(" ", "Ivan", "Petrov", true, DECEMBER_5, 60, ActionType.ADD)))
                .isInstanceOf(ValidationException.class).hasMessageContaining("username");
        assertThatThrownBy(() -> service.update(
                new WorkloadUpdate("ivan.petrov", null, "Petrov", true, DECEMBER_5, 60, ActionType.ADD)))
                .isInstanceOf(ValidationException.class).hasMessageContaining("firstName");
        assertThatThrownBy(() -> service.update(
                new WorkloadUpdate("ivan.petrov", "Ivan", "", true, DECEMBER_5, 60, ActionType.ADD)))
                .isInstanceOf(ValidationException.class).hasMessageContaining("lastName");
    }

    @Test
    void updateRejectsMissingTrainingFields() {
        assertThatThrownBy(() -> service.update(
                new WorkloadUpdate("ivan.petrov", "Ivan", "Petrov", true, null, 60, ActionType.ADD)))
                .isInstanceOf(ValidationException.class).hasMessageContaining("trainingDate");
        assertThatThrownBy(() -> service.update(
                new WorkloadUpdate("ivan.petrov", "Ivan", "Petrov", true, DECEMBER_5, 0, ActionType.ADD)))
                .isInstanceOf(ValidationException.class).hasMessageContaining("trainingDuration");
        assertThatThrownBy(() -> service.update(
                new WorkloadUpdate("ivan.petrov", "Ivan", "Petrov", true, DECEMBER_5, 60, null)))
                .isInstanceOf(ValidationException.class).hasMessageContaining("actionType");
    }
}

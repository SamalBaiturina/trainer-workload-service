package com.epam.gymcrm.workload.infrastructure.persistence;

import com.epam.gymcrm.workload.domain.model.TrainerWorkload;
import com.epam.gymcrm.workload.infrastructure.persistence.TrainerWorkloadDocument.MonthDocument;
import com.epam.gymcrm.workload.infrastructure.persistence.TrainerWorkloadDocument.YearDocument;
import org.junit.jupiter.api.Test;

import java.time.YearMonth;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class TrainerWorkloadDocumentMapperTest {

    private static final TrainerWorkload WORKLOAD = TrainerWorkload.of("ivan.petrov", "Ivan", "Petrov", true)
            .addMinutes(YearMonth.of(2026, 12), 60)
            .addMinutes(YearMonth.of(2026, 11), 30)
            .addMinutes(YearMonth.of(2027, 1), 15);

    @Test
    void workloadBecomesTheDocumentOfTheTask() {
        TrainerWorkloadDocument document = TrainerWorkloadDocumentMapper.toDocument(WORKLOAD, 3L);

        assertThat(document.getUsername()).isEqualTo("ivan.petrov");
        assertThat(document.getFirstName()).isEqualTo("Ivan");
        assertThat(document.getLastName()).isEqualTo("Petrov");
        assertThat(document.getStatus()).isTrue();
        assertThat(document.getVersion()).isEqualTo(3L);
        assertThat(document.getYears()).containsExactly(
                new YearDocument(2026, List.of(new MonthDocument(11, 30), new MonthDocument(12, 60))),
                new YearDocument(2027, List.of(new MonthDocument(1, 15))));
    }

    @Test
    void newTrainerHasNoVersion() {
        TrainerWorkloadDocument document = TrainerWorkloadDocumentMapper.toDocument(WORKLOAD, null);

        assertThat(document.getVersion()).isNull();
    }

    @Test
    void documentBecomesTheSameWorkloadAgain() {
        TrainerWorkloadDocument document = TrainerWorkloadDocumentMapper.toDocument(WORKLOAD, 3L);

        assertThat(TrainerWorkloadDocumentMapper.toDomain(document)).isEqualTo(WORKLOAD);
    }

    @Test
    void inactiveTrainerKeepsTheInactiveStatus() {
        TrainerWorkload inactive = TrainerWorkload.of("ivan.petrov", "Ivan", "Petrov", false);

        TrainerWorkload back = TrainerWorkloadDocumentMapper.toDomain(
                TrainerWorkloadDocumentMapper.toDocument(inactive, null));

        assertThat(back.active()).isFalse();
        assertThat(back.years()).isEmpty();
    }

    @Test
    void missingStatusCountsAsNotActive() {
        TrainerWorkloadDocument document =
                new TrainerWorkloadDocument("ivan.petrov", "Ivan", "Petrov", null, List.of(), 0L);

        assertThat(TrainerWorkloadDocumentMapper.toDomain(document).active()).isFalse();
    }
}

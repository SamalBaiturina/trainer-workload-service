package com.epam.gymcrm.workload.infrastructure.persistence;

import com.epam.gymcrm.workload.domain.model.MonthSummary;
import com.epam.gymcrm.workload.domain.model.TrainerWorkload;
import com.epam.gymcrm.workload.domain.model.YearSummary;
import com.epam.gymcrm.workload.infrastructure.persistence.TrainerWorkloadDocument.MonthDocument;
import com.epam.gymcrm.workload.infrastructure.persistence.TrainerWorkloadDocument.YearDocument;

import java.util.List;

/**
 * Converts a {@link TrainerWorkload} of the domain to a {@link TrainerWorkloadDocument} of MongoDB and back,
 * so the domain model stays free of MongoDB annotations. The domain's {@code active} is the document's {@code status}.
 */
final class TrainerWorkloadDocumentMapper {

    private TrainerWorkloadDocumentMapper() {
    }

    /**
     * Builds the document to store.
     *
     * @param version the version of the stored document that the change started from, or null for a new trainer
     */
    static TrainerWorkloadDocument toDocument(TrainerWorkload workload, Long version) {
        List<YearDocument> years = workload.years().stream()
                .map(year -> new YearDocument(year.year(), year.months().stream()
                        .map(month -> new MonthDocument(month.month(), month.trainingSummaryDuration()))
                        .toList()))
                .toList();
        return new TrainerWorkloadDocument(workload.username(), workload.firstName(), workload.lastName(),
                workload.active(), years, version);
    }

    /** Builds the domain object from a stored document; a missing status counts as not active. */
    static TrainerWorkload toDomain(TrainerWorkloadDocument document) {
        List<YearSummary> years = document.getYears().stream()
                .map(year -> new YearSummary(year.year(), year.months().stream()
                        .map(month -> new MonthSummary(month.month(), month.trainingSummaryDuration()))
                        .toList()))
                .toList();
        return new TrainerWorkload(document.getUsername(), document.getFirstName(), document.getLastName(),
                Boolean.TRUE.equals(document.getStatus()), years);
    }
}

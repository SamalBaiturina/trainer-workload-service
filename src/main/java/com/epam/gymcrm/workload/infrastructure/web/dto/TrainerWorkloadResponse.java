package com.epam.gymcrm.workload.infrastructure.web.dto;

import com.epam.gymcrm.workload.domain.model.MonthSummary;
import com.epam.gymcrm.workload.domain.model.TrainerWorkload;
import com.epam.gymcrm.workload.domain.model.YearSummary;
import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

/** A trainer's training minutes by year and month. */
@Schema(description = "A trainer's training minutes by year and month")
public record TrainerWorkloadResponse(String trainerUsername, String trainerFirstName, String trainerLastName,
                                      @Schema(example = "ACTIVE") String trainerStatus,
                                      List<YearResponse> years) {

    /** One year with its months. */
    public record YearResponse(int year, List<MonthResponse> months) {
    }

    /** Total minutes of one month. */
    public record MonthResponse(int month, int trainingSummaryDuration) {
    }

    /** Maps the domain model to the response. */
    public static TrainerWorkloadResponse from(TrainerWorkload workload) {
        return new TrainerWorkloadResponse(workload.username(), workload.firstName(), workload.lastName(),
                workload.active() ? "ACTIVE" : "INACTIVE",
                workload.years().stream().map(TrainerWorkloadResponse::year).toList());
    }

    private static YearResponse year(YearSummary year) {
        return new YearResponse(year.year(), year.months().stream().map(TrainerWorkloadResponse::month).toList());
    }

    private static MonthResponse month(MonthSummary month) {
        return new MonthResponse(month.month(), month.trainingSummaryDuration());
    }
}

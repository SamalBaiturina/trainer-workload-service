package com.epam.gymcrm.workload.infrastructure.web.dto;

import io.swagger.v3.oas.annotations.media.Schema;

/** Total training minutes of a trainer in one month. */
@Schema(description = "Total training minutes of a trainer in one month")
public record MonthlyWorkloadResponse(String trainerUsername, int year, int month,
                                      @Schema(description = "Minutes", example = "90") int trainingSummaryDuration) {
}

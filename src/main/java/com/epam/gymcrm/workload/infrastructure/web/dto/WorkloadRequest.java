package com.epam.gymcrm.workload.infrastructure.web.dto;

import com.epam.gymcrm.workload.application.service.WorkloadUpdate;
import com.epam.gymcrm.workload.domain.model.ActionType;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

import java.time.LocalDate;

/** A training that was added to or deleted from a trainer's schedule in Gym CRM. */
@Schema(description = "A training that was added to or deleted from a trainer's schedule")
public record WorkloadRequest(
        @Schema(example = "ivan.petrov") @NotBlank String trainerUsername,
        @Schema(example = "Ivan") @NotBlank String trainerFirstName,
        @Schema(example = "Petrov") @NotBlank String trainerLastName,
        @Schema(example = "true") @JsonProperty("isActive") @NotNull Boolean isActive,
        @Schema(example = "2026-12-05") @NotNull LocalDate trainingDate,
        @Schema(description = "Minutes", example = "60") @NotNull @Positive Integer trainingDuration,
        @Schema(example = "ADD") @NotNull ActionType actionType) {

    /** The use case command built from the request. */
    public WorkloadUpdate toUpdate() {
        return new WorkloadUpdate(trainerUsername, trainerFirstName, trainerLastName, isActive,
                trainingDate, trainingDuration, actionType);
    }
}

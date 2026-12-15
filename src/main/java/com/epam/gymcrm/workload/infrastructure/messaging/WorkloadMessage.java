package com.epam.gymcrm.workload.infrastructure.messaging;

import com.epam.gymcrm.workload.application.service.WorkloadUpdate;
import com.epam.gymcrm.workload.domain.model.ActionType;
import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;

import java.time.LocalDate;

/**
 * A training that was added to or deleted from a trainer's schedule in Gym CRM, as it comes from the workload
 * topic: the contract with Gym CRM. The record's value is JSON text, for example
 * <pre>
 * {"trainerUsername":"Ivan.Petrov","trainerFirstName":"Ivan","trainerLastName":"Petrov","isActive":true,
 *  "trainingDate":"2026-12-05","trainingDuration":60,"actionType":"ADD"}
 * </pre>
 * The fields are objects, not primitives, so a missing field arrives as {@code null} and the validation
 * can name it. {@code actionType} is a String for the same reason: an unknown action is a validation error
 * of this message, not a broken JSON. Unknown extra fields are ignored, so Gym CRM may add a field
 * without breaking this service.
 */
public record WorkloadMessage(
        @NotBlank String trainerUsername,
        @NotBlank String trainerFirstName,
        @NotBlank String trainerLastName,
        @JsonProperty("isActive") @NotNull Boolean isActive,
        @NotNull LocalDate trainingDate,
        @NotNull @Positive Integer trainingDuration,
        @NotNull @Pattern(regexp = "ADD|DELETE", message = "must be ADD or DELETE") String actionType) {

    /** The use case command built from a valid message. */
    public WorkloadUpdate toUpdate() {
        return new WorkloadUpdate(trainerUsername, trainerFirstName, trainerLastName, isActive,
                trainingDate, trainingDuration, ActionType.valueOf(actionType));
    }

    /** Without the trainer's name: a message printed in a log line does not put personal data into the log. */
    @Override
    public String toString() {
        return "WorkloadMessage[trainerUsername=" + trainerUsername + ", trainingDate=" + trainingDate
                + ", trainingDuration=" + trainingDuration + ", actionType=" + actionType + "]";
    }
}

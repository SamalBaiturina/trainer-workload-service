package com.epam.gymcrm.workload.domain.exception;

/** The input breaks a rule of the workload (a missing field, a duration that is not positive). */
public class ValidationException extends RuntimeException {

    public ValidationException(String message) {
        super(message);
    }
}

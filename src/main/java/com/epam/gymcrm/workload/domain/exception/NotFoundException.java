package com.epam.gymcrm.workload.domain.exception;

/** The requested trainer has no workload. */
public class NotFoundException extends RuntimeException {

    public NotFoundException(String message) {
        super(message);
    }
}

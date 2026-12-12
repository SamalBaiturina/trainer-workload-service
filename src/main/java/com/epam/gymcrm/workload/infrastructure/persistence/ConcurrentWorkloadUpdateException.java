package com.epam.gymcrm.workload.infrastructure.persistence;

/**
 * A trainer's workload could not be changed because other updates of the same trainer kept coming in
 * between the read and the save. It is a temporary failure: the Kafka listener's error handler tries the
 * record again later.
 */
public class ConcurrentWorkloadUpdateException extends RuntimeException {

    public ConcurrentWorkloadUpdateException(String message, Throwable cause) {
        super(message, cause);
    }
}

package com.epam.gymcrm.workload.infrastructure.messaging;

/**
 * A workload record that can never be processed: a required field is missing, the action is unknown.
 * Trying it again would fail the same way, so the error handler sends it to the dead-letter topic at once.
 * The message names the fields only, never their values.
 */
public class InvalidWorkloadMessageException extends RuntimeException {

    public InvalidWorkloadMessageException(String message) {
        super(message);
    }
}

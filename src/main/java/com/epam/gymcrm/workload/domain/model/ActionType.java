package com.epam.gymcrm.workload.domain.model;

/** What happened to a training: it was added to the schedule or deleted from it. */
public enum ActionType {
    /** A training was added: its minutes are added to the month. */
    ADD,
    /** A training was deleted: its minutes are taken away from the month. */
    DELETE
}

package com.epam.gymcrm.workload.component;

import io.cucumber.java.After;
import io.cucumber.java.Before;

/**
 * Runs around every scenario, so the scenarios are independent of each other and of their order: each one starts
 * with an empty, available storage and a dead-letter reader that sees only its own records.
 */
public class WorkloadComponentHooks {

    private final SwitchableTrainerWorkloadRepository storage;
    private final WorkloadTopicClient topicClient;
    private final WorkloadScenarioState state;

    public WorkloadComponentHooks(SwitchableTrainerWorkloadRepository storage, WorkloadTopicClient topicClient,
                                  WorkloadScenarioState state) {
        this.storage = storage;
        this.topicClient = topicClient;
        this.state = state;
    }

    @Before
    public void startWithEmptyStorage() {
        storage.reset();
        state.setDeadLetterReader(topicClient.openDeadLetterReader());
    }

    @After
    public void closeDeadLetterReader() {
        if (state.getDeadLetterReader() != null) {
            state.getDeadLetterReader().close();
        }
    }
}

package com.epam.gymcrm.workload.component;

import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.test.web.servlet.MvcResult;

/**
 * What the steps of one scenario share: the caller's service token, the last HTTP response, the transaction id of
 * the last record sent and the dead letter found. A new object for every scenario ({@code @ScenarioScope}), so the
 * scenarios never see each other's data.
 */
public class WorkloadScenarioState {

    /** The value of the Authorization header; {@code null} means no header at all. */
    private String authorization;
    private MvcResult lastResponse;
    private String lastTransactionId;
    private WorkloadTopicClient.DeadLetterReader deadLetterReader;
    private ConsumerRecord<String, String> deadLetter;

    public String getAuthorization() {
        return authorization;
    }

    public void setAuthorization(String authorization) {
        this.authorization = authorization;
    }

    public MvcResult getLastResponse() {
        if (lastResponse == null) {
            throw new IllegalStateException("The scenario has not called the API yet");
        }
        return lastResponse;
    }

    public void setLastResponse(MvcResult lastResponse) {
        this.lastResponse = lastResponse;
    }

    public String getLastTransactionId() {
        return lastTransactionId;
    }

    public void setLastTransactionId(String lastTransactionId) {
        this.lastTransactionId = lastTransactionId;
    }

    public WorkloadTopicClient.DeadLetterReader getDeadLetterReader() {
        return deadLetterReader;
    }

    public void setDeadLetterReader(WorkloadTopicClient.DeadLetterReader deadLetterReader) {
        this.deadLetterReader = deadLetterReader;
    }

    public ConsumerRecord<String, String> getDeadLetter() {
        if (deadLetter == null) {
            throw new IllegalStateException("The scenario has not found a dead letter yet");
        }
        return deadLetter;
    }

    public void setDeadLetter(ConsumerRecord<String, String> deadLetter) {
        this.deadLetter = deadLetter;
    }
}

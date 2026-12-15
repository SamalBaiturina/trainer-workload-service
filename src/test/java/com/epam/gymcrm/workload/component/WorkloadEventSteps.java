package com.epam.gymcrm.workload.component;

import com.epam.gymcrm.workload.infrastructure.messaging.KafkaConfig;
import com.epam.gymcrm.workload.infrastructure.messaging.WorkloadMessageListener;
import com.epam.gymcrm.workload.infrastructure.security.ServiceJwtProperties;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jayway.jsonpath.JsonPath;
import io.cucumber.datatable.DataTable;
import io.cucumber.java.en.Given;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
import org.apache.kafka.common.header.Header;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.YearMonth;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

/**
 * Steps about the records Gym CRM sends through Kafka and their effect. The listener works in its own thread, so
 * every check of an effect waits for it (Awaitility) instead of sleeping for a fixed time.
 * <p>
 * The trainings come as a table, one row per record:
 * <pre>
 * | trainer     | firstName | lastName | active | date       | minutes | action |
 * | Ivan.Petrov | Ivan      | Petrov   | true   | 2026-12-05 | 60      | ADD    |
 * </pre>
 * An empty cell becomes a missing value (JSON null), which is how a scenario sends an invalid record.
 */
public class WorkloadEventSteps {

    private static final Duration WAIT = Duration.ofSeconds(20);

    private final WorkloadTopicClient topicClient;
    private final SwitchableTrainerWorkloadRepository storage;
    private final WorkloadScenarioState state;
    private final ObjectMapper objectMapper;
    private final MockMvc mockMvc;
    private final ServiceJwtProperties tokenProperties;

    public WorkloadEventSteps(WorkloadTopicClient topicClient, SwitchableTrainerWorkloadRepository storage,
                              WorkloadScenarioState state, ObjectMapper objectMapper, MockMvc mockMvc,
                              ServiceJwtProperties tokenProperties) {
        this.topicClient = topicClient;
        this.storage = storage;
        this.state = state;
        this.objectMapper = objectMapper;
        this.mockMvc = mockMvc;
        this.tokenProperties = tokenProperties;
    }

    /** Sends the trainings and waits until every one of them is saved: the starting point of a scenario. */
    @Given("Gym CRM has reported these trainings:")
    public void reportedTrainings(DataTable trainings) {
        int expected = storage.savedChanges() + trainings.asMaps().size();
        reportTrainings(trainings);
        await().atMost(WAIT).until(() -> storage.savedChanges() >= expected);
    }

    @When("Gym CRM reports these trainings:")
    public void reportTrainings(DataTable trainings) {
        for (Map<String, String> row : trainings.asMaps()) {
            send(row.get("trainer"), toJson(row));
        }
    }

    /** A record with any text as its value, for example JSON that cannot be read. */
    @When("Gym CRM sends a record of trainer {string} with the text:")
    public void sendText(String trainer, String text) {
        send(trainer, text);
    }

    @Given("the workload storage is unavailable")
    public void storageIsUnavailable() {
        storage.makeUnavailable();
    }

    @Then("trainer {string} has {int} minutes in {string}")
    public void trainerHasMinutes(String trainer, int minutes, String month) {
        YearMonth yearMonth = YearMonth.parse(month);
        String url = "/api/v1/workloads/" + trainer + "/years/" + yearMonth.getYear()
                + "/months/" + yearMonth.getMonthValue();
        await().atMost(WAIT).untilAsserted(() -> {
            MvcResult result = readWithServiceToken(url);
            assertThat(result.getResponse().getStatus()).isEqualTo(200);
            Integer actual = JsonPath.read(result.getResponse().getContentAsString(), "$.trainingSummaryDuration");
            assertThat(actual).isEqualTo(minutes);
        });
    }

    /** Checked once: use it after the record has visibly been handled, for example moved to the dead-letter topic. */
    @Then("trainer {string} has no workload")
    public void trainerHasNoWorkload(String trainer) throws Exception {
        assertThat(readWithServiceToken("/api/v1/workloads/" + trainer).getResponse().getStatus()).isEqualTo(404);
    }

    @Then("the record of trainer {string} is moved to the dead-letter topic")
    public void recordIsMovedToDeadLetterTopic(String trainer) {
        state.setDeadLetter(state.getDeadLetterReader().awaitRecord(trainer, WAIT));
    }

    @Then("the dead-letter reason mentions {string}")
    public void deadLetterReasonMentions(String text) {
        assertThat(headerOf(KafkaConfig.DLT_REASON_HEADER)).contains(text);
    }

    @Then("the dead letter keeps the transaction id of the record")
    public void deadLetterKeepsTransactionId() {
        assertThat(headerOf(WorkloadMessageListener.TRANSACTION_ID_HEADER)).isEqualTo(state.getLastTransactionId());
    }

    @Then("the record was tried {int} times")
    public void recordWasTried(int times) {
        assertThat(storage.failedChanges()).isEqualTo(times);
    }

    private void send(String trainer, String value) {
        String transactionId = "component-" + UUID.randomUUID();
        state.setLastTransactionId(transactionId);
        topicClient.send(trainer, value, transactionId);
    }

    /** The record's value as Gym CRM writes it; an empty cell becomes null. */
    private String toJson(Map<String, String> row) {
        Map<String, Object> message = new LinkedHashMap<>();
        message.put("trainerUsername", row.get("trainer"));
        message.put("trainerFirstName", row.get("firstName"));
        message.put("trainerLastName", row.get("lastName"));
        message.put("isActive", row.get("active") == null ? null : Boolean.valueOf(row.get("active")));
        message.put("trainingDate", row.get("date"));
        message.put("trainingDuration", row.get("minutes") == null ? null : Integer.valueOf(row.get("minutes")));
        message.put("actionType", row.get("action"));
        try {
            return objectMapper.writeValueAsString(message);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Could not write the workload record", e);
        }
    }

    private String headerOf(String name) {
        List<Header> headers = List.of(state.getDeadLetter().headers().toArray());
        return headers.stream()
                .filter(header -> header.key().equals(name))
                .reduce((first, second) -> second)
                .map(header -> new String(header.value(), StandardCharsets.UTF_8))
                .orElseThrow(() -> new AssertionError("The dead letter has no " + name + " header"));
    }

    /** A check made by the test itself, always with a valid read token, whatever token the scenario's caller has. */
    private MvcResult readWithServiceToken(String url) throws Exception {
        String token = ServiceTokens.valid(tokenProperties, ServiceTokens.READ_SCOPE);
        return mockMvc.perform(get(url).header(HttpHeaders.AUTHORIZATION, "Bearer " + token)).andReturn();
    }
}

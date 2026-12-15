package com.epam.gymcrm.workload.component;

import com.jayway.jsonpath.JsonPath;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.io.UnsupportedEncodingException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

/** Calls of the read-only REST API and checks of the response. */
public class WorkloadApiSteps {

    private static final String WORKLOADS = "/api/v1/workloads/";

    private final MockMvc mockMvc;
    private final WorkloadScenarioState state;

    public WorkloadApiSteps(MockMvc mockMvc, WorkloadScenarioState state) {
        this.mockMvc = mockMvc;
        this.state = state;
    }

    @When("the caller asks for the workload of {string}")
    public void askForWorkload(String username) throws Exception {
        call(get(WORKLOADS + username));
    }

    @When("the caller asks for the minutes of {string} in year {int} month {int}")
    public void askForMonth(String username, int year, int month) throws Exception {
        call(get(WORKLOADS + username + "/years/" + year + "/months/" + month));
    }

    @Then("the response status is {int}")
    public void responseStatusIs(int status) {
        assertThat(state.getLastResponse().getResponse().getStatus()).isEqualTo(status);
    }

    @Then("the error type is {string}")
    public void errorTypeIs(String type) throws UnsupportedEncodingException {
        responseFieldIs("type", type);
    }

    /** A field of the JSON body, by its JSON path without the leading "$.", for example "years[0].year". */
    @Then("the response field {string} is {string}")
    public void responseFieldIs(String field, String expected) throws UnsupportedEncodingException {
        Object actual = JsonPath.read(state.getLastResponse().getResponse().getContentAsString(), "$." + field);
        assertThat(String.valueOf(actual)).isEqualTo(expected);
    }

    private void call(MockHttpServletRequestBuilder request) throws Exception {
        if (state.getAuthorization() != null) {
            request.header(HttpHeaders.AUTHORIZATION, state.getAuthorization());
        }
        MvcResult result = mockMvc.perform(request).andReturn();
        state.setLastResponse(result);
    }
}

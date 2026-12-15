package com.epam.gymcrm.workload.component;

import com.epam.gymcrm.workload.infrastructure.security.ServiceJwtProperties;
import io.cucumber.java.en.Given;

/** Steps that decide which service token the caller of the REST API sends. */
public class ServiceTokenSteps {

    private final ServiceJwtProperties properties;
    private final WorkloadScenarioState state;

    public ServiceTokenSteps(ServiceJwtProperties properties, WorkloadScenarioState state) {
        this.properties = properties;
        this.state = state;
    }

    @Given("the caller has a service token with the scope {string}")
    public void tokenWithScope(String scope) {
        state.setAuthorization("Bearer " + ServiceTokens.valid(properties, scope));
    }

    @Given("the caller has no service token")
    public void noToken() {
        state.setAuthorization(null);
    }

    @Given("the caller has a service token that is {string}")
    public void brokenToken(String problem) {
        state.setAuthorization("Bearer " + ServiceTokens.broken(properties, problem));
    }
}

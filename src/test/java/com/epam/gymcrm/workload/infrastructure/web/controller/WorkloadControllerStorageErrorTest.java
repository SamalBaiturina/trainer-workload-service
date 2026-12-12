package com.epam.gymcrm.workload.infrastructure.web.controller;

import com.epam.gymcrm.workload.application.service.WorkloadService;
import com.epam.gymcrm.workload.infrastructure.security.JsonSecurityErrorHandler;
import com.epam.gymcrm.workload.infrastructure.security.SecurityConfig;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * What the client gets when the database fails: the web layer only, the service is a mock that throws what
 * Spring Data throws when MongoDB cannot be reached.
 */
@WebMvcTest(WorkloadController.class)
@Import({SecurityConfig.class, JsonSecurityErrorHandler.class})
class WorkloadControllerStorageErrorTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private WorkloadService workloadService;

    @Test
    void unreachableDatabaseGives503WithAGeneralMessage() throws Exception {
        when(workloadService.getWorkload("ivan.petrov"))
                .thenThrow(new DataAccessResourceFailureException("connection refused: mongo.internal:27017"));

        mockMvc.perform(get("/api/v1/workloads/ivan.petrov")
                        .with(jwt().authorities(new SimpleGrantedAuthority("SCOPE_workload.read"))))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.type").value("STORAGE_UNAVAILABLE"))
                // the address of the database is never sent to the client
                .andExpect(jsonPath("$.details[0]").value(not(containsString("mongo"))));
    }
}

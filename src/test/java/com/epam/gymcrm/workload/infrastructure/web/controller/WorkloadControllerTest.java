package com.epam.gymcrm.workload.infrastructure.web.controller;

import com.epam.gymcrm.workload.application.service.WorkloadService;
import com.epam.gymcrm.workload.application.service.WorkloadUpdate;
import com.epam.gymcrm.workload.domain.exception.NotFoundException;
import com.epam.gymcrm.workload.domain.exception.ValidationException;
import com.epam.gymcrm.workload.domain.model.ActionType;
import com.epam.gymcrm.workload.domain.model.TrainerWorkload;
import com.epam.gymcrm.workload.infrastructure.security.JsonSecurityErrorHandler;
import com.epam.gymcrm.workload.infrastructure.security.SecurityConfig;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.LocalDate;
import java.time.YearMonth;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.matchesPattern;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.startsWith;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Starts only the web layer: the controller, the error handler, the two logging filters and the real
 * security rules. The service is a mock. Requests carry a ready-made authentication with the needed scope
 * ({@code jwt()} skips the token check, which {@code SecurityIntegrationTest} covers with real tokens).
 */
@WebMvcTest(WorkloadController.class)
@Import({SecurityConfig.class, JsonSecurityErrorHandler.class})
class WorkloadControllerTest {

    private static final String URL = "/api/v1/workloads";
    private static final String VALID_BODY = """
            {"trainerUsername": "ivan.petrov", "trainerFirstName": "Ivan", "trainerLastName": "Petrov",
             "isActive": true, "trainingDate": "2026-12-05", "trainingDuration": 60, "actionType": "ADD"}
            """;

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private WorkloadService workloadService;

    /** Gym CRM's token: may report trainings. */
    private static RequestPostProcessor writer() {
        return jwt().authorities(new SimpleGrantedAuthority("SCOPE_workload.write"));
    }

    /** A token that may read workloads. */
    private static RequestPostProcessor reader() {
        return jwt().authorities(new SimpleGrantedAuthority("SCOPE_workload.read"));
    }

    @Test
    void postPassesTheTrainingToTheServiceAndAnswers200() throws Exception {
        mockMvc.perform(post(URL).with(writer()).contentType(APPLICATION_JSON).content(VALID_BODY))
                .andExpect(status().isOk());

        verify(workloadService).update(new WorkloadUpdate("ivan.petrov", "Ivan", "Petrov", true,
                LocalDate.of(2026, 12, 5), 60, ActionType.ADD));
    }

    @Test
    void postWithoutFieldsListsEveryMissingField() throws Exception {
        mockMvc.perform(post(URL).with(writer()).contentType(APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.type").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.details", hasSize(7)));

        verifyNoInteractions(workloadService);
    }

    @Test
    void postWithANonPositiveDurationIsRejected() throws Exception {
        mockMvc.perform(post(URL).with(writer()).contentType(APPLICATION_JSON)
                        .content(VALID_BODY.replace("\"trainingDuration\": 60", "\"trainingDuration\": 0")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.details", hasItem(startsWith("trainingDuration"))));
    }

    @Test
    void postWithAnUnknownActionTypeIsMalformed() throws Exception {
        mockMvc.perform(post(URL).with(writer()).contentType(APPLICATION_JSON)
                        .content(VALID_BODY.replace("\"ADD\"", "\"MOVE\"")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.type").value("MALFORMED_REQUEST"));
    }

    @Test
    void postWithBrokenJsonIsMalformed() throws Exception {
        mockMvc.perform(post(URL).with(writer()).contentType(APPLICATION_JSON).content("{\"trainerUsername\":"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.type").value("MALFORMED_REQUEST"));
    }

    @Test
    void serviceValidationErrorBecomes400() throws Exception {
        when(workloadService.update(any())).thenThrow(new ValidationException("trainingDuration must be positive"));

        mockMvc.perform(post(URL).with(writer()).contentType(APPLICATION_JSON).content(VALID_BODY))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.details[0]").value("trainingDuration must be positive"));
    }

    @Test
    void getReturnsTheWorkloadByYearAndMonth() throws Exception {
        when(workloadService.getWorkload("ivan.petrov")).thenReturn(
                TrainerWorkload.of("ivan.petrov", "Ivan", "Petrov", true).addMinutes(YearMonth.of(2026, 12), 90));

        mockMvc.perform(get(URL + "/ivan.petrov").with(reader()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.trainerUsername").value("ivan.petrov"))
                .andExpect(jsonPath("$.trainerFirstName").value("Ivan"))
                .andExpect(jsonPath("$.trainerLastName").value("Petrov"))
                .andExpect(jsonPath("$.trainerStatus").value("ACTIVE"))
                .andExpect(jsonPath("$.years[0].year").value(2026))
                .andExpect(jsonPath("$.years[0].months[0].month").value(12))
                .andExpect(jsonPath("$.years[0].months[0].trainingSummaryDuration").value(90));
    }

    @Test
    void inactiveTrainerHasTheInactiveStatus() throws Exception {
        when(workloadService.getWorkload("ivan.petrov"))
                .thenReturn(TrainerWorkload.of("ivan.petrov", "Ivan", "Petrov", false));

        mockMvc.perform(get(URL + "/ivan.petrov").with(reader()))
                .andExpect(jsonPath("$.trainerStatus").value("INACTIVE"))
                .andExpect(jsonPath("$.years", hasSize(0)));
    }

    @Test
    void unknownTrainerGives404() throws Exception {
        when(workloadService.getWorkload("nobody"))
                .thenThrow(new NotFoundException("Workload not found for trainer: nobody"));

        mockMvc.perform(get(URL + "/nobody").with(reader()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.type").value("NOT_FOUND"));
    }

    @Test
    void getMonthReturnsTheMinutesOfTheMonth() throws Exception {
        when(workloadService.getMonthlyMinutes("ivan.petrov", YearMonth.of(2026, 12))).thenReturn(90);

        mockMvc.perform(get(URL + "/ivan.petrov/years/2026/months/12").with(reader()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.trainerUsername").value("ivan.petrov"))
                .andExpect(jsonPath("$.year").value(2026))
                .andExpect(jsonPath("$.month").value(12))
                .andExpect(jsonPath("$.trainingSummaryDuration").value(90));
    }

    @Test
    void getMonthRejectsAMonthOutOfRange() throws Exception {
        mockMvc.perform(get(URL + "/ivan.petrov/years/2026/months/13").with(reader()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.details[0]").value("month must be between 1 and 12"));

        verifyNoInteractions(workloadService);
    }

    @Test
    void getMonthRejectsAYearOutOfRange() throws Exception {
        mockMvc.perform(get(URL + "/ivan.petrov/years/0/months/12").with(reader()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.details[0]").value("year must be between 1 and 9999"));
    }

    @Test
    void getMonthRejectsAYearThatIsNotANumber() throws Exception {
        mockMvc.perform(get(URL + "/ivan.petrov/years/abc/months/12").with(reader()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.type").value("BAD_REQUEST"));
    }

    @Test
    void unexpectedErrorGives500WithoutItsDetails() throws Exception {
        when(workloadService.getWorkload("ivan.petrov")).thenThrow(new NullPointerException("internal detail"));

        mockMvc.perform(get(URL + "/ivan.petrov").with(reader()))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.type").value("INTERNAL_ERROR"))
                .andExpect(jsonPath("$.details[0]").value("Unexpected error"))
                .andExpect(content().string(not(containsString("internal detail"))));
    }

    @Test
    void unsupportedMethodGives405InTheSameFormat() throws Exception {
        mockMvc.perform(put(URL).with(writer()).contentType(APPLICATION_JSON).content(VALID_BODY))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(jsonPath("$.type").value("METHOD_NOT_ALLOWED"));
    }

    @Test
    void incomingTransactionIdIsKeptAndReturned() throws Exception {
        mockMvc.perform(post(URL).with(writer()).contentType(APPLICATION_JSON).content(VALID_BODY)
                        .header("X-Transaction-Id", "3f2a-gym-crm"))
                .andExpect(header().string("X-Transaction-Id", "3f2a-gym-crm"));
    }

    @Test
    void missingOrInvalidTransactionIdIsReplacedWithANewOne() throws Exception {
        String uuid = "[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}";

        mockMvc.perform(get(URL + "/ivan.petrov/years/2026/months/12").with(reader()))
                .andExpect(header().string("X-Transaction-Id", matchesPattern(uuid)));
        mockMvc.perform(get(URL + "/ivan.petrov/years/2026/months/12").with(reader()).header("X-Transaction-Id", "bad id\n"))
                .andExpect(header().string("X-Transaction-Id", matchesPattern(uuid)));
    }
}

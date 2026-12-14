package com.epam.gymcrm.workload.infrastructure.web.controller;

import com.epam.gymcrm.workload.application.service.WorkloadService;
import com.epam.gymcrm.workload.domain.exception.ValidationException;
import com.epam.gymcrm.workload.infrastructure.security.SecurityConfig;
import com.epam.gymcrm.workload.infrastructure.web.dto.MonthlyWorkloadResponse;
import com.epam.gymcrm.workload.infrastructure.web.dto.TrainerWorkloadResponse;
import com.epam.gymcrm.workload.infrastructure.web.dto.WorkloadRequest;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.YearMonth;

/**
 * REST API of the workload. Level 2 of the Richardson maturity model: the workloads are resources
 * with their own URLs, and the HTTP method says what is done with them (POST changes, GET reads).
 * Every call needs a service token from Gym CRM (see {@link SecurityConfig}).
 */
@Tag(name = "Trainer workload", description = "Training minutes of each trainer per month, reported by Gym CRM")
@SecurityRequirement(name = SecurityConfig.SECURITY_SCHEME)
@RestController
@RequestMapping("/api/v1/workloads")
public class WorkloadController {

    private final WorkloadService workloadService;

    public WorkloadController(WorkloadService workloadService) {
        this.workloadService = workloadService;
    }

    /** Gym CRM calls this for every training that is added or deleted. */
    @Operation(summary = "Report an added or deleted training",
            description = "ADD adds the training's minutes to the month of its date, DELETE takes them away. "
                    + "A trainer reported for the first time is created; the name and status are refreshed every time.",
            responses = {
                    @ApiResponse(responseCode = "200", description = "Workload updated"),
                    @ApiResponse(responseCode = "400", description = "A field is missing or invalid"),
                    @ApiResponse(responseCode = "401", description = "Missing or invalid service token"),
                    @ApiResponse(responseCode = "403", description = "The token has no workload.write scope")})
    @PostMapping
    public void update(@Valid @RequestBody WorkloadRequest request) {
        workloadService.update(request.toUpdate());
    }

    @Operation(summary = "Get a trainer's workload by year and month",
            responses = {
                    @ApiResponse(responseCode = "200", description = "The trainer's minutes by year and month"),
                    @ApiResponse(responseCode = "401", description = "Missing or invalid service token"),
                    @ApiResponse(responseCode = "403", description = "The token has no workload.read scope"),
                    @ApiResponse(responseCode = "404", description = "The trainer has no workload")})
    @GetMapping("/{username}")
    public TrainerWorkloadResponse get(@Parameter(example = "ivan.petrov") @PathVariable String username) {
        return TrainerWorkloadResponse.from(workloadService.getWorkload(username));
    }

    @Operation(summary = "Get a trainer's training minutes in one month",
            responses = {
                    @ApiResponse(responseCode = "200", description = "Total minutes of the month, 0 if it has no trainings"),
                    @ApiResponse(responseCode = "400", description = "The year or month is not a valid number"),
                    @ApiResponse(responseCode = "401", description = "Missing or invalid service token"),
                    @ApiResponse(responseCode = "403", description = "The token has no workload.read scope"),
                    @ApiResponse(responseCode = "404", description = "The trainer has no workload")})
    @GetMapping("/{username}/years/{year}/months/{month}")
    public MonthlyWorkloadResponse getMonth(@Parameter(example = "ivan.petrov") @PathVariable String username,
                                            @Parameter(example = "2026") @PathVariable int year,
                                            @Parameter(example = "12") @PathVariable int month) {
        int minutes = workloadService.getMonthlyMinutes(username, toYearMonth(year, month));
        return new MonthlyWorkloadResponse(username, year, month, minutes);
    }

    private static YearMonth toYearMonth(int year, int month) {
        if (month < 1 || month > 12) {
            throw new ValidationException("month must be between 1 and 12");
        }
        if (year < 1 || year > 9999) {
            throw new ValidationException("year must be between 1 and 9999");
        }
        return YearMonth.of(year, month);
    }
}

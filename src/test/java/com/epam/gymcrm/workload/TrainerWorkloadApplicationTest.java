package com.epam.gymcrm.workload;

import com.epam.gymcrm.workload.application.service.WorkloadService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import static org.assertj.core.api.Assertions.assertThat;

/** Starts the Spring context and checks that the service and its repository are wired together. */
@SpringBootTest(properties = "eureka.client.enabled=false")
class TrainerWorkloadApplicationTest {

    @Autowired
    private WorkloadService service;

    @Test
    void contextStartsWithTheWorkloadService() {
        assertThat(service).isNotNull();
    }
}

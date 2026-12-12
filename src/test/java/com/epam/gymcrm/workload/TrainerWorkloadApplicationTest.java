package com.epam.gymcrm.workload;

import com.epam.gymcrm.workload.application.service.WorkloadService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.kafka.test.context.EmbeddedKafka;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Starts the Spring context and checks that the service and its repository are wired together.
 * Kafka runs inside the test JVM ({@code @EmbeddedKafka}).
 */
@SpringBootTest(properties = {"eureka.client.enabled=false",
        "spring.kafka.bootstrap-servers=${spring.embedded.kafka.brokers}"})
@EmbeddedKafka(partitions = 1)
class TrainerWorkloadApplicationTest {

    @Autowired
    private WorkloadService service;

    @Test
    void contextStartsWithTheWorkloadService() {
        assertThat(service).isNotNull();
    }
}

package com.epam.gymcrm.workload;

import com.epam.gymcrm.workload.application.service.WorkloadService;
import com.epam.gymcrm.workload.infrastructure.persistence.InMemoryRepositoryTestConfig;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.kafka.test.context.EmbeddedKafka;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Starts the Spring context and checks that the service and its repository are wired together.
 * Kafka runs inside the test JVM ({@code @EmbeddedKafka}); the workloads are kept by an in-memory fake instead of
 * MongoDB, and the MongoDB index creation and health check are switched off, so the test needs no database.
 */
@SpringBootTest(properties = {"eureka.client.enabled=false",
        "spring.kafka.bootstrap-servers=${spring.embedded.kafka.brokers}",
        "spring.data.mongodb.auto-index-creation=false",
        "management.health.mongo.enabled=false"})
@EmbeddedKafka(partitions = 1)
@Import(InMemoryRepositoryTestConfig.class)
class TrainerWorkloadApplicationTest {

    @Autowired
    private WorkloadService service;

    @Test
    void contextStartsWithTheWorkloadService() {
        assertThat(service).isNotNull();
    }
}

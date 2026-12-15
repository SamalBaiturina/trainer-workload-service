package com.epam.gymcrm.workload.infrastructure.persistence;

import com.epam.gymcrm.workload.application.port.out.TrainerWorkloadRepository;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

/**
 * For the {@code @SpringBootTest} tests that are not about the database: replaces the MongoDB repository with
 * {@link InMemoryTrainerWorkloadRepository}. The real repository bean still exists in the context, but this bean is
 * {@code @Primary}, so {@code WorkloadService} gets the in-memory one. The MongoDB repository has its own tests
 * ({@code MongoTrainerWorkloadRepositoryTest} and {@code MongoTrainerWorkloadRepositoryIntegrationTest}).
 * Use it with {@code @Import(InMemoryRepositoryTestConfig.class)}.
 */
@TestConfiguration(proxyBeanMethods = false)
public class InMemoryRepositoryTestConfig {

    @Bean
    @Primary
    TrainerWorkloadRepository inMemoryTrainerWorkloadRepository() {
        return new InMemoryTrainerWorkloadRepository();
    }
}

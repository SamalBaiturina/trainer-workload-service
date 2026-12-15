package com.epam.gymcrm.workload.component;

import io.cucumber.spring.ScenarioScope;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.kafka.test.EmbeddedKafkaBroker;

/**
 * Beans that only the component scenarios need. A {@code @TestConfiguration} is not picked up by the component scan,
 * so the other {@code @SpringBootTest} tests do not get these beans.
 */
@TestConfiguration(proxyBeanMethods = false)
public class WorkloadComponentTestConfig {

    /** Replaces the MongoDB repository: {@code @Primary}, so {@code WorkloadService} gets this one. */
    @Bean
    @Primary
    SwitchableTrainerWorkloadRepository switchableTrainerWorkloadRepository() {
        return new SwitchableTrainerWorkloadRepository();
    }

    /** Writes records to the workload topic the way Gym CRM does and reads the dead-letter topic. */
    @Bean(destroyMethod = "close")
    WorkloadTopicClient workloadTopicClient(EmbeddedKafkaBroker broker,
                                            @Value("${workload.messaging.topic}") String topic,
                                            @Value("${workload.messaging.dead-letter-topic}") String deadLetterTopic) {
        return new WorkloadTopicClient(broker.getBrokersAsString(), topic, deadLetterTopic);
    }

    /** What the steps of one scenario share; Cucumber creates a new one for every scenario. */
    @Bean
    @ScenarioScope
    WorkloadScenarioState workloadScenarioState() {
        return new WorkloadScenarioState();
    }
}

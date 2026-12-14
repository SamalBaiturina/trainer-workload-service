package com.epam.gymcrm.workload.component;

import io.cucumber.spring.CucumberContextConfiguration;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.kafka.test.context.EmbeddedKafka;

/**
 * The Spring context of the component scenarios. Cucumber starts it once for the whole run and puts its beans
 * into the step classes.
 * <p>
 * The whole service runs as in production: the REST API with the real security chain, the Kafka listener with its
 * error handler and the service. Only what lies outside the service is replaced:
 * <ul>
 *   <li>Kafka is a broker inside the test JVM ({@code @EmbeddedKafka});</li>
 *   <li>MongoDB is replaced by {@link SwitchableTrainerWorkloadRepository}, an in-memory store that a scenario can
 *       switch off to play a database failure; the MongoDB index creation and health check are off;</li>
 *   <li>Eureka is off.</li>
 * </ul>
 * The pause between the tries of a failed record is 100 ms, so a record that always fails reaches the dead-letter
 * topic quickly. The service token secret comes from {@code application-local.yml} (the default profile).
 */
@CucumberContextConfiguration
@SpringBootTest(properties = {"eureka.client.enabled=false",
        "spring.kafka.bootstrap-servers=${spring.embedded.kafka.brokers}",
        "spring.data.mongodb.auto-index-creation=false",
        "management.health.mongo.enabled=false",
        "workload.messaging.retry.interval=100ms"})
@EmbeddedKafka(partitions = 1)
@AutoConfigureMockMvc
@Import(WorkloadComponentTestConfig.class)
public class WorkloadCucumberConfiguration {
}

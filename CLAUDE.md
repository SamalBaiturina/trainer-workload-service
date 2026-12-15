# Trainer Workload Service

A microservice of the Gym CRM System: keeps each trainer's training minutes per year and month in memory.
Java 21, Maven, Spring Boot 3.5, Spring Cloud 2025.0 (Eureka client), Spring for Apache Kafka,
Spring Security (OAuth 2.0 resource server).
This file is the technical context for AI assistants. Setup instructions and the API reference are in `README.md`.
Gym CRM, the service that reports the trainings, lives in its own repository: https://github.com/SamalBaiturina/gym-crm.

## Build and test

| Task | Command |
| --- | --- |
| Run all tests | `mvn clean test` |
| Build | `mvn clean package` |
| Run the service (port 8081, Kafka on `localhost:9094`) | `mvn spring-boot:run` |
| Tests and the 80% coverage check | `mvn clean verify` |
| Build the Docker image | `docker build -t gym-crm-workload:1.0 .` |

## Architecture

Hexagonal layout, package `com.epam.gymcrm.workload`; dependencies point toward the domain:

- `domain`: records `TrainerWorkload`, `YearSummary`, `MonthSummary`, the enum `ActionType`, the exceptions
  `ValidationException` and `NotFoundException`. No Spring.
- `application`: `WorkloadService`, the `WorkloadUpdate` command and the `TrainerWorkloadRepository` port.
- `infrastructure`: `InMemoryTrainerWorkloadRepository` on a `ConcurrentHashMap`, the Kafka consumer (`messaging`),
  the read-only REST API (`web`) and the security (`security`).

- A change of one trainer goes through `TrainerWorkloadRepository.compute`, so two updates of the same trainer never overwrite each other.
- The minutes of a month never go below zero; a month or year left with zero minutes is removed.
- The data lives in memory and is lost when the service stops.

## Messaging

- Gym CRM writes every added or deleted training to the topic `workload.messaging.topic` (`trainer-workload`, 3 partitions):
  key = trainer username, value = JSON text, header `transactionId`. The JSON contract is `WorkloadMessage`.
- `WorkloadMessageListener` (`@KafkaListener`, consumer group `trainer-workload-service`, `concurrency` from
  `workload.messaging.concurrency`) validates the message with Bean Validation and calls `WorkloadService.update`.
  An invalid message becomes `InvalidWorkloadMessageException` (field names only, never values).
- `KafkaConfig`:
  - `NewTopic` beans for the topic and the dead-letter topic `trainer-workload-dlt` (same partition count);
  - `JsonMessageConverter` with Boot's `ObjectMapper`: the value is read with `StringDeserializer` and converted
    to the listener's parameter type, so broken JSON fails in the converter (not retryable) and the dead-letter
    topic gets the original text;
  - `DefaultErrorHandler` with `FixedBackOff` (`workload.messaging.retry.*`) and `DeadLetterPublishingRecoverer`
    to the partition with the same number; `InvalidWorkloadMessageException` is not retryable; header `dlt-reason`.
- Spring Boot plugs the `RecordMessageConverter` and `CommonErrorHandler` beans into the listener container factory;
  do not create consumers, producers or poll loops by hand.
- Never log the record's value or the trainer's first and last name; `WorkloadMessage.toString` leaves the names out.
- Kafka per profile: `local` `localhost:9094`; `dev` `KAFKA_BOOTSTRAP_SERVERS` with a default;
  `stg`/`prod` `KAFKA_BOOTSTRAP_SERVERS` required, `KAFKA_TOPIC_REPLICAS` and `WORKLOAD_CONSUMERS` with defaults.

## REST API

- `WorkloadController` under `/api/v1/workloads`, read-only: `GET /{username}`, `GET /{username}/years/{year}/months/{month}`.
  Level 2 of the Richardson maturity model, Swagger annotations on every endpoint. Trainings are reported through Kafka only.
- DTOs in `web.dto`; `GlobalExceptionHandler` and `ApiError` in `web.error` give the same JSON errors as Gym CRM
  (`{"type": "...", "details": [...]}`), never a stack trace.

## Security

- An OAuth 2.0 resource server. Every API call needs a service token in `Authorization: Bearer`: a JWT signed
  with HS256 and the shared secret `workload.security.jwt.secret` (`SERVICE_JWT_SECRET`, at least 32 bytes), with
  `iss` = `gym-crm` and `aud` = `trainer-workload-service`.
- Only the `local` profile (the default) has a development secret; every other profile requires `SERVICE_JWT_SECRET`.
- Scope `workload.read` may `GET`; `/actuator/health` and `/actuator/info` are open.
  `JsonSecurityErrorHandler` answers 401 and 403 in the `ApiError` format. Never log a token.

## Discovery

- A Eureka client registered as `trainer-workload-service` (`spring.application.name`).
- `EUREKA_URL` sets the registry (default `http://localhost:8761/eureka/`); `prefer-ip-address` is on.
  Never configure an IP address or a host of another service.

## Logging

- `WorkloadMessageListener` puts the record's `transactionId` header into the MDC (`TransactionIdFilter.validOrNew`),
  so one operation has the same id in the logs of both services.
- `TransactionIdFilter` does the same for the `X-Transaction-Id` header of REST calls; `RestCallLoggingFilter` logs one line per call.
- `WorkloadService` logs each change at INFO; a record moved to the dead-letter topic is logged at WARN by `KafkaConfig`
  with the record's `transactionId` header in the MDC (the listener has cleared it by then).

## Docker

- Two-stage `Dockerfile` (Maven build, then a JRE image, non-root user), port 8081.
- The whole system runs from `compose.yml` in the Gym CRM repository (Kafka in KRaft mode, Kafka UI on port 8090),
  which builds this service from `../trainer-workload-service`. In Docker the service uses the `dev` profile
  with `KAFKA_BOOTSTRAP_SERVERS=kafka:9092`; `SERVICE_JWT_SECRET` must come from the environment.

## Testing

- JUnit 5, Mockito, AssertJ, Spring MockMvc, spring-kafka-test, Awaitility.
- `WorkloadMessageListenerTest` checks the listener with a mocked service; `WorkloadMessagingIntegrationTest` sends
  real records to an embedded broker (`@EmbeddedKafka`) and checks order, retries and the dead-letter topic.
  Wait with Awaitility, never `Thread.sleep`.
- Every `@SpringBootTest` sets `eureka.client.enabled=false` and `spring.kafka.bootstrap-servers=${spring.embedded.kafka.brokers}`
  with `@EmbeddedKafka`, so no test needs a running Kafka.
- Every new behavior needs unit tests, including the rejected paths. Line coverage must stay at 80% or higher (`mvn clean verify`).

## Conventions

- Code, comments, commit messages and documentation are in English.
- New classes and public methods get Javadoc.
- Prefer constructor injection and immutable records.
- Do not commit secrets, credentials or local settings.

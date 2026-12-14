# Trainer Workload Service

A microservice of the Gym CRM System: keeps each trainer's training minutes per year and month in MongoDB.
Java 21, Maven, Spring Boot 3.5, Spring Cloud 2025.0 (Eureka client), Spring for Apache Kafka,
Spring Data MongoDB, Spring Security (OAuth 2.0 resource server).
This file is the technical context for AI assistants. Setup instructions and the API reference are in `README.md`.
Gym CRM, the service that reports the trainings, lives in its own repository: https://github.com/SamalBaiturina/gym-crm.

## Build and test

| Task | Command |
| --- | --- |
| Run all tests | `mvn clean test` |
| Build | `mvn clean package` |
| Run the service (port 8081, Kafka on `localhost:9094`, MongoDB from `MONGODB_URI`) | `mvn spring-boot:run` |
| Tests and the 80% coverage check | `mvn clean verify` |
| Component scenarios only (Cucumber), optionally by tag | `mvn test -Dtest=WorkloadComponentTest -Dcucumber.filter.tags="@security"` |
| Build the Docker image | `docker build -t gym-crm-workload:1.0 .` |

## Architecture

Hexagonal layout, package `com.epam.gymcrm.workload`; dependencies point toward the domain:

- `domain`: records `TrainerWorkload`, `YearSummary`, `MonthSummary`, the enum `ActionType`, the exceptions
  `ValidationException` and `NotFoundException`. No Spring.
- `application`: `WorkloadService`, the `WorkloadUpdate` command and the `TrainerWorkloadRepository` port.
- `infrastructure`: `persistence` (the MongoDB repository), the Kafka consumer (`messaging`),
  the read-only REST API (`web`) and the security (`security`).

- A change of one trainer goes through `TrainerWorkloadRepository.compute`, so two updates of the same trainer never overwrite each other.
- The minutes of a month never go below zero; a month or year left with zero minutes is removed.
- The data lives in MongoDB and survives a restart of the service.

## Storage (MongoDB)

- Spring Data MongoDB, collection `trainer_workloads`, one document per trainer (`TrainerWorkloadDocument`): `_id` = username,
  `firstName`, `lastName`, `status` (Boolean), `years` -> `months` -> `trainingSummaryDuration` (a number), `version`.
- `MongoTrainerWorkloadRepository` implements the port `TrainerWorkloadRepository` over the Spring Data
  `TrainerWorkloadMongoRepository`; `TrainerWorkloadDocumentMapper` converts the document and the domain record.
  Document classes carry the MongoDB annotations, the domain stays free of them.
- `compute(username, change)`: read, apply `change`, `save`. The `@Version` field is the optimistic lock: on
  `OptimisticLockingFailureException` or `DuplicateKeyException` (two first saves of a new trainer) the change is made again on a
  fresh read, at most `MAX_ATTEMPTS` (10) times with a short random pause, then `ConcurrentWorkloadUpdateException`.
  So the `change` function must have no side effects. Other `DataAccessException`s are not caught.
- The compound index `first_name_last_name_idx` (`firstName`, `lastName`) is declared with `@CompoundIndex` and created at startup
  by `spring.data.mongodb.auto-index-creation: true`.
- `MONGODB_URI` sets the database: `local` and `dev` have the default `mongodb://localhost:27017/trainer_workload` (no password),
  `stg` and `prod` require it. Never commit a connection string with a password.
- A storage failure: the Kafka listener lets it propagate (retries, then the dead-letter topic); `GlobalExceptionHandler` answers
  `503` `STORAGE_UNAVAILABLE` to a REST call without the details of the exception.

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
- MongoDB per profile: `MONGODB_URI` (default `mongodb://localhost:27017/trainer_workload` in `local` and `dev`, required in `stg` and `prod`).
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

Two levels, every line carries the transaction id (`[%X{transactionId}]`):

- Transaction level: `WorkloadMessageListener` puts the record's `transactionId` header into the MDC (`TransactionIdFilter.validOrNew`),
  so one operation has the same id in the logs of both services, and logs `Received ...` and `Processed ...` at INFO.
  An invalid record is a WARN, a failed one an ERROR; a record moved to the dead-letter topic is logged at WARN by `KafkaConfig`
  with the record's `transactionId` header in the MDC (the listener has cleared it by then).
- Operation level: `WorkloadService` logs each change at INFO; `MongoTrainerWorkloadRepository` logs each read and save at DEBUG and a lost
  race with another change at WARN.
- `TransactionIdFilter` does the same for the `X-Transaction-Id` header of REST calls; `RestCallLoggingFilter` logs one line per call.
- Never log the trainer's first and last name, a password, a token or a connection string.

## Docker

- Two-stage `Dockerfile` (Maven build, then a JRE image, non-root user), port 8081.
- The whole system runs from `compose.yml` in the Gym CRM repository (MongoDB, Kafka in KRaft mode, Kafka UI on port 8090),
  which builds this service from `../trainer-workload-service`. In Docker the service uses the `dev` profile
  with `KAFKA_BOOTSTRAP_SERVERS=kafka:9092` and `MONGODB_URI` (built from `MONGO_PASSWORD`); `SERVICE_JWT_SECRET` must come from the environment.

## Testing

- JUnit 5, Mockito, AssertJ, Spring MockMvc, spring-kafka-test, Awaitility, Testcontainers (MongoDB).
- `WorkloadMessageListenerTest` checks the listener with a mocked service; `WorkloadMessagingIntegrationTest` sends
  real records to an embedded broker (`@EmbeddedKafka`) and checks order, retries and the dead-letter topic.
  Wait with Awaitility, never `Thread.sleep`.
- Every `@SpringBootTest` sets `eureka.client.enabled=false` and `spring.kafka.bootstrap-servers=${spring.embedded.kafka.brokers}`
  with `@EmbeddedKafka`, so no test needs a running Kafka. They also set `spring.data.mongodb.auto-index-creation=false` and
  `management.health.mongo.enabled=false` and `@Import(InMemoryRepositoryTestConfig.class)`: the in-memory fake
  `InMemoryTrainerWorkloadRepository` (test sources only) replaces the MongoDB repository, so no test needs a running MongoDB.
- `MongoTrainerWorkloadRepositoryTest` mocks the Spring Data repository (conflicts, retries, giving up).
  `MongoTrainerWorkloadRepositoryIntegrationTest` uses a real MongoDB in Docker (`@DataMongoTest`, Testcontainers,
  `@ServiceConnection`) and checks the index, the stored document and parallel changes; it is skipped when Docker is not running.
- Component tests are Cucumber scenarios (BDD) in `src/test/resources/features`, one `.feature` file per endpoint plus
  `workload-events.feature` for the Kafka records, tagged with the endpoint and the kind (`@positive`, `@negative`,
  `@edge-case`, `@security`). `WorkloadComponentTest` is the JUnit 5 suite; `WorkloadCucumberConfiguration` is the only
  `@CucumberContextConfiguration` of the glue package `com.epam.gymcrm.workload.component`. There
  `SwitchableTrainerWorkloadRepository` replaces MongoDB (in memory, can be made unavailable, counts saved and failed
  changes), `WorkloadTopicClient` writes records like Gym CRM and reads the dead-letter topic, and the `@ScenarioScope`
  bean `WorkloadScenarioState` holds what the steps of one scenario share. A hook resets the store before every scenario.
- The integration with Gym CRM is tested in the Gym CRM repository (`mvn verify -Pintegration`), which builds this
  service's image from its `Dockerfile`; keep the Dockerfile buildable from the repository root.
- Every new behavior needs unit tests, including the rejected paths. Line coverage must stay at 80% or higher (`mvn clean verify`).

## Conventions

- Code, comments, commit messages and documentation are in English.
- New classes and public methods get Javadoc.
- Prefer constructor injection and immutable records.
- Do not commit secrets, credentials or local settings.

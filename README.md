# Trainer Workload Service

A microservice of the Gym CRM System (Gym CRM itself: https://github.com/SamalBaiturina/gym-crm).
Keeps each trainer's training minutes per year and month. Gym CRM reports every training that is
added or deleted as a record in an Apache Kafka topic; the service reads the topic and adds or takes away
the training's minutes. The data is kept in memory and is lost when the service stops.

- Spring Boot 3.5, Java 21, Spring for Apache Kafka
- Hexagonal layout: `domain` (the model), `application` (`WorkloadService` and the repository port),
  `infrastructure` (the in-memory repository, the Kafka consumer, the read-only REST API and the security)
- Port 8081 (`SERVER_PORT` changes it)
- Registers in the Eureka Discovery Server as `trainer-workload-service` (`EUREKA_URL`, default `http://localhost:8761/eureka/`)

## Model

```
TrainerWorkload: username, firstName, lastName, active
  years: YearSummary (year)
    months: MonthSummary (month, trainingSummaryDuration in minutes)
```

The minutes of a month never go below zero; a month or year left with zero minutes is removed.
Updates of one trainer run one after another (`ConcurrentHashMap.compute`), so parallel updates never lose minutes.

## Messaging (Kafka)

Gym CRM and this service do not call each other any more: Gym CRM writes a record to a topic and goes on,
this service reads it when it can (asynchronous communication).

```
Gym CRM ──► topic trainer-workload (3 partitions) ──► WorkloadMessageListener ──► WorkloadService
                                    │ cannot be processed
                                    └──────────────► topic trainer-workload-dlt (dead-letter topic)
```

- **Record**: the key is the trainer's username, the value is JSON text, the header `transactionId` is the id of
  the operation in Gym CRM.

  ```json
  {
    "trainerUsername": "ivan.petrov",
    "trainerFirstName": "Ivan",
    "trainerLastName": "Petrov",
    "isActive": true,
    "trainingDate": "2026-12-05",
    "trainingDuration": 60,
    "actionType": "ADD"
  }
  ```

- **Order**: records with the same key go to the same partition, and a partition is read by one consumer in order,
  so the trainings of one trainer are applied in the order they happened.
- **Scaling**: all instances of the service are one consumer group (`trainer-workload-service`); Kafka shares the
  3 partitions among their consumers. `workload.messaging.concurrency` sets the consumers in one instance
  (1 in `local`, `WORKLOAD_CONSUMERS` in other profiles, never more than the partitions).
- **Errors**:
  - an invalid record (a required field is missing, `trainingDuration` is not positive, `actionType` is not
    `ADD` or `DELETE`) or JSON that cannot be read goes to the dead-letter topic `trainer-workload-dlt` at once;
  - any other failure is tried again 2 more times, 1 s apart (`workload.messaging.retry.*`), and then goes to the
    dead-letter topic;
  - a record in the dead-letter topic is unchanged and has the header `dlt-reason` (for example
    `actionType: must be ADD or DELETE`) and Spring's `kafka_dlt-*` headers (original topic, partition, offset,
    exception). After that the partition goes on with the next record.
- Both topics are created at startup by the service (`NewTopic` beans), the main topic also by Gym CRM.
- Delivery is at-least-once: the offset is committed after the record is processed.

## REST API

Read-only. Level 2 of the Richardson maturity model. The endpoints are described with Swagger (OpenAPI) annotations.

| Method and path | What it does | Scope | Response |
| --- | --- | --- | --- |
| `GET /api/v1/workloads/{username}` | The trainer's minutes by year and month | `workload.read` | 200, 401, 403, 404 |
| `GET /api/v1/workloads/{username}/years/{year}/months/{month}` | The trainer's minutes in one month (0 if none) | `workload.read` | 200, 400, 401, 403, 404 |

Errors have the same JSON body as in Gym CRM, `{"type": "...", "details": ["..."]}`, and never contain a stack trace.

## Security

Every API call needs a service token in the `Authorization: Bearer <token>` header. The token is a JWT:

- signed with HS256 and the shared secret (`SERVICE_JWT_SECRET`, at least 32 bytes);
- issued by Gym CRM (`iss` = `gym-crm`) for this service (`aud` = `trainer-workload-service`), not expired;
- its `scope` must contain `workload.read`.

Without a valid token the answer is 401; with a valid token without the scope, 403.
`/actuator/health` and `/actuator/info` need no token. The token is never logged.

The `local` profile (the default) has a development secret, so the service starts without environment variables.
Every other environment must set `SERVICE_JWT_SECRET`.

## Configuration per environment

| Profile | Kafka (`spring.kafka.bootstrap-servers`) | Topic replicas | Consumers per instance |
| --- | --- | --- | --- |
| `local` (default) | `localhost:9094` | 1 | 1 |
| `dev` | `KAFKA_BOOTSTRAP_SERVERS`, default `localhost:9094` | 1 | `WORKLOAD_CONSUMERS`, default 2 |
| `stg` | `KAFKA_BOOTSTRAP_SERVERS` (required) | `KAFKA_TOPIC_REPLICAS`, default 3 | `WORKLOAD_CONSUMERS`, default 3 |
| `prod` | `KAFKA_BOOTSTRAP_SERVERS` (required) | `KAFKA_TOPIC_REPLICAS`, default 3 | `WORKLOAD_CONSUMERS`, default 3 |

## Logging

- Every Kafka record is processed with its `transactionId` header in the MDC (a new id if the header is missing
  or not a plain id), so one operation has the same id in the logs of Gym CRM and of this service.
- Operation level: what the service changed, for example `ADD 60 min for trainer username=ivan.petrov in 2026-12`.
- A record moved to the dead-letter topic is logged at WARN with its key, partition, offset, the reason and its
  `transactionId` header; the record's value (the trainer's name) is never logged.
- REST calls: the `X-Transaction-Id` header (or a new id), one line per call with the method, path, status and time;
  the bodies at DEBUG only.

## Run and test

Kafka must be running for the service to read records. The easiest way is the Compose file in the Gym CRM
repository (`docker compose up -d kafka` there starts only Kafka, on `localhost:9094`). Then:

```
mvn spring-boot:run
mvn clean verify
```

`verify` runs the tests and checks that line coverage is at least 80% (JaCoCo). The tests need no running Kafka:
the Kafka tests start an embedded broker (`@EmbeddedKafka`) inside the test JVM.

## Docker

The image is built in two stages (Maven build, then a JRE image) and runs as a non-root user:

```
docker build -t gym-crm-workload:1.0 .
```

The whole system (PostgreSQL, Kafka, Kafka UI, Eureka, this service and Gym CRM) runs from `compose.yml` in the Gym CRM
repository. Clone the three repositories into the same folder, so that `gym-crm/`, `eureka-server/` and
`trainer-workload-service/` are side by side; Compose builds this service from `../trainer-workload-service`
(see the Gym CRM `README.md`). In Docker the service uses the `dev` profile, reads Kafka at `kafka:9092`
(`KAFKA_BOOTSTRAP_SERVERS`), needs `SERVICE_JWT_SECRET` in Gym CRM's `.env`, and publishes no port.

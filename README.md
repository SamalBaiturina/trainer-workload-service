# Trainer Workload Service

A microservice of the Gym CRM System (Gym CRM itself: https://github.com/SamalBaiturina/gym-crm).
Keeps each trainer's training minutes per year and month. Gym CRM reports every training that is
added or deleted as a record in an Apache Kafka topic; the service reads the topic and adds or takes away
the training's minutes. The data is stored in MongoDB, one document per trainer, so it survives a restart of the service.

- Spring Boot 3.5, Java 21, Spring for Apache Kafka, Spring Data MongoDB
- Hexagonal layout: `domain` (the model), `application` (`WorkloadService` and the repository port),
  `infrastructure` (the MongoDB repository, the Kafka consumer, the read-only REST API and the security)
- Port 8081 (`SERVER_PORT` changes it)
- Registers in the Eureka Discovery Server as `trainer-workload-service` (`EUREKA_URL`, default `http://localhost:8761/eureka/`)

## Model

```
TrainerWorkload: username, firstName, lastName, active
  years: YearSummary (year)
    months: MonthSummary (month, trainingSummaryDuration in minutes)
```

The minutes of a month never go below zero; a month or year left with zero minutes is removed.

## Storage (MongoDB)

The workloads are stored in MongoDB (Spring Data MongoDB), in the collection `trainer_workloads`, one document per trainer:

```
_id        "ivan.petrov"            the trainer's username
firstName  "Ivan"
lastName   "Petrov"
status     true                     a Boolean: the trainer is active
years      [ { year: 2026,
               months: [ { month: 12, trainingSummaryDuration: 90 } ] } ]     minutes are a number
version    3                        Spring Data's optimistic lock, see below
```

- **Layers.** The application layer only knows the port `TrainerWorkloadRepository` (find and change a workload by username).
  `MongoTrainerWorkloadRepository` implements it on top of the Spring Data `TrainerWorkloadMongoRepository`;
  `TrainerWorkloadDocument` is the MongoDB document, `TrainerWorkloadDocumentMapper` converts it to the domain model and back,
  so the domain stays free of MongoDB annotations.
- **Processing an event.** The service reads the trainer's document by username. A new trainer gets a new document with the
  year and month of the training date and the training's duration. For a known trainer the month's
  `trainingSummaryDuration` is changed (`ADD` adds the duration, `DELETE` takes it away, never below zero) and the document is saved.
- **Index.** `first_name_last_name_idx` is a compound index on `firstName` and `lastName`, declared on the document class
  (`@CompoundIndex`) and created at startup (`spring.data.mongodb.auto-index-creation: true`), so a search by the
  trainer's name does not read every document. In a big production database indexes are usually created by a migration instead.
- **Parallel changes.** A change is "read the document, change it, save it", so two changes of one trainer could overwrite each
  other. Every save carries the document's `version` and is rejected if somebody saved in between; the change is then made again
  on the fresh document (at most 10 tries, with a short random pause). The records of one trainer come through one Kafka
  partition one by one, so such conflicts are rare.
- **Errors.** If MongoDB cannot be reached, the Kafka record is tried again and then goes to the dead-letter topic;
  a REST call gets `503` with the type `STORAGE_UNAVAILABLE`. The address of the database is never sent to the client.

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
  - any other failure (for example MongoDB is not reachable) is tried again 2 more times, 1 s apart (`workload.messaging.retry.*`), and then goes to the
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
If MongoDB cannot be reached, a call gets `503` with the type `STORAGE_UNAVAILABLE`.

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

| Profile | Kafka (`spring.kafka.bootstrap-servers`) | MongoDB (`spring.data.mongodb.uri`) | Topic replicas | Consumers per instance |
| --- | --- | --- | --- | --- |
| `local` (default) | `localhost:9094` | `MONGODB_URI`, default `mongodb://localhost:27017/trainer_workload` (no password) | 1 | 1 |
| `dev` | `KAFKA_BOOTSTRAP_SERVERS`, default `localhost:9094` | `MONGODB_URI`, same default | 1 | `WORKLOAD_CONSUMERS`, default 2 |
| `stg` | `KAFKA_BOOTSTRAP_SERVERS` (required) | `MONGODB_URI` (required) | `KAFKA_TOPIC_REPLICAS`, default 3 | `WORKLOAD_CONSUMERS`, default 3 |
| `prod` | `KAFKA_BOOTSTRAP_SERVERS` (required) | `MONGODB_URI` (required) | `KAFKA_TOPIC_REPLICAS`, default 3 | `WORKLOAD_CONSUMERS`, default 3 |

`MONGODB_URI` is a full connection string with the user and password and is never committed.

## Logging

Two levels, both with the transaction id of the operation in every line (`[%X{transactionId}]` in the pattern):

- **Transaction level.** Every Kafka record is one transaction of Gym CRM. It is processed with its `transactionId` header in
  the MDC (a new id if the header is missing or not a plain id), so one operation has the same id in the logs of Gym CRM and of
  this service. The listener logs `Received ...` and `Processed the workload event ...` at INFO, an invalid record at WARN and a
  failed one at ERROR. A record moved to the dead-letter topic is logged at WARN with its key, partition, offset, the reason
  and its `transactionId` header; the record's value (the trainer's name) is never logged.
- **Operation level.** What the service changed, for example `ADD 60 min for trainer username=ivan.petrov in 2026-12` (INFO),
  and every read and save in MongoDB (DEBUG, set `logging.level.com.epam.gymcrm.workload=DEBUG` to see them). A save that
  lost a race with another change is a WARN with the number of the try.
- REST calls: the `X-Transaction-Id` header (or a new id), one line per call with the method, path, status and time;
  the bodies at DEBUG only.

## Run and test

Kafka and MongoDB must be running. The easiest way is the Compose file in the Gym CRM repository
(`docker compose up -d kafka mongo` there starts only these two: Kafka on `localhost:9094`, MongoDB on `localhost:27017`).
The MongoDB of the Compose file has a password (`MONGO_PASSWORD` in Gym CRM's `.env`), so give the service the connection string:

```
export MONGODB_URI="mongodb://workload:<MONGO_PASSWORD>@localhost:27017/trainer_workload?authSource=admin"
mvn spring-boot:run
```

Without `MONGODB_URI` the `local` profile connects to a MongoDB without a password on `localhost:27017`,
for example one started with `docker run -d -p 27017:27017 mongo:8.0`.

```
mvn clean verify
```

`verify` runs the tests and checks that line coverage is at least 80% (JaCoCo). The tests need no running Kafka or MongoDB:
the Kafka tests start an embedded broker (`@EmbeddedKafka`) inside the test JVM, and the other tests use mocks or an in-memory
fake of the repository. Only `MongoTrainerWorkloadRepositoryIntegrationTest` needs Docker: Testcontainers starts a real MongoDB
for it (it checks the index, the document's structure and parallel changes). Without a running Docker this one test is skipped.

### Component tests (Cucumber)

The service's behavior is also described as BDD scenarios in Gherkin (Given / When / Then) in `src/test/resources/features`,
one file per endpoint. `WorkloadComponentTest` runs them as a JUnit 5 suite, so `mvn test` runs them with the other tests.
The whole service runs: the REST API with the real security chain, the Kafka listener with its retries and dead-letter
topic, and the service. Kafka is a broker inside the test JVM; MongoDB is replaced by an in-memory store that a scenario
can switch off to play a database failure. A scenario sends records to the workload topic as Gym CRM does and checks
the REST API and the dead-letter topic.

| Tag | What |
| --- | --- |
| `@workload-summary` | `GET /api/v1/workloads/{username}` |
| `@monthly-workload` | `GET /api/v1/workloads/{username}/years/{year}/months/{month}` |
| `@workload-events` | the records from Gym CRM in the workload topic |
| `@positive`, `@negative`, `@edge-case` | the kind of scenario |
| `@security` | service tokens: missing, expired, foreign, wrong scope (401, 403) |

```
mvn test -Dtest=WorkloadComponentTest                                             # all scenarios
mvn test -Dtest=WorkloadComponentTest -Dcucumber.filter.tags="@monthly-workload"  # one endpoint
mvn test -Dtest=WorkloadComponentTest -Dcucumber.filter.tags="@security"          # token checks only
```

The report is written to `target/cucumber/workload-component.html`. The integration of this service with Gym CRM
(Gym CRM → Kafka → this service → MongoDB) is tested in the Gym CRM repository: `mvn verify -Pintegration` there
builds this service's image from its Dockerfile and runs it with Testcontainers.

## Docker

The image is built in two stages (Maven build, then a JRE image) and runs as a non-root user:

```
docker build -t gym-crm-workload:1.0 .
```

The whole system (PostgreSQL, MongoDB, Kafka, Kafka UI, Eureka, this service and Gym CRM) runs from `compose.yml` in the Gym CRM
repository. Clone the three repositories into the same folder, so that `gym-crm/`, `eureka-server/` and
`trainer-workload-service/` are side by side; Compose builds this service from `../trainer-workload-service`
(see the Gym CRM `README.md`). In Docker the service uses the `dev` profile, reads Kafka at `kafka:9092`
(`KAFKA_BOOTSTRAP_SERVERS`) and MongoDB at `mongo:27017` (`MONGODB_URI`, built from `MONGO_PASSWORD`), needs
`SERVICE_JWT_SECRET` and `MONGO_PASSWORD` in Gym CRM's `.env`, and publishes no port. The data is kept in the `mongodata` volume.

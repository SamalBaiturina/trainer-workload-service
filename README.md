# Trainer Workload Service

Keeps each trainer's training minutes per year and month. Gym CRM reports every training that is
added or deleted; the service adds or takes away its minutes. The data is kept in memory and is
lost when the service stops.

- Spring Boot 3.5, Java 21
- Hexagonal layout: `domain` (the model), `application` (`WorkloadService` and the repository port),
  `infrastructure` (the in-memory repository and the REST API)
- Port 8081 (`SERVER_PORT` changes it)

## Model

```
TrainerWorkload: username, firstName, lastName, active
  years: YearSummary (year)
    months: MonthSummary (month, trainingSummaryDuration in minutes)
```

The minutes of a month never go below zero; a month or year left with zero minutes is removed.
Updates of one trainer run one after another (`ConcurrentHashMap.compute`), so parallel requests never lose minutes.

## REST API

Level 2 of the Richardson maturity model. The endpoints are described with Swagger (OpenAPI) annotations.

| Method and path | What it does | Response |
| --- | --- | --- |
| `POST /api/v1/workloads` | Reports an added (`ADD`) or deleted (`DELETE`) training | 200, 400 |
| `GET /api/v1/workloads/{username}` | The trainer's minutes by year and month | 200, 404 |
| `GET /api/v1/workloads/{username}/years/{year}/months/{month}` | The trainer's minutes in one month (0 if none) | 200, 400, 404 |

Request body of `POST`:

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

Errors have the same JSON body as in Gym CRM, `{"type": "...", "details": ["..."]}`, and never contain a stack trace.

## Logging

Every request gets a transaction id from the `X-Transaction-Id` header, or a new one if the header is missing.
Gym CRM sends its own id, so one operation has the same id in the logs of both services. The id is in every log line
and in the response header.

- Transaction level: one line per call with the method, path, status and time (INFO, WARN for 4xx, ERROR for 5xx).
  The bodies are logged at DEBUG only, because they hold trainers' names.
- Operation level: what the service changed, for example `ADD 60 min for trainer username=ivan.petrov in 2026-12`.

## Run and test

```
mvn spring-boot:run
mvn clean verify
```

`verify` runs the tests and checks that line coverage is at least 80% (JaCoCo).

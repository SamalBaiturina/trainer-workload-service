# Trainer Workload Service

A microservice of the Gym CRM System (Gym CRM itself: https://github.com/SamalBaiturina/gym-crm).
Keeps each trainer's training minutes per year and month. Gym CRM reports every training that is
added or deleted; the service adds or takes away its minutes. The data is kept in memory and is
lost when the service stops.

- Spring Boot 3.5, Java 21
- Hexagonal layout: `domain` (the model), `application` (`WorkloadService` and the repository port),
  `infrastructure` (the in-memory repository, the REST API and the security)
- Port 8081 (`SERVER_PORT` changes it)
- Registers in the Eureka Discovery Server as `trainer-workload-service` (`EUREKA_URL`, default `http://localhost:8761/eureka/`);
  Gym CRM finds it by this name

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

| Method and path | What it does | Scope | Response |
| --- | --- | --- | --- |
| `POST /api/v1/workloads` | Reports an added (`ADD`) or deleted (`DELETE`) training | `workload.write` | 200, 400, 401, 403 |
| `GET /api/v1/workloads/{username}` | The trainer's minutes by year and month | `workload.read` | 200, 401, 403, 404 |
| `GET /api/v1/workloads/{username}/years/{year}/months/{month}` | The trainer's minutes in one month (0 if none) | `workload.read` | 200, 400, 401, 403, 404 |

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

## Security

Every API call needs a service token from Gym CRM in the `Authorization: Bearer <token>` header. The token is a JWT:

- signed with HS256 and the secret shared by Gym CRM and this service (`SERVICE_JWT_SECRET`, at least 32 bytes);
- issued by Gym CRM (`iss` = `gym-crm`) for this service (`aud` = `trainer-workload-service`), not expired;
- its `scope` says what the caller may do: `workload.write` to report trainings, `workload.read` to read workloads.

Without a valid token the answer is 401; with a valid token whose scope does not allow the operation, 403.
`/actuator/health` and `/actuator/info` need no token. The token is never logged.

The `local` profile (the default) has a development secret, so the service starts without environment variables.
Every other environment must set `SERVICE_JWT_SECRET`, and Gym CRM must use the same value.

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

## Docker

The image is built in two stages (Maven build, then a JRE image) and runs as a non-root user:

```
docker build -t gym-crm-workload:1.0 .
```

The whole system (PostgreSQL, Eureka, this service and Gym CRM) runs from `compose.yml` in the Gym CRM repository.
Clone the three repositories into the same folder, so that `gym-crm/`, `eureka-server/` and `trainer-workload-service/` are side by side;
Compose builds this service from `../trainer-workload-service` (see the Gym CRM `README.md`).
In Docker the service uses the `dev` profile, so `SERVICE_JWT_SECRET` must be set in Gym CRM's `.env`, and it publishes
no port: only Gym CRM calls it, inside the Compose network. It finds Eureka through `EUREKA_URL`.

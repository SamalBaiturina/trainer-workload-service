# Trainer Workload Service

A microservice of the Gym CRM System: keeps each trainer's training minutes per year and month in memory.
Java 21, Maven, Spring Boot 3.5, Spring Cloud 2025.0 (Eureka client), Spring Security (OAuth 2.0 resource server).
This file is the technical context for AI assistants. Setup instructions and the API reference are in `README.md`.
Gym CRM, the service that calls this one, lives in its own repository: https://github.com/SamalBaiturina/gym-crm.

## Build and test

| Task | Command |
| --- | --- |
| Run all tests | `mvn clean test` |
| Build | `mvn clean package` |
| Run the service (port 8081) | `mvn spring-boot:run` |
| Tests and the 80% coverage check | `mvn clean verify` |
| Build the Docker image | `docker build -t gym-crm-workload:1.0 .` |

## Architecture

Hexagonal layout, package `com.epam.gymcrm.workload`; dependencies point toward the domain:

- `domain`: records `TrainerWorkload`, `YearSummary`, `MonthSummary`, the enum `ActionType`, the exceptions
  `ValidationException` and `NotFoundException`. No Spring.
- `application`: `WorkloadService`, the `WorkloadUpdate` command and the `TrainerWorkloadRepository` port.
- `infrastructure`: `InMemoryTrainerWorkloadRepository` on a `ConcurrentHashMap`, the REST API (`web`) and the security (`security`).

- A change of one trainer goes through `TrainerWorkloadRepository.compute`, so two updates of the same trainer never overwrite each other.
- The minutes of a month never go below zero; a month or year left with zero minutes is removed.
- The data lives in memory and is lost when the service stops.

## REST API

- `WorkloadController` under `/api/v1/workloads`: `POST` an added or deleted training, `GET /{username}`,
  `GET /{username}/years/{year}/months/{month}`. Level 2 of the Richardson maturity model, Swagger annotations on every endpoint.
- DTOs in `web.dto`; `GlobalExceptionHandler` and `ApiError` in `web.error` give the same JSON errors as Gym CRM
  (`{"type": "...", "details": [...]}`), never a stack trace.

## Security

- An OAuth 2.0 resource server. Every API call needs a service token from Gym CRM in `Authorization: Bearer`: a JWT signed
  with HS256 and the shared secret `workload.security.jwt.secret` (`SERVICE_JWT_SECRET`, at least 32 bytes), with
  `iss` = `gym-crm` and `aud` = `trainer-workload-service`.
- Only the `local` profile (the default) has a development secret, the same value as Gym CRM's `local` profile;
  every other profile requires `SERVICE_JWT_SECRET`.
- Scope `workload.write` may `POST`, `workload.read` may `GET`; `/actuator/health` and `/actuator/info` are open.
  `JsonSecurityErrorHandler` answers 401 and 403 in the `ApiError` format. Never log a token.

## Discovery

- A Eureka client registered as `trainer-workload-service` (`spring.application.name`); Gym CRM calls it by this name.
- `EUREKA_URL` sets the registry (default `http://localhost:8761/eureka/`); `prefer-ip-address` is on.
  Never configure an IP address or a host of another service.

## Logging

- `TransactionIdFilter` keeps the `X-Transaction-Id` sent by Gym CRM (or makes a new one), puts it into the MDC and the response header,
  so one operation has the same id in the logs of both services.
- `RestCallLoggingFilter`: one line per call (method, path, status, time); bodies only at DEBUG because they hold trainers' names.
  `WorkloadService` logs each change at INFO.

## Docker

- Two-stage `Dockerfile` (Maven build, then a JRE image, non-root user), port 8081.
- The whole system runs from `compose.yml` in the Gym CRM repository, which builds this service from `../trainer-workload-service`.
  In Docker the service uses the `dev` profile, so `SERVICE_JWT_SECRET` must come from the environment.

## Testing

- JUnit 5, Mockito, Spring MockMvc. Controller tests use `jwt()` from spring-security-test; `SecurityIntegrationTest` checks real
  tokens (wrong secret, issuer, audience, expired).
- The `@SpringBootTest` tests set `eureka.client.enabled=false`.
- Every new behavior needs unit tests, including the rejected paths. Line coverage must stay at 80% or higher (`mvn clean verify`).

## Conventions

- Code, comments, commit messages and documentation are in English.
- New classes and public methods get Javadoc.
- Prefer constructor injection and immutable records.
- Do not commit secrets, credentials or local settings.

# Trainer Workload Service

Keeps each trainer's training minutes per year and month. Gym CRM reports every training that is
added or deleted; the service adds or takes away its minutes. The data is kept in memory and is
lost when the service stops.

- Spring Boot 3.5, Java 21
- Hexagonal layout: `domain` (the model), `application` (`WorkloadService` and the repository port),
  `infrastructure` (the in-memory repository)
- Port 8081 (`SERVER_PORT` changes it); the REST API is added in the next step

## Model

```
TrainerWorkload: username, firstName, lastName, active
  years: YearSummary (year)
    months: MonthSummary (month, trainingSummaryDuration in minutes)
```

The minutes of a month never go below zero; a month or year left with zero minutes is removed.
Updates of one trainer run one after another (`ConcurrentHashMap.compute`), so parallel requests never lose minutes.

## Test

```
mvn clean verify
```

Runs the tests and checks that line coverage is at least 80% (JaCoCo).

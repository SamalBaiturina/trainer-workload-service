@monthly-workload
Feature: A trainer's minutes in one month (GET /api/v1/workloads/{username}/years/{year}/months/{month})
  Gym CRM reads the total training minutes of a trainer in one month.
  Every call needs a service token signed by Gym CRM with the scope workload.read.

  Background:
    Given Gym CRM has reported these trainings:
      | trainer       | firstName | lastName | active | date       | minutes | action |
      | Anna.Smirnova | Anna      | Smirnova | true   | 2026-12-01 | 45      | ADD    |
      | Anna.Smirnova | Anna      | Smirnova | true   | 2026-12-15 | 30      | ADD    |

  @positive
  Scenario: The minutes of all trainings in the month are added up
    Given the caller has a service token with the scope "workload.read"
    When the caller asks for the minutes of "Anna.Smirnova" in year 2026 month 12
    Then the response status is 200
    And the response field "trainerUsername" is "Anna.Smirnova"
    And the response field "year" is "2026"
    And the response field "month" is "12"
    And the response field "trainingSummaryDuration" is "75"

  @positive @edge-case
  Scenario: A month without trainings has 0 minutes
    Given the caller has a service token with the scope "workload.read"
    When the caller asks for the minutes of "Anna.Smirnova" in year 2026 month 1
    Then the response status is 200
    And the response field "trainingSummaryDuration" is "0"

  @negative
  Scenario: An unknown trainer has no workload
    Given the caller has a service token with the scope "workload.read"
    When the caller asks for the minutes of "Nobody.Known" in year 2026 month 12
    Then the response status is 404
    And the error type is "NOT_FOUND"

  @negative @edge-case
  Scenario Outline: Year <year> and month <month> are not a valid month
    Given the caller has a service token with the scope "workload.read"
    When the caller asks for the minutes of "Anna.Smirnova" in year <year> month <month>
    Then the response status is 400
    And the error type is "VALIDATION_ERROR"

    Examples:
      | year  | month |
      | 2026  | 0     |
      | 2026  | 13    |
      | 0     | 12    |
      | 10000 | 1     |

  @negative
  Scenario: The storage is down
    Given the caller has a service token with the scope "workload.read"
    And the workload storage is unavailable
    When the caller asks for the minutes of "Anna.Smirnova" in year 2026 month 12
    Then the response status is 503
    And the error type is "STORAGE_UNAVAILABLE"

  @negative @security
  Scenario: A call without a service token is rejected
    Given the caller has no service token
    When the caller asks for the minutes of "Anna.Smirnova" in year 2026 month 12
    Then the response status is 401
    And the error type is "UNAUTHORIZED"

  @negative @security
  Scenario: A token without the read scope may not read workloads
    Given the caller has a service token with the scope "workload.write"
    When the caller asks for the minutes of "Anna.Smirnova" in year 2026 month 12
    Then the response status is 403
    And the error type is "FORBIDDEN"

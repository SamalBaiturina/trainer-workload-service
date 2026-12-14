@workload-summary
Feature: A trainer's whole workload (GET /api/v1/workloads/{username})
  Gym CRM reads a trainer's training minutes by year and month.
  Every call needs a service token signed by Gym CRM with the scope workload.read.

  Background:
    Given Gym CRM has reported these trainings:
      | trainer       | firstName | lastName | active | date       | minutes | action |
      | Anna.Smirnova | Anna      | Smirnova | true   | 2026-11-10 | 60      | ADD    |
      | Anna.Smirnova | Anna      | Smirnova | true   | 2026-12-01 | 45      | ADD    |
      | Anna.Smirnova | Anna      | Smirnova | true   | 2027-01-15 | 30      | ADD    |

  @positive
  Scenario: The workload is grouped by year and month in calendar order
    Given the caller has a service token with the scope "workload.read"
    When the caller asks for the workload of "Anna.Smirnova"
    Then the response status is 200
    And the response field "trainerUsername" is "Anna.Smirnova"
    And the response field "trainerFirstName" is "Anna"
    And the response field "trainerStatus" is "ACTIVE"
    And the response field "years[0].year" is "2026"
    And the response field "years[0].months[0].month" is "11"
    And the response field "years[0].months[0].trainingSummaryDuration" is "60"
    And the response field "years[0].months[1].month" is "12"
    And the response field "years[0].months[1].trainingSummaryDuration" is "45"
    And the response field "years[1].year" is "2027"
    And the response field "years[1].months[0].trainingSummaryDuration" is "30"

  @negative
  Scenario: An unknown trainer has no workload
    Given the caller has a service token with the scope "workload.read"
    When the caller asks for the workload of "Nobody.Known"
    Then the response status is 404
    And the error type is "NOT_FOUND"

  @negative
  Scenario: The storage is down
    Given the caller has a service token with the scope "workload.read"
    And the workload storage is unavailable
    When the caller asks for the workload of "Anna.Smirnova"
    Then the response status is 503
    And the error type is "STORAGE_UNAVAILABLE"

  @negative @security
  Scenario: A call without a service token is rejected
    Given the caller has no service token
    When the caller asks for the workload of "Anna.Smirnova"
    Then the response status is 401
    And the error type is "UNAUTHORIZED"

  @negative @security
  Scenario Outline: A service token that is <problem> is rejected
    Given the caller has a service token that is "<problem>"
    When the caller asks for the workload of "Anna.Smirnova"
    Then the response status is 401
    And the error type is "UNAUTHORIZED"

    Examples:
      | problem                    |
      | expired                    |
      | signed with another secret |
      | issued by another service  |
      | meant for another service  |
      | not a JWT                  |

  @negative @security
  Scenario: A token without the read scope may not read workloads
    Given the caller has a service token with the scope "workload.write"
    When the caller asks for the workload of "Anna.Smirnova"
    Then the response status is 403
    And the error type is "FORBIDDEN"

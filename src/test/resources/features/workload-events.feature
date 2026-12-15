@workload-events
Feature: Trainings reported by Gym CRM through Kafka
  Gym CRM sends every added or deleted training to the workload topic.
  The service adds the minutes to the trainer's month or takes them away.
  A record that cannot be processed goes to the dead-letter topic and changes nothing.

  @positive
  Scenario: The trainings of a new trainer are added up in their month
    When Gym CRM reports these trainings:
      | trainer     | firstName | lastName | active | date       | minutes | action |
      | Ivan.Petrov | Ivan      | Petrov   | true   | 2026-12-05 | 60      | ADD    |
      | Ivan.Petrov | Ivan      | Petrov   | true   | 2026-12-20 | 30      | ADD    |
    Then trainer "Ivan.Petrov" has 90 minutes in "2026-12"

  @positive
  Scenario: Trainings of different months and years are counted separately
    When Gym CRM reports these trainings:
      | trainer     | firstName | lastName | active | date       | minutes | action |
      | Ivan.Petrov | Ivan      | Petrov   | true   | 2026-11-28 | 60      | ADD    |
      | Ivan.Petrov | Ivan      | Petrov   | true   | 2027-01-10 | 45      | ADD    |
    Then trainer "Ivan.Petrov" has 45 minutes in "2027-01"
    And trainer "Ivan.Petrov" has 60 minutes in "2026-11"
    And trainer "Ivan.Petrov" has 0 minutes in "2026-12"

  @positive
  Scenario: A deleted training takes its minutes away
    Given Gym CRM has reported these trainings:
      | trainer     | firstName | lastName | active | date       | minutes | action |
      | Ivan.Petrov | Ivan      | Petrov   | true   | 2026-12-05 | 60      | ADD    |
      | Ivan.Petrov | Ivan      | Petrov   | true   | 2026-12-20 | 30      | ADD    |
    When Gym CRM reports these trainings:
      | trainer     | firstName | lastName | active | date       | minutes | action |
      | Ivan.Petrov | Ivan      | Petrov   | true   | 2026-12-05 | 60      | DELETE |
    Then trainer "Ivan.Petrov" has 30 minutes in "2026-12"

  @positive
  Scenario: The trainer's name and status follow the latest record
    Given Gym CRM has reported these trainings:
      | trainer     | firstName | lastName | active | date       | minutes | action |
      | Ivan.Petrov | Ivan      | Petrov   | true   | 2026-12-05 | 60      | ADD    |
    When Gym CRM reports these trainings:
      | trainer     | firstName | lastName | active | date       | minutes | action |
      | Ivan.Petrov | Ivan      | Sidorov  | false  | 2026-12-06 | 30      | ADD    |
    Then trainer "Ivan.Petrov" has 90 minutes in "2026-12"
    When the caller has a service token with the scope "workload.read"
    And the caller asks for the workload of "Ivan.Petrov"
    Then the response field "trainerLastName" is "Sidorov"
    And the response field "trainerStatus" is "INACTIVE"

  @negative @edge-case
  Scenario: Deleting more minutes than the month has leaves 0, never a negative number
    Given Gym CRM has reported these trainings:
      | trainer     | firstName | lastName | active | date       | minutes | action |
      | Ivan.Petrov | Ivan      | Petrov   | true   | 2026-11-15 | 60      | ADD    |
      | Ivan.Petrov | Ivan      | Petrov   | true   | 2026-12-05 | 30      | ADD    |
    When Gym CRM reports these trainings:
      | trainer     | firstName | lastName | active | date       | minutes | action |
      | Ivan.Petrov | Ivan      | Petrov   | true   | 2026-12-05 | 45      | DELETE |
    Then trainer "Ivan.Petrov" has 0 minutes in "2026-12"
    And trainer "Ivan.Petrov" has 60 minutes in "2026-11"

  @negative @edge-case
  Scenario: Deleting a training of an unknown trainer keeps an empty workload
    When Gym CRM reports these trainings:
      | trainer       | firstName | lastName | active | date       | minutes | action |
      | Olga.Ivanova  | Olga      | Ivanova  | true   | 2026-12-05 | 60      | DELETE |
    Then trainer "Olga.Ivanova" has 0 minutes in "2026-12"

  @negative
  Scenario Outline: A record with an invalid <field> goes to the dead-letter topic at once
    When Gym CRM reports these trainings:
      | trainer      | firstName   | lastName | active   | date   | minutes   | action   |
      | Olga.Ivanova | <firstName> | Ivanova  | <active> | <date> | <minutes> | <action> |
    Then the record of trainer "Olga.Ivanova" is moved to the dead-letter topic
    And the dead-letter reason mentions "<field>"
    And the dead letter keeps the transaction id of the record
    And trainer "Olga.Ivanova" has no workload

    Examples:
      | field            | firstName | active | date       | minutes | action |
      | trainerFirstName |           | true   | 2026-12-05 | 60      | ADD    |
      | isActive         | Olga      |        | 2026-12-05 | 60      | ADD    |
      | trainingDate     | Olga      | true   |            | 60      | ADD    |
      | trainingDuration | Olga      | true   | 2026-12-05 | 0       | ADD    |
      | trainingDuration | Olga      | true   | 2026-12-05 | -30     | ADD    |
      | actionType       | Olga      | true   | 2026-12-05 | 60      | MOVE   |

  @negative
  Scenario: A record that is not valid JSON goes to the dead-letter topic
    When Gym CRM sends a record of trainer "Olga.Ivanova" with the text:
      """
      {"trainerUsername": "Olga.Ivanova", "trainingDuration":
      """
    Then the record of trainer "Olga.Ivanova" is moved to the dead-letter topic
    And trainer "Olga.Ivanova" has no workload

  @negative
  Scenario: A record is tried 3 times while the storage is down, then goes to the dead-letter topic
    Given the workload storage is unavailable
    When Gym CRM reports these trainings:
      | trainer     | firstName | lastName | active | date       | minutes | action |
      | Ivan.Petrov | Ivan      | Petrov   | true   | 2026-12-05 | 60      | ADD    |
    Then the record of trainer "Ivan.Petrov" is moved to the dead-letter topic
    And the dead-letter reason mentions "DataAccessResourceFailureException"
    And the dead letter keeps the transaction id of the record
    And the record was tried 3 times

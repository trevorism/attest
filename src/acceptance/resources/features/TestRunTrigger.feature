Feature: a finished test run reaches the oracle

  The testResult topic pushes every finished run to /api/observation/test-finished. If that route
  refused the payload, Pub/Sub would retry and then dead-letter every run, and bounties would
  silently stop settling. The two date formats the real publishers send are posted here against a
  suite no bounty waits on, so nothing is published or spent.

  Scenario: the gradle acceptance plugin's event is accepted
    When a test run finishes with the date "2026-12-28T15:36:46Z"
    Then the oracle accepts it and says the run costs nothing

  Scenario: the vitest reporter's event is accepted
    When a test run finishes with the date "2026-12-28T15:36:46.250Z"
    Then the oracle accepts it and says the run costs nothing

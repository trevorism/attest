Feature: Context Root of this API
  In order to use the API, it must be available

  Scenario: ContextRoot on attest
    Given the attest application is alive
    When I navigate to the context root
    Then a link to the help page is displayed

  Scenario: Ping on attest
    Given the attest application is alive
    When I ping the application
    Then pong is returned, to indicate the service is alive

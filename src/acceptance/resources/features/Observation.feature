Feature: The deployed service turns a registered test suite into an attestation
  An unsigned transaction is paid for by the wallet that will sign it, and the
  builder cannot find outputs to spend without being told which wallet that is.
  Shipping a route that never passes one along looks fine in unit tests

  Scenario: The service reads what a registered suite last did
    Given the attest application is alive
    When I ask what attest observes for the acceptance suite
    Then the observation is on feed "testsuite:attest:cucumber"
    And the observation carries a result

  Scenario: An unsigned publish names the wallet it was not given
    Given the attest application is alive
    And a publisher with the platform oracle's public key hash and address
    When I build an unsigned publish for the acceptance suite naming that publisher but no wallet
    Then the request is refused for want of a publisher address

  Scenario: An unsigned publish reaches the builder with a wallet to spend from
    Given the attest application is alive
    And a publisher with the platform oracle's public key hash and address
    When I build an unsigned publish for the acceptance suite paid for by that publisher
    Then the builder is never left without an address to spend from

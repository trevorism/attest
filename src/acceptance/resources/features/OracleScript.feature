Feature: The deployed service applies publisher parameters to the validators
  Deriving an oracle address means running the compiled validator through
  parameter application, which this service does inside the App Engine sandbox

  Scenario: The oracle scripts are derived from the publisher on preprod
    Given the attest application is alive
    When I ask for the scripts of publisher "9493315cd92eb5d8c4304e67b7e16ae36d61d34502694657811a2c8e" on "preprod"
    Then the oracle address is tagged for a test network
    And the feed policy id is "7ba76b4da463398ce8df18cf9070b236e660583c23c9455e24a97874"
    And the oracle script hash is "0895b7bf6e39ff142deb6a0c760dde4fb4a141d4ef413e5bd52d0f4c"

  Scenario: A different publisher gets different scripts
    Given the attest application is alive
    When I ask for the scripts of publisher "32c728d3861e164cab28cb8f006448139c8f1740ffb8e7aa9e5232dc" on "preprod"
    Then the feed policy id is not "7ba76b4da463398ce8df18cf9070b236e660583c23c9455e24a97874"

  Scenario: Mainnet is refused until it is deliberately enabled
    Given the attest application is alive
    When I ask for the scripts of publisher "9493315cd92eb5d8c4304e67b7e16ae36d61d34502694657811a2c8e" on "mainnet"
    Then the request is refused because mainnet is not enabled yet

  Scenario: The oracle offers no signing key for mainnet until it is enabled
    Given the attest application is alive
    When I ask which publisher this oracle signs as on "mainnet"
    Then the request is refused because mainnet is not enabled yet

  Scenario: An unknown network is rejected rather than guessed at
    Given the attest application is alive
    When I ask for the scripts of publisher "9493315cd92eb5d8c4304e67b7e16ae36d61d34502694657811a2c8e" on "testnet-3"
    Then the request is refused as a bad request

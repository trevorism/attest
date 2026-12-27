Feature: Billing offers the payout providers this oracle resolves a payee through

  An attestation names its payee by contributorId, and the oracle turns that into an address by asking
  billing for the "cardano-<network>" provider. If billing renames or drops one of those providers, every
  publish fails at payee resolution, so the names are pinned here against the deployed registry.

  Scenario: the network qualified cardano providers exist in billing
    When I ask billing which payment providers it offers
    Then billing offers the provider "cardano-preprod"
    And billing offers the provider "cardano-mainnet"

  Scenario: the unqualified name is not a provider, so an attestation must name a network
    When I ask billing which payment providers it offers
    Then billing does not offer the provider "cardano"

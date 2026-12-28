Feature: escrow will build a claim for this oracle

  The payout sweeper has escrow build each claim with this oracle as the claimant, using this
  deployment's own app credentials. escrow secures that route with the user role and the execute
  permission, so if those credentials ever lose either one every sweep fails at the first claim.
  A claim against a bounty that does not exist proves the credentials are accepted without
  building or spending anything.

  Scenario: escrow accepts this oracle's credentials and answers about the bounty itself
    When this oracle asks escrow to build a claim for a bounty that does not exist
    Then escrow answers about the bounty rather than refusing the credentials

Feature: only the released oracle holds its key

  The oracle's key is readable only by attest's own service account. A PR candidate always runs as
  the project's default identity, because the shared deploy workflow strips service_account from
  every unpromoted version, so unreviewed code must find the key out of reach while the released
  service must still sign as the oracle every bounty names. A grant that hands the key back to the
  default identity fails this on the next PR. A released attest that has lost its own grant, or
  holds a different key, fails it after the merge.

  Scenario: a PR candidate is refused the key and the released service signs as the oracle
    When I ask the deployment under test who it publishes as on "preprod"
    Then a candidate is refused the key, and the released service signs as "1752bc1f33e07550b9a92ca694669b28046ec0acc62d4ea75fff2bf0"

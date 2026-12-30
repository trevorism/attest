Feature: work items reach the oracle

  docket pushes a workResolved event to /api/observation/work-resolved whenever a tracker changes in a
  way that may have resolved an item or let someone claim it. If that route refused the payload, Pub/Sub
  would retry and then dead-letter every event, and work bounties would wait for the hourly
  reconciliation. Items no bounty waits on are posted here, so nothing is published or spent.

  Scenario: docket's event about items no bounty waits on costs nothing
    When docket reports that items "1,2" changed on "github:trevorism/docket-acceptance-probe"
    Then the oracle accepts the event and says it costs nothing

  Scenario: checking something that is not a work item is refused
    When someone checks the work item "not-an-id"
    Then the check is refused as a bad request

  Scenario: a check is read whatever content type a browser labels its empty body with
    When a browser checks the work item "not-an-id", labelling its empty body as a form
    Then the check was read, and refused only because "not-an-id" is not an item id

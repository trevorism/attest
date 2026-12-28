# Work bounties: paying whoever solves the work

Status: **proposal for review**. Nothing here is built. GitHub is the first implementation, not the
design.

## The problem

Today a bounty means "this test suite passes", and every attestation pays one configured
contributor. That has three defects:

- **"Solved" is undefined.** A suite going green is a health condition, not a unit of work. Any
  passing run satisfies it, including one nobody worked for.
- **The oracle has nothing real to name as payee.** `testing` records whether a suite passed and
  when, not who made it pass. So the payee is a config constant, and every payout so far has gone
  to the same wallet.
- **One attestation pays one person**, because the payee is baked into the attestation.

We want a bounty to pay **whoever solves a piece of work**, discovered after the fact, from any
tracker — GitHub, GitLab, Jira — without the design assuming any one of them.

## Decisions already made

| decision | chosen | rejected, and why |
|---|---|---|
| who names the payee | the oracle, from evidence after the fact | funder names it at lock: excludes open bounties, where the solver is unknown when the bounty is posted |
| what "solved" means | a work item in a tracker reaches a resolved state, linked to a contribution with an author | "the commit that turned the suite green": a merge, a dependency bump or a flaky test can claim it |
| how many oracles | one oracle attests resolution and payee together | a separate attribution oracle the funder chooses: adds a second reference input, datum field and script address to every claim, for a trust split worth nothing while Trevorism runs both. The design below leaves room for it |
| where providers live | a new neutral **work** service | inside attest: the service holding the hot key would grow provider integrations and their credentials |
| feed granularity | **one feed per work item** | one feed per tracker: see *Feed lifecycle* |

## Architecture: three neutral seams

```
  work source                 identity                     oracle (attest)
  ───────────                 ────────                     ───────────────
  GitHub ─┐                   GitHub OAuth ─┐
  GitLab ─┼─ adapters ─►      GitLab OAuth ─┼─ verified ─► observes a neutral "item resolved by
  Jira   ─┘  one shape        Jira OAuth   ─┘  identity    identity X" fact; resolves X to a payout
                                               → payout    address; attests on chain
```

Each seam has one provider-neutral contract. Adding a tracker is a new adapter in the work
service and, if its identities are new, a new OAuth provider. **attest and the contracts never
change to support a new tracker.**

### 1. Work source: the `work` service

The analogue of `testing`. `testing` turns many CI systems into one "suite passed" shape; `work`
turns many trackers into one "item resolved" shape.

It owns:

- **Trackers.** A registered source of work: a GitHub repo, a GitLab project, a Jira project. Each
  has a registry id, a provider type and whatever the adapter needs to read it.
- **Work items.** An item someone has put a bounty on, registered on first use, with a registry
  id. The canonical reference is provider-qualified, e.g. `github:trevorism/attest#42`,
  `gitlab:group/project#17`, `jira:trevorism.atlassian.net/TREV-123`.
- **Adapters**, one per provider, each implementing the same two operations:

```
describe(item)   -> { title, url, state }
resolution(item) -> null while unresolved, otherwise
                    { resolvedAt, solver: "<provider>:<immutable account id>", evidenceUrl }
```

- **Webhook ingestion.** Each provider's webhook (issue closed, PR/MR merged, Jira transition) is
  verified against that provider's signature scheme and normalized into one `workResolved` event
  on the Trevorism event bus.

What counts as resolved is the adapter's decision, made explicit per provider:

| provider | resolved when | solver |
|---|---|---|
| GitHub (first) | issue closed by a merged pull request | the PR author's numeric account id |
| GitLab | issue closed by a merged merge request | the MR author's account id |
| Jira | issue in a done-category status with a resolution | the author of the linked code-host PR from Jira's development panel; the assignee only as a weaker, explicitly opted-in fallback |

### 2. Identity: verified, provider-qualified, one payout address

A contributor links any number of provider accounts, each by signing in with that provider
(OAuth). All of them point at **one payout address** in billing's existing contributor registry
(see the payee resolution attest already does through billing).

Two rules are load-bearing:

- **Immutable account ids, never usernames.** `github:583231`, not `github:alice`. A username can
  be renamed and then registered by someone else, which turns into bounty theft.
- **Only the OAuth flow can bind an identity.** Today any user holding the `user` role can create
  a billing Vendor with any `externalId`, and `PUT /vendor/{id}` checks no ownership in the
  controller. That is harmless while one person contributes. Under work bounties it allows theft
  (register `github:<alice's id>` before Alice) and griefing (register it after her; the payout
  lookup refuses an identity claimed twice, so her payouts stop). Binding must be gated before any
  bounty pays an outside contributor.

### 3. Oracle: attest, unchanged contracts

attest gains one generic **work observer**, alongside the test-suite observer. It reads
`work`'s neutral resolution, resolves the solver through the identity registry, and publishes:

| attestation field | value |
|---|---|
| feed | the work item's feed (see below) |
| subject | the work item's registry id |
| result | `resolved` |
| payee | the solver's payout address |
| observed_at | `resolvedAt` |

This is exactly the shape the escrow validator already checks: feed, subject and result match the
bounty, and the reward goes to the attested payee. **Neither validator, no datum and no script
address changes.**

Two existing rules do real work here:

- **`observed_at >= opened_at`.** An item resolved before the bounty was locked can never pay.
  Putting a bounty on already-finished work earns nothing.
- **The claim needs no signature.** The sweeper settles work bounties exactly as it settles suite
  bounties today.

The resolution's evidence (the PR link) is published in transaction metadata next to the payload
so anyone can audit a payout. It is deliberately outside the hashed payload: adding a field to
the payload would change its Aiken type, and with it the escrow validator.

### Gates

"Resolved" can be strengthened with optional, composable gates, checked before the oracle
attests, not encoded on chain: for example, CI green on the merge commit through the provider's
checks API. The suite attestations that exist today remain available as a gate, though `testing`
does not yet record commit SHAs, so a commit-level CI gate starts from the provider's checks.

## Feed lifecycle: one feed per work item

The oracle validator requires `observed_at` never to decrease on a feed, and a feed holds only its
latest attestation. With one feed per tracker, suppose items A and B both resolve, and B is
attested first. A's resolution is older, so it can never be published, and A's bounty is stranded
until refund. One feed per item removes the ordering problem entirely.

- **Opened by its first attestation.** The feed token is minted by the bootstrap that carries the
  resolution itself. Minting has no time rule on chain, so an old resolution is no obstacle. A feed
  exists only once there is something to attest, so no ADA is parked against unresolved work.
- **Retired after its bounties settle or expire**, which returns the ADA held at the oracle output
  (2 ADA today).
- **Named from the registry id**, because Cardano limits asset names to 32 bytes: `work:<id>`
  (`work:6591643121614848` is 21 bytes). Repo paths do not fit in general.
- **Deterministic before it exists.** A funder can lock against `work:<id>` before the feed is
  opened, since the name is known from the item's registry id.

Cost: each work item adds a bootstrap transaction and, later, a retire transaction. The settlement
fee's cost estimate rises accordingly (roughly 0.6 ADA today, nearer 1 ADA with both), which the
fee terms in escrow config already make a one-line change.

## Flow, end to end

1. **Register.** A contributor links their provider account through OAuth; billing records the
   verified identity against their payout address.
2. **Lock.** A funder picks a tracker and an item in escrow's lock form, which shows the item's
   title and link from `work`. Escrow registers the item with `work` (idempotent) and locks
   against `work:<id>`, subject = id, required = `resolved`, paying the settlement fee.
3. **Solve.** Someone resolves the item: their PR closes the issue and is merged.
4. **Trigger.** The provider's webhook reaches `work`, which emits `workResolved`. attest is
   subscribed, exactly as it is to `testResult` today, and refreshes. A merge that deploys also
   runs CI, so the existing `testResult` path reaches the same refresh.
5. **Attest.** attest observes the resolution, resolves the solver's identity, and opens the
   item's feed with that attestation.
6. **Settle.** The sweeper claims; the reward goes to the solver. The feed is retired once no
   bounty depends on it.

## Not in v1

- **Splitting a bounty between several contributors.** An attestation names one payee; several
  would change the payload type, and so the escrow validator.
- **Disputes or appeals.**
- **Funder-chosen attribution oracles.** The neutral seams allow a second operator later without
  rework: escrow would read the payee from an attribution feed instead of the result feed.

## Open questions

1. **What happens to suite bounties?** "This suite passes" has no natural solver. Keep them as
   maintenance bounties paid to the tracker's registered owner, or retire the kind?
2. **Solver not yet registered at resolution.** The oracle cannot name an unlinked identity. Hold
   until the deadline and tell the solver (a comment on the PR, say)? Note attest's one-day
   maximum observation age would refuse a resolution older than a day, so work attestations need
   their own age rule.
3. **Self-dealing.** A maintainer can merge their own PR. Funders trust the tracker's maintainers'
   merge gate; is that stated in the lock form, or restricted by policy?
4. **Reopened items.** Once a resolution is attested and claimed it stands. Is that acceptable,
   or should a reopen within some window block settlement?
5. **Where identity linking lives.** In auth (login providers) with billing storing the verified
   result, or in billing directly?

## First implementation

GitHub end to end: the `work` service with the GitHub adapter (issue closed by merged PR, solver =
PR author's numeric id) and webhook ingestion; GitHub OAuth identity linking with billing's
binding locked to it; attest's generic work observer and per-item feed lifecycle; escrow's
tracker and item picker. Preprod only, as everything else is.

Identity comes first. Until binding is verified, no work bounty may pay anyone but a registered
contributor whose identity the platform already trusts.

# Work bounties: paying whoever solves the work

Status: **proposal for review.** Decisions reached in discussion on 2026-12-28; nothing here is
built. GitHub is the first implementation, not the design.

## The problem

Today a bounty means "this test suite passes", and every attestation pays one configured
contributor. That has three defects:

- **"Solved" is undefined.** A suite going green is a health condition, not a unit of work. Any
  passing run satisfies it, including one nobody worked for.
- **The oracle has nothing real to name as payee.** `testing` records whether a suite passed and
  when, not who made it pass. So the payee is a config constant, and every payout so far has gone
  to the same wallet.
- **One attestation pays one person**, because the payee is baked into the attestation.

We want a market where **owners of problems and solvers meet, and results reach the chain and pay
out automatically**: a bounty pays whoever solves a piece of work, discovered after the fact, from
any tracker — GitHub, GitLab, Jira — without the design assuming any one of them.

## Where trust sits

A blockchain settles; it cannot see the outside world (the oracle problem) or tell people apart
(the Sybil problem). Nothing removes those. The design goal is to keep the trust they require
small, explicit, bounded and, later, contestable. A bounty raises three questions of legitimacy,
and they are not equally hard:

| question | answered by | notes |
|---|---|---|
| is the owner legitimate? | **the escrow** | money locked in the validator is a credible commitment: the funder cannot renege or pay less, and needs no identity. The money is the proof |
| is the solution legitimate? | **the tracker's maintainers**, optionally backed by checks | someone has to judge; this puts judgment with the people who own the code and decide what is merged, and says so |
| is the solver legitimate? | **the solver's own wallet**, authenticated by the tracker | this is attribution, not identity: what matters is which key is paid for this contribution, not who the person is |

Everyone a payout depends on, and what bounds them:

| trusted | for | bounded by |
|---|---|---|
| the escrow validator | settlement | its code |
| the maintainers | a merged contribution really resolves the item | their opt-in; public evidence on every payout |
| the tracker (GitHub) | who authored the contribution and the payout claim | — |
| the solver's wallet | the payout address | a signature only that wallet can make |
| the oracle (Trevorism) | reporting all of the above faithfully | public evidence; later, a dispute window |

## Decisions

| question | decided | rejected, and why |
|---|---|---|
| who names the payee | **the solver**, by signing a payout claim on their own contribution; the oracle verifies it | the funder at lock: excludes open bounties. The oracle from an identity registry: needs an account system, and a registry anyone can write is a theft vector |
| what "solved" means | a work item in a tracker reaches a resolved state, linked to a contribution with an author | "the commit that turned the suite green": a merge, a dependency bump or a flaky test can claim it |
| how solvers prove they are owed | a **signed claim** posted on the contribution, from the wallet to be paid | linked accounts in auth and billing: kept as the account-based alternative below, not needed for v1 |
| how maintainers opt in | **a committed file** in the repository, as GitHub's `FUNDING.yml` works | OAuth proof of admin rights: needs credentials and an account; committing to the default branch already proves write access |
| how many oracles | one oracle attests resolution and payee together | a separate attribution oracle: a second reference input, datum field and script address on every claim, for a trust split worth nothing while Trevorism runs both |
| where providers live | a new neutral **work** service | inside attest: the service holding the hot key would grow provider integrations and their credentials |
| feed granularity | **one feed per work item** | one feed per tracker: see *Feed lifecycle* |
| suite bounties | retired as a product; suite attestations kept as gates | kept: they pay for a state, not for work |
| no claim posted yet | hold until the deadline, notify once, settle when the claim appears | a fallback payee: it rewards stalling |
| maintainers solving their own issues | allowed, and disclosed to the funder | banned: it penalises the people most likely to do the work |
| reopened items | a resolution is final once attested | a settling window: needs a scheduler, and delays every honest payout |

## Architecture: three neutral pieces

```
  work source                          attest (oracle)                       escrow
  ───────────                          ───────────────                       ──────
  GitHub ─┐                            observes "item resolved by            locks bounties against
  GitLab ─┼─ adapters ─► one shape ─►  contribution C, author A";            work feeds; refuses
  Jira   ─┘                            verifies A's signed payout claim;     resolved items and
                                       attests on chain                      trackers that never opted in
```

Adding a tracker means a new adapter in the work service. **attest, escrow and the contracts never
change to support a new tracker**, and there is no identity system to extend.

### 1. Work source: the `work` service

The analogue of `testing`. `testing` turns many CI systems into one "suite passed" shape; `work`
turns many trackers into one "item resolved" shape.

It owns:

- **Trackers.** A source of work: a GitHub repo, a GitLab project, a Jira project. A tracker
  accepts bounties only while its maintainers have **opted in**, by whatever only maintainers can
  do: for a code host, a committed `.github/trevorism-bounties.yml` on the default branch; for
  Jira, installing the app on the site. The file's presence is the consent; it can also carry
  options, such as requiring CI checks on the merge commit.
- **Work items.** An item someone has put a bounty on, registered on first use with a registry id.
  The canonical reference is provider-qualified: `github:trevorism/attest#42`,
  `gitlab:group/project#17`, `jira:trevorism.atlassian.net/TREV-123`.
- **Adapters**, one per provider, each implementing the same operations:

```
describe(item)          -> { title, url, state }
optedIn(tracker)        -> whether the maintainers' opt-in is present, and its options
resolution(item)        -> null while unresolved, otherwise
                           { resolvedAt, contribution, author: "<provider>:<immutable account id>",
                             evidenceUrl, claims: [ { body, authorId, createdAt, edited } ] }
notify(item, message)   -> posts one comment on the item or its resolving contribution
```

- **Webhook ingestion.** Provider webhooks (issue closed, PR merged, comment posted, Jira
  transition) are verified against each provider's signature scheme and normalized into one
  `workResolved` event on the Trevorism event bus.

What counts as resolved is the adapter's decision, made explicit per provider:

| provider | resolved when | contribution and author | where the claim lives |
|---|---|---|---|
| GitHub (first) | issue closed by a merged pull request | the PR; its author's numeric account id | a comment on the PR |
| GitLab | issue closed by a merged merge request | the MR; its author's account id | a comment on the MR |
| Jira | issue in a done-category status with a resolution | the linked code-host PR from Jira's development panel | on that PR, through the code host's adapter |

**An adapter may offer signed claims only if it can prove a claim was written by the
contribution's author and never edited.** Identity comes from immutable account ids, never
usernames: a username can be renamed and taken by someone else.

### 2. The signed payout claim

The solver proves which address is owed by signing a message with that wallet, using CIP-30
`signData`, which every Cardano wallet provides, and posting the result as a comment on their own
contribution:

```
trevorism-bounty-claim/v1
contribution: github:trevorism/attest/pull/57
network: preprod
address: addr_test1qr9lzxr6...
signature: 845846a2...
key: a4010103...
```

The signed message is the line `trevorism-bounty-claim/v1 preprod github:trevorism/attest/pull/57`,
and CIP-30 places the signing address in the signature's protected header.

attest verifies, itself, before naming anyone as payee:

1. The comment's author is the contribution's author, by immutable account id.
2. The comment has **never been edited**. On GitHub the comment's `lastEditedAt` is empty. To change
   address, a solver posts a new claim.
3. The signature is valid (cardano-client-lib's `CIP30DataSigner.verify`).
4. The signed message names **this** contribution and **this** network, so a claim cannot be
   replayed on another PR or another network.
5. The address in the signature's header equals the declared address, and is an address on the
   bounty's network.

If several claims qualify, the newest counts.

What this rules out:

| attack | why it fails |
|---|---|
| someone else posts a claim on the PR | they are not the PR's author |
| a maintainer edits the solver's claim to their own address | an edited claim is ignored |
| a claim copied from another PR or network | the signed message names its own contribution and network |
| registering someone's identity before them | there is no registry to write to |

What it still trusts: that the tracker reports authorship truthfully, and that the solver's
tracker account is not compromised. A compromised account can post a claim, as it could under any
account-based design.

The escrow UI offers a page for this: connect a wallet, enter the contribution, sign, and copy the
comment to paste.

### 3. Oracle: attest, unchanged contracts

attest gains one generic **work observer**, alongside the test-suite observer. It reads `work`'s
neutral resolution, verifies the author's signed claim, and publishes:

| attestation field | value |
|---|---|
| feed | the work item's feed (see below) |
| subject | the work item's registry id |
| result | `resolved` |
| payee | the address from the verified claim |
| observed_at | `resolvedAt` |

This is exactly the shape the escrow validator already checks: feed, subject and result match the
bounty, and the reward goes to the attested payee. **Neither validator, no datum and no script
address changes.**

Existing rules do real work here:

- **`observed_at >= opened_at`.** An item resolved before the bounty was locked can never pay.
- **The claim transaction needs no signature.** The sweeper settles work bounties exactly as it
  settles suite bounties today.
- **No observation age limit for work.** attest's one-day maximum observation age exists for suite
  freshness and means nothing for work. Work observations are bounded by the chain instead: the
  resolution must postdate the bounty, the claim must precede its deadline, and opening a feed has
  no time rule.

The evidence (the PR link and the claim comment's link) is published in transaction metadata next
to the payload, so anyone can audit a payout. It is deliberately outside the hashed payload: adding
a field to the payload would change its Aiken type, and with it the escrow validator.

### Gates: strengthening "solved"

Gates are optional checks applied before the oracle attests, never encoded on chain.

- **v1: the provider's checks are green on the merge commit**, required by the tracker's opt-in
  file or by the funder.
- **Later: an acceptance test as the specification.** The funder names a test that fails today; the
  bounty pays when a merged contribution makes it pass. That turns "is the solution legitimate?"
  into something largely checkable, and makes suite attestations meaningful again as evidence of
  specific work. It needs `testing` to record per-test results with commit SHAs, which it does not
  today.

## Feed lifecycle: one feed per work item

The oracle validator requires `observed_at` never to decrease on a feed, and a feed holds only its
latest attestation. With one feed per tracker, suppose items A and B both resolve and B is attested
first. A's resolution is older, so it can never be published, and A's bounty is stranded until
refund. One feed per item removes the ordering problem entirely.

- **Opened by its first attestation.** The feed token is minted by the bootstrap that carries the
  resolution itself. Minting has no time rule on chain, so an old resolution is no obstacle. A feed
  exists only once there is something to attest, so no ADA is parked against unresolved work.
- **Retired by attest** during a refresh, once no open bounty references it. That returns the ADA
  held at the oracle output (2 ADA today). Retiring is safe even if someone later locks against the
  item: a bounty opened after the resolution can never pay on it anyway.
- **Re-openable.** The feed policy is publisher-signed rather than one-shot, so an item that is
  reopened and resolved again gets its feed minted again.
- **Named from the registry id**, because Cardano limits asset names to 32 bytes: `work:<id>`
  (`work:6591643121614848` is 21 bytes). Repo paths do not fit in general.
- **Deterministic before it exists.** A funder can lock against `work:<id>` before the feed is
  opened, since the name is known from the item's registry id.

Cost: each work item adds a bootstrap transaction and, later, a retire transaction. The settlement
fee's cost estimate rises accordingly (roughly 0.6 ADA today, nearer 1 ADA with both), which the
fee terms in escrow config already make a one-line change.

## Flow, end to end

1. **Opt in.** A maintainer commits `.github/trevorism-bounties.yml` to the repository.
2. **Lock.** A funder picks an item from an opted-in tracker in escrow's lock form, which shows the
   item's title and link from `work`, and states: "Paid to whoever's merged PR resolves this. The
   repository's maintainers decide what is merged, including their own work." **Escrow refuses an
   item that is already resolved**, since its resolution predates the bounty and can never pay, and
   refuses trackers that have not opted in. Otherwise it registers the item with `work`
   (idempotent) and locks against `work:<id>`, subject = id, required = `resolved`, paying the
   settlement fee.
3. **Solve.** Someone opens a PR, and posts their signed payout claim on it, at any time before the
   deadline.
4. **Merge.** A maintainer merges the PR, closing the issue.
5. **Trigger.** attest refreshes on `workResolved` (an issue closed, a PR merged, or a claim posted)
   and on the existing `testResult`.
6. **Attest.** attest observes the resolution, verifies the author's claim, and opens the item's
   feed with that attestation.
7. **Settle.** The sweeper claims; the reward goes to the solver's signed address. attest retires
   the feed once no open bounty depends on it.

## Rules for the cases that need one

### Suite bounties

"This suite passes" pays for a state, not for work. Paid to a repo owner it usually pays for
nothing: if the suite is already green, the next deploy produces a passing run after `opened_at`,
and the bounty settles. The meaningful version, "fix this failing suite", is a work item, and
`testing` already knows when a suite goes red, so a later step can file an issue automatically and
make it an ordinary work bounty.

Suite bounties keep running on preprod until work bounties ship, because they are the working test
harness for the settlement path. Then they leave the lock form. Suite attestations stay, as gates.

### A solver who has not posted a claim

- attest declines, naming the missing claim, and `work` posts **one** comment on the PR: the
  amount, the deadline, and a link to the escrow page that prepares a claim.
- Posting the claim fires a comment webhook, so the refresh follows within moments.
- If no valid claim appears before the deadline, the funder can refund. The deadline is the
  funder's promise window; funders who expect slow solvers set longer deadlines.
- The bounty never falls back to another payee. A fallback would reward stalling.

### Maintainers solving their own issues

Allowed. Maintainers fixing issues in their own repository is legitimate work, and they are the
people most likely to do it. The risk worth naming is not self-merging but merging a token PR that
"closes" an issue without solving it. That is a failure of maintainer integrity, which is exactly
the trust a funder accepts by choosing a tracker, and which the opt-in file makes an explicit
decision by the maintainers. The lock form states it plainly, and every payout's evidence links
make abuse public and attributable. An "exclude maintainers" option can follow if funders ask for
it.

### Opting out

Removing the opt-in file stops new bounties on that tracker. Bounties already locked still settle
under the terms they were locked with: consent is checked at lock time, and solvers may already be
working against them.

### Reopened items

A resolution is final once attested, and what counts is the item's state when attest observes it.

- **Reopened before attest observes:** the item is unresolved and nothing is published.
  Event-driven processing keeps that window to seconds.
- **Reopened after a payout:** final. Cardano cannot claw back, and a settling window would need a
  scheduler (ruled out by scale-to-zero) while delaying every honest payout to guard against a
  maintainer failure that the opt-in already assigns to maintainers.
- **Reopened and resolved again by someone else:** a bounty opened after the first resolution pays
  the second solver. The feed takes an update with a later time, or is minted again if it was
  retired. Bounties settled by the first resolution stay settled.

## The account-based alternative

The earlier version of this design bound identity through accounts: auth would hold verified
`LinkedIdentity` records created by an OAuth link flow (OIDC for Google, Microsoft and GitLab;
access token plus the provider's user endpoint for GitHub and Atlassian, which issue no
`id_token`), and billing would resolve payout addresses through Vendors with an immutable owner.
It is not needed for v1, because signed claims attribute payment without any account. It remains
the path for solvers who will not hold a wallet, should that matter.

Separately, billing's free-text `externalId` remains a weakness for the existing configured
contributor: any user holding the `user` role can create or edit a Vendor claiming any identity.
It should be closed as hardening, but it is no longer on the work bounties' critical path.

## Not in v1

- **Splitting a bounty between several contributors**, including co-authors. An attestation names
  one payee; several would change the payload type, and so the escrow validator.
- **Disputes or appeals.** The natural next step for the oracle's own trust: an optimistic window in
  which an attestation can be challenged against a bond before it settles, escalating to an
  arbiter, as UMA and Kleros do.
- **Funder-chosen attribution oracles.** The neutral pieces allow a second operator later without
  rework.
- **Acceptance tests as the specification**, until `testing` records per-test results with commit
  SHAs.
- **Account-based payouts** for solvers without a wallet.

## Plan

Each step depends on the one before it. Preprod only, as everything else is.

1. **Work service.** Opt-in detection, the GitHub adapter (`describe`, `optedIn`, `resolution`
   with the PR's comments, `notify`), and webhook ingestion emitting `workResolved` for closed
   issues, merged PRs and posted claims.
2. **attest.** The generic work observer, signed-claim verification, the feed lifecycle (open on
   first attestation, retire when unreferenced), a subscription to `workResolved`, and no
   observation age limit for work.
3. **escrow.** The tracker and item picker, the maintainer disclosure, refusing resolved items and
   trackers that never opted in, and the page that prepares a signed claim.
4. **Retire suite bounties** from the lock form, keeping suite attestations as gates.
5. **Later:** a dispute window for attestations, acceptance tests as the specification, and the
   account-based alternative if solvers without wallets matter.

# Work bounties: paying whoever solves the work

Status: **design agreed; not yet built.** Decisions reached in discussion on 2026-12-28. The
contract is designed against GitHub and Jira; GitHub is implemented first.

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
| is the solution legitimate? | **the project's maintainers**, optionally backed by checks | someone has to judge. The funder chooses to rely on the people who own the work and decide what is accepted, and the lock form says so |
| is the solver legitimate? | **the solver's own wallet**, authenticated by the code host | this is attribution, not identity: what matters is which key is paid for this contribution, not who the person is |

Everyone a payout depends on, and what bounds them:

| trusted | for | bounded by |
|---|---|---|
| the escrow validator | settlement | its code |
| the maintainers | an accepted contribution really resolves the item | the funder's choice of project; public evidence on every payout |
| the tracker and code host (GitHub, Jira) | the item's state, who authored the contribution and the payout claim | — |
| the oracle (Trevorism) | reporting all of the above faithfully | public evidence; later, a dispute window |

## Decisions

| question | decided | rejected, and why |
|---|---|---|
| who names the payee | **the solver**, with a payout line on their own contribution; the oracle verifies who wrote it | the funder at lock: excludes open bounties. The oracle from an identity registry: needs an account system, and a registry anyone can write is a theft vector |
| what "solved" means | a work item reaches a resolved state, linked to an accepted contribution with an author | "the commit that turned the suite green": a merge, a dependency bump or a flaky test can claim it |
| how solvers prove they are owed | a **payout line** written by the contribution's author, in its description or a comment, and altered by nobody else | linked accounts in auth and billing: kept as the account-based alternative below. A wallet signature over the claim: it stopped no attack the authorship checks do not already stop, and made claiming the hardest step |
| whether maintainers must agree | **permissionless**: anyone can fund any public item; maintainers can **opt out**, for a whole project or a single item | installing an app: too onerous to adopt. A label or committed file to opt in: makes every bounty wait on a maintainer acting first |
| how changes reach us | **the solver's own check from the claim page, an hourly reconciliation through the schedule service, and webhooks wherever a maintainer chooses to add one** | app webhooks: need an installation. Webhooks only: one dropped delivery strands a payout |
| which providers shape the contract | **GitHub and Jira**, deliberately different; GitHub implemented first | GitHub alone: GitHub-shaped assumptions, such as an issue and its fix living in one system, would leak into the contract |
| tracker visibility | **public trackers only in v1** | private trackers: a payout's evidence must be auditable by anyone, and permissionless reading needs public data |
| announcing a bounty on the item | **no**; open bounties are listed on the escrow board | a comment on the issue: unsolicited, on a project that never asked |
| how many oracles | one oracle attests resolution and payee together | a separate attribution oracle: a second reference input, datum field and script address on every claim, for a trust split worth nothing while Trevorism runs both |
| where providers live | a new neutral service, **docket** | inside attest: the service holding the hot key would grow provider integrations and their credentials |
| feed granularity | **one feed per work item** | one feed per tracker: see *Feed lifecycle* |
| suite bounties | retired as a product; suite attestations kept as gates | kept: they pay for a state, not for work |
| no claim posted yet | hold until the deadline, notify the solver once, settle when the claim appears | a fallback payee: it rewards stalling |
| maintainers solving their own issues | allowed, and disclosed to the funder | banned: it penalises the people most likely to do the work |
| reopened items | a resolution is final once attested | a settling window: delays every honest payout to guard against a maintainer failure the funder chose to accept |

## Architecture: three neutral pieces

```
  docket                               attest (oracle)                       escrow
  ──────                               ───────────────                       ──────
  GitHub ─┐                            observes "item resolved by            locks bounties against
  Jira   ─┼─ adapters ─► one shape ─►  contribution C, author A";            work feeds; refuses
  ...    ─┘                            verifies A's payout claim;            resolved items and
                                       attests on chain                      projects that opted out
```

Adding a provider means a new adapter in docket. **attest, escrow and the contracts never change to
support a new provider**, and there is no identity system to extend.

### 1. Work source: the `docket` service

The analogue of `testing`. `testing` turns many CI systems into one "suite passed" shape; `docket`
turns many trackers into one "item resolved" shape. The name continues the vocabulary of `escrow`
and `attest`: a docket is the list of matters awaiting resolution, and the record of how each
resolved.

It owns:

- **Work items.** Any public item someone has put a bounty on, registered when its first bounty is
  locked, with a registry id. The canonical reference is provider-qualified:
  `github:trevorism/attest#42`, `jira:trevorism.atlassian.net/TREV-123`. Nobody registers a project
  first; a project only matters if it has opted out.
- **Adapters**, in the two roles described under *Tracker connections*.
- **Webhook ingestion**, for projects whose maintainers choose to add a webhook. Deliveries are
  verified against each provider's signature scheme and normalized into one `workResolved` event
  on the Trevorism event bus.
- **A bot account** for the one comment the system ever posts: telling a solver, on their own
  contribution, that their claim is missing.

## Tracker connections

The contract is written against two deliberately different providers, so that nothing
GitHub-shaped leaks into it. GitHub is a git forge where issues and pull requests share a
repository; Jira holds issues but no code at all.

### What a connection must provide

| capability | why it is needed | required |
|---|---|---|
| **read** | the item's state; the accepted contribution and its author, by immutable account id; the contribution's description and comments, with their authors and who edited them, for payout claims | yes |
| **opt-out** | a way for maintainers to refuse bounties, by an action only they can take, that anyone can read | yes |
| **events** | hearing promptly that an item resolved or a claim was posted | the solver's check and the hourly reconciliation always; webhooks where a maintainer adds one |
| **notify** | telling a solver their claim is missing | optional |

Because v1 is public-only, **reading needs no installation**: public items, contributions and
comments are read with the platform's own credentials. Nothing is installed or granted by the
projects bounties are placed on.

**Authorship must be provable.** A provider qualifies for payout claims only if it can show a claim
was written by the contribution's author and altered by nobody else. Two kinds of proof both qualify:
**host-vouched**, where the provider reports the author and edit history (GitHub, Jira, GitLab), and
**author-signed**, where every comment is signed by its author's own key (Radicle). The contract
states the requirement, not the mechanism.

### Two roles: where items live, and where work lives

Designing against Jira exposes an assumption GitHub hides: that an item and its fix live in the
same system. In Jira the item is a Jira issue, but the work is usually a pull request in a code
host. So adapters play two roles:

```
tracker adapter   (where items live)
  optedOut(item)          -> whether the project or the item refuses bounties
  describe(item)          -> { title, url, state }
  resolution(item)        -> null while unresolved, otherwise
                             { resolvedAt, contribution: "<provider>:<reference>" }

contribution adapter   (where work lives)
  contribution(ref)       -> { accepted, author: "<provider>:<immutable account id>", url }
  claims(ref)             -> [ { body, author, createdAt, editedByOthers } ]
  notify(ref, message)
```

GitHub plays both roles: an issue resolves to a pull request in the same repository. Jira plays only
the tracker role, and resolves to a contribution in a code host: GitHub first, GitLab or Bitbucket
later. The solver is identified, and the claim read, in the contribution's provider, so a Jira
bounty fixed by a GitHub pull request is paid on a claim posted on that pull request.

Jira work with no code behind it (design, documentation, operations) can use **assignee mode**,
where the Jira issue is its own contribution, the assignee is the solver, and the claim is a comment
by the assignee. It is weaker, because anyone with edit rights on the issue can change the
assignee, so the funder must choose it explicitly when locking.

### The two design targets

| | GitHub (implemented first) | Jira |
|---|---|---|
| opt-out | a committed `.github/trevorism-bounties.yml` reading `bounties: closed` on the default branch closes the repository; a `no-bounty` label closes one issue. Both need write or triage rights | a `bounties: closed` marker in the project description, which only project admins can edit, closes the project; a `no-bounty` label closes one issue |
| events | the solver's check; the hourly reconciliation; a repository webhook if a maintainer adds one | the solver's check; the hourly reconciliation; a webhook if a site admin adds one |
| resolved when | the issue is closed by a merged pull request | the issue is in a done-category status with a resolution, and is linked to an accepted contribution |
| finding the contribution | the issue's closing pull request | the development panel, where it is publicly readable; otherwise a merged pull request that references the issue's full URL |
| read | public REST and GraphQL with the platform's token: the closing pull request, its author's numeric id, its description and comments with author id, `lastEditedAt` and each edit's author (`userContentEdits`) | public REST: status category, resolution and its date, development-panel links, comments with author account id and `created`/`updated` for assignee mode |
| notify | a comment from the bot account on the solver's pull request | through the contribution's code host; none in assignee mode, where outsiders usually cannot comment |
| solver identity | `github:<numeric account id>` | the contribution's provider, e.g. `github:<id>`; `jira:<accountId>` in assignee mode |

Other providers fit the same contract: GitLab, Bitbucket, Gitea and Forgejo through their public
APIs, committed opt-out files and optional webhooks, and Radicle through author-signed authorship.

### Events: the solver, the schedule, and optional webhooks

- **The solver's check.** After their pull request merges, the solver presses "check now" on
  escrow's bounty page, which asks attest to check that item immediately: read the resolution,
  verify the claim, attest, settle. The person who wants paying is the event, and they are
  motivated to fire it. The funder can press it too. Like `refresh`, the route is open, and costs
  no more than a refresh.
- **Reconciliation.** An hourly task on the platform's `schedule` service calls attest's refresh for
  each network. For every open work bounty, attest asks `docket` for the item's current resolution.
  Nothing depends on anyone pressing a button: an unclaimed resolution is found within the hour.
  The cost is bounded, because only items with open bounties are read, and `schedule` already runs
  hourly tasks this way for other services.
- **Webhooks**, where a maintainer adds one, only make it faster. They are never required.

### Public trackers only, in v1

A payout's evidence, the resolving contribution and the claim comment, must be auditable by anyone.
That is what bounds the maintainers' and the oracle's trust, and it is what lets the platform read
an item without anything being installed. A private repository or Jira project offers neither, so v1
accepts public trackers only.

### Opting out

- **Checked at lock time.** Escrow refuses a bounty on a project or item that has opted out.
- **Existing bounties still settle** under the terms they were locked with: funders and solvers
  committed before the opt-out, and solvers may already be working.
- **Opting out also stops the system's one comment**: no claim reminders are posted in a project
  that has refused bounties.

## The payout claim

The solver names the address to be paid with one line on their contribution, in its description or
in a comment on it:

```
payout: addr_test1qr9lzxr6...
```

Case, a leading `Bounty`, a trailing `address`, a missing colon, list and quote markers, and Markdown
emphasis or code spans are all tolerated, so ``**Bounty payout:** `addr1...` `` counts. Most solvers
write it into the pull request's description beside `Closes #42`, so claiming costs no extra step.

attest verifies, itself, before naming anyone as payee:

1. The claim's author is the contribution's author, by immutable account id.
2. **Nobody else has altered it.** The code host vouches for every edit: on GitHub, each entry in
   its edit history (`userContentEdits`) was made by the author, so authors may correct their own
   claim. An edit by anyone else, a revision deleted from the history, or a history docket cannot
   read in full voids it. In Jira assignee mode, which shows no editors, its `updated` must equal
   its `created`.
3. It names exactly one address, and that address is valid on the bounty's network.

If several claims qualify, the newest counts. A description counts from when its contribution was
opened, so any qualifying comment outranks it; to change address, post the line again as a comment.

What this rules out:

| attack | why it fails |
|---|---|
| someone else posts a claim on the contribution | they are not its author |
| a maintainer edits the solver's claim to their own address | an edit by anyone but the author voids it |
| a maintainer edits it and deletes the revision to hide it | a deleted revision voids it too |
| registering someone's identity before them | there is no registry to write to |

A claim copied onto another contribution, or another network, only ever pays the address it names,
and an address already carries its network. The first version therefore asked for more than it
needed: a CIP-30 signature from the payee's wallet over the contribution and network. It was dropped
on 2026-12-30 because no attack above depends on it, and it made claiming the hardest step for
solvers: a browser wallet, a visit to escrow, and a six-line comment that could never be edited.

What it still trusts: that the code host reports authorship and edit history truthfully, and that
the solver's account there is not compromised. A compromised account can post a claim, as it could
under any account-based design.

The escrow board's bounty page hands the solver the exact lines to paste, and offers "check now".

## Oracle: attest, unchanged contracts

attest gains one generic **work observer**, alongside the test-suite observer. It reads `docket`'s
neutral resolution, verifies the author's payout claim, and publishes:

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

The evidence (the contribution's link and the claim's link) is published in transaction
metadata next to the payload, so anyone can audit a payout. It is deliberately outside the hashed
payload: adding a field to the payload would change its Aiken type, and with it the escrow
validator.

### Gates: strengthening "solved"

Gates are optional checks applied before the oracle attests, never encoded on chain.

- **v1: the code host's checks are green on the merge commit**, required by the funder when
  locking.
- **Later: an acceptance test as the specification.** The funder names a test that fails today; the
  bounty pays when an accepted contribution makes it pass. That turns "is the solution legitimate?"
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
  (`work:6591643121614848` is 21 bytes). Repository paths and Jira keys do not fit in general.
- **Deterministic before it exists.** A funder can lock against `work:<id>` before the feed is
  opened, since the name is known from the item's registry id.

Cost: each work item adds a bootstrap transaction and, later, a retire transaction. The settlement
fee's cost estimate rises accordingly (roughly 0.6 ADA today, nearer 1 ADA with both), which the
fee terms in escrow config already make a one-line change.

## Flow, end to end

1. **Lock.** A funder picks any public item in escrow's lock form, which shows the item's title and
   link from `docket`, and states: "Paid to whoever's accepted contribution resolves this. The
   project's maintainers decide what is accepted, including their own work, and have not
   necessarily agreed to this bounty." **Escrow refuses an item that is already resolved**, since
   its resolution predates the bounty and can never pay, and refuses projects and items that have
   opted out. Otherwise it registers the item with `docket` (idempotent) and locks against
   `work:<id>`, subject = id, required = `resolved`, paying the settlement fee. The bounty appears
   on the escrow board, where solvers find it.
2. **Solve.** Someone opens a contribution with a payout line in its description, or posts one as a
   comment, at any time before the deadline.
3. **Accept.** A maintainer merges it, resolving the item.
4. **Check.** The solver presses "check now"; otherwise the hourly reconciliation, or a webhook
   where one exists, gets there.
5. **Attest.** attest observes the resolution, verifies the author's claim, and opens the item's
   feed with that attestation.
6. **Settle.** The sweeper claims; the reward goes to the solver's claimed address. attest retires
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

- attest declines, naming the missing claim. When the claim is all that stands between a bounty and
  payment, attest asks docket to remind the solver, and the `trevorism-bounties` account posts **one**
  comment on the solver's own contribution: each bounty that can still pay, its deadline, and the
  payout line to add. docket records the reminder on the item, so it is never repeated, even if
  deleted. Nothing is posted in a project that has opted out, or in a locked conversation.
- Once the claim is posted, the solver's "check now", or the hourly reconciliation, settles it.
- If no valid claim appears before the deadline, the funder can refund. The deadline is the
  funder's promise window; funders who expect slow solvers set longer deadlines.
- The bounty never falls back to another payee. A fallback would reward stalling.

### Maintainers solving their own issues

Allowed. Maintainers fixing issues in their own project is legitimate work, and they are the people
most likely to do it. The risk worth naming is not self-merging but accepting a token contribution
that "resolves" an item without solving it. That is a failure of maintainer integrity, which is
exactly the trust a funder accepts by choosing a project. The lock form states it plainly, and every
payout's evidence links make abuse public and attributable. An "exclude maintainers" option can
follow if funders ask for it.

### Reopened items

A resolution is final once attested, and what counts is the item's state when attest observes it.

- **Reopened before attest observes:** the item is unresolved and nothing is published.
- **Reopened after a payout:** final. Cardano cannot claw back, and a settling window would delay
  every honest payout to guard against a maintainer failure the funder chose to accept.
- **Reopened and resolved again by someone else:** a bounty opened after the first resolution pays
  the second solver. The feed takes an update with a later time, or is minted again if it was
  retired. Bounties settled by the first resolution stay settled.

## The account-based alternative

An earlier version of this design bound identity through accounts: auth would hold verified
`LinkedIdentity` records created by an OAuth link flow (OIDC for Google, Microsoft and GitLab;
access token plus the provider's user endpoint for GitHub and Atlassian, which issue no
`id_token`), and billing would resolve payout addresses through Vendors with an immutable owner.
It is not needed for v1, because payout claims attribute payment without any account. It remains
the path for solvers who will not hold a wallet, should that matter.

Separately, billing's free-text `externalId` remains a weakness for the existing configured
contributor: any user holding the `user` role can create or edit a Vendor claiming any identity.
It should be closed as hardening, but it is not on the work bounties' critical path.

## Not in v1

- **Splitting a bounty between several contributors**, including co-authors. An attestation names
  one payee; several would change the payload type, and so the escrow validator.
- **Disputes or appeals.** The natural next step for the oracle's own trust: an optimistic window in
  which an attestation can be challenged against a bond before it settles, escalating to an
  arbiter, as UMA and Kleros do.
- **Private trackers**, whose evidence nobody outside can audit.
- **Announcing bounties on items.** Discovery is the escrow board.
- **Funder-chosen attribution oracles.** The neutral pieces allow a second operator later without
  rework.
- **Acceptance tests as the specification**, until `testing` records per-test results with commit
  SHAs.
- **Account-based payouts** for solvers without a wallet.

## Plan

Each step depends on the one before it. Preprod only, as everything else is.

1. **docket, on GitHub.** The two adapter roles defined against both GitHub and Jira, with
   GitHub implementing both through its public API; opt-out detection (committed file and
   `no-bounty` label); the bot account for claim reminders; optional webhook ingestion emitting
   `workResolved`; and the hourly reconciliation task on the `schedule` service.
2. **attest.** The generic work observer, payout-claim verification, the per-item "check now"
   route, the feed lifecycle (open on first attestation, retire when unreferenced), a subscription
   to `workResolved`, and no observation age limit for work.
3. **escrow.** The item picker for any public item, the maintainer disclosure, refusing resolved
   and opted-out items, open bounties on the board, and the bounty page that hands solvers their
   payout line and offers "check now".
4. **Retire suite bounties** from the lock form, keeping suite attestations as gates.
5. **Jira.** The tracker adapter, resolving to GitHub contributions through the development panel
   or URL references, opt-out through the project description and labels, and assignee mode for
   non-code work.
6. **Later:** a dispute window for attestations, acceptance tests as the specification, more
   providers, and the account-based alternative if solvers without wallets matter.

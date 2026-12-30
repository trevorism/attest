# What this system trusts

A bounty is a promise to pay whoever an oracle names, if that oracle reports a particular result.
Everything below follows from working out precisely who can do what, and where that is enforced.

## The whole trust decision is one field

When a funder locks a bounty they write a `feed_policy` into the datum. That policy id is the hash
of a minting script parameterised by a publisher key hash, so it identifies exactly one publisher.
At claim time the validator looks for a reference input carrying a token of that policy and reads
its datum as the attestation.

Nothing else in the system is a trust decision. The oracle address, the service URL, the TLS
certificate, which App Engine version is live — none of it changes who a locked bounty believes.
Pick the wrong policy id and the bounty trusts a different oracle; pick a mistyped one and it
trusts nobody, because no token of that policy will ever exist and the claim can never be built.

## The oracle chooses who gets paid

This is the part worth understanding before funding anything.

The claim branch requires `paid_to(self.outputs, payload.payee) >= locked`. `payload.payee` comes
from the attestation payload, which the oracle writes. The funder's datum constrains the feed, the
subject, the required result, the deadline and when the bounty opened — it says nothing about the
payee.

So a funder trusts the publisher behind that policy id to do two separate things: report the result
honestly, and name the right person. A dishonest publisher does not need to lie about a test
result to take the money; it can report the truth and name itself.

`attest` narrows this by refusing a `payeeAddress` supplied by a caller and resolving the payee
from a `contributorId` through the billing registry instead. That is service policy, not a chain
rule. Anyone holding the publisher key can name any address.

## What the chain enforces, and what it does not

| | enforced on-chain |
|---|---|
| escrow, Claim | payload hashes to the datum's `claim_hash`; feed, subject and result match the bounty; before the deadline; `observed_at >= opened_at`; the payee is paid at least the locked amount |
| escrow, Refund | the funder signed; the deadline has passed |
| attest, Update | the publisher signed; the feed token is present and continues; sequence increases; `observed_at` does not move backwards; `observed_at` falls inside the transaction's validity range |
| attest, Retire | the publisher signed; the feed token is burned |
| attest, mint | nothing about time |

Two absences matter.

**Claiming requires no signature from anyone.** Not the claimant, not the payee, not the oracle.
Any party who can see the attestation payload can build the claim, and the funds go to the payee
regardless of who submitted it. This is why the payload is published in transaction metadata — the
datum holds only `claim_hash`, and the payload contains a random nonce, so without the metadata a
bounty would be claimable only by someone handed the payload out of band. It is also what makes a
sponsored claim possible: a contributor can be paid without ever touching Cardano.

**`observed_at` is bound only at its upper end.** The validator requires `observed_at` to fall
inside the transaction's validity range, and the publisher chooses the lower bound of that range.
The real guarantee is therefore that a publisher cannot claim a time meaningfully *after* the
transaction landed.

A bounty settles on any attestation with `observed_at >= opened_at`, where `opened_at` is the
moment the funder locked it. It asks for evidence gathered after the offer was made, not for
evidence that is fresh at the moment of claiming, so a qualifying attestation stays claimable until
the deadline. The chain cannot tell when a suite really ran: a dishonest publisher can stamp an old
run with a recent `observed_at` and satisfy a bounty it should not. That is the same trust a funder
already places in the publisher to report the result honestly, not a new one.

The escrow service sets `opened_at` from its own clock when it builds the lock. Nothing on chain
checks it, because nothing needs to: a funder who backdates it only widens what their own bounty
accepts.

## What the service enforces that the chain does not

These are conveniences and sanity rules. None of them survives someone holding the publisher key.

- A maximum age for an observation (`cardano.publisher.max-observation-age-millis`, a day by
  default). Nothing on-chain bounds this.
- A payee resolved from the contributor registry rather than supplied directly.
- A relay guard: `/submit` refuses to broadcast a transaction that does not touch this publisher's
  oracle.
- On the custodial routes, a refusal to sign for any publisher or spend from any address but its
  own. The caller chooses what to attest, never the bytes to sign.

## Claiming on a contributor's behalf

Because a claim needs nobody's signature, this oracle can submit one itself and pay the fee, so a
contributor with a registered payout address is paid without touching Cardano. `refresh` does this
on the networks named in `cardano.sweep.networks`, after any attestation it published has landed.

The validator is what makes that safe for the contributor: the reward must reach the payee the
attestation names, in full. The oracle decides only *whether* to claim, never who is paid or how
much, and a claim it declines is still open to anyone else.

What needs protecting is the oracle's own wallet, because escrow builds the claim and this
service signs it. Before signing, `ClaimGuard` resolves every input and refuses unless the claim
takes no more than `cardano.sweep.max-spend-lovelace` from this wallet (the fee), risks no more
than `cardano.sweep.max-collateral-lovelace` as collateral, spends nothing of ours that carries
tokens, and mints, certifies, withdraws, votes or donates nothing. A compromised escrow can at
worst make a sweep fail; it cannot get the platform key to sign anything else.

`refresh` is unauthenticated on purpose, and sweeping does not change that argument: each claim
consumes a bounty, so a caller can make the oracle pay at most one capped fee per open bounty
it could already settle, and only to pay that bounty's own payee.

A platform-specific hazard worth repeating here: `@Secure` is fail-open. A route method with no
annotation is public, and neither the build nor CI catches it. An unannotated `@Post` on this
service would be a publicly writable oracle.

## Key custody

Each publisher mnemonic lives in Secret Manager in `trevorism-keys`: `attest-oracle-mnemonic` for the
test networks and `attest-oracle-mnemonic-mainnet` for mainnet. Both are read over REST with the token
the App Engine metadata server issues to attest's own service account,
`attest@trevorism-project.iam.gserviceaccount.com`, set in `app.yaml`. That account is the only one
granted `secretAccessor` on either secret. Every other service in `trevorism-project` runs as the
project's default App Engine identity, which holds Editor on the project. While attest shared that
identity, compromising any of those services would have exposed the key. PR candidates also run as
that identity, so `KeyCustody.feature` checks this in both directions: a candidate must be refused
the key, and the released service must sign as the oracle's pinned key hash.

Keeping it out of the project that runs every public service protects against IAM sprawl — a broad
role grant, or a project-level `secretAccessor` binding made for convenience, does not hand over
the oracle key as a side effect. It does **not** protect against attest itself being compromised:
the token that reads the secret is attest's own, so anything that achieves code execution or an
SSRF reaching the metadata server gets the key wherever it is stored.

Closing that gap means the key never entering the process: signing in Cloud KMS rather than
reading a mnemonic. Mainnet was given a mnemonic of its own instead, so a breach of attest still
exposes the key of whichever network it is serving.

The blast radius of a stolen key is not just the balance of its address. Whoever holds it can
publish any attestation, naming themselves as payee, so every open bounty that trusts its feed
policy is at stake until its deadline passes. Rotation is adding a secret version; a running
instance keeps the mnemonic it already read until it recycles, and bounties locked against the old
key's policy keep trusting it.

## Before mainnet

Mainnet is off: `CardanoNetwork.resolve` refuses any network outside `ENABLED`, which is preprod and
preview, so turning mainnet on is a reviewed code change rather than a config flip.

Mainnet has a key of its own. `PublisherSigner` signs mainnet only with
`cardano.publisher.mainnet-secret-resource` and never falls back to the testnet mnemonic, so a
deployment without that secret simply holds no mainnet key. A mainnet secret that holds the testnet
mnemonic is refused, so copying the old mnemonic into the new secret cannot undo the separation.
Mainnet therefore gets its own oracle script and feed policy id.

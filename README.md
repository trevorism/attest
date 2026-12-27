# attest
![Build](https://github.com/trevorism/attest/actions/workflows/deploy.yml/badge.svg)
![GitHub last commit](https://img.shields.io/github/last-commit/trevorism/attest)
![GitHub language count](https://img.shields.io/github/languages/count/trevorism/attest)
![GitHub top language](https://img.shields.io/github/languages/top/trevorism/attest)

Who this system trusts, what the chain enforces, and what only the service does, is written down in
[TRUST.md](TRUST.md). Read it before funding a bounty against a feed.

# Attestation metadata

Bootstrap and publish transactions carry the attestation payload in transaction metadata under
label **20261226**, so that anyone can recover it from the chain. Without it a bounty would only be
claimable by someone the publisher handed the payload to out of band: the on-chain datum holds the
`claim_hash`, not the payload, and the payload contains a random nonce that cannot be guessed.

```
20261226 : { "p" : [ <bytes>, <bytes>, ... ] }
```

The chunks are the PlutusData encoding of the payload — the very bytes that are hashed to produce
`claim_hash` — split into 64 byte pieces because that is the longest byte string metadata allows.
Concatenate them in order to recover the payload; `blake2b-256` over the result equals the
`claim_hash` in the datum that the same transaction creates.

Storing the bytes rather than a JSON rendering of the fields is deliberate. A reader reconstructs
exactly what was hashed, so no difference in field order or number encoding can produce a payload
that fails to match.

# How to build
`gradle clean build`

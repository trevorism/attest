use aiken/cbor
use aiken/crypto.{blake2b_256}
use aiken/interval.{Finite, Interval}
use cardano/address.{Address, Inline, VerificationKey}

pub type AttestationPayload {
  feed_id: ByteArray,
  subject: ByteArray,
  result: ByteArray,
  payee: Address,
  observed_at: Int,
  nonce: ByteArray,
}

pub fn claim_hash_of(payload: AttestationPayload) -> ByteArray {
  blake2b_256(cbor.serialise(payload))
}

pub type AttestationDatum {
  feed_id: ByteArray,
  subject: ByteArray,
  claim_hash: ByteArray,
  observed_at: Int,
  sequence: Int,
}

pub type OracleRedeemer {
  Update
  Retire
}

pub fn observed_within(range: Interval, observed_at: Int) -> Bool {
  expect Finite(lower) = range.lower_bound.bound_type
  expect Finite(upper) = range.upper_bound.bound_type
  observed_at >= lower && observed_at <= upper
}

pub fn succeeds(previous: AttestationDatum, next: AttestationDatum) -> Bool {
  and {
    next.feed_id == previous.feed_id,
    next.sequence > previous.sequence,
    next.observed_at >= previous.observed_at,
  }
}

const vector_payee: Address =
  Address {
    payment_credential: VerificationKey(
      #"9493315cd92eb5d8c4304e67b7e16ae36d61d34502694657811a2c8e",
    ),
    stake_credential: Some(
      Inline(
        VerificationKey(
          #"32c728d3861e164cab28cb8f006448139c8f1740ffb8e7aa9e5232dc",
        ),
      ),
    ),
  }

fn vector_payload() -> AttestationPayload {
  AttestationPayload {
    feed_id: "testsuite:acceptance",
    subject: #"1f0c2a9b3d4e5f60718293a4b5c6d7e8f9a0b1c2",
    result: "pass",
    payee: vector_payee,
    observed_at: 1767139200000,
    nonce: #"0102030405060708",
  }
}

test payload_wire_format_is_pinned() {
  claim_hash_of(vector_payload()) == #"2721ca3192aea9fc55fb7f0c0ec40e64945626521ef26db91293dca95b82d015"
}

test datum_wire_format_is_pinned() {
  let datum = AttestationDatum {
    feed_id: "testsuite:acceptance",
    subject: #"1f0c2a9b3d4e5f60718293a4b5c6d7e8f9a0b1c2",
    claim_hash: claim_hash_of(vector_payload()),
    observed_at: 1767139200000,
    sequence: 7,
  }
  cbor.serialise(datum) == #"d8799f547465737473756974653a616363657074616e6365541f0c2a9b3d4e5f60718293a4b5c6d7e8f9a0b1c258202721ca3192aea9fc55fb7f0c0ec40e64945626521ef26db91293dca95b82d0151b0000019b71b44c0007ff"
}

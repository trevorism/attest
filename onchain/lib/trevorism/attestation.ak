use aiken/interval.{Finite, Interval}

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

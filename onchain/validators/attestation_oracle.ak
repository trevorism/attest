use aiken/collection/list
use aiken/crypto.{VerificationKeyHash}
use aiken/interval
use cardano/address.{Address, Script}
use cardano/assets.{Assets, PolicyId, quantity_of}
use cardano/transaction.{
  InlineDatum, Input, Output, OutputReference, Transaction, find_input,
}
use trevorism/attestation.{
  AttestationDatum, OracleRedeemer, Retire, Update, observed_within, succeeds,
}

validator attestation_oracle(
  publisher: VerificationKeyHash,
  feed_policy: PolicyId,
) {
  spend(
    datum: Option<AttestationDatum>,
    redeemer: OracleRedeemer,
    own_ref: OutputReference,
    self: Transaction,
  ) {
    expect Some(previous) = datum
    expect Some(own_input) = find_input(self.inputs, own_ref)
    let own_address = own_input.output.address

    let signed = list.has(self.extra_signatories, publisher)

    let script_inputs = list.filter(
      self.inputs,
      fn(input) { input.output.address == own_address },
    )

    let holds_feed_token = quantity_of(
      own_input.output.value,
      feed_policy,
      previous.feed_id,
    ) == 1

    when redeemer is {
      Update -> {
        expect [_only_one] = script_inputs
        expect [continuing] = list.filter(
          self.outputs,
          fn(o) { o.address == own_address },
        )
        expect InlineDatum(raw) = continuing.datum
        expect next: AttestationDatum = raw

        and {
          signed,
          holds_feed_token,
          succeeds(previous, next),
          quantity_of(continuing.value, feed_policy, next.feed_id) == 1,
          observed_within(self.validity_range, next.observed_at),
        }
      }

      Retire -> and {
          signed,
          holds_feed_token,
          quantity_of(self.mint, feed_policy, previous.feed_id) == -1,
        }
    }
  }

  else(_) {
    fail
  }
}

const test_publisher: VerificationKeyHash = #"a1a1"

const test_policy: PolicyId = #"b2b2"

const test_feed: ByteArray = "testsuite:acceptance"

const oracle_address: Address =
  Address { payment_credential: Script(#"c3c3"), stake_credential: None }

const own_ref: OutputReference =
  OutputReference { transaction_id: #"d4d4", output_index: 0 }

fn base_datum() -> AttestationDatum {
  AttestationDatum {
    feed_id: test_feed,
    subject: #"deadbeef",
    claim_hash: #"f00d",
    observed_at: 1_000,
    sequence: 1,
  }
}

fn oracle_output(datum: AttestationDatum, token_qty: Int) -> Output {
  Output {
    address: oracle_address,
    value: assets.from_lovelace(2_000_000)
      |> assets.add(test_policy, datum.feed_id, token_qty),
    datum: InlineDatum(datum),
    reference_script: None,
  }
}

fn oracle_input(datum: AttestationDatum, index: Int) -> Input {
  Input {
    output_reference: OutputReference {
      transaction_id: #"d4d4",
      output_index: index,
    },
    output: oracle_output(datum, 1),
  }
}

fn update_tx(next: AttestationDatum) -> Transaction {
  Transaction {
    ..transaction.placeholder,
    inputs: [oracle_input(base_datum(), 0)],
    outputs: [oracle_output(next, 1)],
    extra_signatories: [test_publisher],
    validity_range: interval.between(500, 1_500),
  }
}

fn call(
  datum: AttestationDatum,
  redeemer: OracleRedeemer,
  tx: Transaction,
) -> Bool {
  attestation_oracle.spend(
    test_publisher,
    test_policy,
    Some(datum),
    redeemer,
    own_ref,
    tx,
  )
}

test update_succeeds() {
  let next = AttestationDatum {
    ..base_datum(),
    sequence: 2,
    observed_at: 1_000,
  }
  call(base_datum(), Update, update_tx(next))
}

test update_rejects_unsigned() {
  let next = AttestationDatum { ..base_datum(), sequence: 2 }
  let tx = Transaction { ..update_tx(next), extra_signatories: [] }
  !call(base_datum(), Update, tx)
}

test update_rejects_sequence_not_increasing() {
  let next = AttestationDatum { ..base_datum(), sequence: 1 }
  !call(base_datum(), Update, update_tx(next))
}

test update_rejects_feed_id_change() {
  let next = AttestationDatum {
    ..base_datum(),
    feed_id: "other:feed",
    sequence: 2,
  }
  !call(base_datum(), Update, update_tx(next))
}

test update_rejects_observed_at_outside_validity_range() {
  let next = AttestationDatum {
    ..base_datum(),
    sequence: 2,
    observed_at: 9_999,
  }
  !call(base_datum(), Update, update_tx(next))
}

test update_rejects_token_not_returned() {
  let next = AttestationDatum { ..base_datum(), sequence: 2 }
  let tx = Transaction { ..update_tx(next), outputs: [oracle_output(next, 0)] }
  !call(base_datum(), Update, tx)
}

test update_rejects_two_script_inputs() fail {
  let next = AttestationDatum { ..base_datum(), sequence: 2 }
  let tx = Transaction {
    ..update_tx(next),
    inputs: [oracle_input(base_datum(), 0), oracle_input(base_datum(), 1)],
  }
  call(base_datum(), Update, tx)
}

test retire_succeeds_when_token_burned() {
  let tx = Transaction {
    ..transaction.placeholder,
    inputs: [oracle_input(base_datum(), 0)],
    outputs: [],
    extra_signatories: [test_publisher],
    mint: assets.from_asset(test_policy, test_feed, -1),
  }
  call(base_datum(), Retire, tx)
}

test retire_rejects_without_burn() {
  let tx = Transaction {
    ..transaction.placeholder,
    inputs: [oracle_input(base_datum(), 0)],
    outputs: [],
    extra_signatories: [test_publisher],
  }
  !call(base_datum(), Retire, tx)
}

fn retire_tx(mint: Assets) -> Transaction {
  Transaction {
    ..transaction.placeholder,
    inputs: [oracle_input(base_datum(), 0)],
    outputs: [],
    extra_signatories: [test_publisher],
    mint,
  }
}

fn burn_of(feed: ByteArray, quantity: Int) -> Assets {
  assets.from_asset(test_policy, feed, quantity)
}

test retire_rejects_unsigned() {
  let tx = Transaction {
    ..retire_tx(burn_of(test_feed, -1)),
    extra_signatories: [],
  }
  !call(base_datum(), Retire, tx)
}

test retire_rejects_burning_a_different_feed() {
  !call(base_datum(), Retire, retire_tx(burn_of("other:feed", -1)))
}

test retire_rejects_burning_under_another_policy() {
  let tx = Transaction {
    ..retire_tx(assets.zero),
    mint: assets.from_asset(#"e5e5", test_feed, -1),
  }
  !call(base_datum(), Retire, tx)
}

test retire_rejects_minting_instead_of_burning() {
  !call(base_datum(), Retire, retire_tx(burn_of(test_feed, 1)))
}

test retire_rejects_burning_more_than_the_feeds_one_token() {
  !call(base_datum(), Retire, retire_tx(burn_of(test_feed, -2)))
}

test retire_rejects_an_input_that_does_not_hold_the_feed_token() {
  let tx = Transaction {
    ..retire_tx(burn_of(test_feed, -1)),
    inputs: [
      Input {
        output_reference: OutputReference {
          transaction_id: #"d4d4",
          output_index: 0,
        },
        output: oracle_output(base_datum(), 0),
      },
    ],
  }
  !call(base_datum(), Retire, tx)
}

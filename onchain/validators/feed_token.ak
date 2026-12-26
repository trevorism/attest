use aiken/collection/dict
use aiken/collection/list
use aiken/crypto.{VerificationKeyHash}
use cardano/assets.{Assets, PolicyId, from_asset, tokens}
use cardano/transaction.{Transaction}

pub type FeedAction {
  MintFeed
  BurnFeed
}

validator feed_token(publisher: VerificationKeyHash) {
  mint(redeemer: FeedAction, policy_id: PolicyId, self: Transaction) {
    let minted = dict.values(tokens(self.mint, policy_id))
    let signed = list.has(self.extra_signatories, publisher)
    let expected = when redeemer is {
      MintFeed -> 1
      BurnFeed -> -1
    }
    and {
      signed,
      !list.is_empty(minted),
      list.all(minted, fn(quantity) { quantity == expected }),
    }
  }

  else(_) {
    fail
  }
}

const test_publisher: VerificationKeyHash = #"a1a1"

const test_policy: PolicyId = #"b2b2"

fn mint_tx(value: Assets, signatories: List<VerificationKeyHash>) -> Transaction {
  Transaction {
    ..transaction.placeholder,
    mint: value,
    extra_signatories: signatories,
  }
}

fn call(redeemer: FeedAction, tx: Transaction) -> Bool {
  feed_token.mint(test_publisher, redeemer, test_policy, tx)
}

test mint_succeeds_when_publisher_signs() {
  call(
    MintFeed,
    mint_tx(from_asset(test_policy, "feed:one", 1), [test_publisher]),
  )
}

test mint_rejects_unsigned() {
  !call(MintFeed, mint_tx(from_asset(test_policy, "feed:one", 1), []))
}

test mint_rejects_quantity_above_one() {
  !call(
    MintFeed,
    mint_tx(from_asset(test_policy, "feed:one", 2), [test_publisher]),
  )
}

test mint_rejects_burn_under_mint_redeemer() {
  !call(
    MintFeed,
    mint_tx(from_asset(test_policy, "feed:one", -1), [test_publisher]),
  )
}

test mint_rejects_nothing_minted() {
  !call(MintFeed, mint_tx(assets.zero, [test_publisher]))
}

test mint_allows_several_distinct_feeds() {
  let value = from_asset(test_policy, "feed:one", 1)
    |> assets.add(test_policy, "feed:two", 1)
  call(MintFeed, mint_tx(value, [test_publisher]))
}

test mint_rejects_batch_containing_a_duplicate() {
  let value = from_asset(test_policy, "feed:one", 1)
    |> assets.add(test_policy, "feed:two", 2)
  !call(MintFeed, mint_tx(value, [test_publisher]))
}

test burn_succeeds_when_publisher_signs() {
  call(
    BurnFeed,
    mint_tx(from_asset(test_policy, "feed:one", -1), [test_publisher]),
  )
}

test burn_rejects_unsigned() {
  !call(BurnFeed, mint_tx(from_asset(test_policy, "feed:one", -1), []))
}

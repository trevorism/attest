package com.trevorism.model

import io.micronaut.core.annotation.Introspected
import io.swagger.v3.oas.annotations.media.Schema

@Introspected
@Schema(description = "A bounty locked at the escrow address, as the escrow service reads it off the chain")
class OpenBounty {

    @Schema(description = "The output holding the reward; a claim spends it")
    UtxoReference utxo
    @Schema(description = "Policy id of the feed tokens this bounty trusts; only this publisher's own feeds matter")
    String feedPolicyId
    @Schema(description = "Feed whose attestation decides this bounty", example = "testsuite:attest:cucumber")
    String feedName
    @Schema(description = "What must be attested to, hex encoded; for a test suite feed this is the suite id")
    String subjectHex
    @Schema(description = "The attestation result that pays out", example = "pass")
    String required
    @Schema(description = "Reward held, in lovelace")
    BigInteger lovelace
    @Schema(description = "After this, in epoch milliseconds, no claim is possible and the funder may refund")
    long deadline
    @Schema(description = "When the bounty was locked, in epoch milliseconds; only an observation made at or after "
            + "this moment can settle it")
    long openedAt
    @Schema(description = "Whether the deadline has already passed")
    boolean expired
}

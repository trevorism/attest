package com.trevorism.model

import io.micronaut.core.annotation.Introspected
import io.swagger.v3.oas.annotations.media.Schema

@Introspected
@Schema(description = "A feed that is currently open, as read from the chain; a retired feed stops appearing")
class LiveFeed {

    @Schema(description = "Name of the feed, which is also its token name", example = "testsuite:acceptance")
    String feedName
    @Schema(description = "Policy id of this publisher's feed tokens; a bounty names it to decide who it trusts")
    String feedPolicyId
    @Schema(description = "The output holding the feed token and its latest attestation")
    UtxoReference utxo
    @Schema(description = "How many attestations this feed has published, starting at one")
    long sequence
    @Schema(description = "What the latest attestation is about, such as a commit sha")
    String subjectHex
    @Schema(description = "When the latest attestation was observed, in epoch milliseconds")
    long observedAt
}

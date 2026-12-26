package com.trevorism.model

import io.micronaut.core.annotation.Introspected
import io.swagger.v3.oas.annotations.media.Schema

@Introspected
@Schema(description = "Where a publisher's feeds live on chain, and the scripts that guard them")
class OracleScript {

    @Schema(description = "Cardano network these values apply to")
    String network
    @Schema(description = "Payment key hash the scripts are parameterized by; only this key can publish")
    String publisherKeyHash
    @Schema(description = "Address every one of this publisher's feeds is held at")
    String oracleAddress
    @Schema(description = "Hash of the oracle validator, after the publisher parameters are applied")
    String oracleScriptHash
    @Schema(description = "Policy id of this publisher's feed tokens; a bounty names it to decide who it trusts")
    String feedPolicyId

    OracleScript() {}

    OracleScript(String network, String publisherKeyHash, String oracleAddress, String oracleScriptHash, String feedPolicyId) {
        this.network = network
        this.publisherKeyHash = publisherKeyHash
        this.oracleAddress = oracleAddress
        this.oracleScriptHash = oracleScriptHash
        this.feedPolicyId = feedPolicyId
    }
}

package com.trevorism.model

import io.micronaut.core.annotation.Introspected
import io.swagger.v3.oas.annotations.media.Schema

@Introspected
@Schema(description = "What a refresh did: the attestations a locked bounty paid for, and why the rest were left alone")
class AttestationRefresh {

    @Schema(description = "Cardano network the bounties and feeds were read from")
    String network
    @Schema(description = "How many open bounties were considered")
    int considered
    @Schema(description = "Attestations published because an open bounty would settle against them")
    List<SubmittedTransaction> published = []
    @Schema(description = "Why each remaining bounty did not justify spending a fee")
    List<String> declined = []
}

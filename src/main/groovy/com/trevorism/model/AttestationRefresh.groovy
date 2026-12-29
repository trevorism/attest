package com.trevorism.model

import io.micronaut.core.annotation.Introspected
import io.swagger.v3.oas.annotations.media.Schema

@Introspected
@Schema(description = "What a refresh did: the attestations a locked bounty paid for, the claims it submitted on a "
        + "contributor's behalf, and why the rest were left alone")
class AttestationRefresh {

    @Schema(description = "Cardano network the bounties and feeds were read from")
    String network
    @Schema(description = "How many open bounties were considered")
    int considered
    @Schema(description = "Attestations published because an open bounty would settle against them")
    List<SubmittedTransaction> published = []
    @Schema(description = "Why each remaining bounty did not justify spending a fee")
    List<String> declined = []
    @Schema(description = "Claims this oracle submitted and paid the fee for; each reward went to the payee its "
            + "attestation names, never to this oracle")
    List<SubmittedTransaction> claimed = []
    @Schema(description = "Why a bounty with a qualifying attestation was not claimed by this call")
    List<String> unclaimed = []
    @Schema(description = "Work feeds no open bounty depends on any more, closed to return the ada parked at them")
    List<SubmittedTransaction> retired = []
    @Schema(description = "Why an idle work feed was left open by this call")
    List<String> unretired = []
}

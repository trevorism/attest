package com.trevorism.model

import groovy.transform.TypeChecked
import io.micronaut.core.annotation.Introspected
import io.swagger.v3.oas.annotations.media.Schema

@Introspected
@TypeChecked
@Schema(description = "The oracle identity this deployment can sign as, if it holds a publisher key at all")
class PublisherIdentity {

    @Schema(description = "Whether this deployment holds a publisher key; false means every transaction must be signed by a wallet")
    boolean configured
    @Schema(description = "Cardano network the address below belongs to")
    String network
    @Schema(description = "Publisher key hash the platform signs as; the oracle address and feed policy are derived from it")
    String keyHash
    @Schema(description = "Address to fund so the platform can pay its own publishing fees")
    String address
    @Schema(description = "Why a configured key could not be read, when it could not; absent on a healthy deployment")
    String problem
    @Schema(description = "Smallest bounty this deployment will spend a transaction fee to settle; a bounty under "
            + "it is never serviced and refunds at its deadline")
    long minBountyLovelace
    @Schema(description = "How often at most this deployment republishes one feed; a run sooner than this after the "
            + "attestation on chain waits for a later run, so a bounty's deadline should leave room for one")
    long minPublishIntervalMillis
}

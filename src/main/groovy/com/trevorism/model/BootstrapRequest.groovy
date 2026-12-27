package com.trevorism.model

import com.trevorism.contract.AttestationPayload
import io.micronaut.core.annotation.Introspected
import io.swagger.v3.oas.annotations.media.Schema

@Introspected
@Schema(description = "A request to build an unsigned transaction that opens a new feed")
class BootstrapRequest {

    @Schema(description = "Cardano network", example = "preprod", allowableValues = ["mainnet", "preprod", "preview"])
    String network
    @Schema(description = "Publisher key hash the feed belongs to. Optional only where the deployment configures a "
            + "default publisher; otherwise a request that leaves it out is refused")
    String publisherKeyHash
    @Schema(description = "The publisher's own wallet address, which must pay to that key hash")
    String publisherAddress
    @Schema(description = "Publisher inputs that cover the fee and the feed's min-ada; left out, the service picks them from the publisher address")
    List<UtxoReference> fundingUtxos
    @Schema(description = "External identity of the contributor the reward is for; its registered cardano address becomes the attestation's payee", example = "github:trevorism")
    String contributorId
    @Schema(description = "The first attestation on the feed; its feed id becomes the token name, and its payee comes from the contributor registry")
    AttestationPayload payload
    @Schema(description = "Lovelace to park at the oracle address alongside the feed token")
    BigInteger oracleLovelace
}

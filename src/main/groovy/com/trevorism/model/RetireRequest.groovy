package com.trevorism.model

import io.micronaut.core.annotation.Introspected
import io.swagger.v3.oas.annotations.media.Schema

@Introspected
@Schema(description = "A request to build an unsigned transaction that closes a feed for good")
class RetireRequest {

    @Schema(description = "Cardano network", example = "preprod", allowableValues = ["mainnet", "preprod", "preview"])
    String network
    @Schema(description = "Publisher key hash the feed belongs to. Optional only where the deployment configures a "
            + "default publisher; otherwise a request that leaves it out is refused")
    String publisherKeyHash
    @Schema(description = "The publisher's own wallet address, which must pay to that key hash")
    String publisherAddress
    @Schema(description = "The feed's current output; its token is burned and its min-ada returned")
    UtxoReference oracleUtxo
    @Schema(description = "Publisher inputs that cover the fee; left out, the service picks them from the publisher address")
    List<UtxoReference> fundingUtxos
}

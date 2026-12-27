package com.trevorism.model

import com.trevorism.contract.AttestationPayload
import io.micronaut.core.annotation.Introspected
import io.swagger.v3.oas.annotations.media.Schema

@Introspected
@Schema(description = "A request to build an unsigned transaction that publishes the next attestation on a feed")
class PublishRequest {

    @Schema(description = "Cardano network", example = "preprod", allowableValues = ["mainnet", "preprod", "preview"])
    String network
    @Schema(description = "Publisher key hash the feed belongs to. Optional only where the deployment configures a "
            + "default publisher; otherwise a request that leaves it out is refused")
    String publisherKeyHash
    @Schema(description = "The publisher's own wallet address, which must pay to that key hash")
    String publisherAddress
    @Schema(description = "The feed's current output, holding its token and the attestation it supersedes")
    UtxoReference oracleUtxo
    @Schema(description = "Publisher inputs that cover the fee, so the feed's min-ada is not drawn down; left out, the service picks them from the publisher address")
    List<UtxoReference> fundingUtxos
    @Schema(description = "External identity of the contributor the reward is for; its registered cardano address becomes the attestation's payee", example = "github:trevorism")
    String contributorId
    @Schema(description = "The attestation to publish; its sequence is taken from the output being spent, and its payee from the contributor registry")
    AttestationPayload payload
}

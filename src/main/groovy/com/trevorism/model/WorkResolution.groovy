package com.trevorism.model

import io.micronaut.core.annotation.Introspected
import io.swagger.v3.oas.annotations.media.Schema

@Introspected
@Schema(description = "Whether docket says a work item resolved, when, and by which contribution")
class WorkResolution {

    @Schema(description = "Docket's registry id; the item's feed is work:<itemId>")
    String itemId
    @Schema(description = "Provider-qualified reference", example = "github:trevorism/attest#42")
    String ref
    boolean resolved
    @Schema(description = "When the item resolved, in epoch milliseconds")
    Long resolvedAt
    String unresolvedBecause
    WorkContribution contribution
}

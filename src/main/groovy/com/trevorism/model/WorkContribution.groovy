package com.trevorism.model

import io.micronaut.core.annotation.Introspected
import io.swagger.v3.oas.annotations.media.Schema

@Introspected
@Schema(description = "The contribution docket says resolved a work item, and the payout claims posted on it")
class WorkContribution {

    @Schema(description = "Provider-qualified reference", example = "github:trevorism/attest/pull/57")
    String ref
    String url
    @Schema(description = "Whether the maintainers accepted it")
    boolean accepted
    @Schema(description = "Its author by immutable account id, or null when no person authored it", example = "github:583231")
    String author
    String authorLogin
    List<ClaimComment> claims = []
}

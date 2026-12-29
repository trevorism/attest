package com.trevorism.model

import io.micronaut.core.annotation.Introspected
import io.swagger.v3.oas.annotations.media.Schema

@Introspected
@Schema(description = "A comment on a contribution that docket found looking like a signed payout claim")
class ClaimComment {

    String url
    String body
    @Schema(description = "Its author by immutable account id, or null when no person wrote it", example = "github:583231")
    String author
    @Schema(description = "When it was written, in epoch milliseconds")
    long createdAt
    @Schema(description = "Whether it has ever been edited")
    boolean edited
}

package com.trevorism.model

import io.micronaut.core.annotation.Introspected
import io.swagger.v3.oas.annotations.media.Schema

@Introspected
@Schema(description = "A contribution's description, or a comment on it, that docket found mentioning a payout address")
class ClaimComment {

    String url
    String body
    @Schema(description = "Its author by immutable account id, or null when no person wrote it", example = "github:583231")
    String author
    @Schema(description = "When it was posted, in epoch milliseconds; a description counts from when its contribution was "
            + "opened")
    long createdAt
    @Schema(description = "Whether anyone but its author has changed it; absent counts as yes")
    Boolean editedByOthers
}

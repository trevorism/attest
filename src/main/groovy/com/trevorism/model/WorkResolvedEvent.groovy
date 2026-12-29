package com.trevorism.model

import com.fasterxml.jackson.annotation.JsonIgnoreProperties
import io.micronaut.core.annotation.Introspected
import io.swagger.v3.oas.annotations.media.Schema

@Introspected
@JsonIgnoreProperties(ignoreUnknown = true)
@Schema(description = "docket's hint that a tracker changed in a way that may have resolved, or let someone claim, these items")
class WorkResolvedEvent {

    @Schema(description = "The tracker the change came from", example = "github:trevorism/attest")
    String tracker
    @Schema(description = "Registered items on that tracker; each one's feed is work:<id>")
    List<String> itemIds = []
    @Schema(description = "What docket heard", example = "github:issues.closed")
    String cause
    String date
}

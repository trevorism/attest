package com.trevorism.model

import io.micronaut.core.annotation.Introspected
import io.swagger.v3.oas.annotations.media.Schema

@Introspected
@Schema(description = "Whether docket reminded a solver to post the payout claim a bounty waits on")
class WorkReminder {

    String itemId
    String contribution
    boolean posted
    String commentUrl
    String skippedBecause

    String describe() {
        return posted ? "posted ${commentUrl}".toString() : "not posted, because ${skippedBecause}".toString()
    }
}

package com.trevorism.model

import io.micronaut.core.annotation.Introspected
import io.swagger.v3.oas.annotations.media.Schema

@Introspected
@Schema(description = "A finished test run, as published on the testResult topic")
class TestRunEvent {

    @Schema(description = "The service whose tests ran", example = "attest")
    String service
    @Schema(description = "The kind of suite that ran", example = "cucumber")
    String kind
    @Schema(description = "Whether the run passed")
    boolean success
    @Schema(description = "How many tests ran")
    Integer numberOfTests
    @Schema(description = "How long the run took")
    Integer durationMillis
    @Schema(description = "When the run finished; the testing service records this as the suite's last run")
    Date date
}

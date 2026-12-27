package com.trevorism.model

import io.micronaut.core.annotation.Introspected
import io.swagger.v3.oas.annotations.media.Schema

@Introspected
@Schema(description = "What attest sees for a registered test suite, shaped as the attestation it would publish")
class SuiteObservation {

    @Schema(description = "Identifier the testing service registered the suite under", example = "6591643121614848")
    String suiteId
    @Schema(description = "Human readable name of the suite", example = "acceptance_attest")
    String suiteName
    @Schema(description = "Feed this observation belongs on, built from the suite's repository and kind",
            example = "testsuite:attest:cucumber")
    String feedId
    @Schema(description = "What the attestation is about: the suite id, hex encoded, so a bounty can pin to the "
            + "registered suite even if its name changes")
    String subjectHex
    @Schema(description = "Whether the suite's last run passed", allowableValues = ["pass", "fail"])
    String result
    @Schema(description = "When the suite last ran, in epoch milliseconds")
    long observedAt
}

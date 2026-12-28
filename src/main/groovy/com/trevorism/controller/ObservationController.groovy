package com.trevorism.controller

import com.trevorism.model.AttestationRefresh
import com.trevorism.model.SubmittedTransaction
import com.trevorism.model.SuiteObservation
import com.trevorism.model.UnsignedTransaction
import com.trevorism.secure.Permissions
import com.trevorism.secure.Roles
import com.trevorism.secure.Secure
import com.trevorism.model.TestRunEvent
import com.trevorism.service.AttestationRefresher
import com.trevorism.service.ObservationPublisher
import com.trevorism.service.TestRunTrigger
import io.micronaut.core.annotation.Nullable
import io.micronaut.http.MediaType
import io.micronaut.http.annotation.Body
import io.micronaut.http.annotation.Controller
import io.micronaut.http.annotation.Get
import io.micronaut.http.annotation.Post
import io.micronaut.http.annotation.QueryValue
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag

@Controller("/api/observation")
class ObservationController {

    private final ObservationPublisher observations
    private final AttestationRefresher refresher
    private final TestRunTrigger trigger

    ObservationController(ObservationPublisher observations, AttestationRefresher refresher, TestRunTrigger trigger) {
        this.observations = observations
        this.refresher = refresher
        this.trigger = trigger
    }

    @Tag(name = "Observation Operations")
    @Operation(summary = "What attest sees for a registered test suite, and would attest to **Secure")
    @Secure(value = Roles.USER, permissions = Permissions.READ)
    @Get(value = "/suite/{suiteId}", produces = MediaType.APPLICATION_JSON)
    SuiteObservation observe(String suiteId) {
        return observations.observe(suiteId)
    }

    @Tag(name = "Observation Operations")
    @Operation(summary = "Build an unsigned transaction opening the feed a test suite belongs on **Secure")
    @Secure(value = Roles.USER, permissions = Permissions.EXECUTE)
    @Post(value = "/suite/{suiteId}/open/transaction", produces = MediaType.APPLICATION_JSON)
    UnsignedTransaction prepareOpening(String suiteId, @QueryValue(defaultValue = "preprod") String network,
                                       @QueryValue @Nullable String publisherKeyHash,
                                       @QueryValue @Nullable String publisherAddress,
                                       @QueryValue @Nullable BigInteger oracleLovelace) {
        return observations.prepareOpening(suiteId, network, publisherKeyHash, publisherAddress, oracleLovelace)
    }

    @Tag(name = "Observation Operations")
    @Operation(summary = "Open the feed a test suite belongs on as the platform's own oracle **Secure")
    @Secure(value = Roles.SYSTEM, permissions = Permissions.CREATE)
    @Post(value = "/suite/{suiteId}/open", produces = MediaType.APPLICATION_JSON)
    SubmittedTransaction open(String suiteId, @QueryValue(defaultValue = "preprod") String network,
                              @QueryValue @Nullable BigInteger oracleLovelace) {
        return observations.open(suiteId, network, oracleLovelace)
    }

    @Tag(name = "Observation Operations")
    @Operation(summary = "Build an unsigned transaction publishing what a test suite last did **Secure")
    @Secure(value = Roles.USER, permissions = Permissions.EXECUTE)
    @Post(value = "/suite/{suiteId}/publish/transaction", produces = MediaType.APPLICATION_JSON)
    UnsignedTransaction prepare(String suiteId, @QueryValue(defaultValue = "preprod") String network,
                                @QueryValue @Nullable String publisherKeyHash,
                                @QueryValue @Nullable String publisherAddress) {
        return observations.prepare(suiteId, network, publisherKeyHash, publisherAddress)
    }

    @Tag(name = "Observation Operations")
    @Operation(summary = "Publish what a test suite last did as the platform's own oracle **Secure")
    @Secure(value = Roles.SYSTEM, permissions = Permissions.EXECUTE)
    @Post(value = "/suite/{suiteId}/publish", produces = MediaType.APPLICATION_JSON)
    SubmittedTransaction publish(String suiteId, @QueryValue(defaultValue = "preprod") String network) {
        return observations.publish(suiteId, network)
    }

    @Tag(name = "Observation Operations")
    @Operation(summary = "Publish wherever an open bounty would settle against a fresher attestation. Open on "
            + "purpose: the locked bounty is the authorisation, so the worst this can be made to do is pay someone")
    @Post(value = "/refresh", produces = MediaType.APPLICATION_JSON)
    AttestationRefresh refresh(@QueryValue(defaultValue = "preprod") String network) {
        return refresher.refresh(network)
    }

    @Tag(name = "Observation Operations")
    @Operation(summary = "The testResult topic's push endpoint: when a suite finishes, publish and claim wherever an "
            + "open bounty on its feed would settle. Open on purpose, like refresh, and costs nothing when no bounty "
            + "is waiting on that suite")
    @Post(value = "/test-finished", produces = MediaType.APPLICATION_JSON, consumes = MediaType.APPLICATION_JSON)
    AttestationRefresh testFinished(@Body TestRunEvent event, @QueryValue(defaultValue = "preprod") String network) {
        return trigger.finished(network, event)
    }
}

package com.trevorism.controller

import com.trevorism.model.BootstrapRequest
import com.trevorism.model.LiveFeed
import com.trevorism.model.OracleScript
import com.trevorism.model.PublishRequest
import com.trevorism.model.PublisherIdentity
import com.trevorism.model.RetireRequest
import com.trevorism.model.SubmitRequest
import com.trevorism.model.SubmittedTransaction
import com.trevorism.model.UnsignedTransaction
import com.trevorism.secure.Permissions
import com.trevorism.secure.Roles
import com.trevorism.secure.Secure
import com.trevorism.service.OracleService
import com.trevorism.service.PlatformPublisher
import com.trevorism.service.PublishingPolicy
import com.trevorism.service.TransactionSubmitter
import io.micronaut.core.annotation.Nullable
import io.micronaut.http.MediaType
import io.micronaut.http.annotation.Body
import io.micronaut.http.annotation.Controller
import io.micronaut.http.annotation.Get
import io.micronaut.http.annotation.Post
import io.micronaut.http.annotation.QueryValue
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag

@Controller("/api/oracle")
class OracleController {

    private final OracleService oracleService
    private final TransactionSubmitter submitter
    private final PlatformPublisher platformPublisher
    private final PublishingPolicy policy

    OracleController(OracleService oracleService, TransactionSubmitter submitter,
                     PlatformPublisher platformPublisher, PublishingPolicy policy) {
        this.oracleService = oracleService
        this.submitter = submitter
        this.platformPublisher = platformPublisher
        this.policy = policy
    }

    @Tag(name = "Oracle Operations")
    @Operation(summary = "The oracle address and feed policy id a publisher's attestations live under")
    @Get(value = "/script", produces = MediaType.APPLICATION_JSON)
    OracleScript script(@QueryValue(defaultValue = "preprod") String network,
                        @QueryValue @Nullable String publisherKeyHash) {
        return oracleService.describe(network, publisherKeyHash)
    }

    @Tag(name = "Oracle Operations")
    @Operation(summary = "The feeds this publisher currently has open, read from the chain")
    @Get(value = "/feeds", produces = MediaType.APPLICATION_JSON)
    List<LiveFeed> feeds(@QueryValue(defaultValue = "preprod") String network,
                         @QueryValue @Nullable String publisherKeyHash) {
        return oracleService.listFeeds(network, publisherKeyHash)
    }

    @Tag(name = "Oracle Operations")
    @Operation(summary = "Build an unsigned transaction that opens a feed and publishes its first attestation")
    @Secure(value = Roles.USER, permissions = Permissions.CREATE)
    @Post(value = "/bootstrap", produces = MediaType.APPLICATION_JSON, consumes = MediaType.APPLICATION_JSON)
    UnsignedTransaction bootstrap(@Body BootstrapRequest request) {
        return oracleService.prepareBootstrap(request)
    }

    @Tag(name = "Oracle Operations")
    @Operation(summary = "Build an unsigned transaction that publishes the next attestation on a feed")
    @Secure(value = Roles.USER, permissions = Permissions.EXECUTE)
    @Post(value = "/publish", produces = MediaType.APPLICATION_JSON, consumes = MediaType.APPLICATION_JSON)
    UnsignedTransaction publish(@Body PublishRequest request) {
        return oracleService.preparePublish(request)
    }

    @Tag(name = "Oracle Operations")
    @Operation(summary = "Build an unsigned transaction that closes a feed and burns its token")
    @Secure(value = Roles.USER, permissions = Permissions.DELETE)
    @Post(value = "/retire", produces = MediaType.APPLICATION_JSON, consumes = MediaType.APPLICATION_JSON)
    UnsignedTransaction retire(@Body RetireRequest request) {
        return oracleService.prepareRetire(request)
    }

    @Tag(name = "Oracle Operations")
    @Operation(summary = "Assemble a publisher wallet's witness onto a transaction this service prepared, and broadcast it")
    @Secure(value = Roles.USER, permissions = Permissions.EXECUTE)
    @Post(value = "/submit", produces = MediaType.APPLICATION_JSON, consumes = MediaType.APPLICATION_JSON)
    SubmittedTransaction submit(@Body SubmitRequest request) {
        return submitter.submit(request)
    }

    @Tag(name = "Platform Oracle")
    @Operation(summary = "The oracle identity this deployment can sign as, and the address to fund so it can pay its own fees")
    @Get(value = "/publisher", produces = MediaType.APPLICATION_JSON)
    PublisherIdentity publisher(@QueryValue(defaultValue = "preprod") String network) {
        PublisherIdentity identity = platformPublisher.identity(network)
        identity.minBountyLovelace = policy.minBountyLovelace.longValue()
        identity.minPublishIntervalMillis = policy.minPublishIntervalMillis
        return identity
    }

    @Tag(name = "Platform Oracle")
    @Operation(summary = "Open a feed as the platform's own oracle, signing and broadcasting without a wallet **Secure")
    @Secure(value = Roles.SYSTEM, permissions = Permissions.CREATE)
    @Post(value = "/bootstrap/signed", produces = MediaType.APPLICATION_JSON, consumes = MediaType.APPLICATION_JSON)
    SubmittedTransaction bootstrapSigned(@Body BootstrapRequest request) {
        return platformPublisher.bootstrap(request)
    }

    @Tag(name = "Platform Oracle")
    @Operation(summary = "Publish the next attestation as the platform's own oracle, signing and broadcasting without a wallet **Secure")
    @Secure(value = Roles.SYSTEM, permissions = Permissions.EXECUTE)
    @Post(value = "/publish/signed", produces = MediaType.APPLICATION_JSON, consumes = MediaType.APPLICATION_JSON)
    SubmittedTransaction publishSigned(@Body PublishRequest request) {
        return platformPublisher.publish(request)
    }
}

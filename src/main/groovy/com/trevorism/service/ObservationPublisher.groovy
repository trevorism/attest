package com.trevorism.service

import com.bloxbean.cardano.client.util.HexUtil
import com.trevorism.contract.AttestationPayload
import com.trevorism.model.BootstrapRequest
import com.trevorism.model.LiveFeed
import com.trevorism.model.PublishRequest
import com.trevorism.model.PublisherIdentity
import com.trevorism.model.SubmittedTransaction
import com.trevorism.model.SuiteObservation
import com.trevorism.model.UnsignedTransaction
import com.trevorism.model.UtxoReference
import groovy.transform.TypeChecked
import io.micronaut.context.annotation.Value
import jakarta.inject.Singleton

import java.security.SecureRandom

@Singleton
@TypeChecked
class ObservationPublisher {

    static final int NONCE_BYTES = 8

    private final TestSuiteObserver observer
    private final OracleService oracleService
    private final PlatformPublisher platformPublisher
    private final String contributorId
    private static final SecureRandom RANDOM = new SecureRandom()

    ObservationPublisher(TestSuiteObserver observer, OracleService oracleService, PlatformPublisher platformPublisher,
                         @Value('${cardano.observation.contributor-id:}') String contributorId) {
        this.observer = observer
        this.oracleService = oracleService
        this.platformPublisher = platformPublisher
        this.contributorId = contributorId?.trim()
    }

    SuiteObservation observe(String suiteId) {
        return observer.observe(suiteId)
    }

    UnsignedTransaction prepare(String suiteId, String networkName, String publisherKeyHash,
                                String publisherAddress) {
        return oracleService.preparePublish(requestFor(suiteId, networkName, publisherKeyHash,
                requireWallet(publisherAddress, "publish")))
    }

    SubmittedTransaction publish(String suiteId, String networkName) {
        return platformPublisher.publish(
                requestFor(suiteId, networkName, ourKeyHash(networkName, "publish an"), null))
    }

    UnsignedTransaction prepareOpening(String suiteId, String networkName, String publisherKeyHash,
                                       String publisherAddress, BigInteger oracleLovelace) {
        return oracleService.prepareBootstrap(openingFor(suiteId, networkName, publisherKeyHash,
                requireWallet(publisherAddress, "open a feed"), oracleLovelace))
    }

    SubmittedTransaction open(String suiteId, String networkName, BigInteger oracleLovelace) {
        return platformPublisher.bootstrap(openingFor(suiteId, networkName,
                ourKeyHash(networkName, "open a feed for an"), null, oracleLovelace))
    }

    private static String requireWallet(String publisherAddress, String what) {
        if (!publisherAddress?.trim()) {
            throw new IllegalArgumentException("An unsigned transaction is paid for by the wallet that will sign " +
                    "it, so publisherAddress is required to ${what}; to let this deployment pay and sign with its " +
                    "own key, post to the route without /transaction")
        }
        return publisherAddress.trim()
    }

    private String ourKeyHash(String networkName, String what) {
        PublisherIdentity us = platformPublisher.identity(networkName)
        if (!us.configured) {
            throw new IllegalStateException("This deployment holds no publisher key, so it cannot ${what} " +
                    "observation by itself; build an unsigned transaction and sign it with a wallet")
        }
        if (!us.keyHash) {
            throw new IllegalStateException("This deployment cannot reach the publisher key it is configured " +
                    "with, so it cannot ${what} observation by itself: ${us.problem}")
        }
        return us.keyHash
    }

    private BootstrapRequest openingFor(String suiteId, String networkName, String publisherKeyHash,
                                        String publisherAddress, BigInteger oracleLovelace) {
        SuiteObservation observation = observer.observe(suiteId)
        return new BootstrapRequest(
                network: networkName,
                publisherKeyHash: publisherKeyHash,
                publisherAddress: publisherAddress,
                contributorId: requireContributor(),
                payload: payloadFor(observation),
                oracleLovelace: oracleLovelace)
    }

    private PublishRequest requestFor(String suiteId, String networkName, String publisherKeyHash,
                                      String publisherAddress) {
        SuiteObservation observation = observer.observe(suiteId)
        return new PublishRequest(
                network: networkName,
                publisherKeyHash: publisherKeyHash,
                publisherAddress: publisherAddress,
                oracleUtxo: feedOutputFor(observation, networkName, publisherKeyHash),
                contributorId: requireContributor(),
                payload: payloadFor(observation))
    }

    private AttestationPayload payloadFor(SuiteObservation observation) {
        return new AttestationPayload(feedId: observation.feedId, subjectHex: observation.subjectHex,
                result: observation.result, observedAt: observation.observedAt, nonceHex: freshNonce())
    }

    private UtxoReference feedOutputFor(SuiteObservation observation, String networkName, String publisherKeyHash) {
        List<LiveFeed> open = oracleService.listFeeds(networkName, publisherKeyHash)
        LiveFeed feed = open.find { LiveFeed candidate -> candidate.feedName == observation.feedId }
        if (!feed) {
            throw new IllegalArgumentException("No feed named ${observation.feedId} is open, so there is nothing " +
                    "to publish onto; ${describe(open)}. Bootstrap the feed first")
        }
        return feed.utxo
    }

    private static String describe(List<LiveFeed> open) {
        return open ? "this publisher has ${open.collect { LiveFeed feed -> feed.feedName }.join(', ')}"
                : "this publisher has no feeds open at all"
    }

    private String requireContributor() {
        if (!contributorId) {
            throw new IllegalStateException("Every attestation names a payee, so set " +
                    "cardano.observation.contributor-id to the contributor a health feed's rewards belong to")
        }
        return contributorId
    }

    static String freshNonce() {
        byte[] bytes = new byte[NONCE_BYTES]
        RANDOM.nextBytes(bytes)
        return HexUtil.encodeHexString(bytes)
    }
}

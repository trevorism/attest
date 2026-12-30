package com.trevorism.service

import com.bloxbean.cardano.client.api.model.Amount
import com.bloxbean.cardano.client.api.model.Utxo
import com.bloxbean.cardano.client.common.model.Network
import com.trevorism.contract.AttestationDatum
import com.trevorism.contract.AttestationDatumCodec
import com.trevorism.contract.AttestationPayload
import com.trevorism.contract.CardanoNetwork
import com.trevorism.contract.FeedBootstrapContext
import com.trevorism.contract.OracleContract
import com.trevorism.contract.OracleRetireContext
import com.trevorism.contract.OracleTransactionBuilder
import com.trevorism.contract.OracleUpdateContext
import com.trevorism.model.BootstrapRequest
import com.trevorism.model.LiveFeed
import com.trevorism.model.OracleScript
import com.trevorism.model.PublishRequest
import com.trevorism.model.RetireRequest
import com.trevorism.model.UnsignedTransaction
import com.trevorism.model.UtxoReference
import groovy.transform.Memoized
import groovy.transform.TypeChecked
import io.micronaut.context.annotation.Value
import jakarta.inject.Singleton

@Singleton
@TypeChecked
class OracleService {

    static final long NO_OBSERVATION_AGE_LIMIT = Long.MAX_VALUE

    static final String SIGN_AND_SUBMIT =
            "Sign this CBOR with the publisher wallet, then post it to /api/oracle/submit; this deployment " +
                    "signs only as the publisher at /api/oracle/publisher, never on another publisher's behalf"

    private final UtxoResolver resolver
    private final ContributorRegistry contributors
    private final String configuredPublisher
    private final long maxObservationAge

    OracleService(UtxoResolver resolver,
                  ContributorRegistry contributors,
                  @Value('${cardano.publisher.key-hash:}') String configuredPublisher,
                  @Value('${cardano.publisher.max-observation-age-millis:86400000}') long maxObservationAge) {
        this.resolver = resolver
        this.contributors = contributors
        this.configuredPublisher = configuredPublisher
        this.maxObservationAge = maxObservationAge
    }

    OracleScript describe(String networkName, String publisherKeyHash) {
        Network network = CardanoNetwork.resolve(networkName)
        OracleContract contract = contractFor(publisherKeyHash)
        return new OracleScript(networkName, contract.publisherKeyHash, contract.oracleAddress(network),
                contract.oracleScriptHash, contract.feedPolicyId)
    }

    List<LiveFeed> listFeeds(String networkName, String publisherKeyHash) {
        Network network = CardanoNetwork.resolve(networkName)
        OracleContract contract = contractFor(publisherKeyHash)
        return resolver.outputsAt(network, contract.oracleAddress(network))
                .collect { Utxo held -> feedIn(held, contract.feedPolicyId) }
                .findAll()
                .sort { LiveFeed feed -> feed.feedName }
    }

    private static LiveFeed feedIn(Utxo held, String feedPolicyId) {
        if (!held.amount.any { Amount amount -> amount.unit?.startsWith(feedPolicyId) }) {
            return null
        }
        AttestationDatum datum
        try {
            datum = AttestationDatumCodec.fromUtxo(held)
        } catch (Exception ignored) {
            return null
        }
        return new LiveFeed(feedName: datum.feedId, feedPolicyId: feedPolicyId,
                utxo: new UtxoReference(txHash: held.txHash, outputIndex: held.outputIndex),
                sequence: datum.sequence, subjectHex: datum.subjectHex, observedAt: datum.observedAt)
    }

    UnsignedTransaction prepareBootstrap(BootstrapRequest request) {
        Network network = CardanoNetwork.resolve(request.network)
        OracleTransactionBuilder builder = builderFor(request.publisherKeyHash)
        ValidityWindow.requireObservable(now(), observedAt(request.payload), maxObservationAge)
        AttestationPayload payload = payableTo(request.contributorId, request.payload, request.network)

        FeedBootstrapContext context = new FeedBootstrapContext(
                publisherAddress: request.publisherAddress,
                fundingUtxos: funding(network, request.fundingUtxos, request.publisherAddress),
                payload: payload,
                oracleLovelace: request.oracleLovelace)
        return unsigned(builder.prepareFeedBootstrap(request.network, context), request.network)
    }

    UnsignedTransaction preparePublish(PublishRequest request) {
        Network network = CardanoNetwork.resolve(request.network)
        OracleTransactionBuilder builder = builderFor(request.publisherKeyHash)
        ValidityWindow window = ValidityWindow.around(network, now(), observedAt(request.payload), maxObservationAge)
        AttestationPayload payload = payableTo(request.contributorId, request.payload, request.network)
        Utxo oracleUtxo = resolver.resolve(network, "oracle", request.oracleUtxo)

        OracleUpdateContext context = new OracleUpdateContext(
                oracleUtxo: oracleUtxo,
                publisherAddress: request.publisherAddress,
                fundingUtxos: funding(network, request.fundingUtxos, request.publisherAddress),
                payload: payload,
                validFromSlot: window.fromSlot,
                validToSlot: window.toSlot)
        return unsigned(builder.prepareUpdate(request.network, context), request.network)
    }

    private AttestationPayload payableTo(String contributorId, AttestationPayload payload, String networkName) {
        if (payload.payeeAddress) {
            throw new IllegalArgumentException("An attestation names its payee by contributorId, not by address, " +
                    "so that only registered contributors can be paid")
        }
        String address = contributors.cardanoAddressOf(contributorId, networkName)
        CardanoNetwork.requireAddressOn("payee", address, CardanoNetwork.resolve(networkName))
        return new AttestationPayload(feedId: payload.feedId, subjectHex: payload.subjectHex,
                result: payload.result, payeeAddress: address, observedAt: payload.observedAt,
                nonceHex: payload.nonceHex)
    }

    UnsignedTransaction prepareWorkBootstrap(WorkAttestation work) {
        Network network = CardanoNetwork.resolve(work.network)
        OracleTransactionBuilder builder = builderFor(work.publisherKeyHash)
        ValidityWindow.requireObservable(now(), observedAt(work.payload), NO_OBSERVATION_AGE_LIMIT)

        FeedBootstrapContext context = new FeedBootstrapContext(
                publisherAddress: work.publisherAddress,
                fundingUtxos: funding(network, null, work.publisherAddress),
                payload: payableToClaimant(work),
                evidence: work.evidence)
        return unsigned(builder.prepareFeedBootstrap(work.network, context), work.network)
    }

    UnsignedTransaction prepareWorkPublish(WorkAttestation work) {
        Network network = CardanoNetwork.resolve(work.network)
        OracleTransactionBuilder builder = builderFor(work.publisherKeyHash)
        ValidityWindow window = ValidityWindow.around(network, now(), observedAt(work.payload), NO_OBSERVATION_AGE_LIMIT)

        OracleUpdateContext context = new OracleUpdateContext(
                oracleUtxo: resolver.resolve(network, "oracle", work.oracleUtxo),
                publisherAddress: work.publisherAddress,
                fundingUtxos: funding(network, null, work.publisherAddress),
                payload: payableToClaimant(work),
                validFromSlot: window.fromSlot,
                validToSlot: window.toSlot,
                evidence: work.evidence)
        return unsigned(builder.prepareUpdate(work.network, context), work.network)
    }

    private static AttestationPayload payableToClaimant(WorkAttestation work) {
        if (!work.payee) {
            throw new IllegalArgumentException("A work attestation pays whoever signed the qualifying payout claim, " +
                    "and there is none")
        }
        CardanoNetwork.requireAddressOn("payee", work.payee.address, CardanoNetwork.resolve(work.network))
        AttestationPayload payload = work.payload
        return new AttestationPayload(feedId: payload.feedId, subjectHex: payload.subjectHex, result: payload.result,
                payeeAddress: work.payee.address, observedAt: payload.observedAt, nonceHex: payload.nonceHex)
    }

    UnsignedTransaction prepareRetire(RetireRequest request) {
        Network network = CardanoNetwork.resolve(request.network)
        OracleTransactionBuilder builder = builderFor(request.publisherKeyHash)

        OracleRetireContext context = new OracleRetireContext(
                oracleUtxo: resolver.resolve(network, "oracle", request.oracleUtxo),
                publisherAddress: request.publisherAddress,
                fundingUtxos: funding(network, request.fundingUtxos, request.publisherAddress))
        return unsigned(builder.prepareRetire(request.network, context), request.network)
    }

    private List<Utxo> funding(Network network, List<UtxoReference> requested, String address) {
        return requested ? resolver.resolveAll(network, "funding", requested) : resolver.selectFunding(network, address)
    }

    private static long observedAt(AttestationPayload payload) {
        if (!payload) {
            throw new IllegalArgumentException("An attestation payload is required")
        }
        return payload.observedAt
    }

    String publisherOrDefault(String publisherKeyHash) {
        String resolved = publisherKeyHash ?: configuredPublisher
        if (!resolved) {
            throw new IllegalArgumentException(
                    "This deployment has no publisher configured, so every request must name the publisher key hash it is for")
        }
        return resolved
    }

    protected OracleTransactionBuilder builderFor(String publisherKeyHash) {
        return new OracleTransactionBuilder(contractFor(publisherKeyHash))
    }

    @Memoized(maxCacheSize = 32)
    protected OracleContract contractFor(String publisherKeyHash) {
        return new OracleContract(publisherOrDefault(publisherKeyHash))
    }

    protected long now() {
        return System.currentTimeMillis()
    }

    private static UnsignedTransaction unsigned(String cborHex, String network) {
        return new UnsignedTransaction(cborHex, network, SIGN_AND_SUBMIT)
    }
}

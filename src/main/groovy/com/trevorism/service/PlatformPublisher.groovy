package com.trevorism.service

import com.bloxbean.cardano.client.common.model.Network
import com.trevorism.contract.CardanoNetwork
import com.trevorism.model.BootstrapRequest
import com.trevorism.model.PublishRequest
import com.trevorism.model.PublisherIdentity
import com.trevorism.model.RetireRequest
import com.trevorism.model.SubmitRequest
import com.trevorism.model.SubmittedTransaction
import com.trevorism.model.UtxoReference
import groovy.transform.TypeChecked
import jakarta.inject.Singleton

@Singleton
@TypeChecked
class PlatformPublisher {

    private final OracleService oracleService
    private final PublisherSigner signer
    private final TransactionSubmitter submitter

    PlatformPublisher(OracleService oracleService, PublisherSigner signer, TransactionSubmitter submitter) {
        this.oracleService = oracleService
        this.signer = signer
        this.submitter = submitter
    }

    PublisherIdentity identity(String networkName) {
        Network network = CardanoNetwork.resolve(networkName)
        if (!signer.isConfiguredFor(network)) {
            return new PublisherIdentity(configured: false, network: networkName)
        }
        try {
            return new PublisherIdentity(configured: true, network: networkName,
                    keyHash: signer.keyHash(network), address: signer.addressOn(network))
        } catch (Exception e) {
            return new PublisherIdentity(configured: true, network: networkName, problem: e.message)
        }
    }

    SubmittedTransaction publish(PublishRequest request) {
        PublishRequest ours = addressedToUs(request)
        return signAndSubmit(oracleService.preparePublish(ours).cborHex, ours.network, ours.publisherKeyHash)
    }

    SubmittedTransaction bootstrap(BootstrapRequest request) {
        BootstrapRequest ours = addressedToUs(request)
        return signAndSubmit(oracleService.prepareBootstrap(ours).cborHex, ours.network, ours.publisherKeyHash)
    }

    SubmittedTransaction bootstrapWork(WorkAttestation work) {
        WorkAttestation ours = work.signedAs(ourKeyHash(null, work.network), ourAddress(null, work.network))
        return signAndSubmit(oracleService.prepareWorkBootstrap(ours).cborHex, ours.network, ours.publisherKeyHash)
    }

    SubmittedTransaction publishWork(WorkAttestation work) {
        WorkAttestation ours = work.signedAs(ourKeyHash(null, work.network), ourAddress(null, work.network))
        return signAndSubmit(oracleService.prepareWorkPublish(ours).cborHex, ours.network, ours.publisherKeyHash)
    }

    SubmittedTransaction retire(String networkName, UtxoReference oracleUtxo) {
        RetireRequest ours = new RetireRequest(network: networkName, publisherKeyHash: ourKeyHash(null, networkName),
                publisherAddress: ourAddress(null, networkName), oracleUtxo: oracleUtxo)
        return signAndSubmit(oracleService.prepareRetire(ours).cborHex, networkName, ours.publisherKeyHash)
    }

    private PublishRequest addressedToUs(PublishRequest request) {
        return new PublishRequest(
                network: request.network,
                publisherKeyHash: ourKeyHash(request.publisherKeyHash, request.network),
                publisherAddress: ourAddress(request.publisherAddress, request.network),
                oracleUtxo: request.oracleUtxo,
                fundingUtxos: request.fundingUtxos,
                contributorId: request.contributorId,
                payload: request.payload)
    }

    private BootstrapRequest addressedToUs(BootstrapRequest request) {
        return new BootstrapRequest(
                network: request.network,
                publisherKeyHash: ourKeyHash(request.publisherKeyHash, request.network),
                publisherAddress: ourAddress(request.publisherAddress, request.network),
                fundingUtxos: request.fundingUtxos,
                contributorId: request.contributorId,
                payload: request.payload,
                oracleLovelace: request.oracleLovelace)
    }

    private String ourKeyHash(String requested, String networkName) {
        String ours = signer.keyHash(CardanoNetwork.resolve(networkName))
        if (requested && requested != ours) {
            throw new IllegalArgumentException("This deployment signs only as ${ours}; to publish as ${requested}, " +
                    "build an unsigned transaction and sign it with that publisher's own wallet")
        }
        return ours
    }

    private String ourAddress(String requested, String networkName) {
        String ours = signer.addressOn(CardanoNetwork.resolve(networkName))
        if (requested && requested != ours) {
            throw new IllegalArgumentException("This deployment spends and takes its change at ${ours}; " +
                    "a signed publish cannot pay fees from ${requested}")
        }
        return ours
    }

    private SubmittedTransaction signAndSubmit(String cborHex, String networkName, String keyHash) {
        String witnessHex = signer.witnessFor(cborHex, CardanoNetwork.resolve(networkName))
        return submitter.submit(new SubmitRequest(
                network: networkName,
                publisherKeyHash: keyHash,
                preparedCborHex: cborHex,
                witnessHex: witnessHex))
    }
}

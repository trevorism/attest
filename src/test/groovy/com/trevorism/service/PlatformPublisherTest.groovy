package com.trevorism.service

import com.trevorism.contract.AttestationPayload
import com.trevorism.model.BootstrapRequest
import com.trevorism.model.PublishRequest
import com.trevorism.model.RetireRequest
import com.trevorism.model.PublisherIdentity
import com.trevorism.model.SubmitRequest
import com.trevorism.model.SubmittedTransaction
import com.trevorism.model.UnsignedTransaction
import com.trevorism.model.UtxoReference
import org.junit.jupiter.api.Test

import static org.junit.jupiter.api.Assertions.assertEquals
import static org.junit.jupiter.api.Assertions.assertNotNull
import static org.junit.jupiter.api.Assertions.assertNull
import static org.junit.jupiter.api.Assertions.assertThrows
import static org.junit.jupiter.api.Assertions.assertTrue

class PlatformPublisherTest {

    static final String PREPARED_CBOR = "84a400d9010281825820aa00"
    static final String FEED_ID = "testsuite:acceptance"
    static final String SOMEONE_ELSE = "32c728d3861e164cab28cb8f006448139c8f1740ffb8e7aa9e5232dc"

    static class StubOracleService extends OracleService {
        PublishRequest published
        BootstrapRequest opened

        StubOracleService() {
            super(new UtxoResolver(), null, "", ValidityWindow.DEFAULT_MAX_OBSERVATION_AGE_MILLIS)
        }

        @Override
        UnsignedTransaction preparePublish(PublishRequest request) {
            this.published = request
            return new UnsignedTransaction(PREPARED_CBOR, request.network, "sign it")
        }

        @Override
        UnsignedTransaction prepareBootstrap(BootstrapRequest request) {
            this.opened = request
            return new UnsignedTransaction(PREPARED_CBOR, request.network, "sign it")
        }

        WorkAttestation workOpened
        WorkAttestation workPublished
        RetireRequest retired

        @Override
        UnsignedTransaction prepareRetire(RetireRequest request) {
            this.retired = request
            return new UnsignedTransaction(PREPARED_CBOR, request.network, "sign it")
        }

        @Override
        UnsignedTransaction prepareWorkBootstrap(WorkAttestation work) {
            this.workOpened = work
            return new UnsignedTransaction(PREPARED_CBOR, work.network, "sign it")
        }

        @Override
        UnsignedTransaction prepareWorkPublish(WorkAttestation work) {
            this.workPublished = work
            return new UnsignedTransaction(PREPARED_CBOR, work.network, "sign it")
        }
    }

    static class RecordingSubmitter extends TransactionSubmitter {
        SubmitRequest submitted

        RecordingSubmitter(OracleService oracleService) {
            super(oracleService)
        }

        @Override
        SubmittedTransaction submit(SubmitRequest request) {
            this.submitted = request
            return new SubmittedTransaction("txid", request.network, true, null)
        }
    }

    static class FixedSigner extends PublisherSigner {
        String witnessedCbor

        FixedSigner(String resource = "projects/test/secrets/oracle/versions/latest") {
            super(new GoogleSecretManager(), resource, "")
        }

        @Override
        String keyHash(com.bloxbean.cardano.client.common.model.Network network) {
            return "cbf1187aeed94ffd4e04fd35a89e805047cb9e7e127a6e216eb1910c"
        }

        @Override
        String addressOn(com.bloxbean.cardano.client.common.model.Network network) {
            return "addr_test1platformoracle"
        }

        @Override
        String witnessFor(String preparedCborHex, com.bloxbean.cardano.client.common.model.Network network) {
            this.witnessedCbor = preparedCborHex
            return "a100d9010281witness"
        }
    }

    static AttestationPayload payload() {
        return new AttestationPayload(feedId: FEED_ID, subjectHex: "a1b2c3d4", result: "pass",
                observedAt: 1767139200000L, nonceHex: "0102030405060708")
    }

    static PublishRequest publishRequest(String publisherKeyHash = null, String publisherAddress = null) {
        return new PublishRequest(network: "preprod", publisherKeyHash: publisherKeyHash,
                publisherAddress: publisherAddress, contributorId: "github:trevorism",
                oracleUtxo: new UtxoReference(txHash: "aa".repeat(32), outputIndex: 0), payload: payload())
    }

    static List built(PublisherSigner signer = new FixedSigner()) {
        StubOracleService oracleService = new StubOracleService()
        RecordingSubmitter submitter = new RecordingSubmitter(oracleService)
        return [new PlatformPublisher(oracleService, signer, submitter), oracleService, submitter]
    }

    @Test
    void anUnconfiguredDeploymentReportsItIsNotAPublisher() {
        def (PlatformPublisher publisher) = built(new PublisherSigner(new GoogleSecretManager(), "", ""))

        PublisherIdentity identity = publisher.identity("preprod")
        assertEquals(false, identity.configured)
        assertEquals("preprod", identity.network)
        assertNull(identity.keyHash)
        assertNull(identity.address)
    }

    @Test
    void aConfiguredDeploymentReportsTheAddressToFund() {
        def (PlatformPublisher publisher) = built()

        PublisherIdentity identity = publisher.identity("preprod")
        assertEquals(true, identity.configured)
        assertEquals("cbf1187aeed94ffd4e04fd35a89e805047cb9e7e127a6e216eb1910c", identity.keyHash)
        assertEquals("addr_test1platformoracle", identity.address)
    }

    @Test
    void aKeyThatIsConfiguredButUnreadableIsReportedRatherThanThrown() {
        FixedSigner unreachable = new FixedSigner() {
            @Override
            String keyHash(com.bloxbean.cardano.client.common.model.Network network) {
                throw new IllegalStateException("Could not read the secret: the server answered 403")
            }
        }
        def (PlatformPublisher publisher) = built(unreachable)

        PublisherIdentity identity = publisher.identity("preprod")

        assertEquals(true, identity.configured)
        assertNull(identity.keyHash)
        assertNull(identity.address)
        assertTrue(identity.problem.contains("403"), identity.problem)
    }

    @Test
    void aHealthyDeploymentReportsNoProblemAtAll() {
        def (PlatformPublisher publisher) = built()

        assertNull(publisher.identity("preprod").problem)
    }

    @Test
    void publishFillsInOurOwnKeyHashAndAddressWhenTheCallerNamesNeither() {
        def (PlatformPublisher publisher, StubOracleService oracleService) = built()

        publisher.publish(publishRequest())

        assertEquals("cbf1187aeed94ffd4e04fd35a89e805047cb9e7e127a6e216eb1910c", oracleService.published.publisherKeyHash)
        assertEquals("addr_test1platformoracle", oracleService.published.publisherAddress)
    }

    @Test
    void publishSignsWhatWasBuiltAndSubmitsItUnaltered() {
        def (PlatformPublisher publisher, StubOracleService oracleService, RecordingSubmitter submitter) = built()
        FixedSigner signer = publisher.@signer as FixedSigner

        SubmittedTransaction result = publisher.publish(publishRequest())

        assertEquals(PREPARED_CBOR, signer.witnessedCbor)
        assertEquals(PREPARED_CBOR, submitter.submitted.preparedCborHex)
        assertEquals("a100d9010281witness", submitter.submitted.witnessHex)
        assertEquals("cbf1187aeed94ffd4e04fd35a89e805047cb9e7e127a6e216eb1910c", submitter.submitted.publisherKeyHash)
        assertEquals(true, result.accepted)
        assertEquals("txid", result.transactionId)
    }

    @Test
    void publishKeepsEverythingElseTheCallerAskedFor() {
        def (PlatformPublisher publisher, StubOracleService oracleService) = built()

        publisher.publish(publishRequest())

        assertEquals("github:trevorism", oracleService.published.contributorId)
        assertEquals(FEED_ID, oracleService.published.payload.feedId)
        assertEquals("aa".repeat(32), oracleService.published.oracleUtxo.txHash)
    }

    @Test
    void namingOurOwnKeyHashExplicitlyIsAccepted() {
        def (PlatformPublisher publisher, StubOracleService oracleService) = built()

        publisher.publish(publishRequest("cbf1187aeed94ffd4e04fd35a89e805047cb9e7e127a6e216eb1910c"))

        assertEquals("cbf1187aeed94ffd4e04fd35a89e805047cb9e7e127a6e216eb1910c", oracleService.published.publisherKeyHash)
    }

    @Test
    void weRefuseToSignForAPublisherWeAreNot() {
        def (PlatformPublisher publisher) = built()

        IllegalArgumentException thrown = assertThrows(IllegalArgumentException) {
            publisher.publish(publishRequest(SOMEONE_ELSE))
        }
        assertTrue(thrown.message.contains("signs only as cbf1187a"), thrown.message)
        assertTrue(thrown.message.contains("sign it with that publisher's own wallet"), thrown.message)
    }

    @Test
    void namingOurOwnAddressExplicitlyIsAccepted() {
        def (PlatformPublisher publisher, StubOracleService oracleService) = built()

        publisher.publish(publishRequest(null, "addr_test1platformoracle"))

        assertEquals("addr_test1platformoracle", oracleService.published.publisherAddress)
    }

    @Test
    void weRefuseToTakeOurChangeAtAnAddressThatIsNotOurs() {
        def (PlatformPublisher publisher) = built()

        IllegalArgumentException thrown = assertThrows(IllegalArgumentException) {
            publisher.publish(publishRequest(null, "addr_test1somewhereelse"))
        }
        assertTrue(thrown.message.contains("addr_test1platformoracle"), thrown.message)
        assertTrue(thrown.message.contains("addr_test1somewhereelse"), thrown.message)
    }

    @Test
    void bootstrapAlsoRefusesAnAddressThatIsNotOurs() {
        def (PlatformPublisher publisher) = built()

        assertThrows(IllegalArgumentException) {
            publisher.bootstrap(new BootstrapRequest(network: "preprod", publisherAddress: "addr_test1somewhereelse",
                    contributorId: "github:trevorism", payload: payload()))
        }
    }

    @Test
    void aCallerMayStillChooseWhichOfOurOutputsPaysTheFee() {
        def (PlatformPublisher publisher, StubOracleService oracleService) = built()
        PublishRequest request = publishRequest()
        request.fundingUtxos = [new UtxoReference(txHash: "bb".repeat(32), outputIndex: 1)]

        publisher.publish(request)

        assertEquals(1, oracleService.published.fundingUtxos.size())
        assertEquals("bb".repeat(32), oracleService.published.fundingUtxos.first().txHash)
    }

    @Test
    void bootstrapGoesThroughTheSamePath() {
        def (PlatformPublisher publisher, StubOracleService oracleService, RecordingSubmitter submitter) = built()

        SubmittedTransaction result = publisher.bootstrap(new BootstrapRequest(
                network: "preprod", contributorId: "github:trevorism", payload: payload(),
                oracleLovelace: BigInteger.valueOf(2_000_000L)))

        assertEquals("cbf1187aeed94ffd4e04fd35a89e805047cb9e7e127a6e216eb1910c", oracleService.opened.publisherKeyHash)
        assertEquals("addr_test1platformoracle", oracleService.opened.publisherAddress)
        assertEquals(BigInteger.valueOf(2_000_000L), oracleService.opened.oracleLovelace)
        assertEquals("a100d9010281witness", submitter.submitted.witnessHex)
        assertEquals(true, result.accepted)
    }

    @Test
    void bootstrapAlsoRefusesAPublisherWeAreNot() {
        def (PlatformPublisher publisher) = built()

        assertThrows(IllegalArgumentException) {
            publisher.bootstrap(new BootstrapRequest(network: "preprod", publisherKeyHash: SOMEONE_ELSE,
                    contributorId: "github:trevorism", payload: payload()))
        }
    }

    @Test
    void anUnconfiguredDeploymentCannotPublishOnItsOwnBehalf() {
        def (PlatformPublisher publisher) = built(new PublisherSigner(new GoogleSecretManager(), "", ""))

        IllegalStateException thrown = assertThrows(IllegalStateException) {
            publisher.publish(publishRequest())
        }
        assertTrue(thrown.message.contains("holds no publisher key"), thrown.message)
    }

    @Test
    void theSubmittedTransactionIsReportedBackWithItsNetwork() {
        def (PlatformPublisher publisher) = built()

        assertEquals("preprod", publisher.publish(publishRequest()).network)
        assertNotNull(publisher.publish(publishRequest()).transactionId)
    }

    static WorkAttestation work() {
        return new WorkAttestation(network: "preprod", payload: payload(),
                payee: new VerifiedPayee("addr_test1claimant", "https://github.com/trevorism/attest/pull/57#issuecomment-9", 1L),
                evidence: [claim: "https://github.com/trevorism/attest/pull/57#issuecomment-9"],
                oracleUtxo: new UtxoReference(txHash: "aa".repeat(32), outputIndex: 0))
    }

    @Test
    void aWorkFeedIsOpenedAsThisDeploymentsOwnOracleAndSubmitted() {
        def (PlatformPublisher publisher, StubOracleService oracleService, RecordingSubmitter submitter) = built()

        SubmittedTransaction submitted = publisher.bootstrapWork(work())

        assertEquals("txid", submitted.transactionId)
        assertEquals("cbf1187aeed94ffd4e04fd35a89e805047cb9e7e127a6e216eb1910c", oracleService.workOpened.publisherKeyHash)
        assertEquals("addr_test1platformoracle", oracleService.workOpened.publisherAddress)
        assertEquals("addr_test1claimant", oracleService.workOpened.payee.address)
        assertEquals(PREPARED_CBOR, submitter.submitted.preparedCborHex)
        assertEquals("a100d9010281witness", submitter.submitted.witnessHex)
    }

    @Test
    void aWorkUpdateIsSignedAsThisDeploymentsOwnOracleToo() {
        def (PlatformPublisher publisher, StubOracleService oracleService, RecordingSubmitter submitter) = built()

        publisher.publishWork(work())

        assertEquals("cbf1187aeed94ffd4e04fd35a89e805047cb9e7e127a6e216eb1910c", oracleService.workPublished.publisherKeyHash)
        assertEquals("aa".repeat(32), oracleService.workPublished.oracleUtxo.txHash)
        assertEquals(1, oracleService.workPublished.evidence.size())
    }

    @Test
    void aWorkFeedIsRetiredAsThisDeploymentsOwnOracle() {
        def (PlatformPublisher publisher, StubOracleService oracleService, RecordingSubmitter submitter) = built()

        SubmittedTransaction submitted = publisher.retire("preprod", new UtxoReference(txHash: "ee".repeat(32), outputIndex: 0))

        assertEquals("txid", submitted.transactionId)
        assertEquals("cbf1187aeed94ffd4e04fd35a89e805047cb9e7e127a6e216eb1910c", oracleService.retired.publisherKeyHash)
        assertEquals("addr_test1platformoracle", oracleService.retired.publisherAddress)
        assertEquals("ee".repeat(32), oracleService.retired.oracleUtxo.txHash)
        assertEquals("a100d9010281witness", submitter.submitted.witnessHex)
    }
}

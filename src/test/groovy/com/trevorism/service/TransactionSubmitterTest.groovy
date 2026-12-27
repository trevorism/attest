package com.trevorism.service

import com.bloxbean.cardano.client.common.cbor.CborSerializationUtil
import com.bloxbean.cardano.client.common.model.Network
import com.bloxbean.cardano.client.common.model.Networks
import com.bloxbean.cardano.client.transaction.spec.Transaction
import com.bloxbean.cardano.client.transaction.spec.TransactionBody
import com.bloxbean.cardano.client.transaction.spec.TransactionInput
import com.bloxbean.cardano.client.transaction.spec.TransactionOutput
import com.bloxbean.cardano.client.transaction.spec.TransactionWitnessSet
import com.bloxbean.cardano.client.transaction.spec.Value
import com.bloxbean.cardano.client.transaction.spec.VkeyWitness
import com.bloxbean.cardano.client.util.HexUtil
import com.trevorism.contract.OracleContract
import com.trevorism.model.SubmitRequest
import com.trevorism.model.SubmittedTransaction
import org.junit.jupiter.api.Test

import static org.junit.jupiter.api.Assertions.assertEquals
import static org.junit.jupiter.api.Assertions.assertThrows
import static org.junit.jupiter.api.Assertions.assertTrue

class TransactionSubmitterTest {

    static final String PUBLISHER_KEY_HASH = "9493315cd92eb5d8c4304e67b7e16ae36d61d34502694657811a2c8e"
    static final String OTHER_PUBLISHER = "32c728d3861e164cab28cb8f006448139c8f1740ffb8e7aa9e5232dc"
    static final String PUBLISHER_ADDRESS =
            "addr_test1qz2fxv2umyhttkxyxp8x0dlpdt3k6cwng5pxj3jhsydzer3jcu5d8ps7zex2k2xt3uqxgjqnnj83ws8lhrn648jjxtwq2ytjqp"
    static final OracleContract CONTRACT = new OracleContract(PUBLISHER_KEY_HASH)

    static String witnessHex() {
        VkeyWitness vkey = VkeyWitness.builder()
                .vkey(new byte[32])
                .signature((0..<64).collect { 7 as byte } as byte[])
                .build()
        TransactionWitnessSet witnessSet = TransactionWitnessSet.builder().vkeyWitnesses([vkey]).build()
        return HexUtil.encodeHexString(CborSerializationUtil.serialize(witnessSet.serialize()))
    }

    static Transaction transactionPayingTo(String address) {
        return Transaction.builder()
                .body(TransactionBody.builder()
                        .inputs([new TransactionInput("aa".repeat(32), 0)])
                        .outputs([TransactionOutput.builder()
                                          .address(address)
                                          .value(Value.builder().coin(BigInteger.valueOf(2_000_000L)).build())
                                          .build()])
                        .fee(BigInteger.valueOf(200_000L))
                        .build())
                .build()
    }

    static Transaction transactionCarrying(String... scriptHashes) {
        Transaction transaction = transactionPayingTo(PUBLISHER_ADDRESS)
        transaction.witnessSet = TransactionWitnessSet.builder()
                .plutusV3Scripts(scriptHashes.collect { String hash ->
                    hash == CONTRACT.feedPolicyId ? CONTRACT.feedPolicyScript : CONTRACT.oracleScript
                })
                .build()
        return transaction
    }

    static class CapturingSubmitter extends TransactionSubmitter {
        Transaction broadcasted
        boolean accepted = true

        CapturingSubmitter(String configuredPublisher = PUBLISHER_KEY_HASH) {
            super(new OracleService(new UtxoResolver(), new OracleServiceTest.StubRegistry(), configuredPublisher, ValidityWindow.DEFAULT_MAX_OBSERVATION_AGE_MILLIS))
        }

        @Override
        protected SubmittedTransaction broadcast(Network network, String networkName, Transaction assembled) {
            broadcasted = assembled
            return new SubmittedTransaction(accepted ? "txid" : null, networkName, accepted,
                    accepted ? null : "node refused")
        }
    }

    static SubmitRequest request(Transaction prepared, String witness = witnessHex()) {
        return new SubmitRequest(
                network: "preprod",
                preparedCborHex: prepared.serializeToHex(),
                witnessHex: witness)
    }

    @Test
    void anUpdateKeepsItsValidatorWhenThePublisherSignatureIsAttached() {
        CapturingSubmitter submitter = new CapturingSubmitter()

        SubmittedTransaction result = submitter.submit(request(transactionCarrying(CONTRACT.oracleScriptHash)))

        assertTrue(result.accepted)
        assertEquals("txid", result.transactionId)
        assertEquals(1, submitter.broadcasted.witnessSet.vkeyWitnesses.size())
        assertEquals(1, submitter.broadcasted.witnessSet.plutusV3Scripts.size(),
                "attaching a signature must not drop the script that makes the spend legal")
    }

    @Test
    void aMintIsRecognisedByItsPolicyScript() {
        CapturingSubmitter submitter = new CapturingSubmitter()

        assertTrue(submitter.submit(request(transactionCarrying(CONTRACT.feedPolicyId))).accepted)
    }

    @Test
    void aBootstrapIsRecognisedByItsOutputToTheOracle() {
        CapturingSubmitter submitter = new CapturingSubmitter()

        assertTrue(submitter.submit(
                request(transactionPayingTo(CONTRACT.oracleAddress(Networks.preprod())))).accepted)
    }

    @Test
    void anotherPublishersTransactionIsNotRelayedUnderThisPublisher() {
        CapturingSubmitter submitter = new CapturingSubmitter()
        String theirOracle = new OracleContract(OTHER_PUBLISHER).oracleAddress(Networks.preprod())

        IllegalArgumentException thrown = assertThrows(IllegalArgumentException) {
            submitter.submit(request(transactionPayingTo(theirOracle)))
        }
        assertTrue(thrown.message.contains("does not touch"), thrown.message)
    }

    @Test
    void namingThatPublisherInTheRequestMakesItRelayable() {
        CapturingSubmitter submitter = new CapturingSubmitter()
        String theirOracle = new OracleContract(OTHER_PUBLISHER).oracleAddress(Networks.preprod())
        SubmitRequest theirs = request(transactionPayingTo(theirOracle))
        theirs.publisherKeyHash = OTHER_PUBLISHER

        assertTrue(submitter.submit(theirs).accepted)
    }

    @Test
    void aTransactionWithNothingToDoWithTheOracleIsNotRelayed() {
        CapturingSubmitter submitter = new CapturingSubmitter()

        assertThrows(IllegalArgumentException) {
            submitter.submit(request(transactionPayingTo(PUBLISHER_ADDRESS)))
        }
    }

    @Test
    void anUnsignedSubmissionIsRefused() {
        CapturingSubmitter submitter = new CapturingSubmitter()

        IllegalArgumentException thrown = assertThrows(IllegalArgumentException) {
            submitter.submit(request(transactionCarrying(CONTRACT.oracleScriptHash), null))
        }
        assertTrue(thrown.message.contains("sign the prepared CBOR"), thrown.message)
    }

    @Test
    void aWitnessThatIsNotAWitnessSetIsRefused() {
        CapturingSubmitter submitter = new CapturingSubmitter()

        assertThrows(IllegalArgumentException) {
            submitter.submit(request(transactionCarrying(CONTRACT.oracleScriptHash), "d87a80"))
        }
    }

    @Test
    void garbageInPlaceOfAPreparedTransactionIsRefused() {
        CapturingSubmitter submitter = new CapturingSubmitter()

        assertThrows(IllegalArgumentException) {
            submitter.submit(new SubmitRequest(network: "preprod", preparedCborHex: "ffff", witnessHex: witnessHex()))
        }
    }

    @Test
    void aRefusalFromTheNodeComesBackAsAnAnswerRatherThanAnError() {
        CapturingSubmitter submitter = new CapturingSubmitter()
        submitter.accepted = false

        SubmittedTransaction result = submitter.submit(request(transactionCarrying(CONTRACT.oracleScriptHash)))

        assertTrue(!result.accepted)
        assertEquals("node refused", result.message)
    }

    @Test
    void reachingTheNetworkFailingIsAnErrorRatherThanARefusal() {
        TransactionSubmitter submitter = new TransactionSubmitter(
                new OracleService(new UtxoResolver(), new OracleServiceTest.StubRegistry(), PUBLISHER_KEY_HASH, ValidityWindow.DEFAULT_MAX_OBSERVATION_AGE_MILLIS)) {
            @Override
            protected com.bloxbean.cardano.client.backend.api.BackendService backendService(Network network) {
                throw new IllegalStateException("no network in tests")
            }
        }

        IllegalStateException thrown = assertThrows(IllegalStateException) {
            submitter.submit(request(transactionCarrying(CONTRACT.oracleScriptHash)))
        }
        assertTrue(thrown.message.contains("Could not reach the network"), thrown.message)
    }
}

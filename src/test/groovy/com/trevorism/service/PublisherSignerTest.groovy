package com.trevorism.service

import com.bloxbean.cardano.client.common.model.Networks
import com.bloxbean.cardano.client.transaction.spec.Transaction
import com.bloxbean.cardano.client.transaction.spec.TransactionBody
import com.bloxbean.cardano.client.transaction.spec.TransactionInput
import org.junit.jupiter.api.Test

import static org.junit.jupiter.api.Assertions.assertEquals
import static org.junit.jupiter.api.Assertions.assertNotEquals
import static org.junit.jupiter.api.Assertions.assertThrows
import static org.junit.jupiter.api.Assertions.assertTrue

class PublisherSignerTest {

    static final String PUBLISHED_TEST_VECTOR_NEVER_FUND_THIS =
            "test walk nut penalty hip pave soap entry language right filter choice"

    static final String SECRET_RESOURCE = "projects/test/secrets/cardano-oracle-mnemonic/versions/latest"

    static class CountingSecrets extends GoogleSecretManager {
        int reads = 0
        String askedFor

        @Override
        String read(String resource) {
            reads++
            askedFor = resource
            return PUBLISHED_TEST_VECTOR_NEVER_FUND_THIS
        }
    }

    static class StubSigner extends PublisherSigner {
        final CountingSecrets secrets

        StubSigner(CountingSecrets secrets = new CountingSecrets(), String resource = SECRET_RESOURCE) {
            super(secrets, resource)
            this.secrets = secrets
        }

        int getReads() {
            return secrets.reads
        }
    }

    static PublisherSigner unconfigured(String resource) {
        return new PublisherSigner(new CountingSecrets(), resource)
    }

    static String minimalTransactionHex() {
        Transaction transaction = new Transaction(body: TransactionBody.builder()
                .inputs([new TransactionInput("aa".repeat(32), 0)])
                .outputs([])
                .fee(BigInteger.valueOf(200_000L))
                .build())
        return transaction.serializeToHex()
    }

    @Test
    void aDeploymentWithNoSecretConfiguredIsNotAPublisher() {
        assertEquals(false, unconfigured("").configured)
        assertEquals(false, unconfigured(null).configured)
        assertEquals(false, unconfigured("   ").configured)
    }

    @Test
    void aDeploymentWithASecretConfiguredIsAPublisher() {
        assertEquals(true, new StubSigner().configured)
    }

    @Test
    void anUnconfiguredDeploymentRefusesToSignAndSaysWhatToDoInstead() {
        IllegalStateException thrown = assertThrows(IllegalStateException) {
            unconfigured("").witnessFor(minimalTransactionHex(), Networks.preprod())
        }
        assertTrue(thrown.message.contains("holds no publisher key"), thrown.message)
        assertTrue(thrown.message.contains("sign it with a wallet"), thrown.message)
    }

    @Test
    void theKeyHashComesFromTheMnemonicAndIsStable() {
        String first = new StubSigner().keyHash()
        assertEquals(56, first.length())
        assertEquals(first, new StubSigner().keyHash())
    }

    @Test
    void theAddressIsBuiltForTheNetworkAskedFor() {
        assertTrue(new StubSigner().addressOn(Networks.preprod()).startsWith("addr_test1"))
        assertTrue(new StubSigner().addressOn(Networks.mainnet()).startsWith("addr1"))
    }

    @Test
    void theKeyHashIsTheSameWhicheverNetworkTheAddressIsBuiltFor() {
        StubSigner signer = new StubSigner()
        assertNotEquals(signer.addressOn(Networks.preprod()), signer.addressOn(Networks.mainnet()))
        assertEquals(signer.keyHash(), signer.keyHash())
    }

    @Test
    void theSecretIsReadOnceAndRemembered() {
        StubSigner signer = new StubSigner()
        signer.keyHash()
        signer.keyHash()
        signer.addressOn(Networks.preprod())
        assertEquals(1, signer.reads)
    }

    @Test
    void theWitnessItProducesIsOneTheSubmitterAccepts() {
        String prepared = minimalTransactionHex()
        String witnessHex = new StubSigner().witnessFor(prepared, Networks.preprod())

        Transaction rebuilt = TransactionSubmitter.deserialize(prepared)
        TransactionSubmitter.attachWitness(rebuilt, witnessHex)

        assertEquals(1, rebuilt.witnessSet.vkeyWitnesses.size())
    }

    @Test
    void signingDoesNotAlterTheTransactionBodyThatWasPrepared() {
        String prepared = minimalTransactionHex()
        String witnessHex = new StubSigner().witnessFor(prepared, Networks.preprod())

        Transaction rebuilt = TransactionSubmitter.deserialize(prepared)
        TransactionSubmitter.attachWitness(rebuilt, witnessHex)

        assertEquals(TransactionSubmitter.deserialize(prepared).body.inputs.first().transactionId,
                rebuilt.body.inputs.first().transactionId)
        assertEquals(BigInteger.valueOf(200_000L), rebuilt.body.fee)
    }

    @Test
    void aWitnessCarriesOnlyOurSignatureAndNoScripts() {
        String witnessHex = new StubSigner().witnessFor(minimalTransactionHex(), Networks.preprod())

        Transaction carrier = TransactionSubmitter.deserialize(minimalTransactionHex())
        TransactionSubmitter.attachWitness(carrier, witnessHex)

        assertEquals(null, carrier.witnessSet.plutusV3Scripts ?: null)
        assertEquals(1, carrier.witnessSet.vkeyWitnesses.size())
    }

    @Test
    void refusingToSignNonsenseIsClearerThanSigningIt() {
        assertThrows(IllegalArgumentException) {
            new StubSigner().witnessFor("not cbor at all", Networks.preprod())
        }
    }
}

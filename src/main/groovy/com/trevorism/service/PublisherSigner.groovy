package com.trevorism.service

import com.bloxbean.cardano.client.account.Account
import com.bloxbean.cardano.client.address.Address
import com.bloxbean.cardano.client.address.Credential
import com.bloxbean.cardano.client.common.model.Network
import com.bloxbean.cardano.client.transaction.spec.Transaction
import com.bloxbean.cardano.client.transaction.spec.TransactionWitnessSet
import com.bloxbean.cardano.client.util.HexUtil
import com.trevorism.contract.CardanoNetwork
import groovy.transform.TypeChecked
import io.micronaut.context.annotation.Value
import jakarta.inject.Singleton

import co.nstant.in.cbor.CborBuilder
import co.nstant.in.cbor.CborEncoder
import co.nstant.in.cbor.model.DataItem

import java.util.concurrent.ConcurrentHashMap

@Singleton
@TypeChecked
class PublisherSigner {

    static final String NO_TESTNET_KEY = "This deployment holds no publisher key, so it cannot sign on its own " +
            "behalf; set cardano.publisher.secret-resource, or build an unsigned transaction and sign it with a wallet"
    static final String NO_MAINNET_KEY = "This deployment holds no mainnet publisher key, and never signs mainnet " +
            "with the testnet key; set cardano.publisher.mainnet-secret-resource, or build an unsigned transaction " +
            "and sign it with a wallet"
    static final String MAINNET_KEY_IS_THE_TESTNET_KEY = "The mainnet publisher secret holds the testnet mnemonic; " +
            "mainnet needs a mnemonic of its own, so this deployment will not sign mainnet with it"

    private final GoogleSecretManager secrets
    private final String testnetResource
    private final String mainnetResource
    private final Map<String, String> mnemonics = new ConcurrentHashMap<String, String>()

    PublisherSigner(GoogleSecretManager secrets,
                    @Value('${cardano.publisher.secret-resource:}') String testnetResource,
                    @Value('${cardano.publisher.mainnet-secret-resource:}') String mainnetResource) {
        this.secrets = secrets
        this.testnetResource = testnetResource?.trim()
        this.mainnetResource = mainnetResource?.trim()
    }

    boolean isConfiguredFor(Network network) {
        return resourceFor(network) as boolean
    }

    String keyHash(Network network) {
        Credential payment = new Address(accountOn(network).baseAddress())
                .paymentCredential
                .orElseThrow { new IllegalStateException("The publisher key derives an address with no payment credential") }
        return HexUtil.encodeHexString(payment.bytes)
    }

    String addressOn(Network network) {
        return accountOn(network).baseAddress()
    }

    String witnessFor(String preparedCborHex, Network network) {
        Transaction prepared = TransactionSubmitter.deserialize(preparedCborHex)
        Transaction signed = accountOn(network).sign(prepared)
        TransactionWitnessSet produced = signed.witnessSet
        if (!produced?.vkeyWitnesses) {
            throw new IllegalStateException("Signing produced no witness, so the transaction would be rejected unsigned")
        }
        TransactionWitnessSet onlyOurSignature = new TransactionWitnessSet(vkeyWitnesses: produced.vkeyWitnesses)
        return HexUtil.encodeHexString(encode(onlyOurSignature.serialize()))
    }

    private static byte[] encode(DataItem witnessSet) {
        ByteArrayOutputStream encoded = new ByteArrayOutputStream()
        new CborEncoder(encoded).encode(new CborBuilder().add(witnessSet).build())
        return encoded.toByteArray()
    }

    private String resourceFor(Network network) {
        return CardanoNetwork.isMainnet(network) ? mainnetResource : testnetResource
    }

    private Account accountOn(Network network) {
        return new Account(network, mnemonicFor(network))
    }

    private String mnemonicFor(Network network) {
        boolean mainnet = CardanoNetwork.isMainnet(network)
        String resource = resourceFor(network)
        if (!resource) {
            throw new IllegalStateException(mainnet ? NO_MAINNET_KEY : NO_TESTNET_KEY)
        }
        String mnemonic = remembered(resource)
        if (mainnet && testnetResource && sameWords(mnemonic, remembered(testnetResource))) {
            throw new IllegalStateException(MAINNET_KEY_IS_THE_TESTNET_KEY)
        }
        return mnemonic
    }

    private String remembered(String resource) {
        String mnemonic = mnemonics.get(resource)
        if (!mnemonic) {
            mnemonic = secrets.read(resource)
            mnemonics.put(resource, mnemonic)
        }
        return mnemonic
    }

    private static boolean sameWords(String one, String other) {
        return words(one) == words(other)
    }

    private static List<String> words(String mnemonic) {
        return (mnemonic ?: "").trim().toLowerCase().split(/\s+/).toList()
    }
}

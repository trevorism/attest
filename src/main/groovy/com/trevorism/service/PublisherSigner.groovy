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

@Singleton
@TypeChecked
class PublisherSigner {

    private final GoogleSecretManager secrets
    private final String secretResource
    private String cachedMnemonic

    PublisherSigner(GoogleSecretManager secrets, @Value('${cardano.publisher.secret-resource:}') String secretResource) {
        this.secrets = secrets
        this.secretResource = secretResource?.trim()
    }

    boolean isConfigured() {
        return secretResource as boolean
    }

    String keyHash() {
        Credential payment = new Address(accountOn(CardanoNetwork.resolve("preprod")).baseAddress())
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

    private Account accountOn(Network network) {
        return new Account(network, mnemonic())
    }

    private String mnemonic() {
        if (!configured) {
            throw new IllegalStateException("This deployment holds no publisher key, so it cannot sign on its own behalf; " +
                    "set cardano.publisher.secret-resource, or build an unsigned transaction and sign it with a wallet")
        }
        if (!cachedMnemonic) {
            cachedMnemonic = secrets.read(secretResource)
        }
        return cachedMnemonic
    }
}

package com.trevorism.contract

import com.bloxbean.cardano.client.address.Address
import com.bloxbean.cardano.client.api.TransactionEvaluator
import com.bloxbean.cardano.client.api.model.Amount
import com.bloxbean.cardano.client.api.model.EvaluationResult
import com.bloxbean.cardano.client.api.model.Result
import com.bloxbean.cardano.client.api.model.Utxo
import com.bloxbean.cardano.client.backend.api.BackendService
import com.bloxbean.cardano.client.backend.api.DefaultUtxoSupplier
import com.bloxbean.cardano.client.backend.koios.Constants
import com.bloxbean.cardano.client.backend.koios.KoiosBackendService
import com.bloxbean.cardano.client.common.model.Network
import com.bloxbean.cardano.client.common.model.Networks
import com.bloxbean.cardano.client.quicktx.QuickTxBuilder
import com.bloxbean.cardano.client.quicktx.ScriptTx
import com.bloxbean.cardano.client.transaction.spec.Asset
import com.bloxbean.cardano.client.transaction.spec.Transaction
import com.bloxbean.cardano.client.util.HexUtil
import groovy.transform.TypeChecked
import scalus.bloxbean.ScalusTransactionEvaluator
import scalus.cardano.ledger.SlotConfig

import java.nio.charset.StandardCharsets

@TypeChecked
class OracleTransactionBuilder {

    static final int MAX_ASSET_NAME_BYTES = 32
    static final BigInteger DEFAULT_ORACLE_LOVELACE = BigInteger.valueOf(2_000_000L)
    static final long FIRST_SEQUENCE = 1L

    private final OracleContract contract

    OracleTransactionBuilder(OracleContract contract) {
        this.contract = contract
    }

    String prepareFeedBootstrap(String networkName, FeedBootstrapContext context) {
        Network network = resolveNetwork(networkName)
        requirePublisherAddress(context.publisherAddress, network)
        requireFunding(context.fundingUtxos)
        AttestationDatum datum = AttestationDatumCodec.forPayload(context.payload, FIRST_SEQUENCE)
        BigInteger lovelace = context.oracleLovelace ?: DEFAULT_ORACLE_LOVELACE

        ScriptTx scriptTx = new ScriptTx()
                .mintAsset(contract.feedPolicyScript, [feedToken(datum.feedId, BigInteger.ONE)], FeedActionCodec.mintFeed())
                .payToContract(contract.oracleAddress(network),
                        [Amount.lovelace(lovelace), Amount.asset(feedUnit(datum.feedId), BigInteger.ONE)],
                        AttestationDatumCodec.toPlutusData(datum))
        collectFunding(scriptTx, context.fundingUtxos)

        Transaction unsigned = sign(network, scriptTx, context.publisherAddress).build()
        requireValidatorAccepts(unsigned, network, context.fundingUtxos)
        return unsigned.serializeToHex()
    }

    String prepareUpdate(String networkName, OracleUpdateContext context) {
        Network network = resolveNetwork(networkName)
        requirePublisherAddress(context.publisherAddress, network)
        requireFunding(context.fundingUtxos)

        AttestationDatum previous = AttestationDatumCodec.fromUtxo(context.oracleUtxo)
        AttestationDatum next = AttestationDatumCodec.forPayload(context.payload, previous.sequence + 1)
        requireSameFeed(previous, next)
        requireNotMovingBackwards(previous, next)

        ScriptTx scriptTx = new ScriptTx()
                .collectFrom(context.oracleUtxo, OracleRedeemerCodec.update())
                .payToContract(contract.oracleAddress(network),
                        [Amount.lovelace(lovelaceOf(context.oracleUtxo)), Amount.asset(feedUnit(next.feedId), BigInteger.ONE)],
                        AttestationDatumCodec.toPlutusData(next))
                .attachSpendingValidator(contract.oracleScript)
        collectFunding(scriptTx, context.fundingUtxos)

        Transaction unsigned = sign(network, scriptTx, context.publisherAddress)
                .validFrom(context.validFromSlot)
                .validTo(context.validToSlot)
                .build()
        requireValidatorAccepts(unsigned, network, [context.oracleUtxo] + context.fundingUtxos)
        return unsigned.serializeToHex()
    }

    String prepareRetire(String networkName, OracleRetireContext context) {
        Network network = resolveNetwork(networkName)
        requirePublisherAddress(context.publisherAddress, network)
        requireFunding(context.fundingUtxos)

        AttestationDatum retiring = AttestationDatumCodec.fromUtxo(context.oracleUtxo)

        ScriptTx scriptTx = new ScriptTx()
                .collectFrom(context.oracleUtxo, OracleRedeemerCodec.retire())
                .mintAsset(contract.feedPolicyScript,
                        [feedToken(retiring.feedId, BigInteger.ONE.negate())], FeedActionCodec.burnFeed())
                .payToAddress(context.publisherAddress, Amount.lovelace(lovelaceOf(context.oracleUtxo)))
                .attachSpendingValidator(contract.oracleScript)
        collectFunding(scriptTx, context.fundingUtxos)

        Transaction unsigned = sign(network, scriptTx, context.publisherAddress).build()
        requireValidatorAccepts(unsigned, network, [context.oracleUtxo] + context.fundingUtxos)
        return unsigned.serializeToHex()
    }

    private QuickTxBuilder.TxContext sign(Network network, ScriptTx scriptTx, String publisherAddress) {
        return quickTxBuilder(network)
                .compose(scriptTx)
                .feePayer(publisherAddress)
                .collateralPayer(publisherAddress)
                .withRequiredSigners(new Address(publisherAddress))
                .withTxEvaluator(evaluator(network))
    }

    private static void collectFunding(ScriptTx scriptTx, List<Utxo> fundingUtxos) {
        fundingUtxos.each { Utxo funding -> scriptTx.collectFrom(funding) }
    }

    protected void requireValidatorAccepts(Transaction transaction, Network network, List<Utxo> resolved) {
        Result<List<EvaluationResult>> result
        try {
            result = evaluator(network).evaluateTx(transaction.serialize(), resolved.findAll() as Set<Utxo>)
        } catch (Exception e) {
            throw new IllegalStateException("Could not evaluate the transaction against the validator: ${e.message}", e)
        }
        if (!result.isSuccessful()) {
            throw new IllegalStateException(
                    "The validator rejects this transaction, so submitting it would forfeit collateral: ${result.getResponse()}")
        }
    }

    void requirePublisherAddress(String address, Network network) {
        requireMatchingNetwork(address, network)
        String credential = HexUtil.encodeHexString(new Address(address).paymentCredential
                .orElseThrow { new IllegalArgumentException("The publisher address has no payment credential: ${address}") }
                .bytes)
        if (credential != contract.publisherKeyHash) {
            throw new IllegalArgumentException(
                    "This address cannot publish; the oracle is parameterized by ${contract.publisherKeyHash} but the address pays to ${credential}")
        }
    }

    static void requireFunding(List<Utxo> fundingUtxos) {
        if (!fundingUtxos) {
            throw new IllegalArgumentException(
                    "The publisher must supply funding utxos; fees cannot come out of the oracle utxo without starving its min-ada")
        }
    }

    static void requireSameFeed(AttestationDatum previous, AttestationDatum next) {
        if (previous.feedId != next.feedId) {
            throw new IllegalArgumentException(
                    "The attestation is for feed ${next.feedId} but this oracle utxo carries feed ${previous.feedId}")
        }
    }

    static void requireNotMovingBackwards(AttestationDatum previous, AttestationDatum next) {
        if (next.observedAt < previous.observedAt) {
            throw new IllegalArgumentException(
                    "The attestation was observed at ${next.observedAt}, before the ${previous.observedAt} already published")
        }
    }

    static Asset feedToken(String feedId, BigInteger quantity) {
        return new Asset("0x" + HexUtil.encodeHexString(assetNameOf(feedId)), quantity)
    }

    String feedUnit(String feedId) {
        return contract.feedPolicyId + HexUtil.encodeHexString(assetNameOf(feedId))
    }

    static byte[] assetNameOf(String feedId) {
        if (!feedId) {
            throw new IllegalArgumentException("A feed id is required")
        }
        byte[] name = feedId.getBytes(StandardCharsets.UTF_8)
        if (name.length > MAX_ASSET_NAME_BYTES) {
            throw new IllegalArgumentException(
                    "A feed id becomes the token name, so it must be at most ${MAX_ASSET_NAME_BYTES} bytes: ${feedId}")
        }
        return name
    }

    static BigInteger lovelaceOf(Utxo utxo) {
        Amount lovelace = utxo.amount.find { Amount amount -> amount.unit == "lovelace" }
        if (!lovelace) {
            throw new IllegalArgumentException("The oracle utxo holds no lovelace")
        }
        return lovelace.quantity
    }

    static Network resolveNetwork(String networkName) {
        switch (networkName?.toLowerCase()) {
            case "mainnet": return Networks.mainnet()
            case "preview": return Networks.preview()
            case "preprod": return Networks.preprod()
            default: throw new IllegalArgumentException("Unknown Cardano network: ${networkName}")
        }
    }

    static void requireMatchingNetwork(String address, Network network) {
        if (!address) {
            throw new IllegalArgumentException("A publisher address is required")
        }
        boolean mainnet = network.networkId == Networks.mainnet().networkId
        if (mainnet && !address.startsWith("addr1")) {
            throw new IllegalArgumentException("Expected a mainnet address (addr1...) but got: ${address}")
        }
        if (!mainnet && !address.startsWith("addr_test")) {
            throw new IllegalArgumentException("Expected a testnet address (addr_test...) but got: ${address}")
        }
    }

    protected QuickTxBuilder quickTxBuilder(Network network) {
        return new QuickTxBuilder(backendService(network))
    }

    protected TransactionEvaluator evaluator(Network network) {
        BackendService backend = backendService(network)
        return new ScalusTransactionEvaluator(
                slotConfig(network),
                backend.getEpochService().getProtocolParameters().getValue(),
                new DefaultUtxoSupplier(backend.getUtxoService()))
    }

    protected static SlotConfig slotConfig(Network network) {
        if (network.networkId == Networks.mainnet().networkId) {
            return SlotConfig.mainnet()
        }
        return network.protocolMagic == Networks.preview().protocolMagic ? SlotConfig.preview() : SlotConfig.preprod()
    }

    protected BackendService backendService(Network network) {
        return new KoiosBackendService(koiosUrl(network))
    }

    private static String koiosUrl(Network network) {
        if (network.networkId == Networks.mainnet().networkId) {
            return Constants.KOIOS_MAINNET_URL
        }
        return network.protocolMagic == Networks.preview().protocolMagic ? Constants.KOIOS_PREVIEW_URL : Constants.KOIOS_PREPROD_URL
    }
}

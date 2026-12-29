package com.trevorism.contract

import com.bloxbean.cardano.client.address.AddressProvider
import com.bloxbean.cardano.client.address.Credential
import com.bloxbean.cardano.client.api.ProtocolParamsSupplier
import com.bloxbean.cardano.client.api.ScriptSupplier
import com.bloxbean.cardano.client.api.TransactionEvaluator
import com.bloxbean.cardano.client.api.TransactionProcessor
import com.bloxbean.cardano.client.api.UtxoSupplier
import com.bloxbean.cardano.client.api.common.OrderEnum
import com.bloxbean.cardano.client.api.model.Amount
import com.bloxbean.cardano.client.api.model.ProtocolParams
import com.bloxbean.cardano.client.api.model.Result
import com.bloxbean.cardano.client.api.model.Utxo
import com.bloxbean.cardano.client.common.model.Network
import com.bloxbean.cardano.client.common.model.Networks
import com.bloxbean.cardano.client.metadata.MetadataMap
import com.bloxbean.cardano.client.quicktx.QuickTxBuilder
import com.bloxbean.cardano.client.transaction.spec.Transaction
import com.bloxbean.cardano.client.transaction.spec.TransactionOutput
import com.bloxbean.cardano.client.util.HexUtil
import com.fasterxml.jackson.databind.ObjectMapper
import org.junit.jupiter.api.Test
import scalus.bloxbean.ScalusTransactionEvaluator
import scalus.cardano.ledger.SlotConfig

import java.nio.charset.StandardCharsets
import java.time.Instant

import static org.junit.jupiter.api.Assertions.assertArrayEquals
import static org.junit.jupiter.api.Assertions.assertEquals
import static org.junit.jupiter.api.Assertions.assertThrows
import static org.junit.jupiter.api.Assertions.assertTrue

class OracleTransactionEvaluationTest {

    static final String PUBLISHER_KEY_HASH = "9493315cd92eb5d8c4304e67b7e16ae36d61d34502694657811a2c8e"
    static final String PUBLISHER_ADDRESS =
            "addr_test1qz2fxv2umyhttkxyxp8x0dlpdt3k6cwng5pxj3jhsydzer3jcu5d8ps7zex2k2xt3uqxgjqnnj83ws8lhrn648jjxtwq2ytjqp"
    static final String IMPOSTOR_KEY_HASH = "32c728d3861e164cab28cb8f006448139c8f1740ffb8e7aa9e5232dc"
    static final String IMPOSTOR_ADDRESS = AddressProvider.getEntAddress(
            Credential.fromKey(IMPOSTOR_KEY_HASH), Networks.preprod()).toBech32()

    static final String FEED_ID = "testsuite:acceptance"
    static final String SUBJECT = "1f0c2a9b3d4e5f60718293a4b5c6d7e8f9a0b1c2"
    static final long OBSERVED_AT = 1767139200000L
    static final BigInteger ORACLE_LOVELACE = BigInteger.valueOf(2_000_000L)

    static final OracleContract CONTRACT = new OracleContract(PUBLISHER_KEY_HASH)

    static ProtocolParams protocolParams() {
        InputStream stream = OracleTransactionEvaluationTest.classLoader.getResourceAsStream("preprod-protocol-params.json")
        return new ObjectMapper().readValue(stream, ProtocolParams)
    }

    static long slotAt(long posixMillis) {
        return SlotConfig.preprod().instantToSlot(Instant.ofEpochMilli(posixMillis))
    }

    static String oracleAddress() {
        return CONTRACT.oracleAddress(Networks.preprod())
    }

    static String feedUnit(String feedId = FEED_ID) {
        return CONTRACT.feedPolicyId + HexUtil.encodeHexString(feedId.getBytes(StandardCharsets.UTF_8))
    }

    static AttestationPayload payload(long observedAt = OBSERVED_AT, String feedId = FEED_ID) {
        return new AttestationPayload(
                feedId: feedId,
                subjectHex: SUBJECT,
                result: "pass",
                payeeAddress: PUBLISHER_ADDRESS,
                observedAt: observedAt,
                nonceHex: "0102030405060708")
    }

    static Utxo oracleUtxo(long sequence = 1L, long observedAt = OBSERVED_AT) {
        AttestationDatum datum = AttestationDatumCodec.forPayload(payload(observedAt), sequence)
        return Utxo.builder()
                .txHash("aa".repeat(32))
                .outputIndex(0)
                .address(oracleAddress())
                .amount([Amount.lovelace(ORACLE_LOVELACE), Amount.asset(feedUnit(), BigInteger.ONE)])
                .inlineDatum(HexUtil.encodeHexString(AttestationDatumCodec.serialize(datum)))
                .build()
    }

    static Utxo publisherUtxo() {
        return Utxo.builder()
                .txHash("cc".repeat(32))
                .outputIndex(0)
                .address(PUBLISHER_ADDRESS)
                .amount([Amount.lovelace(BigInteger.valueOf(100_000_000L))])
                .build()
    }

    static class EvaluatingBuilder extends OracleTransactionBuilder {
        private final List<Utxo> resolvable

        EvaluatingBuilder(List<Utxo> resolvable) {
            super(CONTRACT)
            this.resolvable = resolvable
        }

        UtxoSupplier supplier() {
            List<Utxo> all = resolvable
            return new UtxoSupplier() {
                @Override
                List<Utxo> getPage(String address, Integer nrOfItems, Integer page, OrderEnum order) {
                    return page == 0 ? all.findAll { it.address == address } : []
                }

                @Override
                Optional<Utxo> getTxOutput(String txHash, int outputIndex) {
                    return Optional.ofNullable(all.find { it.txHash == txHash && it.outputIndex == outputIndex })
                }
            }
        }

        @Override
        protected QuickTxBuilder quickTxBuilder(Network network) {
            ProtocolParams params = protocolParams()
            return new QuickTxBuilder(supplier(),
                    { -> params } as ProtocolParamsSupplier,
                    { String hash -> Optional.empty() } as ScriptSupplier,
                    { byte[] cbor -> Result.success("stub") } as TransactionProcessor)
        }

        @Override
        protected TransactionEvaluator evaluator(Network network) {
            return new ScalusTransactionEvaluator(SlotConfig.preprod(), protocolParams(), supplier())
        }
    }

    static void assertRejectedByValidator(Closure action) {
        IllegalStateException thrown = assertThrows(IllegalStateException, action)
        assertTrue(thrown.message.contains("validator rejects this transaction"),
                "expected a validator rejection but got: ${thrown.message}")
    }

    static TransactionOutput oracleOutputOf(Transaction transaction) {
        return transaction.body.outputs.find { TransactionOutput output -> output.address == oracleAddress() }
    }

    @Test
    void bootstrapMintsTheFeedTokenIntoTheOracleAddress() {
        OracleTransactionBuilder builder = new EvaluatingBuilder([publisherUtxo()])

        String cbor = builder.prepareFeedBootstrap("preprod", new FeedBootstrapContext(
                publisherAddress: PUBLISHER_ADDRESS,
                fundingUtxos: [publisherUtxo()],
                payload: payload()))
        Transaction transaction = Transaction.deserialize(HexUtil.decodeHexString(cbor))

        assertEquals(1, transaction.body.mint.size())
        assertEquals(BigInteger.ONE, transaction.body.mint[0].assets[0].value)
        TransactionOutput oracleOutput = oracleOutputOf(transaction)
        assertTrue(oracleOutput != null, "the feed token must land at the oracle address")
        assertEquals(ORACLE_LOVELACE, oracleOutput.value.coin)
        assertArrayEquals(AttestationDatumCodec.serialize(AttestationDatumCodec.forPayload(payload(), 1L)),
                oracleOutput.inlineDatum.serializeToBytes())
        assertTrue(transaction.witnessSet.redeemers[0].exUnits.mem > BigInteger.ZERO)
    }

    @Test
    void bootstrapRejectsAFeedIdTooLongToBeATokenName() {
        OracleTransactionBuilder builder = new EvaluatingBuilder([publisherUtxo()])

        assertThrows(IllegalArgumentException) {
            builder.prepareFeedBootstrap("preprod", new FeedBootstrapContext(
                    publisherAddress: PUBLISHER_ADDRESS,
                    fundingUtxos: [publisherUtxo()],
                    payload: payload(OBSERVED_AT, "testsuite:" + "x".repeat(32))))
        }
    }

    @Test
    void updatePassesTheValidatorAndReturnsTheTokenWithTheNextSequence() {
        OracleTransactionBuilder builder = new EvaluatingBuilder([oracleUtxo(), publisherUtxo()])

        String cbor = builder.prepareUpdate("preprod", new OracleUpdateContext(
                oracleUtxo: oracleUtxo(),
                publisherAddress: PUBLISHER_ADDRESS,
                fundingUtxos: [publisherUtxo()],
                payload: payload(OBSERVED_AT + 60_000L),
                validFromSlot: slotAt(OBSERVED_AT),
                validToSlot: slotAt(OBSERVED_AT + 120_000L)))
        Transaction transaction = Transaction.deserialize(HexUtil.decodeHexString(cbor))

        TransactionOutput continuing = oracleOutputOf(transaction)
        AttestationDatum next = AttestationDatumCodec.deserialize(continuing.inlineDatum.serializeToBytes())
        assertEquals(2L, next.sequence)
        assertEquals(FEED_ID, next.feedId)
        assertEquals(BigInteger.ONE, continuing.value.multiAssets[0].assets[0].value)
        assertTrue(transaction.witnessSet.redeemers[0].exUnits.mem > BigInteger.ZERO)
    }

    @Test
    void updateRejectsAnAttestationForAnotherFeed() {
        OracleTransactionBuilder builder = new EvaluatingBuilder([oracleUtxo(), publisherUtxo()])

        assertThrows(IllegalArgumentException) {
            builder.prepareUpdate("preprod", new OracleUpdateContext(
                    oracleUtxo: oracleUtxo(),
                    publisherAddress: PUBLISHER_ADDRESS,
                    fundingUtxos: [publisherUtxo()],
                    payload: payload(OBSERVED_AT + 60_000L, "testsuite:other"),
                    validFromSlot: slotAt(OBSERVED_AT),
                    validToSlot: slotAt(OBSERVED_AT + 120_000L)))
        }
    }

    @Test
    void updateRejectsAnObservationOlderThanThePublishedOne() {
        OracleTransactionBuilder builder = new EvaluatingBuilder([oracleUtxo(), publisherUtxo()])

        assertThrows(IllegalArgumentException) {
            builder.prepareUpdate("preprod", new OracleUpdateContext(
                    oracleUtxo: oracleUtxo(),
                    publisherAddress: PUBLISHER_ADDRESS,
                    fundingUtxos: [publisherUtxo()],
                    payload: payload(OBSERVED_AT - 60_000L),
                    validFromSlot: slotAt(OBSERVED_AT),
                    validToSlot: slotAt(OBSERVED_AT + 120_000L)))
        }
    }

    @Test
    void updateFailsWhenTheObservationFallsOutsideTheValidityRange() {
        OracleTransactionBuilder builder = new EvaluatingBuilder([oracleUtxo(), publisherUtxo()])

        assertRejectedByValidator {
            builder.prepareUpdate("preprod", new OracleUpdateContext(
                    oracleUtxo: oracleUtxo(),
                    publisherAddress: PUBLISHER_ADDRESS,
                    fundingUtxos: [publisherUtxo()],
                    payload: payload(OBSERVED_AT + 7_200_000L),
                    validFromSlot: slotAt(OBSERVED_AT),
                    validToSlot: slotAt(OBSERVED_AT + 120_000L)))
        }
    }

    @Test
    void retirePassesTheValidatorAndBurnsTheFeedToken() {
        OracleTransactionBuilder builder = new EvaluatingBuilder([oracleUtxo(), publisherUtxo()])

        String cbor = builder.prepareRetire("preprod", new OracleRetireContext(
                oracleUtxo: oracleUtxo(),
                publisherAddress: PUBLISHER_ADDRESS,
                fundingUtxos: [publisherUtxo()]))
        Transaction transaction = Transaction.deserialize(HexUtil.decodeHexString(cbor))

        assertEquals(BigInteger.ONE.negate(), transaction.body.mint[0].assets[0].value)
        assertTrue(oracleOutputOf(transaction) == null, "nothing may continue at the oracle address after a retire")
        assertEquals(2, transaction.witnessSet.redeemers.size(), "both the spend and the burn must be executed")
    }

    @Test
    void refusesAnAddressThatIsNotThePublisher() {
        OracleTransactionBuilder builder = new EvaluatingBuilder([publisherUtxo()])

        IllegalArgumentException thrown = assertThrows(IllegalArgumentException) {
            builder.prepareFeedBootstrap("preprod", new FeedBootstrapContext(
                    publisherAddress: IMPOSTOR_ADDRESS,
                    fundingUtxos: [publisherUtxo()],
                    payload: payload()))
        }
        assertTrue(thrown.message.contains("cannot publish"), thrown.message)
    }

    @Test
    void requiresFundingUtxos() {
        OracleTransactionBuilder builder = new EvaluatingBuilder([publisherUtxo()])

        assertThrows(IllegalArgumentException) {
            builder.prepareFeedBootstrap("preprod", new FeedBootstrapContext(
                    publisherAddress: PUBLISHER_ADDRESS,
                    fundingUtxos: [],
                    payload: payload()))
        }
    }

    static final String WORK_FEED = "work:917267905328938830"
    static final long THIRTY_DAYS = 30L * 86_400_000L

    static Utxo workOracleUtxo(long observedAt) {
        AttestationDatum datum = AttestationDatumCodec.forPayload(payload(observedAt, WORK_FEED), 1L)
        return Utxo.builder()
                .txHash("bb".repeat(32))
                .outputIndex(0)
                .address(oracleAddress())
                .amount([Amount.lovelace(ORACLE_LOVELACE), Amount.asset(feedUnit(WORK_FEED), BigInteger.ONE)])
                .inlineDatum(HexUtil.encodeHexString(AttestationDatumCodec.serialize(datum)))
                .build()
    }

    @Test
    void aWorkFeedIsMintedUnderItsItemNameWithTheEvidenceBesideThePayload() {
        OracleTransactionBuilder builder = new EvaluatingBuilder([publisherUtxo()])

        String cbor = builder.prepareFeedBootstrap("preprod", new FeedBootstrapContext(
                publisherAddress: PUBLISHER_ADDRESS,
                fundingUtxos: [publisherUtxo()],
                payload: payload(OBSERVED_AT - THIRTY_DAYS, WORK_FEED),
                evidence: [contribution: "https://github.com/trevorism/attest/pull/57",
                           claim       : "https://github.com/trevorism/attest/pull/57#issuecomment-8112962190"]))
        Transaction transaction = Transaction.deserialize(HexUtil.decodeHexString(cbor))

        assertEquals(WORK_FEED, new String(transaction.body.mint[0].assets[0].nameAsBytes, StandardCharsets.UTF_8))
        assertTrue(oracleOutputOf(transaction).value.multiAssets[0].assets[0].value == BigInteger.ONE)
        MetadataMap entry = (MetadataMap) transaction.auxiliaryData.metadata.get(BigInteger.valueOf(AttestationMetadataCodec.LABEL))
        assertTrue(entry.get(AttestationMetadataCodec.EVIDENCE_KEY) instanceof MetadataMap)
        assertTrue(transaction.witnessSet.redeemers[0].exUnits.mem > BigInteger.ZERO)
    }

    @Test
    void aWorkUpdatePassesTheValidatorForAResolutionAMonthOldWhenTheWindowReachesBackToIt() {
        long resolvedAt = OBSERVED_AT - THIRTY_DAYS
        Utxo earlier = workOracleUtxo(resolvedAt - THIRTY_DAYS)
        OracleTransactionBuilder builder = new EvaluatingBuilder([earlier, publisherUtxo()])

        String cbor = builder.prepareUpdate("preprod", new OracleUpdateContext(
                oracleUtxo: earlier,
                publisherAddress: PUBLISHER_ADDRESS,
                fundingUtxos: [publisherUtxo()],
                payload: payload(resolvedAt, WORK_FEED),
                validFromSlot: slotAt(resolvedAt - 60_000L),
                validToSlot: slotAt(OBSERVED_AT + 600_000L),
                evidence: [claim: "https://github.com/trevorism/attest/pull/57#issuecomment-8112962190"]))
        Transaction transaction = Transaction.deserialize(HexUtil.decodeHexString(cbor))

        AttestationDatum next = AttestationDatumCodec.deserialize(oracleOutputOf(transaction).inlineDatum.serializeToBytes())
        assertEquals(WORK_FEED, next.feedId)
        assertEquals(resolvedAt, next.observedAt)
        assertEquals(2L, next.sequence)
        assertTrue(transaction.witnessSet.redeemers[0].exUnits.mem > BigInteger.ZERO)
    }
}

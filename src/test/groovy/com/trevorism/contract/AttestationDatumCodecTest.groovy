package com.trevorism.contract

import com.bloxbean.cardano.client.api.model.Utxo
import com.bloxbean.cardano.client.util.HexUtil
import org.junit.jupiter.api.Test

import static org.junit.jupiter.api.Assertions.assertEquals
import static org.junit.jupiter.api.Assertions.assertThrows

class AttestationDatumCodecTest {

    static final String AIKEN_DATUM_CBOR =
            "D8799F547465737473756974653A616363657074616E6365541F0C2A9B3D4E5F60718293A4B5C6D7E8F9A0B1C2" +
            "58202721CA3192AEA9FC55FB7F0C0EC40E64945626521EF26DB91293DCA95B82D0151B0000019B71B44C0007FF"

    private static AttestationPayload payload() {
        return new AttestationPayload(
                feedId: "testsuite:acceptance",
                subjectHex: "1f0c2a9b3d4e5f60718293a4b5c6d7e8f9a0b1c2",
                result: "pass",
                payeeAddress: AttestationPayloadCodecTest.DELEGATED_ADDRESS,
                observedAt: 1767139200000L,
                nonceHex: "0102030405060708")
    }

    @Test
    void datumSerializationMatchesAiken() {
        AttestationDatum datum = AttestationDatumCodec.forPayload(payload(), 7L)
        String actual = HexUtil.encodeHexString(AttestationDatumCodec.serialize(datum)).toUpperCase()
        assertEquals(AIKEN_DATUM_CBOR, actual)
    }

    @Test
    void forPayloadCarriesTheClaimHash() {
        AttestationDatum datum = AttestationDatumCodec.forPayload(payload(), 7L)
        assertEquals(AttestationPayloadCodecTest.AIKEN_CLAIM_HASH, datum.claimHashHex.toUpperCase())
    }

    @Test
    void deserializeReadsBackWhatAikenWouldHaveWritten() {
        AttestationDatum datum = AttestationDatumCodec.deserialize(HexUtil.decodeHexString(AIKEN_DATUM_CBOR))
        assertEquals("testsuite:acceptance", datum.feedId)
        assertEquals("1f0c2a9b3d4e5f60718293a4b5c6d7e8f9a0b1c2", datum.subjectHex)
        assertEquals(AttestationPayloadCodecTest.AIKEN_CLAIM_HASH, datum.claimHashHex.toUpperCase())
        assertEquals(1767139200000L, datum.observedAt)
        assertEquals(7L, datum.sequence)
    }

    @Test
    void deserializeRefusesSomethingThatIsNotAnAttestationDatum() {
        assertThrows(IllegalArgumentException) {
            AttestationDatumCodec.deserialize(HexUtil.decodeHexString("D87A80"))
        }
    }

    @Test
    void fromUtxoRefusesAUtxoWithoutAnInlineDatum() {
        assertThrows(IllegalArgumentException) {
            AttestationDatumCodec.fromUtxo(Utxo.builder().txHash("aa".repeat(32)).outputIndex(0).build())
        }
    }

    @Test
    void forPayloadCopiesFeedAndSubject() {
        AttestationDatum datum = AttestationDatumCodec.forPayload(payload(), 3L)
        assertEquals("testsuite:acceptance", datum.feedId)
        assertEquals("1f0c2a9b3d4e5f60718293a4b5c6d7e8f9a0b1c2", datum.subjectHex)
        assertEquals(3L, datum.sequence)
    }
}

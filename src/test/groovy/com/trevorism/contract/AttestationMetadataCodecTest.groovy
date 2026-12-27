package com.trevorism.contract

import com.bloxbean.cardano.client.crypto.Blake2bUtil
import com.bloxbean.cardano.client.metadata.Metadata
import com.bloxbean.cardano.client.metadata.MetadataList
import com.bloxbean.cardano.client.metadata.MetadataMap
import com.bloxbean.cardano.client.util.HexUtil
import org.junit.jupiter.api.Test

import static org.junit.jupiter.api.Assertions.assertEquals
import static org.junit.jupiter.api.Assertions.assertThrows
import static org.junit.jupiter.api.Assertions.assertTrue

class AttestationMetadataCodecTest {

    static final String DELEGATED_ADDRESS =
            "addr_test1qz2fxv2umyhttkxyxp8x0dlpdt3k6cwng5pxj3jhsydzer3jcu5d8ps7zex2k2xt3uqxgjqnnj83ws8lhrn648jjxtwq2ytjqp"

    private static AttestationPayload payload() {
        return new AttestationPayload(
                feedId: "testsuite:acceptance",
                subjectHex: "1f0c2a9b3d4e5f60718293a4b5c6d7e8f9a0b1c2",
                result: "pass",
                payeeAddress: DELEGATED_ADDRESS,
                observedAt: 1767139200000L,
                nonceHex: "0102030405060708")
    }

    private static List<byte[]> publishedChunks(Metadata metadata) {
        MetadataMap entry = (MetadataMap) metadata.get(BigInteger.valueOf(AttestationMetadataCodec.LABEL))
        MetadataList chunks = (MetadataList) entry.get(AttestationMetadataCodec.PAYLOAD_KEY)
        return (0..<chunks.size()).collect { int index -> (byte[]) chunks.getValueAt(index) }
    }

    @Test
    void testAPayloadIsRecoverableFromTheMetadataAloneAndHashesToItsClaimHash() {
        byte[] recovered = AttestationMetadataCodec.reassemble(publishedChunks(
                AttestationMetadataCodec.forPayload(payload())))

        assertEquals(AttestationPayloadCodec.claimHash(payload()),
                HexUtil.encodeHexString(Blake2bUtil.blake2bHash256(recovered)))
    }

    @Test
    void testTheRecoveredBytesAreTheVeryBytesThatWereHashed() {
        byte[] recovered = AttestationMetadataCodec.reassemble(publishedChunks(
                AttestationMetadataCodec.forPayload(payload())))

        assertEquals(HexUtil.encodeHexString(AttestationPayloadCodec.serialize(payload())),
                HexUtil.encodeHexString(recovered))
    }

    @Test
    void testAFullLengthPayeeAddressForcesMoreThanOneChunk() {
        List<byte[]> chunks = publishedChunks(AttestationMetadataCodec.forPayload(payload()))

        assertTrue(chunks.size() > 1, "expected a delegated address to overflow one metadata string")
        chunks.each { byte[] chunk ->
            assertTrue(chunk.length <= AttestationMetadataCodec.MAX_CHUNK_BYTES,
                    "a metadata byte string may hold at most ${AttestationMetadataCodec.MAX_CHUNK_BYTES} bytes")
        }
    }

    @Test
    void testEveryChunkButTheLastIsPacked() {
        List<byte[]> chunks = AttestationMetadataCodec.chunksOf(new byte[AttestationMetadataCodec.MAX_CHUNK_BYTES * 2 + 5])

        assertEquals(3, chunks.size())
        assertEquals(AttestationMetadataCodec.MAX_CHUNK_BYTES, chunks[0].length)
        assertEquals(AttestationMetadataCodec.MAX_CHUNK_BYTES, chunks[1].length)
        assertEquals(5, chunks[2].length)
    }

    @Test
    void testAPayloadThatFitsExactlyIsNotGivenAnEmptyTail() {
        List<byte[]> chunks = AttestationMetadataCodec.chunksOf(new byte[AttestationMetadataCodec.MAX_CHUNK_BYTES])

        assertEquals(1, chunks.size())
    }

    @Test
    void testRefusesToPublishNothing() {
        assertThrows(IllegalArgumentException) { AttestationMetadataCodec.chunksOf(new byte[0]) }
    }

    @Test
    void testRefusesToReassembleNothing() {
        assertThrows(IllegalArgumentException) { AttestationMetadataCodec.reassemble([]) }
    }

    @Test
    void testTheLabelIsStableBecauseReadersDependOnIt() {
        assertEquals(20261226L, AttestationMetadataCodec.LABEL)
        assertEquals("p", AttestationMetadataCodec.PAYLOAD_KEY)
    }
}

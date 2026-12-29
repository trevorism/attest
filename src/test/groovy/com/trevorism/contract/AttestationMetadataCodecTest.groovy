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

    private static MetadataMap entryOf(Metadata metadata) {
        return (MetadataMap) metadata.get(BigInteger.valueOf(AttestationMetadataCodec.LABEL))
    }

    private static String rejoined(MetadataList chunks) {
        return (0..<chunks.size()).collect { int index -> (String) chunks.getValueAt(index) }.join("")
    }

    @Test
    void evidenceLinksArePublishedBesideThePayloadWithoutDisturbingIt() {
        String claim = "https://github.com/trevorism/attest/pull/57#issuecomment-8112962190"
        Metadata metadata = AttestationMetadataCodec.forPayload(payload(),
                [contribution: "https://github.com/trevorism/attest/pull/57", claim: claim])

        MetadataMap evidence = (MetadataMap) entryOf(metadata).get(AttestationMetadataCodec.EVIDENCE_KEY)
        assertEquals("https://github.com/trevorism/attest/pull/57",
                rejoined((MetadataList) evidence.get("contribution")))
        assertEquals(claim, rejoined((MetadataList) evidence.get("claim")))
        assertEquals(AttestationPayloadCodec.claimHash(payload()), HexUtil.encodeHexString(Blake2bUtil.blake2bHash256(
                AttestationMetadataCodec.reassemble(publishedChunks(metadata)))))
    }

    @Test
    void withoutEvidenceThereIsNoEvidenceEntry() {
        assertEquals(null, entryOf(AttestationMetadataCodec.forPayload(payload())).get(AttestationMetadataCodec.EVIDENCE_KEY))
    }

    @Test
    void longLinksAreSplitIntoPiecesTheLedgerAccepts() {
        String link = "https://example.com/" + "a".repeat(150)

        List<String> pieces = AttestationMetadataCodec.textChunksOf(link)

        assertEquals(link, pieces.join(""))
        assertTrue(pieces.every { String piece -> piece.getBytes("UTF-8").length <= AttestationMetadataCodec.MAX_CHUNK_BYTES })
        assertEquals(3, pieces.size())
    }

    @Test
    void aCharacterIsNeverSplitAcrossPieces() {
        String link = "\u00e9".repeat(40)

        List<String> pieces = AttestationMetadataCodec.textChunksOf(link)

        assertEquals(link, pieces.join(""))
        assertTrue(pieces.every { String piece -> piece.getBytes("UTF-8").length <= AttestationMetadataCodec.MAX_CHUNK_BYTES })
        assertEquals([32, 8], pieces*.length())
    }
}

package com.trevorism.contract

import com.bloxbean.cardano.client.metadata.Metadata
import com.bloxbean.cardano.client.metadata.MetadataBuilder
import com.bloxbean.cardano.client.metadata.MetadataList
import com.bloxbean.cardano.client.metadata.MetadataMap
import groovy.transform.TypeChecked

@TypeChecked
class AttestationMetadataCodec {

    static final long LABEL = 20261226L
    static final String PAYLOAD_KEY = "p"
    static final int MAX_CHUNK_BYTES = 64

    static Metadata forPayload(AttestationPayload payload) {
        MetadataList chunks = MetadataBuilder.createList()
        chunksOf(AttestationPayloadCodec.serialize(payload)).each { byte[] chunk -> chunks.add(chunk) }
        MetadataMap entry = MetadataBuilder.createMap().put(PAYLOAD_KEY, chunks)
        return MetadataBuilder.createMetadata().put(LABEL, entry)
    }

    static List<byte[]> chunksOf(byte[] serialized) {
        if (!serialized) {
            throw new IllegalArgumentException("An attestation payload serializes to nothing, so there is nothing to publish")
        }
        List<byte[]> chunks = []
        for (int offset = 0; offset < serialized.length; offset += MAX_CHUNK_BYTES) {
            int end = Math.min(offset + MAX_CHUNK_BYTES, serialized.length)
            chunks << Arrays.copyOfRange(serialized, offset, end)
        }
        return chunks
    }

    static byte[] reassemble(List<byte[]> chunks) {
        if (!chunks) {
            throw new IllegalArgumentException("No attestation payload was published in this transaction's metadata")
        }
        ByteArrayOutputStream joined = new ByteArrayOutputStream()
        chunks.each { byte[] chunk -> joined.write(chunk, 0, chunk.length) }
        return joined.toByteArray()
    }
}

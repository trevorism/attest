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
    static final String EVIDENCE_KEY = "evidence"
    static final int MAX_CHUNK_BYTES = 64

    static Metadata forPayload(AttestationPayload payload, Map<String, String> evidence = [:]) {
        MetadataList chunks = MetadataBuilder.createList()
        chunksOf(AttestationPayloadCodec.serialize(payload)).each { byte[] chunk -> chunks.add(chunk) }
        MetadataMap entry = MetadataBuilder.createMap().put(PAYLOAD_KEY, chunks)
        if (evidence) {
            MetadataMap links = MetadataBuilder.createMap()
            evidence.each { String name, String link ->
                MetadataList pieces = MetadataBuilder.createList()
                textChunksOf(link).each { String piece -> pieces.add(piece) }
                links.put(name, pieces)
            }
            entry.put(EVIDENCE_KEY, links)
        }
        return MetadataBuilder.createMetadata().put(LABEL, entry)
    }

    static List<String> textChunksOf(String text) {
        List<String> chunks = []
        StringBuilder current = new StringBuilder()
        int currentBytes = 0
        for (int codePoint : (text ?: "").codePoints().toArray()) {
            String character = new String(Character.toChars(codePoint))
            int size = character.getBytes("UTF-8").length
            if (currentBytes + size > MAX_CHUNK_BYTES) {
                chunks << current.toString()
                current = new StringBuilder()
                currentBytes = 0
            }
            current.append(character)
            currentBytes += size
        }
        if (current.length() > 0) {
            chunks << current.toString()
        }
        return chunks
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

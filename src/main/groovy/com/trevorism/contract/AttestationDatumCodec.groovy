package com.trevorism.contract

import com.bloxbean.cardano.client.plutus.spec.BigIntPlutusData
import com.bloxbean.cardano.client.plutus.spec.BytesPlutusData
import com.bloxbean.cardano.client.plutus.spec.ConstrPlutusData
import com.bloxbean.cardano.client.plutus.spec.PlutusData
import com.bloxbean.cardano.client.util.HexUtil
import groovy.transform.TypeChecked

import java.nio.charset.StandardCharsets

@TypeChecked
class AttestationDatumCodec {

    static PlutusData toPlutusData(AttestationDatum datum) {
        return ConstrPlutusData.of(0,
                BytesPlutusData.of(datum.feedId.getBytes(StandardCharsets.UTF_8)),
                BytesPlutusData.of(HexUtil.decodeHexString(datum.subjectHex)),
                BytesPlutusData.of(HexUtil.decodeHexString(datum.claimHashHex)),
                BigIntPlutusData.of(datum.observedAt),
                BigIntPlutusData.of(datum.sequence))
    }

    static byte[] serialize(AttestationDatum datum) {
        return toPlutusData(datum).serializeToBytes()
    }

    static AttestationDatum forPayload(AttestationPayload payload, long sequence) {
        return new AttestationDatum(
                feedId: payload.feedId,
                subjectHex: payload.subjectHex,
                claimHashHex: AttestationPayloadCodec.claimHash(payload),
                observedAt: payload.observedAt,
                sequence: sequence)
    }
}

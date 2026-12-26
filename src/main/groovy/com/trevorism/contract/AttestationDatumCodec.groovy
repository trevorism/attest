package com.trevorism.contract

import com.bloxbean.cardano.client.api.model.Utxo
import com.bloxbean.cardano.client.plutus.spec.BigIntPlutusData
import com.bloxbean.cardano.client.plutus.spec.BytesPlutusData
import com.bloxbean.cardano.client.plutus.spec.ConstrPlutusData
import com.bloxbean.cardano.client.plutus.spec.ListPlutusData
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

    static AttestationDatum deserialize(byte[] cbor) {
        PlutusData data = PlutusData.deserialize(cbor)
        if (!(data instanceof ConstrPlutusData) || ((ConstrPlutusData) data).alternative != 0) {
            throw new IllegalArgumentException("Not an attestation datum: ${HexUtil.encodeHexString(cbor)}")
        }
        ListPlutusData fields = ((ConstrPlutusData) data).data
        if (fields.plutusDataList.size() != 5) {
            throw new IllegalArgumentException("An attestation datum has five fields, found ${fields.plutusDataList.size()}")
        }
        return new AttestationDatum(
                feedId: new String(bytesAt(fields, 0), StandardCharsets.UTF_8),
                subjectHex: HexUtil.encodeHexString(bytesAt(fields, 1)),
                claimHashHex: HexUtil.encodeHexString(bytesAt(fields, 2)),
                observedAt: integerAt(fields, 3),
                sequence: integerAt(fields, 4))
    }

    static AttestationDatum fromUtxo(Utxo utxo) {
        if (!utxo?.inlineDatum) {
            throw new IllegalArgumentException("The oracle utxo carries no inline datum, so its feed cannot be identified")
        }
        return deserialize(HexUtil.decodeHexString(utxo.inlineDatum))
    }

    private static byte[] bytesAt(ListPlutusData fields, int index) {
        PlutusData field = fields.plutusDataList[index]
        if (!(field instanceof BytesPlutusData)) {
            throw new IllegalArgumentException("Attestation datum field ${index} is not a byte string")
        }
        return ((BytesPlutusData) field).value
    }

    private static long integerAt(ListPlutusData fields, int index) {
        PlutusData field = fields.plutusDataList[index]
        if (!(field instanceof BigIntPlutusData)) {
            throw new IllegalArgumentException("Attestation datum field ${index} is not an integer")
        }
        return ((BigIntPlutusData) field).value.longValueExact()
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

package com.trevorism.contract

import com.bloxbean.cardano.client.plutus.spec.ConstrPlutusData
import com.bloxbean.cardano.client.plutus.spec.PlutusData
import groovy.transform.TypeChecked

@TypeChecked
class OracleRedeemerCodec {

    private static final int UPDATE = 0
    private static final int RETIRE = 1

    static PlutusData update() {
        return ConstrPlutusData.of(UPDATE)
    }

    static PlutusData retire() {
        return ConstrPlutusData.of(RETIRE)
    }
}

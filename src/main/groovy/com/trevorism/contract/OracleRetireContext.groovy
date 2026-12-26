package com.trevorism.contract

import com.bloxbean.cardano.client.api.model.Utxo
import groovy.transform.TypeChecked

@TypeChecked
class OracleRetireContext {

    Utxo oracleUtxo
    String publisherAddress
    List<Utxo> fundingUtxos
}

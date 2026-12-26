package com.trevorism.contract

import com.bloxbean.cardano.client.api.model.Utxo
import groovy.transform.TypeChecked

@TypeChecked
class OracleUpdateContext {

    Utxo oracleUtxo
    String publisherAddress
    List<Utxo> fundingUtxos
    AttestationPayload payload
    long validFromSlot
    long validToSlot
}

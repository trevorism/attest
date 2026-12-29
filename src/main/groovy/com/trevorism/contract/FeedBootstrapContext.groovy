package com.trevorism.contract

import com.bloxbean.cardano.client.api.model.Utxo
import groovy.transform.TypeChecked

@TypeChecked
class FeedBootstrapContext {

    String publisherAddress
    List<Utxo> fundingUtxos
    AttestationPayload payload
    Map<String, String> evidence = [:]
    BigInteger oracleLovelace
}

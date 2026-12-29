package com.trevorism.service

import com.trevorism.contract.AttestationPayload
import com.trevorism.model.UtxoReference
import groovy.transform.TypeChecked

@TypeChecked
class WorkAttestation {

    String network
    String publisherKeyHash
    String publisherAddress
    AttestationPayload payload
    VerifiedPayee payee
    Map<String, String> evidence = [:]
    UtxoReference oracleUtxo

    WorkAttestation signedAs(String keyHash, String address) {
        return new WorkAttestation(network: network, publisherKeyHash: keyHash, publisherAddress: address,
                payload: payload, payee: payee, evidence: evidence, oracleUtxo: oracleUtxo)
    }
}

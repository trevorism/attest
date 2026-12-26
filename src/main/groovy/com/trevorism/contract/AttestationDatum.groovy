package com.trevorism.contract

import groovy.transform.TypeChecked

@TypeChecked
class AttestationDatum {

    String feedId
    String subjectHex
    String claimHashHex
    long observedAt
    long sequence
}

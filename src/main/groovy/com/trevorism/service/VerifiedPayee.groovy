package com.trevorism.service

import groovy.transform.TypeChecked

@TypeChecked
class VerifiedPayee {

    final String address
    final String commentUrl
    final long claimedAt

    VerifiedPayee(String address, String commentUrl, long claimedAt) {
        this.address = address
        this.commentUrl = commentUrl
        this.claimedAt = claimedAt
    }
}

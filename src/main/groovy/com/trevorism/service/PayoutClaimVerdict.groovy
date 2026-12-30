package com.trevorism.service

import groovy.transform.TypeChecked

@TypeChecked
class PayoutClaimVerdict {

    final VerifiedPayee payee
    final List<String> rejections

    PayoutClaimVerdict(VerifiedPayee payee, List<String> rejections) {
        this.payee = payee
        this.rejections = rejections.asImmutable()
    }

    boolean isClaimed() {
        return payee != null
    }

    String getSummary() {
        if (payee) {
            return "the payout goes to ${payee.address}, as claimed in ${payee.commentUrl}".toString()
        }
        if (!rejections) {
            return "nobody has posted a payout line on the contribution yet, such as '${PayoutClaim.EXAMPLE}'".toString()
        }
        return "no payout claim on the contribution qualifies: ${rejections.join('; ')}".toString()
    }
}

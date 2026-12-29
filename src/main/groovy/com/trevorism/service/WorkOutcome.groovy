package com.trevorism.service

import com.trevorism.model.SubmittedTransaction
import groovy.transform.TypeChecked

@TypeChecked
class WorkOutcome {

    final SubmittedTransaction published
    final String declined

    private WorkOutcome(SubmittedTransaction published, String declined) {
        this.published = published
        this.declined = declined
    }

    static WorkOutcome publishedBy(SubmittedTransaction transaction) {
        return new WorkOutcome(transaction, null)
    }

    static WorkOutcome declinedBecause(String reason) {
        return new WorkOutcome(null, reason)
    }
}

package com.trevorism.service

import com.trevorism.model.WorkResolution
import groovy.transform.TypeChecked

@TypeChecked
class WorkObservation {

    String itemId
    String feedId
    String subjectHex
    WorkResolution resolution
    PayoutClaimVerdict verdict

    boolean isOnDocket() {
        return resolution != null
    }

    boolean isResolved() {
        return resolution?.resolved && resolution.resolvedAt != null && resolution.contribution != null
    }

    long getResolvedAt() {
        return resolution?.resolvedAt ?: 0L
    }

    String getRef() {
        return resolution?.ref ?: "work item ${itemId}".toString()
    }
}

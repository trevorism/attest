package com.trevorism.service

import com.trevorism.http.util.HttpResponseBodyException
import groovy.transform.TypeChecked

@TypeChecked
class HttpRefusal {

    private static final int MAX_CAUSE_DEPTH = 10

    static HttpResponseBodyException foundIn(Throwable thrown) {
        Throwable candidate = thrown
        for (int depth = 0; candidate && depth < MAX_CAUSE_DEPTH; depth++) {
            if (candidate instanceof HttpResponseBodyException) {
                return (HttpResponseBodyException) candidate
            }
            candidate = candidate.cause === candidate ? null : candidate.cause
        }
        return null
    }
}

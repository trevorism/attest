package com.trevorism.service

import com.bloxbean.cardano.client.util.HexUtil
import com.trevorism.model.OpenBounty
import com.trevorism.model.WorkResolution
import groovy.transform.TypeChecked
import jakarta.inject.Singleton

import java.nio.charset.StandardCharsets
import java.util.regex.Pattern

@Singleton
@TypeChecked
class WorkObserver {

    static final String FEED_PREFIX = "work:"
    static final String RESOLVED = "resolved"

    private static final Pattern ITEM_ID = ~/^[1-9][0-9]{0,18}$/

    private final DocketClient docket
    private final PayoutClaimVerifier verifier

    WorkObserver(DocketClient docket, PayoutClaimVerifier verifier) {
        this.docket = docket
        this.verifier = verifier
    }

    static boolean isWorkFeed(String feedName) {
        return feedName?.startsWith(FEED_PREFIX)
    }

    static String subjectHexOf(String itemId) {
        return HexUtil.encodeHexString(itemId.getBytes(StandardCharsets.UTF_8))
    }

    static String itemIdIn(OpenBounty bounty) {
        if (!isWorkFeed(bounty.feedName)) {
            return null
        }
        String itemId = bounty.feedName.substring(FEED_PREFIX.length())
        if (!(itemId ==~ ITEM_ID)) {
            return null
        }
        return subjectHexOf(itemId).equalsIgnoreCase(bounty.subjectHex ?: "") ? itemId : null
    }

    WorkObservation observe(String itemId, String networkName) {
        WorkResolution resolution = docket.resolutionOf(itemId)
        if (resolution != null && resolution.itemId != itemId) {
            throw new IllegalStateException("docket was asked about work item ${itemId} and answered about " +
                    "${resolution.itemId}, so its answer cannot be attested")
        }
        WorkObservation observation = new WorkObservation(itemId: itemId, feedId: FEED_PREFIX + itemId,
                subjectHex: subjectHexOf(itemId), resolution: resolution)
        if (observation.resolved) {
            observation.verdict = verifier.verify(resolution.contribution, networkName)
        }
        return observation
    }
}

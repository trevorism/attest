package com.trevorism.service

import com.bloxbean.cardano.client.util.HexUtil
import com.trevorism.model.LiveFeed
import com.trevorism.model.OpenBounty
import com.trevorism.model.SuiteObservation
import groovy.transform.TypeChecked

import java.nio.charset.StandardCharsets
import java.time.Duration
import java.time.Instant

@TypeChecked
class AttestationDemand {

    static List<OpenBounty> mostValuableFirst(List<OpenBounty> bounties) {
        return bounties.sort(false) { OpenBounty bounty -> -(bounty.lovelace ?: BigInteger.ZERO) }
    }

    static boolean trustsOurFeeds(OpenBounty bounty, String feedPolicyId) {
        return bounty.feedPolicyId && bounty.feedPolicyId == feedPolicyId
    }

    static boolean claimable(OpenBounty bounty, LiveFeed current, String feedPolicyId, long nowMillis,
                             BigInteger minLovelace) {
        return bounty.utxo != null &&
                trustsOurFeeds(bounty, feedPolicyId) &&
                !bounty.expired && nowMillis < bounty.deadline &&
                (bounty.lovelace ?: BigInteger.ZERO) >= minLovelace &&
                current != null && current.observedAt >= bounty.openedAt
    }

    static String suiteIdIn(String subjectHex) {
        if (!subjectHex) {
            return null
        }
        try {
            String decoded = new String(HexUtil.decodeHexString(subjectHex), StandardCharsets.UTF_8)
            return TestSuiteObserver.requireUsableId(decoded)
        } catch (Exception ignored) {
            return null
        }
    }

    static String workDeclineReasonBesidesClaim(OpenBounty bounty, WorkObservation observation, LiveFeed current,
                                                long nowMillis, BigInteger minLovelace) {
        String bountyName = "${bounty.feedName} / ${bounty.subjectHex}"
        if (bounty.expired || nowMillis >= bounty.deadline) {
            return "${bountyName} expired at ${Instant.ofEpochMilli(bounty.deadline)}, so no attestation can pay it"
        }
        if ((bounty.lovelace ?: BigInteger.ZERO) < minLovelace) {
            return "${bountyName} holds ${bounty.lovelace} lovelace, under the ${minLovelace} this oracle will " +
                    "spend a transaction fee to settle"
        }
        if (bounty.required != WorkObserver.RESOLVED) {
            return "${bountyName} pays on '${bounty.required}', and a work item is only ever attested " +
                    "'${WorkObserver.RESOLVED}'"
        }
        if (!observation.onDocket) {
            return "${bountyName} is about work item ${observation.itemId}, which is not on the docket"
        }
        if (!observation.resolved) {
            return "${bountyName} waits on ${observation.ref}, which has not resolved: " +
                    "${observation.resolution.unresolvedBecause}"
        }
        if (observation.resolvedAt < bounty.openedAt) {
            return "${bountyName} opened at ${Instant.ofEpochMilli(bounty.openedAt)}, after ${observation.ref} " +
                    "resolved at ${Instant.ofEpochMilli(observation.resolvedAt)}, so it can never pay"
        }
        if (current != null && current.observedAt >= observation.resolvedAt) {
            return "${bountyName} is already attested: the feed carries the resolution of " +
                    "${Instant.ofEpochMilli(current.observedAt)}"
        }
        return null
    }

    static String claimDeclineReason(OpenBounty bounty, WorkObservation observation) {
        if (observation.verdict?.claimed) {
            return null
        }
        return "${bounty.feedName} / ${bounty.subjectHex} waits on a payout claim: ${observation.ref} was resolved by " +
                "${observation.resolution.contribution.ref}, but ${observation.verdict?.summary}"
    }

    static String declineReason(OpenBounty bounty, SuiteObservation observation, LiveFeed current,
                                long nowMillis, BigInteger minLovelace, long minIntervalMillis) {
        String bountyName = "${bounty.feedName} / ${bounty.subjectHex}"
        if (bounty.expired || nowMillis >= bounty.deadline) {
            return "${bountyName} expired at ${Instant.ofEpochMilli(bounty.deadline)}, so no attestation can pay it"
        }
        if ((bounty.lovelace ?: BigInteger.ZERO) < minLovelace) {
            return "${bountyName} holds ${bounty.lovelace} lovelace, under the ${minLovelace} this oracle will " +
                    "spend a transaction fee to settle"
        }
        if (bounty.subjectHex != observation.subjectHex) {
            return "${bountyName} is about something this feed does not observe"
        }
        if (bounty.required != observation.result) {
            return "${bountyName} pays on '${bounty.required}' and the suite last came back '${observation.result}', " +
                    "so publishing would settle nothing"
        }
        if (observation.observedAt < bounty.openedAt) {
            return "${bountyName} opened at ${Instant.ofEpochMilli(bounty.openedAt)} and only a run since then can " +
                    "settle it; the suite last ran at ${Instant.ofEpochMilli(observation.observedAt)}"
        }
        if (observation.observedAt <= current.observedAt) {
            return "${bountyName} is already as satisfied as this oracle can make it; the suite has not run since " +
                    "${Instant.ofEpochMilli(current.observedAt)}, and republishing the same run does not make it newer"
        }
        if (observation.observedAt - current.observedAt < minIntervalMillis) {
            return "${bountyName} would be served by a run only " +
                    "${Duration.ofMillis(observation.observedAt - current.observedAt)} newer than the one on chain, " +
                    "and this oracle publishes a feed at most once every ${Duration.ofMillis(minIntervalMillis)}"
        }
        return null
    }
}

package com.trevorism.service

import com.trevorism.model.LiveFeed
import com.trevorism.model.OpenBounty
import org.junit.jupiter.api.Test

import static com.trevorism.service.WorkBountiesTest.MIN_LOVELACE
import static com.trevorism.service.WorkBountiesTest.NOW
import static com.trevorism.service.WorkBountiesTest.RESOLVED_AT
import static com.trevorism.service.WorkBountiesTest.bounty
import static com.trevorism.service.WorkBountiesTest.claimed
import static com.trevorism.service.WorkBountiesTest.feedObservedAt
import static org.junit.jupiter.api.Assertions.assertNull
import static org.junit.jupiter.api.Assertions.assertTrue

class WorkDemandTest {

    static String reasonFor(OpenBounty bounty = bounty(), WorkObservation observation = claimed(), LiveFeed current = null) {
        return AttestationDemand.workDeclineReasonBesidesClaim(bounty, observation, current, NOW, MIN_LOVELACE) ?:
                AttestationDemand.claimDeclineReason(bounty, observation)
    }

    static void assertDeclinedBecause(String expected, String reason) {
        assertTrue(reason?.contains(expected), "expected '${expected}' in: ${reason}")
    }

    @Test
    void aClaimedResolutionSinceTheBountyOpenedIsWorthPublishing() {
        assertNull(reasonFor())
    }

    @Test
    void aResolutionAtTheVeryMomentTheBountyOpenedStillCounts() {
        assertNull(reasonFor(bounty(openedAt: RESOLVED_AT)))
    }

    @Test
    void anExpiredBountyIsNotWorthAFee() {
        assertDeclinedBecause("expired", reasonFor(bounty(expired: true)))
        assertDeclinedBecause("expired", reasonFor(bounty(deadline: NOW)))
    }

    @Test
    void aBountyTooSmallToSettleIsDeclined() {
        assertDeclinedBecause("under the", reasonFor(bounty(lovelace: 1_000_000G)))
    }

    @Test
    void aBountyThatPaysOnAnythingButResolvedCanNeverBeSettledByWork() {
        assertDeclinedBecause("only ever attested 'resolved'", reasonFor(bounty(required: "pass")))
    }

    @Test
    void anItemThatIsNotOnTheDocketIsDeclined() {
        assertDeclinedBecause("not on the docket", reasonFor(bounty(), claimed(resolution: null, verdict: null)))
    }

    @Test
    void anUnresolvedItemIsDeclinedWithDocketsReason() {
        WorkObservation open = claimed(verdict: null)
        open.resolution.resolved = false
        open.resolution.resolvedAt = null
        open.resolution.unresolvedBecause = "the issue is still open"

        assertDeclinedBecause("has not resolved: the issue is still open", reasonFor(bounty(), open))
    }

    @Test
    void aResolutionFromBeforeTheBountyOpenedCanNeverPay() {
        assertDeclinedBecause("so it can never pay", reasonFor(bounty(openedAt: RESOLVED_AT + 1L)))
    }

    @Test
    void aFeedThatAlreadyCarriesThisResolutionNeedsNoNewAttestation() {
        assertDeclinedBecause("already attested", reasonFor(bounty(), claimed(), feedObservedAt(RESOLVED_AT)))
    }

    @Test
    void aFeedCarryingAnOlderResolutionIsPublishedOver() {
        assertNull(reasonFor(bounty(), claimed(), feedObservedAt(RESOLVED_AT - 1L)))
    }

    @Test
    void aResolutionWithoutAQualifyingClaimWaitsAndSaysWhy() {
        WorkObservation unclaimed = claimed(verdict: new PayoutClaimVerdict(null,
                ["https://github.com/trevorism/attest/pull/57#issuecomment-3 is refused because it has been edited"]))

        String reason = reasonFor(bounty(), unclaimed)

        assertDeclinedBecause("waits on a payout claim", reason)
        assertDeclinedBecause("resolved by github:trevorism/attest/pull/57", reason)
        assertDeclinedBecause("it has been edited", reason)
    }
}

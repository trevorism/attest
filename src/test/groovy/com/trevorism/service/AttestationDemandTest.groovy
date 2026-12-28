package com.trevorism.service

import com.trevorism.model.LiveFeed
import com.trevorism.model.OpenBounty
import com.trevorism.model.SuiteObservation
import com.trevorism.model.UtxoReference
import org.junit.jupiter.api.Test

import static org.junit.jupiter.api.Assertions.assertEquals
import static org.junit.jupiter.api.Assertions.assertNull
import static org.junit.jupiter.api.Assertions.assertTrue
import static org.junit.jupiter.api.Assertions.assertFalse

class AttestationDemandTest {

    static final String SUITE_ID = "6591643121614848"
    static final String FEED_ID = "testsuite:attest:cucumber"
    static final String OUR_POLICY = "1dc1eb0482c15bc3bc6b120fa00f9d47953e1cce4482a50c14c74a8f"
    static final String SOMEONE_ELSES_POLICY = "78d168b729df3ef1d3151cf9ac534e8c5ac9e4cbfc11e9d3d131e0af"
    static final long NOW = 1798500000000L
    static final long OBSERVED_AT = NOW - 60_000L
    static final long ON_CHAIN_AT = OBSERVED_AT - 7_200_000L
    static final BigInteger MIN_LOVELACE = BigInteger.valueOf(5_000_000L)
    static final long MIN_INTERVAL = 3_600_000L

    static OpenBounty bounty(Map overrides = [:]) {
        OpenBounty answer = new OpenBounty(
                feedPolicyId: OUR_POLICY,
                feedName: FEED_ID,
                subjectHex: TestSuiteObserver.subjectHexOf(SUITE_ID),
                required: "pass",
                lovelace: BigInteger.valueOf(5_000_000L),
                deadline: NOW + 3_600_000L,
                openedAt: OBSERVED_AT - 1_800_000L,
                expired: false)
        overrides.each { Object field, Object value -> answer[(String) field] = value }
        return answer
    }

    static SuiteObservation observation(Map overrides = [:]) {
        SuiteObservation answer = new SuiteObservation(suiteId: SUITE_ID, suiteName: "acceptance_attest",
                feedId: FEED_ID, subjectHex: TestSuiteObserver.subjectHexOf(SUITE_ID), result: "pass",
                observedAt: OBSERVED_AT)
        overrides.each { Object field, Object value -> answer[(String) field] = value }
        return answer
    }

    static LiveFeed onChain(long observedAt = ON_CHAIN_AT) {
        return new LiveFeed(feedName: FEED_ID, feedPolicyId: OUR_POLICY,
                utxo: new UtxoReference(txHash: "11".repeat(32), outputIndex: 0), sequence: 2,
                subjectHex: TestSuiteObserver.subjectHexOf(SUITE_ID), observedAt: observedAt)
    }

    static String reasonFor(OpenBounty bounty, SuiteObservation observation = observation(),
                            LiveFeed current = onChain()) {
        return AttestationDemand.declineReason(bounty, observation, current, NOW, MIN_LOVELACE, MIN_INTERVAL)
    }

    @Test
    void aFundedUnexpiredBountyOnAStaleFeedIsWorthPayingAFeeFor() {
        assertNull(reasonFor(bounty()))
    }

    @Test
    void anExpiredBountyCanNoLongerBePaidBySpendingAnything() {
        assertTrue(reasonFor(bounty(expired: true)).contains("expired"))
    }

    @Test
    void aDeadlineInThePastCountsEvenWhenEscrowHasNotMarkedItExpiredYet() {
        assertTrue(reasonFor(bounty(deadline: NOW - 1L)).contains("expired"))
    }

    @Test
    void aBountyWorthLessThanTheFloorIsNotWorthTheTransactionFee() {
        String reason = reasonFor(bounty(lovelace: BigInteger.valueOf(1_000_000L)))

        assertTrue(reason.contains("1000000"), reason)
        assertTrue(reason.contains("5000000"), reason)
    }

    @Test
    void aBountyExactlyAtTheFloorIsServed() {
        assertNull(reasonFor(bounty(lovelace: MIN_LOVELACE)))
    }

    @Test
    void aBountyAboutAnotherSubjectIsNotSettledByThisObservation() {
        String reason = reasonFor(bounty(subjectHex: TestSuiteObserver.subjectHexOf("4854060146491392")))

        assertTrue(reason.contains("does not observe"), reason)
    }

    @Test
    void aBountyThatPaysOnPassIsNotServedByAFailingSuite() {
        String reason = reasonFor(bounty(), observation(result: "fail"))

        assertTrue(reason.contains("settle nothing"), reason)
    }

    @Test
    void aSuiteThatHasNotRunSinceTheBountyOpenedHasNothingToOfferItSoNoFeeIsSpent() {
        String reason = reasonFor(bounty(openedAt: OBSERVED_AT + 1L))

        assertTrue(reason.contains("only a run since then can settle it"), reason)
    }

    @Test
    void aRunMadeTheMomentTheBountyOpenedCanSettleIt() {
        assertNull(reasonFor(bounty(openedAt: OBSERVED_AT)))
    }

    @Test
    void aBountyOpenedBeforeTheRunIsNotRefusedJustBecauseTheChainIsOlderStill() {
        assertNull(reasonFor(bounty(openedAt: ON_CHAIN_AT - 1L)))
    }

    @Test
    void thereIsNothingToPublishWhenTheSuiteHasNotRunSinceTheLastAttestation() {
        String reason = reasonFor(bounty(), observation(), onChain(OBSERVED_AT))

        assertTrue(reason.contains("has not run since"), reason)
    }

    @Test
    void anObservationOlderThanTheChainIsNeverPublished() {
        assertTrue(reasonFor(bounty(), observation(), onChain(OBSERVED_AT + 1L)).contains("has not run since"))
    }

    @Test
    void aRunOnlySlightlyNewerThanTheChainIsHeldBackByTheIntervalFloor() {
        String reason = reasonFor(bounty(), observation(), onChain(OBSERVED_AT - 60_000L))

        assertTrue(reason.contains("at most once every"), reason)
    }

    @Test
    void aRunExactlyAnIntervalNewerThanTheChainIsPublished() {
        assertNull(reasonFor(bounty(), observation(), onChain(OBSERVED_AT - MIN_INTERVAL)))
    }

    static OpenBounty claimableBounty(Map overrides = [:]) {
        OpenBounty answer = bounty(overrides)
        if (!overrides.containsKey("utxo")) {
            answer.utxo = new UtxoReference(txHash: "aa".repeat(32), outputIndex: 0)
        }
        return answer
    }

    static boolean claimable(OpenBounty bounty, LiveFeed current = onChain(OBSERVED_AT)) {
        return AttestationDemand.claimable(bounty, current, OUR_POLICY, NOW, MIN_LOVELACE)
    }

    @Test
    void aBountyWhoseFeedWasAttestedSinceItOpenedIsClaimable() {
        assertTrue(claimable(claimableBounty()))
    }

    @Test
    void anAttestationMadeTheMomentTheBountyOpenedIsEnough() {
        assertTrue(claimable(claimableBounty(openedAt: OBSERVED_AT)))
    }

    @Test
    void anAttestationOlderThanTheBountyCannotSettleIt() {
        assertFalse(claimable(claimableBounty(openedAt: OBSERVED_AT + 1L)))
    }

    @Test
    void aBountyThatCannotBeFoundOnChainCannotBeClaimed() {
        assertFalse(claimable(claimableBounty(utxo: null)))
    }

    @Test
    void anExpiredBountyCannotBeClaimedEvenBeforeEscrowMarksIt() {
        assertFalse(claimable(claimableBounty(expired: true)))
        assertFalse(claimable(claimableBounty(deadline: NOW)))
    }

    @Test
    void aBountyUnderTheFloorIsNotWorthTheClaimFee() {
        assertFalse(claimable(claimableBounty(lovelace: MIN_LOVELACE - BigInteger.ONE)))
    }

    @Test
    void aBountyTrustingAnotherPublisherIsNotOursToClaim() {
        assertFalse(claimable(claimableBounty(feedPolicyId: SOMEONE_ELSES_POLICY)))
    }

    @Test
    void aBountyOnAFeedThisPublisherNeverOpenedCannotBeClaimed() {
        assertFalse(claimable(claimableBounty(), null))
    }

    @Test
    void bountiesTrustingAnotherPublishersTokensAreNotOurs() {
        assertFalse(AttestationDemand.trustsOurFeeds(bounty(feedPolicyId: SOMEONE_ELSES_POLICY), OUR_POLICY))
        assertFalse(AttestationDemand.trustsOurFeeds(bounty(feedPolicyId: null), OUR_POLICY))
        assertTrue(AttestationDemand.trustsOurFeeds(bounty(), OUR_POLICY))
    }

    @Test
    void theMostValuableBountyIsServedFirstBecauseOnlySoManyFitInOneCall() {
        List<OpenBounty> sorted = AttestationDemand.mostValuableFirst([
                bounty(lovelace: BigInteger.valueOf(2_000_000L)),
                bounty(lovelace: BigInteger.valueOf(90_000_000L)),
                bounty(lovelace: BigInteger.valueOf(7_000_000L))])

        assertEquals([90_000_000L, 7_000_000L, 2_000_000L],
                sorted.collect { OpenBounty entry -> entry.lovelace.longValue() })
    }

    @Test
    void sortingDoesNotDisturbTheListTheEscrowServiceGaveUs() {
        List<OpenBounty> given = [bounty(lovelace: BigInteger.valueOf(1L)),
                                  bounty(lovelace: BigInteger.valueOf(2L))]

        AttestationDemand.mostValuableFirst(given)

        assertEquals(1L, given.first().lovelace.longValue())
    }

    @Test
    void aSubjectThatIsASuiteIdIsReadBackAsOne() {
        assertEquals(SUITE_ID, AttestationDemand.suiteIdIn(TestSuiteObserver.subjectHexOf(SUITE_ID)))
    }

    @Test
    void aSubjectThatIsNotASuiteIdLeavesNothingToObserve() {
        assertNull(AttestationDemand.suiteIdIn(null))
        assertNull(AttestationDemand.suiteIdIn(""))
        assertNull(AttestationDemand.suiteIdIn("zzzz"))
        assertNull(AttestationDemand.suiteIdIn(TestSuiteObserver.subjectHexOf("has spaces and /slashes")))
    }
}

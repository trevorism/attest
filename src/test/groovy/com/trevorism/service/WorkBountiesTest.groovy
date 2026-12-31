package com.trevorism.service

import com.trevorism.model.LiveFeed
import com.trevorism.model.OpenBounty
import com.trevorism.model.SubmittedTransaction
import com.trevorism.model.UtxoReference
import com.trevorism.model.WorkContribution
import com.trevorism.model.WorkResolution
import org.junit.jupiter.api.Test

import static org.junit.jupiter.api.Assertions.assertEquals
import static org.junit.jupiter.api.Assertions.assertNull
import static org.junit.jupiter.api.Assertions.assertTrue

class WorkBountiesTest {

    static final String ITEM = "917267905328938830"
    static final String FEED = "work:${ITEM}"
    static final long RESOLVED_AT = 1798349975000L
    static final long NOW = RESOLVED_AT + 3_600_000L
    static final String PAYEE = "addr_test1qr9lzxr6amv5ll2wqn7nt2y7spgy0ju70cf85m3pd6cezrrg40525m97e4934s7jhlssyz54pdpcsarxt0cy3t66h67s3xy4cv"
    static final BigInteger MIN_LOVELACE = 5_000_000G

    static class ScriptedObserver extends WorkObserver {
        WorkObservation answer
        RuntimeException failure
        List<String> asked = []

        ScriptedObserver(WorkObservation answer) {
            super(null, null)
            this.answer = answer
        }

        @Override
        WorkObservation observe(String itemId, String networkName) {
            asked << itemId
            if (failure) {
                throw failure
            }
            return answer
        }
    }

    static class RecordingPlatform extends PlatformPublisher {
        WorkAttestation bootstrapped
        WorkAttestation published
        RuntimeException failure
        String refusal

        RecordingPlatform() {
            super(null, null, null)
        }

        @Override
        SubmittedTransaction bootstrapWork(WorkAttestation work) {
            if (failure) {
                throw failure
            }
            bootstrapped = work
            return new SubmittedTransaction("bootstrap-tx", work.network, !refusal, refusal)
        }

        @Override
        SubmittedTransaction publishWork(WorkAttestation work) {
            published = work
            return new SubmittedTransaction("update-tx", work.network, true, null)
        }
    }

    static WorkObservation claimed(Map overrides = [:]) {
        WorkResolution resolution = new WorkResolution(itemId: ITEM, ref: "github:trevorism/attest#42", resolved: true,
                resolvedAt: RESOLVED_AT, contribution: new WorkContribution(ref: "github:trevorism/attest/pull/57",
                url: "https://github.com/trevorism/attest/pull/57", accepted: true, author: "github:583231"))
        WorkObservation observation = new WorkObservation(itemId: ITEM, feedId: FEED,
                subjectHex: WorkObserver.subjectHexOf(ITEM), resolution: resolution,
                verdict: new PayoutClaimVerdict(new VerifiedPayee(PAYEE,
                        "https://github.com/trevorism/attest/pull/57#issuecomment-9", RESOLVED_AT + 1L), []))
        overrides.each { Object field, Object value -> observation[(String) field] = value }
        return observation
    }

    static OpenBounty bounty(Map overrides = [:]) {
        OpenBounty answer = new OpenBounty(feedPolicyId: "policy", feedName: FEED, subjectHex: WorkObserver.subjectHexOf(ITEM),
                required: "resolved", lovelace: 50_000_000G, deadline: NOW + 86_400_000L, openedAt: RESOLVED_AT - 1L)
        overrides.each { Object field, Object value -> answer[(String) field] = value }
        return answer
    }

    static LiveFeed feedObservedAt(long observedAt) {
        return new LiveFeed(feedName: FEED, utxo: new UtxoReference(txHash: "ab".repeat(32), outputIndex: 0),
                sequence: 1L, observedAt: observedAt)
    }

    static class RecordingReminders extends ClaimReminders {
        List<List<String>> asked = []

        RecordingReminders() {
            super(null, null)
        }

        @Override
        void remind(String itemId, String networkName) {
            asked << [itemId, networkName]
        }
    }

    ScriptedObserver observer = new ScriptedObserver(claimed())
    RecordingPlatform platform = new RecordingPlatform()
    RecordingReminders reminders = new RecordingReminders()
    WorkBounties work = new WorkBounties(observer, platform, reminders)

    private WorkOutcome serving(OpenBounty bounty = bounty(), LiveFeed current = null) {
        return work.serve(bounty, current, "preprod", NOW, MIN_LOVELACE)
    }

    @Test
    void aClaimedResolutionWithNoFeedYetOpensTheFeedWithThatAttestation() {
        WorkOutcome outcome = serving()

        assertEquals("bootstrap-tx", outcome.published.transactionId)
        assertNull(outcome.declined)
        assertEquals([ITEM], observer.asked)
        WorkAttestation attested = platform.bootstrapped
        assertEquals("preprod", attested.network)
        assertEquals(FEED, attested.payload.feedId)
        assertEquals(WorkObserver.subjectHexOf(ITEM), attested.payload.subjectHex)
        assertEquals("resolved", attested.payload.result)
        assertEquals(RESOLVED_AT, attested.payload.observedAt)
        assertEquals(16, attested.payload.nonceHex.length())
        assertNull(attested.payload.payeeAddress)
        assertEquals(PAYEE, attested.payee.address)
        assertEquals([contribution: "https://github.com/trevorism/attest/pull/57",
                      claim       : "https://github.com/trevorism/attest/pull/57#issuecomment-9"], attested.evidence)
        assertNull(attested.oracleUtxo)
    }

    @Test
    void aFeedCarryingAnEarlierResolutionIsUpdatedInPlace() {
        LiveFeed earlier = feedObservedAt(RESOLVED_AT - 86_400_000L)

        WorkOutcome outcome = serving(bounty(), earlier)

        assertEquals("update-tx", outcome.published.transactionId)
        assertEquals(earlier.utxo, platform.published.oracleUtxo)
        assertNull(platform.bootstrapped)
    }

    @Test
    void aBountyThatIsNotAboutItsFeedsItemIsDeclinedWithoutAskingDocket() {
        WorkOutcome outcome = serving(bounty(subjectHex: WorkObserver.subjectHexOf("12345")))

        assertTrue(outcome.declined.contains("not about the item that feed is named for"), outcome.declined)
        assertTrue(observer.asked.isEmpty())
    }

    @Test
    void anObservationThatFailsIsDeclinedWithTheCause() {
        observer.failure = new IllegalStateException("docket answered 502")

        WorkOutcome outcome = serving()

        assertTrue(outcome.declined.contains("could not be observed: docket answered 502"), outcome.declined)
    }

    @Test
    void anUnclaimedResolutionIsDeclinedAndNothingIsPublished() {
        observer.answer = claimed(verdict: new PayoutClaimVerdict(null, []))

        WorkOutcome outcome = serving()

        assertTrue(outcome.declined.contains("waits on a payout claim"), outcome.declined)
        assertNull(platform.bootstrapped)
        assertNull(platform.published)
    }

    @Test
    void aBountyThatWaitsOnlyOnAClaimHasTheSolverReminded() {
        observer.answer = claimed(verdict: new PayoutClaimVerdict(null, []))

        serving()

        assertEquals([[ITEM, "preprod"]], reminders.asked)
    }

    @Test
    void aClaimedResolutionNeedsNoReminder() {
        serving()

        assertTrue(reminders.asked.isEmpty())
    }

    @Test
    void aBountyThatCouldNotPayEvenWithAClaimHasNobodyReminded() {
        observer.answer = claimed(verdict: new PayoutClaimVerdict(null, []))

        serving(bounty(expired: true))
        serving(bounty(lovelace: 1_000_000G))
        serving(bounty(openedAt: RESOLVED_AT + 1L))
        serving(bounty(), feedObservedAt(RESOLVED_AT))

        assertTrue(reminders.asked.isEmpty(), "${reminders.asked}")
    }

    @Test
    void aFailedPublishIsDeclinedWithTheCause() {
        platform.failure = new IllegalStateException("the publisher cannot cover the fee")

        WorkOutcome outcome = serving()

        assertTrue(outcome.declined.contains("publishing failed: the publisher cannot cover the fee"), outcome.declined)
    }

    @Test
    void aPublishTheNetworkRefusedIsDeclinedWithTheNodesReasonRatherThanCountedAsPublished() {
        platform.refusal = "BadInputsUTxO"

        WorkOutcome outcome = serving()

        assertNull(outcome.published)
        assertTrue(outcome.declined.contains("the network refused the attestation: BadInputsUTxO"), outcome.declined)
    }
}

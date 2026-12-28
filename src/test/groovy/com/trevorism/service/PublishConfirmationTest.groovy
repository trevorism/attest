package com.trevorism.service

import com.trevorism.model.LiveFeed
import com.trevorism.model.OracleScript
import com.trevorism.model.SubmittedTransaction
import com.trevorism.model.UtxoReference
import org.junit.jupiter.api.Test

import static com.trevorism.service.AttestationDemandTest.OUR_POLICY
import static com.trevorism.service.AttestationDemandTest.onChain
import static org.junit.jupiter.api.Assertions.assertEquals
import static org.junit.jupiter.api.Assertions.assertFalse
import static org.junit.jupiter.api.Assertions.assertTrue

class PublishConfirmationTest {

    static final String KEY_HASH = "1752bc1f33e07550b9a92ca694669b28046ec0acc62d4ea75fff2bf0"

    static LiveFeed heldBy(String txHash) {
        LiveFeed feed = onChain()
        feed.utxo = new UtxoReference(txHash: txHash, outputIndex: 0)
        return feed
    }

    static SubmittedTransaction published(String txHash, boolean accepted = true) {
        return new SubmittedTransaction(txHash, "preprod", accepted, accepted ? null : "refused")
    }

    static class ScriptedOracle extends OracleService {
        List<Object> answers
        int asked = 0

        ScriptedOracle(List<Object> answers) {
            super(new UtxoResolver(), null, "", ValidityWindow.DEFAULT_MAX_OBSERVATION_AGE_MILLIS)
            this.answers = answers
        }

        @Override
        OracleScript describe(String networkName, String publisherKeyHash) {
            return new OracleScript(networkName, publisherKeyHash, "addr_test1w", "aa".repeat(28), OUR_POLICY)
        }

        @Override
        List<LiveFeed> listFeeds(String networkName, String publisherKeyHash) {
            Object next = answers[Math.min(asked++, answers.size() - 1)]
            if (next instanceof RuntimeException) {
                throw (RuntimeException) next
            }
            return (List<LiveFeed>) next
        }
    }

    static class FastClock extends PublishConfirmation {
        long now = 0
        int pauses = 0

        FastClock(OracleService oracle, long timeoutMillis) {
            super(oracle, new SweepingPolicy("preprod", 1_000_000L, 5_000_000L, 3, timeoutMillis, 5_000L))
        }

        @Override
        protected long clock() {
            return now
        }

        @Override
        protected void pause(long millis) {
            pauses++
            now += millis
        }
    }

    @Test
    void nothingIsAwaitedWhenNothingWasPublished() {
        ScriptedOracle oracle = new ScriptedOracle([[heldBy("old")]])
        FastClock confirmation = new FastClock(oracle, 120_000L)

        List<LiveFeed> feeds = confirmation.await("preprod", KEY_HASH, [], [heldBy("old")])

        assertEquals("old", feeds[0].utxo.txHash)
        assertEquals(0, oracle.asked)
    }

    @Test
    void aPublishTheNetworkRefusedIsNotWaitedFor() {
        ScriptedOracle oracle = new ScriptedOracle([[heldBy("old")]])
        FastClock confirmation = new FastClock(oracle, 120_000L)

        confirmation.await("preprod", KEY_HASH, [published("never", false)], [heldBy("old")])

        assertEquals(0, oracle.asked)
    }

    @Test
    void theFeedsAreReadAgainUntilThePublishShowsUp() {
        ScriptedOracle oracle = new ScriptedOracle([[heldBy("old")], [heldBy("old")], [heldBy("fresh")]])
        FastClock confirmation = new FastClock(oracle, 120_000L)

        List<LiveFeed> feeds = confirmation.await("preprod", KEY_HASH, [published("fresh")], [heldBy("old")])

        assertEquals("fresh", feeds[0].utxo.txHash)
        assertEquals(3, oracle.asked)
        assertEquals(2, confirmation.pauses)
    }

    @Test
    void itGivesUpAtTheTimeoutAndHandsBackWhatTheChainShowedLast() {
        ScriptedOracle oracle = new ScriptedOracle([[heldBy("old")]])
        FastClock confirmation = new FastClock(oracle, 20_000L)

        List<LiveFeed> feeds = confirmation.await("preprod", KEY_HASH, [published("fresh")], [heldBy("old")])

        assertFalse(PublishConfirmation.confirmed(feeds, [published("fresh")]))
        assertEquals(4, confirmation.pauses)
    }

    @Test
    void anIndexerHiccupWhileWaitingIsRiddenOutRatherThanThrown() {
        ScriptedOracle oracle = new ScriptedOracle([new IllegalStateException("Koios 502"), [heldBy("fresh")]])
        FastClock confirmation = new FastClock(oracle, 120_000L)

        List<LiveFeed> feeds = confirmation.await("preprod", KEY_HASH, [published("fresh")], [heldBy("old")])

        assertTrue(PublishConfirmation.confirmed(feeds, [published("fresh")]))
    }

    @Test
    void everyPublishMustHaveLandedNotJustOne() {
        assertFalse(PublishConfirmation.confirmed([heldBy("one")], [published("one"), published("two")]))
        assertTrue(PublishConfirmation.confirmed([heldBy("one"), heldBy("two")], [published("one"), published("two")]))
    }
}

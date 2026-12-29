package com.trevorism.service

import com.fasterxml.jackson.databind.ObjectMapper
import com.trevorism.model.AttestationRefresh
import com.trevorism.model.OpenBounty
import com.trevorism.model.SuiteObservation
import com.trevorism.model.TestRunEvent
import org.junit.jupiter.api.Test

import java.time.Instant

import static com.trevorism.service.AttestationDemandTest.bounty
import static com.trevorism.service.AttestationDemandTest.observation
import static org.junit.jupiter.api.Assertions.assertEquals
import static org.junit.jupiter.api.Assertions.assertThrows
import static org.junit.jupiter.api.Assertions.assertTrue

class TestRunTriggerTest {

    static final long RAN_AT = Instant.parse("2026-12-28T15:36:46Z").toEpochMilli()

    static TestRunEvent ran(String service = "attest", String kind = "cucumber", Long at = RAN_AT) {
        return new TestRunEvent(service: service, kind: kind, success: true, date: at == null ? null : new Date(at))
    }

    static class StubBoard extends BountyBoard {
        List<OpenBounty> bounties

        StubBoard(List<OpenBounty> bounties) {
            super(null, "https://escrow.trade.trevorism.com")
            this.bounties = bounties
        }

        @Override
        List<OpenBounty> openOn(String networkName) {
            return bounties
        }
    }

    static class ScriptedTesting extends ObservationPublisher {
        List<Object> answers
        int asked = 0

        ScriptedTesting(List<Object> answers) {
            super(null, null, null, "github:trevorism")
            this.answers = answers
        }

        @Override
        SuiteObservation observe(String suiteId) {
            Object next = answers[Math.min(asked++, answers.size() - 1)]
            if (next instanceof RuntimeException) {
                throw (RuntimeException) next
            }
            return observation(observedAt: (long) next)
        }
    }

    static class CountingRefresher extends AttestationRefresher {
        List<String> refreshed = []

        CountingRefresher() {
            super(null, null, null, null, null, null, null, null)
        }

        @Override
        AttestationRefresh refresh(String networkName) {
            refreshed.add(networkName)
            return new AttestationRefresh(network: networkName, considered: 1)
        }
    }

    static class FastClock extends TestRunTrigger {
        long now = 0
        int pauses = 0

        FastClock(BountyBoard board, ObservationPublisher testing, AttestationRefresher refresher) {
            super(board, testing, refresher, 45_000L, 3_000L)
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

    static Map rig(Map options = [:]) {
        List<OpenBounty> bounties = options.containsKey("bounties") ? (List<OpenBounty>) options.bounties : [bounty()]
        List<Object> testing = options.containsKey("testing") ? (List<Object>) options.testing : [RAN_AT]
        CountingRefresher refresher = new CountingRefresher()
        ScriptedTesting observer = new ScriptedTesting(testing)
        FastClock trigger = new FastClock(new StubBoard(bounties), observer, refresher)
        return [trigger: trigger, refresher: refresher, testing: observer]
    }

    @Test
    void aRunOfASuiteNoBountyIsWaitingOnCostsNothing() {
        Map rig = rig(bounties: [])

        AttestationRefresh answer = ((TestRunTrigger) rig.trigger).finished("preprod", ran())

        assertTrue(((CountingRefresher) rig.refresher).refreshed.isEmpty())
        assertEquals(0, answer.considered)
        assertTrue(answer.declined.first().contains("testsuite:attest:cucumber"), answer.declined.toString())
        assertEquals(0, ((ScriptedTesting) rig.testing).asked)
    }

    @Test
    void aRunOfADifferentKindOfTheSameServiceDoesNotTouchTheBounty() {
        Map rig = rig()

        ((TestRunTrigger) rig.trigger).finished("preprod", ran("attest", "unit"))

        assertTrue(((CountingRefresher) rig.refresher).refreshed.isEmpty())
    }

    @Test
    void aRunOfTheSuiteABountyWaitsOnRefreshesTheNetworkItWasToldAbout() {
        Map rig = rig()

        ((TestRunTrigger) rig.trigger).finished("preprod", ran())

        assertEquals(["preprod"], ((CountingRefresher) rig.refresher).refreshed)
    }

    @Test
    void theServiceAndKindAreMatchedTheWayTheFeedIsNamed() {
        Map rig = rig()

        ((TestRunTrigger) rig.trigger).finished("preprod", ran(" Attest ", "CUCUMBER"))

        assertEquals(1, ((CountingRefresher) rig.refresher).refreshed.size())
    }

    @Test
    void anExpiredBountyIsNotWorthWakingFor() {
        Map rig = rig(bounties: [bounty(expired: true)])

        ((TestRunTrigger) rig.trigger).finished("preprod", ran())

        assertTrue(((CountingRefresher) rig.refresher).refreshed.isEmpty())
    }

    @Test
    void itWaitsForTestingToRecordThisRunBeforeLookingSoItDoesNotAttestTheLastOne() {
        Map rig = rig(testing: [RAN_AT - 3_600_000L, RAN_AT - 3_600_000L, RAN_AT])
        FastClock trigger = (FastClock) rig.trigger

        trigger.finished("preprod", ran())

        assertEquals(2, trigger.pauses)
        assertEquals(1, ((CountingRefresher) rig.refresher).refreshed.size())
    }

    @Test
    void aRunRecordedToTheSecondCountsAsRecorded() {
        Map rig = rig(testing: [RAN_AT - 999L])

        ((TestRunTrigger) rig.trigger).finished("preprod", ran())

        assertEquals(0, ((FastClock) rig.trigger).pauses)
    }

    @Test
    void ifTestingNeverCatchesUpItRefreshesAnywayAndLetsTheRefreshSayWhy() {
        Map rig = rig(testing: [RAN_AT - 3_600_000L])
        FastClock trigger = (FastClock) rig.trigger

        trigger.finished("preprod", ran())

        assertEquals(15, trigger.pauses)
        assertEquals(1, ((CountingRefresher) rig.refresher).refreshed.size())
    }

    @Test
    void aTestingHiccupWhileWaitingIsRiddenOut() {
        Map rig = rig(testing: [new IllegalStateException("testing 502"), RAN_AT])

        ((TestRunTrigger) rig.trigger).finished("preprod", ran())

        assertEquals(1, ((FastClock) rig.trigger).pauses)
        assertEquals(1, ((CountingRefresher) rig.refresher).refreshed.size())
    }

    @Test
    void anEventWithNoDateRefreshesWithoutWaiting() {
        Map rig = rig(testing: [RAN_AT - 3_600_000L])

        ((TestRunTrigger) rig.trigger).finished("preprod", ran("attest", "cucumber", null))

        assertEquals(0, ((ScriptedTesting) rig.testing).asked)
        assertEquals(1, ((CountingRefresher) rig.refresher).refreshed.size())
    }

    @Test
    void anEventThatDoesNotSayWhatRanIsRefused() {
        Map rig = rig()

        assertThrows(IllegalArgumentException) { ((TestRunTrigger) rig.trigger).finished("preprod", ran(null, "cucumber")) }
        assertThrows(IllegalArgumentException) { ((TestRunTrigger) rig.trigger).finished("preprod", ran("attest", " ")) }
        assertThrows(IllegalArgumentException) { ((TestRunTrigger) rig.trigger).finished("preprod", null) }
    }

    @Test
    void theGradleAcceptancePluginsDateFormatBinds() {
        TestRunEvent event = new ObjectMapper().readValue(
                '{"service":"attest","kind":"cucumber","success":true,"numberOfTests":12,"durationMillis":26069,' +
                        '"date":"2026-12-28T15:36:46Z"}', TestRunEvent)

        assertEquals(RAN_AT, event.date.time)
    }

    @Test
    void theVitestReportersDateFormatBinds() {
        TestRunEvent event = new ObjectMapper().readValue(
                '{"service":"escrow","kind":"unit","success":true,"numberOfTests":101,"durationMillis":1200,' +
                        '"date":"2026-12-28T15:36:46.250Z"}', TestRunEvent)

        assertEquals(RAN_AT + 250L, event.date.time)
    }
}

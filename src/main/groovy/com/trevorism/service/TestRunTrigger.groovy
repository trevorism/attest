package com.trevorism.service

import com.trevorism.model.AttestationRefresh
import com.trevorism.model.OpenBounty
import com.trevorism.model.TestRunEvent
import groovy.transform.TypeChecked
import io.micronaut.context.annotation.Value
import jakarta.inject.Singleton

@Singleton
@TypeChecked
class TestRunTrigger {

    static final long RECORDED_TOLERANCE_MILLIS = 1_000L

    private final BountyBoard board
    private final ObservationPublisher publisher
    private final AttestationRefresher refresher
    private final long testingWaitMillis
    private final long testingPollMillis

    TestRunTrigger(BountyBoard board, ObservationPublisher publisher, AttestationRefresher refresher,
                   @Value('${cardano.trigger.testing-wait-millis:45000}') long testingWaitMillis,
                   @Value('${cardano.trigger.testing-poll-millis:3000}') long testingPollMillis) {
        this.board = board
        this.publisher = publisher
        this.refresher = refresher
        this.testingWaitMillis = testingWaitMillis
        this.testingPollMillis = testingPollMillis
    }

    AttestationRefresh finished(String networkName, TestRunEvent event) {
        if (!event?.service?.trim() || !event?.kind?.trim()) {
            throw new IllegalArgumentException("A test run event must name the service and kind that ran")
        }
        String feedId = TestSuiteObserver.feedIdFor(event.service, event.kind)
        List<OpenBounty> waiting = board.openOn(networkName).findAll { OpenBounty bounty ->
            bounty.feedName == feedId && !bounty.expired
        }
        if (!waiting) {
            return new AttestationRefresh(network: networkName, considered: 0,
                    declined: ["No open bounty is waiting on ${feedId}, so this run costs nothing".toString()])
        }
        String suiteId = AttestationDemand.suiteIdIn(waiting.first().subjectHex)
        if (suiteId && event.date) {
            awaitTestingRecording(suiteId, event.date.time)
        }
        return refresher.refresh(networkName)
    }

    private void awaitTestingRecording(String suiteId, long ranAt) {
        long giveUpAt = clock() + testingWaitMillis
        while (!recorded(suiteId, ranAt) && clock() < giveUpAt) {
            pause(testingPollMillis)
        }
    }

    private boolean recorded(String suiteId, long ranAt) {
        try {
            return publisher.observe(suiteId).observedAt >= ranAt - RECORDED_TOLERANCE_MILLIS
        } catch (Exception ignored) {
            return false
        }
    }

    protected long clock() {
        return System.currentTimeMillis()
    }

    protected void pause(long millis) {
        Thread.sleep(millis)
    }
}

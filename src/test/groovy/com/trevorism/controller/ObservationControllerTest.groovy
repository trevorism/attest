package com.trevorism.controller

import com.trevorism.model.AttestationRefresh
import com.trevorism.model.SubmittedTransaction
import com.trevorism.model.SuiteObservation
import com.trevorism.model.TestRunEvent
import com.trevorism.model.WorkResolvedEvent
import com.trevorism.model.UnsignedTransaction
import com.trevorism.service.AttestationRefresher
import com.trevorism.service.ObservationPublisher
import com.trevorism.service.PublishingPolicy
import com.trevorism.service.TestRunTrigger
import com.trevorism.service.WorkTrigger
import org.junit.jupiter.api.Test

import static org.junit.jupiter.api.Assertions.assertEquals

class ObservationControllerTest {

    static final String SUITE_ID = "6591643121614848"
    static final String FEED_ID = "testsuite:attest:cucumber"

    static class StubObservationPublisher extends ObservationPublisher {
        String observedSuite
        String preparedSuite
        String preparedNetwork
        String preparedKeyHash
        String preparedAddress
        String publishedSuite
        String publishedNetwork
        String openedSuite
        BigInteger openedLovelace

        StubObservationPublisher() {
            super(null, null, null, "github:trevorism")
        }

        @Override
        UnsignedTransaction prepareOpening(String suiteId, String networkName, String publisherKeyHash,
                                           String publisherAddress, BigInteger oracleLovelace) {
            this.openedSuite = suiteId
            this.preparedKeyHash = publisherKeyHash
            this.preparedAddress = publisherAddress
            this.openedLovelace = oracleLovelace
            return new UnsignedTransaction("84a401", networkName, "sign it")
        }

        @Override
        SubmittedTransaction open(String suiteId, String networkName, BigInteger oracleLovelace) {
            this.openedSuite = suiteId
            this.openedLovelace = oracleLovelace
            return new SubmittedTransaction("opentxid", networkName, true, null)
        }

        @Override
        SuiteObservation observe(String suiteId) {
            this.observedSuite = suiteId
            return new SuiteObservation(suiteId: suiteId, suiteName: "acceptance_attest", feedId: FEED_ID,
                    subjectHex: "36353931", result: "pass", observedAt: 1798392657000L)
        }

        @Override
        UnsignedTransaction prepare(String suiteId, String networkName, String publisherKeyHash,
                                    String publisherAddress) {
            this.preparedSuite = suiteId
            this.preparedNetwork = networkName
            this.preparedKeyHash = publisherKeyHash
            this.preparedAddress = publisherAddress
            return new UnsignedTransaction("84a400", networkName, "sign it")
        }

        @Override
        SubmittedTransaction publish(String suiteId, String networkName) {
            this.publishedSuite = suiteId
            this.publishedNetwork = networkName
            return new SubmittedTransaction("txid", networkName, true, null)
        }
    }

    static class StubAttestationRefresher extends AttestationRefresher {
        String refreshedNetwork

        StubAttestationRefresher() {
            super(null, null, null, null, new PublishingPolicy(5_000_000L, 3_600_000L, 3), null, null, null)
        }

        @Override
        AttestationRefresh refresh(String networkName) {
            this.refreshedNetwork = networkName
            return new AttestationRefresh(network: networkName, considered: 1,
                    published: [new SubmittedTransaction("refreshtxid", networkName, true, null)])
        }
    }

    static class RecordingTrigger extends TestRunTrigger {
        String network
        TestRunEvent event

        RecordingTrigger() {
            super(null, null, null, 0L, 0L)
        }

        @Override
        AttestationRefresh finished(String networkName, TestRunEvent event) {
            this.network = networkName
            this.event = event
            return new AttestationRefresh(network: networkName, considered: 1)
        }
    }

    static class RecordingWorkTrigger extends WorkTrigger {
        List<List> calls = []

        RecordingWorkTrigger() {
            super(null, null)
        }

        @Override
        AttestationRefresh check(String networkName, String itemId) {
            calls << ["check", networkName, itemId]
            return new AttestationRefresh(network: networkName, considered: 1)
        }

        @Override
        AttestationRefresh resolved(String networkName, WorkResolvedEvent event) {
            calls << ["resolved", networkName, event.itemIds]
            return new AttestationRefresh(network: networkName, considered: 2)
        }
    }

    static ObservationController controllerFor(StubObservationPublisher observations,
                                               StubAttestationRefresher refresher = new StubAttestationRefresher(),
                                               RecordingTrigger trigger = new RecordingTrigger(),
                                               RecordingWorkTrigger work = new RecordingWorkTrigger()) {
        return new ObservationController(observations, refresher, trigger, work)
    }

    @Test
    void checkingAWorkItemIsHandedToTheWorkTriggerForItsNetwork() {
        RecordingWorkTrigger work = new RecordingWorkTrigger()

        AttestationRefresh answer = controllerFor(new StubObservationPublisher(), new StubAttestationRefresher(),
                new RecordingTrigger(), work).checkWork("917267905328938830", "preprod")

        assertEquals([["check", "preprod", "917267905328938830"]], work.calls)
        assertEquals(1, answer.considered)
    }

    @Test
    void aWorkResolvedEventIsHandedToTheWorkTriggerForTheNetworkTheSubscriptionNames() {
        RecordingWorkTrigger work = new RecordingWorkTrigger()

        AttestationRefresh answer = controllerFor(new StubObservationPublisher(), new StubAttestationRefresher(),
                new RecordingTrigger(), work).workResolved(new WorkResolvedEvent(itemIds: ["1", "2"]), "preprod")

        assertEquals([["resolved", "preprod", ["1", "2"]]], work.calls)
        assertEquals(2, answer.considered)
    }

    @Test
    void aFinishedTestRunIsHandedToTheTriggerForTheNetworkTheSubscriptionNames() {
        RecordingTrigger trigger = new RecordingTrigger()
        TestRunEvent event = new TestRunEvent(service: "attest", kind: "cucumber", success: true)

        AttestationRefresh answer = controllerFor(new StubObservationPublisher(), new StubAttestationRefresher(), trigger)
                .testFinished(event, "preprod")

        assertEquals("preprod", trigger.network)
        assertEquals("attest", trigger.event.service)
        assertEquals(1, answer.considered)
    }

    @Test
    void aRefreshPublishesWhereverAnOpenBountyPaysForIt() {
        StubAttestationRefresher refresher = new StubAttestationRefresher()

        AttestationRefresh answer = controllerFor(new StubObservationPublisher(), refresher).refresh("preprod")

        assertEquals("preprod", refresher.refreshedNetwork)
        assertEquals(1, answer.published.size())
        assertEquals("refreshtxid", answer.published.first().transactionId)
    }

    @Test
    void observingASuiteReportsWhatWouldBeAttestedTo() {
        StubObservationPublisher observations = new StubObservationPublisher()

        SuiteObservation observed = controllerFor(observations).observe(SUITE_ID)

        assertEquals(SUITE_ID, observations.observedSuite)
        assertEquals(FEED_ID, observed.feedId)
        assertEquals("pass", observed.result)
    }

    @Test
    void preparingPassesThroughTheNetworkAndPublisherAsked() {
        StubObservationPublisher observations = new StubObservationPublisher()

        UnsignedTransaction prepared = controllerFor(observations)
                .prepare(SUITE_ID, "preview", "abcd", "addr_test1qwallet")

        assertEquals(SUITE_ID, observations.preparedSuite)
        assertEquals("preview", observations.preparedNetwork)
        assertEquals("abcd", observations.preparedKeyHash)
        assertEquals("84a400", prepared.cborHex)
    }

    @Test
    void preparingWithoutAPublisherLeavesItForTheServiceToResolve() {
        StubObservationPublisher observations = new StubObservationPublisher()

        controllerFor(observations).prepare(SUITE_ID, "preprod", null, "addr_test1qwallet")

        assertEquals(null, observations.preparedKeyHash)
    }

    @Test
    void openingAFeedCarriesTheLovelaceToParkAtTheOracle() {
        StubObservationPublisher observations = new StubObservationPublisher()

        UnsignedTransaction prepared = controllerFor(observations)
                .prepareOpening(SUITE_ID, "preprod", "abcd", "addr_test1qwallet", BigInteger.valueOf(2_000_000L))

        assertEquals(SUITE_ID, observations.openedSuite)
        assertEquals("abcd", observations.preparedKeyHash)
        assertEquals(BigInteger.valueOf(2_000_000L), observations.openedLovelace)
        assertEquals("84a401", prepared.cborHex)
    }

    @Test
    void thePlatformCanOpenTheFeedItself() {
        StubObservationPublisher observations = new StubObservationPublisher()

        SubmittedTransaction submitted = controllerFor(observations)
                .open(SUITE_ID, "preprod", null)

        assertEquals(SUITE_ID, observations.openedSuite)
        assertEquals("opentxid", submitted.transactionId)
        assertEquals(true, submitted.accepted)
    }

    @Test
    void publishingAsksThePlatformOracleToSignAndBroadcast() {
        StubObservationPublisher observations = new StubObservationPublisher()

        SubmittedTransaction submitted = controllerFor(observations).publish(SUITE_ID, "preprod")

        assertEquals(SUITE_ID, observations.publishedSuite)
        assertEquals("preprod", observations.publishedNetwork)
        assertEquals(true, submitted.accepted)
        assertEquals("txid", submitted.transactionId)
    }
}

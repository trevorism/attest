package com.trevorism.controller

import com.trevorism.model.SubmittedTransaction
import com.trevorism.model.SuiteObservation
import com.trevorism.model.UnsignedTransaction
import com.trevorism.service.ObservationPublisher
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

    @Test
    void observingASuiteReportsWhatWouldBeAttestedTo() {
        StubObservationPublisher observations = new StubObservationPublisher()

        SuiteObservation observed = new ObservationController(observations).observe(SUITE_ID)

        assertEquals(SUITE_ID, observations.observedSuite)
        assertEquals(FEED_ID, observed.feedId)
        assertEquals("pass", observed.result)
    }

    @Test
    void preparingPassesThroughTheNetworkAndPublisherAsked() {
        StubObservationPublisher observations = new StubObservationPublisher()

        UnsignedTransaction prepared = new ObservationController(observations)
                .prepare(SUITE_ID, "preview", "abcd", "addr_test1qwallet")

        assertEquals(SUITE_ID, observations.preparedSuite)
        assertEquals("preview", observations.preparedNetwork)
        assertEquals("abcd", observations.preparedKeyHash)
        assertEquals("84a400", prepared.cborHex)
    }

    @Test
    void preparingWithoutAPublisherLeavesItForTheServiceToResolve() {
        StubObservationPublisher observations = new StubObservationPublisher()

        new ObservationController(observations).prepare(SUITE_ID, "preprod", null, "addr_test1qwallet")

        assertEquals(null, observations.preparedKeyHash)
    }

    @Test
    void openingAFeedCarriesTheLovelaceToParkAtTheOracle() {
        StubObservationPublisher observations = new StubObservationPublisher()

        UnsignedTransaction prepared = new ObservationController(observations)
                .prepareOpening(SUITE_ID, "preprod", "abcd", "addr_test1qwallet", BigInteger.valueOf(2_000_000L))

        assertEquals(SUITE_ID, observations.openedSuite)
        assertEquals("abcd", observations.preparedKeyHash)
        assertEquals(BigInteger.valueOf(2_000_000L), observations.openedLovelace)
        assertEquals("84a401", prepared.cborHex)
    }

    @Test
    void thePlatformCanOpenTheFeedItself() {
        StubObservationPublisher observations = new StubObservationPublisher()

        SubmittedTransaction submitted = new ObservationController(observations)
                .open(SUITE_ID, "preprod", null)

        assertEquals(SUITE_ID, observations.openedSuite)
        assertEquals("opentxid", submitted.transactionId)
        assertEquals(true, submitted.accepted)
    }

    @Test
    void publishingAsksThePlatformOracleToSignAndBroadcast() {
        StubObservationPublisher observations = new StubObservationPublisher()

        SubmittedTransaction submitted = new ObservationController(observations).publish(SUITE_ID, "preprod")

        assertEquals(SUITE_ID, observations.publishedSuite)
        assertEquals("preprod", observations.publishedNetwork)
        assertEquals(true, submitted.accepted)
        assertEquals("txid", submitted.transactionId)
    }
}

package com.trevorism.service

import com.trevorism.model.BootstrapRequest
import com.trevorism.model.LiveFeed
import com.trevorism.model.PublishRequest
import com.trevorism.model.PublisherIdentity
import com.trevorism.model.SubmittedTransaction
import com.trevorism.model.SuiteObservation
import com.trevorism.model.UnsignedTransaction
import com.trevorism.model.UtxoReference
import org.junit.jupiter.api.Test

import static org.junit.jupiter.api.Assertions.assertEquals
import static org.junit.jupiter.api.Assertions.assertNotEquals
import static org.junit.jupiter.api.Assertions.assertThrows
import static org.junit.jupiter.api.Assertions.assertTrue

class ObservationPublisherTest {

    static final String SUITE_ID = "6591643121614848"
    static final String FEED_ID = "testsuite:attest:cucumber"
    static final String OUR_KEY_HASH = "cbf1187aeed94ffd4e04fd35a89e805047cb9e7e127a6e216eb1910c"
    static final String FEED_TX = "11".repeat(32)
    static final String CONTRIBUTOR = "github:trevorism"
    static final String WALLET = "addr_test1qr9lzxr6amv5ll2wqn7nt2y7spgy0ju70cf85m3pd6cezrr"
    static final long OBSERVED_AT = 1798392657000L

    static class StubObserver extends TestSuiteObserver {
        SuiteObservation answer

        StubObserver(SuiteObservation answer = observation()) {
            super(null, "https://testing.trevorism.com")
            this.answer = answer
        }

        @Override
        SuiteObservation observe(String suiteId) {
            if (!answer) {
                throw new IllegalArgumentException("Test suite ${suiteId} has never run, so there is nothing to attest")
            }
            return answer
        }
    }

    static class StubOracleService extends OracleService {
        List<LiveFeed> feeds
        PublishRequest prepared
        BootstrapRequest opened
        String listedFor

        StubOracleService(List<LiveFeed> feeds = [feed()]) {
            super(new UtxoResolver(), null, "", ValidityWindow.DEFAULT_MAX_OBSERVATION_AGE_MILLIS)
            this.feeds = feeds
        }

        @Override
        List<LiveFeed> listFeeds(String networkName, String publisherKeyHash) {
            this.listedFor = publisherKeyHash
            return feeds
        }

        @Override
        UnsignedTransaction preparePublish(PublishRequest request) {
            this.prepared = request
            return new UnsignedTransaction("84a400", request.network, "sign it")
        }

        @Override
        UnsignedTransaction prepareBootstrap(BootstrapRequest request) {
            this.opened = request
            return new UnsignedTransaction("84a401", request.network, "sign it")
        }
    }

    static class StubPlatformPublisher extends PlatformPublisher {
        boolean configured
        String problem
        PublishRequest published
        BootstrapRequest opened

        StubPlatformPublisher(boolean configured = true, String problem = null) {
            super(null, null, null)
            this.configured = configured
            this.problem = problem
        }

        @Override
        PublisherIdentity identity(String networkName) {
            return new PublisherIdentity(configured: configured, network: networkName, problem: problem,
                    keyHash: configured && !problem ? OUR_KEY_HASH : null)
        }

        @Override
        SubmittedTransaction publish(PublishRequest request) {
            this.published = request
            return new SubmittedTransaction("txid", request.network, true, null)
        }

        @Override
        SubmittedTransaction bootstrap(BootstrapRequest request) {
            this.opened = request
            return new SubmittedTransaction("opentxid", request.network, true, null)
        }
    }

    static SuiteObservation observation(String feedId = FEED_ID, String result = "pass") {
        return new SuiteObservation(suiteId: SUITE_ID, suiteName: "acceptance_attest", feedId: feedId,
                subjectHex: TestSuiteObserver.subjectHexOf(SUITE_ID), result: result, observedAt: OBSERVED_AT)
    }

    static LiveFeed feed(String feedName = FEED_ID) {
        return new LiveFeed(feedName: feedName, feedPolicyId: "aa".repeat(28),
                utxo: new UtxoReference(txHash: FEED_TX, outputIndex: 0), sequence: 3)
    }

    static List built(Map options = [:]) {
        StubObserver observer = new StubObserver(options.containsKey("observation")
                ? (SuiteObservation) options.observation : observation())
        StubOracleService oracleService = new StubOracleService(options.containsKey("feeds")
                ? (List<LiveFeed>) options.feeds : [feed()])
        StubPlatformPublisher platform = new StubPlatformPublisher(
                options.containsKey("configured") ? (boolean) options.configured : true,
                (String) options.problem)
        String contributor = options.containsKey("contributor") ? (String) options.contributor : CONTRIBUTOR
        return [new ObservationPublisher(observer, oracleService, platform, contributor), oracleService, platform]
    }

    @Test
    void whatWeObserveIsHandedBackAsTheTestingServiceReportedIt() {
        def (ObservationPublisher publisher) = built()

        SuiteObservation observed = publisher.observe(SUITE_ID)

        assertEquals(FEED_ID, observed.feedId)
        assertEquals("pass", observed.result)
    }

    @Test
    void anObservationIsPublishedOntoTheFeedThatCarriesThatSuite() {
        def (ObservationPublisher publisher, StubOracleService oracleService) = built()

        publisher.prepare(SUITE_ID, "preprod", OUR_KEY_HASH, WALLET)

        assertEquals(FEED_TX, oracleService.prepared.oracleUtxo.txHash)
        assertEquals(FEED_ID, oracleService.prepared.payload.feedId)
        assertEquals(OBSERVED_AT, oracleService.prepared.payload.observedAt)
        assertEquals("pass", oracleService.prepared.payload.result)
    }

    @Test
    void theRightFeedIsPickedOutOfSeveralThatAreOpen() {
        def (ObservationPublisher publisher, StubOracleService oracleService) = built(
                feeds: [feed("testsuite:escrow:unit"), feed(FEED_ID), feed("testsuite:billing:cucumber")])

        publisher.prepare(SUITE_ID, "preprod", OUR_KEY_HASH, WALLET)

        assertEquals(FEED_ID, oracleService.prepared.payload.feedId)
    }

    @Test
    void aFeedThatWasNeverBootstrappedSaysSoAndNamesWhatIsOpen() {
        def (ObservationPublisher publisher) = built(feeds: [feed("testsuite:escrow:unit")])

        IllegalArgumentException thrown = assertThrows(IllegalArgumentException) {
            publisher.prepare(SUITE_ID, "preprod", OUR_KEY_HASH, WALLET)
        }
        assertTrue(thrown.message.contains("No feed named ${FEED_ID} is open"), thrown.message)
        assertTrue(thrown.message.contains("testsuite:escrow:unit"), thrown.message)
        assertTrue(thrown.message.contains("Bootstrap the feed first"), thrown.message)
    }

    @Test
    void aPublisherWithNoFeedsAtAllGetsASentenceThatReadsProperly() {
        def (ObservationPublisher publisher) = built(feeds: [])

        IllegalArgumentException thrown = assertThrows(IllegalArgumentException) {
            publisher.prepare(SUITE_ID, "preprod", OUR_KEY_HASH, WALLET)
        }
        assertTrue(thrown.message.contains("no feeds open at all"), thrown.message)
    }

    @Test
    void thePayeeComesFromConfigurationBecauseAHealthFeedHasNoAuthorToPay() {
        def (ObservationPublisher publisher, StubOracleService oracleService) = built()

        publisher.prepare(SUITE_ID, "preprod", OUR_KEY_HASH, WALLET)

        assertEquals(CONTRIBUTOR, oracleService.prepared.contributorId)
    }

    @Test
    void withNoContributorConfiguredWeSayWhichSettingIsMissing() {
        def (ObservationPublisher publisher) = built(contributor: "")

        IllegalStateException thrown = assertThrows(IllegalStateException) {
            publisher.prepare(SUITE_ID, "preprod", OUR_KEY_HASH, WALLET)
        }
        assertTrue(thrown.message.contains("cardano.observation.contributor-id"), thrown.message)
    }

    @Test
    void everyAttestationGetsItsOwnNonceSoTwoIdenticalRunsAreStillDistinct() {
        def (ObservationPublisher publisher, StubOracleService oracleService) = built()

        publisher.prepare(SUITE_ID, "preprod", OUR_KEY_HASH, WALLET)
        String first = oracleService.prepared.payload.nonceHex
        publisher.prepare(SUITE_ID, "preprod", OUR_KEY_HASH, WALLET)

        assertEquals(ObservationPublisher.NONCE_BYTES * 2, first.length())
        assertNotEquals(first, oracleService.prepared.payload.nonceHex)
    }

    @Test
    void theUnsignedPathNeverNamesAPayeeAddressItself() {
        def (ObservationPublisher publisher, StubOracleService oracleService) = built()

        publisher.prepare(SUITE_ID, "preprod", OUR_KEY_HASH, WALLET)

        assertEquals(null, oracleService.prepared.payload.payeeAddress)
    }

    @Test
    void publishingGoesOutUnderOurOwnKeyWithoutBeingToldWhichOneThatIs() {
        def (ObservationPublisher publisher, StubOracleService oracleService, StubPlatformPublisher platform) = built()

        SubmittedTransaction result = publisher.publish(SUITE_ID, "preprod")

        assertEquals(OUR_KEY_HASH, platform.published.publisherKeyHash)
        assertEquals(OUR_KEY_HASH, oracleService.listedFor)
        assertEquals(FEED_TX, platform.published.oracleUtxo.txHash)
        assertEquals(true, result.accepted)
    }

    @Test
    void aDeploymentWithNoKeyIsToldToUseAWalletRatherThanFailingDeeperIn() {
        def (ObservationPublisher publisher) = built(configured: false)

        IllegalStateException thrown = assertThrows(IllegalStateException) { publisher.publish(SUITE_ID, "preprod") }
        assertTrue(thrown.message.contains("holds no publisher key"), thrown.message)
        assertTrue(thrown.message.contains("sign it with a wallet"), thrown.message)
    }

    @Test
    void aFeedIsOpenedUnderTheSameNameTheObservationWouldBePublishedOn() {
        def (ObservationPublisher publisher, StubOracleService oracleService) = built()

        publisher.prepareOpening(SUITE_ID, "preprod", OUR_KEY_HASH, WALLET, BigInteger.valueOf(2_000_000L))

        assertEquals(FEED_ID, oracleService.opened.payload.feedId)
        assertEquals(TestSuiteObserver.subjectHexOf(SUITE_ID), oracleService.opened.payload.subjectHex)
        assertEquals("pass", oracleService.opened.payload.result)
        assertEquals(BigInteger.valueOf(2_000_000L), oracleService.opened.oracleLovelace)
    }

    @Test
    void openingAFeedDoesNotNeedItToBeOpenAlready() {
        def (ObservationPublisher publisher, StubOracleService oracleService) = built(feeds: [])

        publisher.prepareOpening(SUITE_ID, "preprod", OUR_KEY_HASH, WALLET, null)

        assertEquals(FEED_ID, oracleService.opened.payload.feedId)
        assertEquals(null, oracleService.listedFor)
    }

    @Test
    void thePlatformOpensAFeedUnderItsOwnKeyWithoutBeingToldWhichOneThatIs() {
        def (ObservationPublisher publisher, StubOracleService oracleService, StubPlatformPublisher platform) = built()

        SubmittedTransaction result = publisher.open(SUITE_ID, "preprod", BigInteger.valueOf(2_000_000L))

        assertEquals(OUR_KEY_HASH, platform.opened.publisherKeyHash)
        assertEquals(FEED_ID, platform.opened.payload.feedId)
        assertEquals("opentxid", result.transactionId)
    }

    @Test
    void aDeploymentWithNoKeyCannotOpenAFeedOnItsOwnEither() {
        def (ObservationPublisher publisher) = built(configured: false)

        IllegalStateException thrown = assertThrows(IllegalStateException) {
            publisher.open(SUITE_ID, "preprod", null)
        }
        assertTrue(thrown.message.contains("holds no publisher key"), thrown.message)
        assertTrue(thrown.message.contains("open a feed for an observation"), thrown.message)
    }

    @Test
    void theUnsignedPathTellsTheBuilderWhichWalletIsPayingForIt() {
        def (ObservationPublisher publisher, StubOracleService oracleService) = built()

        publisher.prepare(SUITE_ID, "preprod", OUR_KEY_HASH, WALLET)

        assertEquals(WALLET, oracleService.prepared.publisherAddress)
    }

    @Test
    void openingAFeedUnsignedAlsoSaysWhichWalletIsPayingForIt() {
        def (ObservationPublisher publisher, StubOracleService oracleService) = built()

        publisher.prepareOpening(SUITE_ID, "preprod", OUR_KEY_HASH, WALLET, null)

        assertEquals(WALLET, oracleService.opened.publisherAddress)
    }

    @Test
    void anUnsignedRequestWithNoWalletSaysSoRatherThanFailingDeepInFundingSelection() {
        def (ObservationPublisher publisher, StubOracleService oracleService) = built()

        IllegalArgumentException thrown = assertThrows(IllegalArgumentException) {
            publisher.prepare(SUITE_ID, "preprod", OUR_KEY_HASH, null)
        }
        assertTrue(thrown.message.contains("publisherAddress is required"), thrown.message)
        assertTrue(thrown.message.contains("without /transaction"), thrown.message)
        assertEquals(null, oracleService.prepared)
    }

    @Test
    void aBlankWalletIsNoWalletAtAll() {
        def (ObservationPublisher publisher) = built()

        assertThrows(IllegalArgumentException) {
            publisher.prepareOpening(SUITE_ID, "preprod", OUR_KEY_HASH, "   ", null)
        }
    }

    @Test
    void thePlatformPaysFromItsOwnAddressSoItIsNeverAskedForOne() {
        def (ObservationPublisher publisher, StubOracleService oracleService, StubPlatformPublisher platform) = built()

        publisher.publish(SUITE_ID, "preprod")
        publisher.open(SUITE_ID, "preprod", null)

        assertEquals(null, platform.published.publisherAddress)
        assertEquals(null, platform.opened.publisherAddress)
    }

    @Test
    void aKeyThatCannotBeReachedIsNotMistakenForNotHavingOne() {
        def (ObservationPublisher publisher) = built(problem: "the server answered 403")

        IllegalStateException thrown = assertThrows(IllegalStateException) { publisher.publish(SUITE_ID, "preprod") }
        assertTrue(thrown.message.contains("cannot reach the publisher key"), thrown.message)
        assertTrue(thrown.message.contains("403"), thrown.message)
    }

    @Test
    void aSuiteThatCannotBeObservedStopsBeforeAnythingIsBuilt() {
        def (ObservationPublisher publisher, StubOracleService oracleService) = built(observation: null)

        assertThrows(IllegalArgumentException) { publisher.prepare(SUITE_ID, "preprod", OUR_KEY_HASH, WALLET) }
        assertEquals(null, oracleService.prepared)
    }
}

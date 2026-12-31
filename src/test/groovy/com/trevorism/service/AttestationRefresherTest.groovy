package com.trevorism.service

import com.trevorism.model.AttestationRefresh
import com.trevorism.model.LiveFeed
import com.trevorism.model.OpenBounty
import com.trevorism.model.OracleScript
import com.trevorism.model.PublisherIdentity
import com.trevorism.model.SubmittedTransaction
import com.trevorism.model.SuiteObservation
import com.trevorism.model.UtxoReference
import org.junit.jupiter.api.Test

import java.util.concurrent.Callable
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

import static com.trevorism.service.AttestationDemandTest.FEED_ID
import static com.trevorism.service.AttestationDemandTest.MIN_INTERVAL
import static com.trevorism.service.AttestationDemandTest.OUR_POLICY
import static com.trevorism.service.AttestationDemandTest.SOMEONE_ELSES_POLICY
import static com.trevorism.service.AttestationDemandTest.SUITE_ID
import static com.trevorism.service.AttestationDemandTest.bounty
import static com.trevorism.service.AttestationDemandTest.observation
import static com.trevorism.service.AttestationDemandTest.onChain
import static org.junit.jupiter.api.Assertions.assertEquals
import static org.junit.jupiter.api.Assertions.assertThrows
import static org.junit.jupiter.api.Assertions.assertTrue

class AttestationRefresherTest {

    static final String OUR_KEY_HASH = "1752bc1f33e07550b9a92ca694669b28046ec0acc62d4ea75fff2bf0"
    static final long MIN_LOVELACE = 5_000_000L

    static class StubOracleService extends OracleService {
        List<LiveFeed> feeds

        StubOracleService(List<LiveFeed> feeds) {
            super(new UtxoResolver(), null, "", ValidityWindow.DEFAULT_MAX_OBSERVATION_AGE_MILLIS)
            this.feeds = feeds
        }

        @Override
        OracleScript describe(String networkName, String publisherKeyHash) {
            return new OracleScript(networkName, publisherKeyHash, "addr_test1w", "aa".repeat(28), OUR_POLICY)
        }

        @Override
        List<LiveFeed> listFeeds(String networkName, String publisherKeyHash) {
            return feeds
        }
    }

    static class StubPlatformPublisher extends PlatformPublisher {
        boolean configured
        String problem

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

        List<UtxoReference> retired = []
        RuntimeException retireFailure

        @Override
        SubmittedTransaction retire(String networkName, UtxoReference oracleUtxo) {
            if (retireFailure) {
                throw retireFailure
            }
            retired << oracleUtxo
            return new SubmittedTransaction("retire-${retired.size()}".toString(), networkName, true, null)
        }
    }

    static class StubObservationPublisher extends ObservationPublisher {
        SuiteObservation answer
        RuntimeException observeFailure
        RuntimeException publishFailure
        String refusal
        List<String> publishedSuites = []

        StubObservationPublisher(SuiteObservation answer = observation()) {
            super(null, null, null, "github:trevorism")
            this.answer = answer
        }

        @Override
        SuiteObservation observe(String suiteId) {
            if (observeFailure) {
                throw observeFailure
            }
            return answer
        }

        @Override
        SubmittedTransaction publish(String suiteId, String networkName) {
            if (publishFailure) {
                throw publishFailure
            }
            publishedSuites.add(suiteId)
            return new SubmittedTransaction("tx-${publishedSuites.size()}", networkName, !refusal, refusal)
        }
    }

    static class StubBountyBoard extends BountyBoard {
        List<OpenBounty> bounties

        StubBountyBoard(List<OpenBounty> bounties) {
            super(null, "https://escrow.trade.trevorism.com")
            this.bounties = bounties
        }

        @Override
        List<OpenBounty> openOn(String networkName) {
            return bounties
        }
    }

    static class RecordingSweeper extends PayoutSweeper {
        boolean enabled
        List<List<LiveFeed>> sweptWith = []

        RecordingSweeper(boolean enabled) {
            super(null, null, null, null, null)
            this.enabled = enabled
        }

        @Override
        boolean sweepsOn(String networkName) {
            return enabled
        }

        @Override
        void sweep(String networkName, List<OpenBounty> bounties, List<LiveFeed> feeds, String feedPolicyId,
                   long nowMillis, BigInteger minLovelace, AttestationRefresh answer) {
            sweptWith.add(feeds)
            answer.claimed.add(new SubmittedTransaction("claim-1", networkName, true, null))
        }
    }

    static class ScriptedConfirmation extends PublishConfirmation {
        List<LiveFeed> after
        int awaited = 0

        ScriptedConfirmation(List<LiveFeed> after) {
            super(null, null)
            this.after = after
        }

        @Override
        List<LiveFeed> await(String networkName, String keyHash, List<SubmittedTransaction> published,
                             List<LiveFeed> before) {
            awaited++
            return after ?: before
        }
    }

    static class StubWorkBounties extends WorkBounties {
        WorkOutcome outcome = WorkOutcome.declinedBecause("work item declined")
        List<List> served = []

        StubWorkBounties() {
            super(null, null, null)
        }

        @Override
        WorkOutcome serve(OpenBounty bounty, LiveFeed current, String networkName, long nowMillis, BigInteger minLovelace) {
            served << [bounty.feedName, current, networkName, nowMillis, minLovelace]
            return outcome
        }
    }

    static class PinnedRefresher extends AttestationRefresher {

        PinnedRefresher(OracleService oracleService, PlatformPublisher platformPublisher, ObservationPublisher publisher,
                        BountyBoard bountyBoard, PublishingPolicy policy, PayoutSweeper sweeper,
                        PublishConfirmation confirmation, WorkBounties workBounties = new StubWorkBounties()) {
            super(oracleService, platformPublisher, publisher, bountyBoard, policy, sweeper, confirmation, workBounties)
        }

        @Override
        protected long clock() {
            return AttestationDemandTest.NOW
        }
    }

    static List built(Map options = [:]) {
        StubOracleService oracleService = new StubOracleService(
                options.containsKey("feeds") ? (List<LiveFeed>) options.feeds : [onChain()])
        StubPlatformPublisher platform = new StubPlatformPublisher(
                options.containsKey("configured") ? (boolean) options.configured : true,
                (String) options.problem)
        StubObservationPublisher publisher = new StubObservationPublisher(
                options.containsKey("observation") ? (SuiteObservation) options.observation : observation())
        publisher.observeFailure = (RuntimeException) options.observeFailure
        publisher.publishFailure = (RuntimeException) options.publishFailure
        publisher.refusal = (String) options.refusal
        StubBountyBoard board = new StubBountyBoard(
                options.containsKey("bounties") ? (List<OpenBounty>) options.bounties : [bounty()])
        int cap = options.containsKey("cap") ? (int) options.cap : 3
        PublishingPolicy policy = new PublishingPolicy(MIN_LOVELACE, MIN_INTERVAL, cap)
        RecordingSweeper sweeper = new RecordingSweeper(options.sweeps as boolean)
        ScriptedConfirmation confirmation = new ScriptedConfirmation((List<LiveFeed>) options.confirmedFeeds)
        StubWorkBounties work = new StubWorkBounties()
        if (options.workOutcome) {
            work.outcome = (WorkOutcome) options.workOutcome
        }
        return [new PinnedRefresher(oracleService, platform, publisher, board, policy, sweeper, confirmation, work),
                publisher, sweeper, confirmation, work, platform]
    }

    @Test
    void whereSweepingIsOffARefreshOnlyPublishes() {
        def (AttestationRefresher refresher, StubObservationPublisher publisher, RecordingSweeper sweeper,
             ScriptedConfirmation confirmation) = built()

        AttestationRefresh answer = refresher.refresh("preprod")

        assertEquals(1, answer.published.size())
        assertTrue(sweeper.sweptWith.isEmpty())
        assertEquals(0, confirmation.awaited)
        assertTrue(answer.claimed.isEmpty())
    }

    @Test
    void whereSweepingIsOnTheClaimIsBuiltAgainstTheFeedsAsTheyStandOnceThePublishLands() {
        LiveFeed landed = AttestationDemandTest.onChain(AttestationDemandTest.OBSERVED_AT)
        landed.utxo = new UtxoReference(txHash: "tx-1", outputIndex: 0)
        def (AttestationRefresher refresher, StubObservationPublisher publisher, RecordingSweeper sweeper,
             ScriptedConfirmation confirmation) = built(sweeps: true, confirmedFeeds: [landed])

        AttestationRefresh answer = refresher.refresh("preprod")

        assertEquals(1, confirmation.awaited)
        assertEquals("tx-1", sweeper.sweptWith[0][0].utxo.txHash)
        assertEquals(1, answer.claimed.size())
        assertTrue(answer.unclaimed.isEmpty(), answer.unclaimed.toString())
    }

    @Test
    void aPublishThatHasNotLandedInTimeIsSaidSoAndTheSweepStillRunsOnWhatIsThere() {
        def (AttestationRefresher refresher, StubObservationPublisher publisher, RecordingSweeper sweeper) =
        built(sweeps: true)

        AttestationRefresh answer = refresher.refresh("preprod")

        assertEquals(1, sweeper.sweptWith.size())
        assertTrue(answer.unclaimed.first().contains("had not reached the chain in time"), answer.unclaimed.toString())
    }

    @Test
    void aBountyAlreadyAttestedIsSweptWithoutWaitingOnAnything() {
        def (AttestationRefresher refresher, StubObservationPublisher publisher, RecordingSweeper sweeper) =
        built(sweeps: true, bounties: [bounty(openedAt: AttestationDemandTest.ON_CHAIN_AT)],
                feeds: [AttestationDemandTest.onChain(AttestationDemandTest.OBSERVED_AT)])

        AttestationRefresh answer = refresher.refresh("preprod")

        assertTrue(answer.published.isEmpty())
        assertEquals(1, sweeper.sweptWith.size())
        assertTrue(answer.unclaimed.isEmpty(), answer.unclaimed.toString())
    }

    @Test
    void aFundedBountyOnAStaleFeedIsPaidForWithAFreshAttestation() {
        def (AttestationRefresher refresher, StubObservationPublisher publisher) = built()

        AttestationRefresh answer = refresher.refresh("preprod")

        assertEquals(1, answer.considered)
        assertEquals(1, answer.published.size())
        assertEquals([SUITE_ID], publisher.publishedSuites)
        assertTrue(answer.declined.isEmpty(), answer.declined.toString())
    }

    @Test
    void nothingIsPublishedWhenNoBountyIsOpen() {
        def (AttestationRefresher refresher, StubObservationPublisher publisher) = built(bounties: [])

        AttestationRefresh answer = refresher.refresh("preprod")

        assertEquals(0, answer.considered)
        assertTrue(answer.published.isEmpty())
        assertTrue(publisher.publishedSuites.isEmpty())
    }

    @Test
    void aBountyTrustingAnotherPublisherCostsThisOracleNothing() {
        def (AttestationRefresher refresher, StubObservationPublisher publisher) =
        built(bounties: [bounty(feedPolicyId: SOMEONE_ELSES_POLICY)])

        AttestationRefresh answer = refresher.refresh("preprod")

        assertTrue(publisher.publishedSuites.isEmpty())
        assertTrue(answer.declined.first().contains("does not mint"), answer.declined.toString())
    }

    @Test
    void aBountyNamingAFeedThisPublisherNeverOpenedIsDeclined() {
        def (AttestationRefresher refresher, StubObservationPublisher publisher) = built(feeds: [])

        AttestationRefresh answer = refresher.refresh("preprod")

        assertTrue(publisher.publishedSuites.isEmpty())
        assertTrue(answer.declined.first().contains("has not opened"), answer.declined.toString())
    }

    @Test
    void aSubjectThatIsNotASuiteIdIsDeclinedBeforeTheTestingServiceIsAsked() {
        def (AttestationRefresher refresher, StubObservationPublisher publisher) =
        built(bounties: [bounty(subjectHex: "zzzz")])

        AttestationRefresh answer = refresher.refresh("preprod")

        assertTrue(publisher.publishedSuites.isEmpty())
        assertTrue(answer.declined.first().contains("not a registered test suite"), answer.declined.toString())
    }

    @Test
    void onlyOneAttestationIsPublishedPerFeedPerCall() {
        def (AttestationRefresher refresher, StubObservationPublisher publisher) =
        built(bounties: [bounty(lovelace: BigInteger.valueOf(9_000_000L)), bounty()])

        AttestationRefresh answer = refresher.refresh("preprod")

        assertEquals(2, answer.considered)
        assertEquals(1, answer.published.size())
        assertTrue(answer.declined.first().contains("shares a feed"), answer.declined.toString())
    }

    @Test
    void theCapStopsOneCallFromSpendingWithoutBound() {
        List<LiveFeed> feeds = [onChain(), otherFeed()]
        def (AttestationRefresher refresher, StubObservationPublisher publisher) =
        built(feeds: feeds, cap: 0, bounties: [bounty()])

        AttestationRefresh answer = refresher.refresh("preprod")

        assertTrue(publisher.publishedSuites.isEmpty())
        assertTrue(answer.declined.first().contains("at most 0 feeds"), answer.declined.toString())
    }

    @Test
    void aSuiteThatCannotBeObservedIsReportedRatherThanThrown() {
        def (AttestationRefresher refresher, StubObservationPublisher publisher) =
        built(observeFailure: new IllegalArgumentException("Test suite has never run"))

        AttestationRefresh answer = refresher.refresh("preprod")

        assertTrue(publisher.publishedSuites.isEmpty())
        assertTrue(answer.declined.first().contains("could not be observed"), answer.declined.toString())
    }

    @Test
    void aFailedPublishIsReportedAgainstTheBountyItWouldHavePaid() {
        def (AttestationRefresher refresher) =
        built(publishFailure: new IllegalStateException("Koios is unreachable"))

        AttestationRefresh answer = refresher.refresh("preprod")

        assertTrue(answer.published.isEmpty())
        assertTrue(answer.declined.first().contains("publishing failed"), answer.declined.toString())
    }

    @Test
    void aPublishTheNetworkRefusedIsReportedWithTheNodesReasonRatherThanAsPublished() {
        def (AttestationRefresher refresher) = built(refusal: "BadInputsUTxO")

        AttestationRefresh answer = refresher.refresh("preprod")

        assertTrue(answer.published.isEmpty())
        assertTrue(answer.declined.first().contains("the network refused the attestation: BadInputsUTxO"),
                answer.declined.toString())
    }

    @Test
    void aRefusedPublishLeavesTheFeedUnservedSoAnotherBountyOnItStillGetsItsTurn() {
        def (AttestationRefresher refresher, StubObservationPublisher publisher) =
        built(refusal: "BadInputsUTxO", bounties: [bounty(lovelace: BigInteger.valueOf(9_000_000L)), bounty()])

        AttestationRefresh answer = refresher.refresh("preprod")

        assertEquals(2, publisher.publishedSuites.size())
        assertTrue(answer.declined.every { String reason -> reason.contains("refused the attestation") },
                answer.declined.toString())
    }

    @Test
    void aDeploymentWithNoKeyHasNoFeedsOfItsOwnToRefresh() {
        def (AttestationRefresher refresher) = built(configured: false)

        assertTrue(assertThrows(IllegalStateException) { refresher.refresh("preprod") }
                .message.contains("no publisher key"))
    }

    @Test
    void aDeploymentThatCannotReachItsKeySaysSoRatherThanPretendingThereIsNothingToDo() {
        def (AttestationRefresher refresher) = built(problem: "403 from Secret Manager")

        assertTrue(assertThrows(IllegalStateException) { refresher.refresh("preprod") }
                .message.contains("403 from Secret Manager"))
    }

    static class HeldOracle extends StubOracleService {
        final CountDownLatch entered = new CountDownLatch(1)
        final CountDownLatch release = new CountDownLatch(1)
        final AtomicInteger passes = new AtomicInteger()

        HeldOracle() {
            super([onChain()])
        }

        @Override
        List<LiveFeed> listFeeds(String networkName, String publisherKeyHash) {
            if (passes.incrementAndGet() == 1) {
                entered.countDown()
                release.await(10, TimeUnit.SECONDS)
            }
            return feeds
        }
    }

    static AttestationRefresher heldRefresher(HeldOracle oracle) {
        return new PinnedRefresher(oracle, new StubPlatformPublisher(), new StubObservationPublisher(),
                new StubBountyBoard([]), new PublishingPolicy(MIN_LOVELACE, MIN_INTERVAL, 3),
                new RecordingSweeper(false), new ScriptedConfirmation(null))
    }

    @Test
    void aRefreshArrivingWhileAnotherRunsIsToldSoAndCausesExactlyOneMorePass() {
        HeldOracle oracle = new HeldOracle()
        AttestationRefresher refresher = heldRefresher(oracle)
        ExecutorService pool = Executors.newSingleThreadExecutor()
        Future<AttestationRefresh> first = pool.submit({ -> refresher.refresh("preprod") } as Callable<AttestationRefresh>)
        assertTrue(oracle.entered.await(10, TimeUnit.SECONDS))

        AttestationRefresh second = refresher.refresh("preprod")
        AttestationRefresh third = refresher.refresh("preprod")
        oracle.release.countDown()
        first.get(10, TimeUnit.SECONDS)
        pool.shutdown()

        assertTrue(second.declined.first().contains("already running"), second.declined.toString())
        assertTrue(third.declined.first().contains("already running"))
        assertEquals(2, oracle.passes.get())
    }

    @Test
    void onceARefreshFinishesTheNextOneRunsNormally() {
        HeldOracle oracle = new HeldOracle()
        oracle.release.countDown()
        AttestationRefresher refresher = heldRefresher(oracle)

        refresher.refresh("preprod")
        AttestationRefresh later = refresher.refresh("preprod")

        assertTrue(later.declined.every { String reason -> !reason.contains("already running") })
        assertEquals(2, oracle.passes.get())
    }

    @Test
    void aRefreshOnAnotherNetworkIsNotHeldUpByThisOne() {
        HeldOracle oracle = new HeldOracle()
        AttestationRefresher refresher = heldRefresher(oracle)
        ExecutorService pool = Executors.newSingleThreadExecutor()
        Future<AttestationRefresh> first = pool.submit({ -> refresher.refresh("preprod") } as Callable<AttestationRefresh>)
        assertTrue(oracle.entered.await(10, TimeUnit.SECONDS))

        AttestationRefresh elsewhere = refresher.refresh("preview")
        oracle.release.countDown()
        first.get(10, TimeUnit.SECONDS)
        pool.shutdown()

        assertTrue(elsewhere.declined.every { String reason -> !reason.contains("already running") })
    }

    static LiveFeed otherFeed() {
        LiveFeed feed = onChain()
        feed.feedName = "${FEED_ID}:other"
        return feed
    }

    static final String WORK_FEED = "work:917267905328938830"

    static OpenBounty workBounty(Map overrides = [:]) {
        return bounty([feedName: WORK_FEED, subjectHex: WorkObserver.subjectHexOf("917267905328938830"),
                       required: "resolved"] + overrides)
    }

    @Test
    void aWorkBountyGoesToWorkBountiesEvenBeforeItsFeedExists() {
        def (AttestationRefresher refresher, StubObservationPublisher publisher, RecordingSweeper sweeper,
             ScriptedConfirmation confirmation, StubWorkBounties work) = built(bounties: [workBounty()],
                workOutcome: WorkOutcome.publishedBy(new SubmittedTransaction("work-tx", "preprod", true, null)))

        AttestationRefresh answer = refresher.refresh("preprod")

        assertEquals(["work-tx"], answer.published*.transactionId)
        assertEquals(1, work.served.size())
        assertEquals(WORK_FEED, work.served[0][0])
        assertEquals(null, work.served[0][1])
        assertEquals(AttestationDemandTest.NOW, work.served[0][3])
        assertTrue(publisher.publishedSuites.isEmpty())
    }

    @Test
    void aWorkBountyIsHandedTheFeedThatAlreadyCarriesItsItem() {
        LiveFeed existing = new LiveFeed(feedName: WORK_FEED, feedPolicyId: OUR_POLICY,
                utxo: new UtxoReference(txHash: "ff".repeat(32), outputIndex: 0), sequence: 1L, observedAt: 1L)
        def (AttestationRefresher refresher, StubObservationPublisher publisher, RecordingSweeper sweeper,
             ScriptedConfirmation confirmation, StubWorkBounties work) = built(bounties: [workBounty()],
                feeds: [onChain(), existing])

        refresher.refresh("preprod")

        assertEquals(existing, work.served[0][1])
    }

    @Test
    void aDeclinedWorkBountyIsReportedWithWorkBountiesReason() {
        def (AttestationRefresher refresher) = built(bounties: [workBounty()],
                workOutcome: WorkOutcome.declinedBecause("work:917267905328938830 waits on a payout claim"))

        AttestationRefresh answer = refresher.refresh("preprod")

        assertTrue(answer.published.isEmpty())
        assertEquals(["work:917267905328938830 waits on a payout claim"], answer.declined)
    }

    @Test
    void twoBountiesOnOneWorkItemPublishItOnlyOnce() {
        def (AttestationRefresher refresher, StubObservationPublisher publisher, RecordingSweeper sweeper,
             ScriptedConfirmation confirmation, StubWorkBounties work) = built(
                bounties: [workBounty(lovelace: 9_000_000G), workBounty(lovelace: 8_000_000G)],
                workOutcome: WorkOutcome.publishedBy(new SubmittedTransaction("work-tx", "preprod", true, null)))

        AttestationRefresh answer = refresher.refresh("preprod")

        assertEquals(1, work.served.size())
        assertEquals(1, answer.published.size())
        assertTrue(answer.declined[0].contains("shares a feed"), answer.declined.toString())
    }

    @Test
    void aWorkBountyOnSomeoneElsesFeedsNeverReachesWorkBounties() {
        def (AttestationRefresher refresher, StubObservationPublisher publisher, RecordingSweeper sweeper,
             ScriptedConfirmation confirmation, StubWorkBounties work) = built(
                bounties: [workBounty(feedPolicyId: SOMEONE_ELSES_POLICY)])

        refresher.refresh("preprod")

        assertTrue(work.served.isEmpty())
    }

    static LiveFeed workFeed(String itemId, String txHash = "ee".repeat(32)) {
        return new LiveFeed(feedName: "work:${itemId}".toString(), feedPolicyId: OUR_POLICY,
                utxo: new UtxoReference(txHash: txHash, outputIndex: 0), sequence: 1L, observedAt: 1L)
    }

    static OpenBounty workBountyFor(String itemId, Map overrides = [:]) {
        return bounty([feedName: "work:${itemId}".toString(), subjectHex: WorkObserver.subjectHexOf(itemId),
                       required: "resolved"] + overrides)
    }

    @Test
    void aScopedRefreshServesOnlyTheBountiesOnTheFeedsItWasAskedAbout() {
        def (AttestationRefresher refresher, StubObservationPublisher publisher, RecordingSweeper sweeper,
             ScriptedConfirmation confirmation, StubWorkBounties work) = built(bounties: [bounty(), workBounty()])

        AttestationRefresh answer = refresher.refresh("preprod", [WORK_FEED] as Set)

        assertEquals(1, answer.considered)
        assertEquals([WORK_FEED], work.served*.getAt(0))
        assertTrue(publisher.publishedSuites.isEmpty())
    }

    @Test
    void aRequestArrivingDuringAScopedRefreshEarnsAFullPass() {
        HeldOracle oracle = new HeldOracle()
        AttestationRefresher refresher = new PinnedRefresher(oracle, new StubPlatformPublisher(), new StubObservationPublisher(),
                new StubBountyBoard([bounty(), workBounty()]), new PublishingPolicy(MIN_LOVELACE, MIN_INTERVAL, 3),
                new RecordingSweeper(false), new ScriptedConfirmation(null), new StubWorkBounties())
        ExecutorService pool = Executors.newSingleThreadExecutor()
        Future<AttestationRefresh> first = pool.submit(
                { -> refresher.refresh("preprod", [WORK_FEED] as Set) } as Callable<AttestationRefresh>)
        assertTrue(oracle.entered.await(10, TimeUnit.SECONDS))

        AttestationRefresh second = refresher.refresh("preprod")
        oracle.release.countDown()
        AttestationRefresh firstAnswer = first.get(10, TimeUnit.SECONDS)
        pool.shutdown()

        assertTrue(second.declined.first().contains("already running"), second.declined.toString())
        assertEquals(2, oracle.passes.get())
        assertEquals(2, firstAnswer.considered)
    }

    @Test
    void anIdleWorkFeedIsRetiredOnceNoOpenBountyDependsOnIt() {
        LiveFeed idle = workFeed("111")
        def (AttestationRefresher refresher, StubObservationPublisher publisher, RecordingSweeper sweeper,
             ScriptedConfirmation confirmation, StubWorkBounties work, StubPlatformPublisher platform) =
                built(sweeps: true, bounties: [], feeds: [onChain(), idle])

        AttestationRefresh answer = refresher.refresh("preprod")

        assertEquals([idle.utxo], platform.retired)
        assertEquals(["retire-1"], answer.retired*.transactionId)
    }

    @Test
    void aWorkFeedAnOpenBountyDependsOnIsKept() {
        def (AttestationRefresher refresher, StubObservationPublisher publisher, RecordingSweeper sweeper,
             ScriptedConfirmation confirmation, StubWorkBounties work, StubPlatformPublisher platform) =
                built(sweeps: true, bounties: [workBountyFor("111")], feeds: [workFeed("111")])

        refresher.refresh("preprod")

        assertTrue(platform.retired.isEmpty())
    }

    @Test
    void bountiesThatExpiredOrTrustAnotherOracleDoNotKeepAWorkFeedOpen() {
        def (AttestationRefresher refresher, StubObservationPublisher publisher, RecordingSweeper sweeper,
             ScriptedConfirmation confirmation, StubWorkBounties work, StubPlatformPublisher platform) =
                built(sweeps: true, feeds: [workFeed("111", "a1".repeat(32)), workFeed("222", "b2".repeat(32))],
                        bounties: [workBountyFor("111", [expired: true]),
                                   workBountyFor("222", [feedPolicyId: SOMEONE_ELSES_POLICY])])

        refresher.refresh("preprod")

        assertEquals(["a1".repeat(32), "b2".repeat(32)] as Set, platform.retired*.txHash as Set)
    }

    @Test
    void aSuiteFeedIsNeverRetiredEvenWithNoBountyOnIt() {
        def (AttestationRefresher refresher, StubObservationPublisher publisher, RecordingSweeper sweeper,
             ScriptedConfirmation confirmation, StubWorkBounties work, StubPlatformPublisher platform) =
                built(sweeps: true, bounties: [], feeds: [onChain()])

        refresher.refresh("preprod")

        assertTrue(platform.retired.isEmpty())
    }

    @Test
    void nothingIsRetiredWhereSweepingIsOffOrTheRefreshIsScoped() {
        def (AttestationRefresher off, StubObservationPublisher p1, RecordingSweeper s1, ScriptedConfirmation c1,
             StubWorkBounties w1, StubPlatformPublisher offPlatform) = built(bounties: [], feeds: [workFeed("111")])
        off.refresh("preprod")

        def (AttestationRefresher scoped, StubObservationPublisher p2, RecordingSweeper s2, ScriptedConfirmation c2,
             StubWorkBounties w2, StubPlatformPublisher scopedPlatform) =
                built(sweeps: true, bounties: [], feeds: [workFeed("111")])
        scoped.refresh("preprod", ["work:222"] as Set)

        assertTrue(offPlatform.retired.isEmpty())
        assertTrue(scopedPlatform.retired.isEmpty())
    }

    @Test
    void aRefreshRetiresAtMostThreeIdleFeedsAndSaysHowManyWait() {
        List<LiveFeed> idle = (1..5).collect { int n -> workFeed("${n}".toString(), "${n}".repeat(64)) }
        def (AttestationRefresher refresher, StubObservationPublisher publisher, RecordingSweeper sweeper,
             ScriptedConfirmation confirmation, StubWorkBounties work, StubPlatformPublisher platform) =
                built(sweeps: true, bounties: [], feeds: idle)

        AttestationRefresh answer = refresher.refresh("preprod")

        assertEquals(AttestationRefresher.MAX_RETIREMENTS_PER_REFRESH, platform.retired.size())
        assertTrue(answer.unretired.last().contains("2 more idle work feeds"), answer.unretired.toString())
    }

    @Test
    void aFeedThatCannotBeRetiredIsReportedRatherThanThrown() {
        def (AttestationRefresher refresher, StubObservationPublisher publisher, RecordingSweeper sweeper,
             ScriptedConfirmation confirmation, StubWorkBounties work, StubPlatformPublisher platform) =
                built(sweeps: true, bounties: [], feeds: [workFeed("111")])
        platform.retireFailure = new IllegalStateException("the publisher cannot cover the fee")

        AttestationRefresh answer = refresher.refresh("preprod")

        assertTrue(answer.retired.isEmpty())
        assertTrue(answer.unretired[0].contains("work:111 could not be retired: the publisher cannot cover the fee"),
                answer.unretired.toString())
    }
}

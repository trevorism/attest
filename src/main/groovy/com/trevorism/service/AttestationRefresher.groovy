package com.trevorism.service

import com.trevorism.model.AttestationRefresh
import com.trevorism.model.LiveFeed
import com.trevorism.model.OpenBounty
import com.trevorism.model.PublisherIdentity
import com.trevorism.model.SubmittedTransaction
import com.trevorism.model.SuiteObservation
import groovy.transform.TypeChecked
import jakarta.inject.Singleton

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

@Singleton
@TypeChecked
class AttestationRefresher {

    private final OracleService oracleService
    private final PlatformPublisher platformPublisher
    private final ObservationPublisher publisher
    private final BountyBoard bountyBoard
    private final PublishingPolicy policy
    private final PayoutSweeper sweeper
    private final PublishConfirmation confirmation
    private final WorkBounties workBounties
    private final ConcurrentHashMap<String, AtomicBoolean> running = new ConcurrentHashMap<>()
    private final ConcurrentHashMap<String, AtomicBoolean> askedAgain = new ConcurrentHashMap<>()

    AttestationRefresher(OracleService oracleService, PlatformPublisher platformPublisher,
                         ObservationPublisher publisher, BountyBoard bountyBoard, PublishingPolicy policy,
                         PayoutSweeper sweeper, PublishConfirmation confirmation, WorkBounties workBounties) {
        this.oracleService = oracleService
        this.platformPublisher = platformPublisher
        this.publisher = publisher
        this.bountyBoard = bountyBoard
        this.policy = policy
        this.sweeper = sweeper
        this.confirmation = confirmation
        this.workBounties = workBounties
    }

    AttestationRefresh refresh(String networkName) {
        String key = networkName?.trim()?.toLowerCase() ?: ""
        running.putIfAbsent(key, new AtomicBoolean())
        askedAgain.putIfAbsent(key, new AtomicBoolean())
        AtomicBoolean busy = running.get(key)
        AtomicBoolean again = askedAgain.get(key)
        if (!busy.compareAndSet(false, true)) {
            again.set(true)
            return new AttestationRefresh(network: networkName, declined: [("A refresh is already running on " +
                    "${networkName}; it will make one more pass when it finishes, which covers this one").toString()])
        }
        try {
            AttestationRefresh answer = null
            while (answer == null || again.getAndSet(false)) {
                answer = combined(answer, refreshOnce(networkName))
            }
            return answer
        } finally {
            busy.set(false)
        }
    }

    private static AttestationRefresh combined(AttestationRefresh earlier, AttestationRefresh later) {
        if (earlier == null) {
            return later
        }
        later.published.addAll(0, earlier.published)
        later.claimed.addAll(0, earlier.claimed)
        return later
    }

    private AttestationRefresh refreshOnce(String networkName) {
        String keyHash = ourKeyHash(networkName)
        String feedPolicyId = oracleService.describe(networkName, keyHash).feedPolicyId
        List<LiveFeed> feeds = oracleService.listFeeds(networkName, keyHash)
        List<OpenBounty> bounties = bountyBoard.openOn(networkName)

        AttestationRefresh answer = new AttestationRefresh(network: networkName, considered: bounties.size())
        Set<String> served = new HashSet<>()
        long now = clock()

        for (OpenBounty bounty : AttestationDemand.mostValuableFirst(bounties)) {
            serve(bounty, feeds, feedPolicyId, networkName, now, served, answer)
        }
        if (sweeper.sweepsOn(networkName)) {
            sweepOnceConfirmed(networkName, keyHash, feeds, bounties, feedPolicyId, answer)
        }
        return answer
    }

    private void sweepOnceConfirmed(String networkName, String keyHash, List<LiveFeed> feeds,
                                    List<OpenBounty> bounties, String feedPolicyId, AttestationRefresh answer) {
        List<LiveFeed> current = confirmation.await(networkName, keyHash, answer.published, feeds)
        if (!PublishConfirmation.confirmed(current, answer.published)) {
            answer.unclaimed.add("An attestation this call published had not reached the chain in time, so the " +
                    "bounties it settles were not claimed; refresh again to claim them")
        }
        sweeper.sweep(networkName, bounties, current, feedPolicyId, clock(),
                policy.minBountyLovelace, answer)
    }

    private void serve(OpenBounty bounty, List<LiveFeed> feeds, String feedPolicyId, String networkName,
                       long now, Set<String> served, AttestationRefresh answer) {
        String name = "${bounty.feedName} / ${bounty.subjectHex}"
        if (!AttestationDemand.trustsOurFeeds(bounty, feedPolicyId)) {
            answer.declined.add("${name} trusts feed tokens this publisher does not mint".toString())
            return
        }
        if (served.contains(bounty.feedName)) {
            answer.declined.add(("${name} shares a feed with a bounty already served by this call; " +
                    "refresh again now that the feed has moved").toString())
            return
        }
        if (answer.published.size() >= policy.maxFeedsPerRefresh) {
            answer.declined.add(("${name} was not reached; this call publishes at most " +
                    "${policy.maxFeedsPerRefresh} feeds, so refresh again").toString())
            return
        }
        LiveFeed current = feeds.find { LiveFeed feed -> feed.feedName == bounty.feedName }
        if (WorkObserver.isWorkFeed(bounty.feedName)) {
            serveWork(bounty, current, networkName, now, served, answer)
            return
        }
        if (!current) {
            answer.declined.add("${name} names a feed this publisher has not opened".toString())
            return
        }
        String suiteId = AttestationDemand.suiteIdIn(bounty.subjectHex)
        if (!suiteId) {
            answer.declined.add(("${name} is about something that is not a registered test suite, so this " +
                    "oracle has nothing to observe").toString())
            return
        }
        publishIfItPays(bounty, current, suiteId, networkName, now, name, served, answer)
    }

    private void serveWork(OpenBounty bounty, LiveFeed current, String networkName, long now, Set<String> served,
                           AttestationRefresh answer) {
        WorkOutcome outcome = workBounties.serve(bounty, current, networkName, now, policy.minBountyLovelace)
        if (outcome.published) {
            served.add(bounty.feedName)
            answer.published.add(outcome.published)
            return
        }
        answer.declined.add(outcome.declined)
    }

    private void publishIfItPays(OpenBounty bounty, LiveFeed current, String suiteId, String networkName,
                                 long now, String name, Set<String> served, AttestationRefresh answer) {
        SuiteObservation observation
        try {
            observation = publisher.observe(suiteId)
        } catch (Exception e) {
            answer.declined.add("${name} could not be observed: ${e.message}".toString())
            return
        }
        String reason = AttestationDemand.declineReason(bounty, observation, current, now,
                policy.minBountyLovelace, policy.minPublishIntervalMillis)
        if (reason) {
            answer.declined.add(reason)
            return
        }
        try {
            SubmittedTransaction submitted = publisher.publish(suiteId, networkName)
            served.add(bounty.feedName)
            answer.published.add(submitted)
        } catch (Exception e) {
            answer.declined.add("${name} would have been paid, but publishing failed: ${e.message}".toString())
        }
    }

    private String ourKeyHash(String networkName) {
        PublisherIdentity us = platformPublisher.identity(networkName)
        if (!us.configured) {
            throw new IllegalStateException("This deployment holds no publisher key, so it has no feeds of its " +
                    "own to refresh")
        }
        if (!us.keyHash) {
            throw new IllegalStateException("This deployment cannot reach the publisher key it is configured " +
                    "with, so it cannot refresh its feeds: ${us.problem}")
        }
        return us.keyHash
    }

    protected long clock() {
        return System.currentTimeMillis()
    }
}

package com.trevorism.service

import com.trevorism.model.AttestationRefresh
import com.trevorism.model.LiveFeed
import com.trevorism.model.OpenBounty
import com.trevorism.model.PublisherIdentity
import com.trevorism.model.SubmittedTransaction
import com.trevorism.model.SuiteObservation
import groovy.transform.TypeChecked
import io.micronaut.context.annotation.Value
import jakarta.inject.Singleton

@Singleton
@TypeChecked
class AttestationRefresher {

    private final OracleService oracleService
    private final PlatformPublisher platformPublisher
    private final ObservationPublisher publisher
    private final BountyBoard bountyBoard
    private final BigInteger minBountyLovelace
    private final long minPublishIntervalMillis
    private final int maxFeedsPerRefresh

    AttestationRefresher(OracleService oracleService, PlatformPublisher platformPublisher,
                         ObservationPublisher publisher, BountyBoard bountyBoard,
                         @Value('${cardano.observation.min-bounty-lovelace:5000000}') long minBountyLovelace,
                         @Value('${cardano.observation.min-publish-interval-millis:3600000}') long minPublishInterval,
                         @Value('${cardano.observation.max-feeds-per-refresh:3}') int maxFeedsPerRefresh) {
        this.oracleService = oracleService
        this.platformPublisher = platformPublisher
        this.publisher = publisher
        this.bountyBoard = bountyBoard
        this.minBountyLovelace = BigInteger.valueOf(minBountyLovelace)
        this.minPublishIntervalMillis = minPublishInterval
        this.maxFeedsPerRefresh = maxFeedsPerRefresh
    }

    AttestationRefresh refresh(String networkName) {
        String keyHash = ourKeyHash(networkName)
        String feedPolicyId = oracleService.describe(networkName, keyHash).feedPolicyId
        List<LiveFeed> feeds = oracleService.listFeeds(networkName, keyHash)
        List<OpenBounty> bounties = bountyBoard.openOn(networkName)

        AttestationRefresh answer = new AttestationRefresh(network: networkName, considered: bounties.size())
        Set<String> served = new HashSet<>()
        long now = System.currentTimeMillis()

        for (OpenBounty bounty : AttestationDemand.mostValuableFirst(bounties)) {
            serve(bounty, feeds, feedPolicyId, networkName, now, served, answer)
        }
        return answer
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
        if (answer.published.size() >= maxFeedsPerRefresh) {
            answer.declined.add(("${name} was not reached; this call publishes at most " +
                    "${maxFeedsPerRefresh} feeds, so refresh again").toString())
            return
        }
        LiveFeed current = feeds.find { LiveFeed feed -> feed.feedName == bounty.feedName }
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
                minBountyLovelace, minPublishIntervalMillis)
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
}

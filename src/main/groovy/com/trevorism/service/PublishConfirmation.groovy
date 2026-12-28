package com.trevorism.service

import com.trevorism.model.LiveFeed
import com.trevorism.model.SubmittedTransaction
import groovy.transform.TypeChecked
import jakarta.inject.Singleton

@Singleton
@TypeChecked
class PublishConfirmation {

    private final OracleService oracleService
    private final SweepingPolicy policy

    PublishConfirmation(OracleService oracleService, SweepingPolicy policy) {
        this.oracleService = oracleService
        this.policy = policy
    }

    List<LiveFeed> await(String networkName, String keyHash, List<SubmittedTransaction> published,
                         List<LiveFeed> before) {
        if (confirmed(before, published)) {
            return before
        }
        long giveUpAt = clock() + policy.confirmationTimeoutMillis
        List<LiveFeed> latest = before
        while (true) {
            latest = feedsOrLast(networkName, keyHash, latest)
            if (confirmed(latest, published) || clock() >= giveUpAt) {
                return latest
            }
            pause(policy.confirmationPollMillis)
        }
    }

    static boolean confirmed(List<LiveFeed> feeds, List<SubmittedTransaction> published) {
        Set<String> onChain = feeds.collect { LiveFeed feed -> feed.utxo?.txHash }.findAll() as Set<String>
        return published.findAll { SubmittedTransaction tx -> tx.accepted }
                .every { SubmittedTransaction tx -> tx.transactionId in onChain }
    }

    private List<LiveFeed> feedsOrLast(String networkName, String keyHash, List<LiveFeed> last) {
        try {
            return oracleService.listFeeds(networkName, keyHash)
        } catch (Exception ignored) {
            return last
        }
    }

    protected long clock() {
        return System.currentTimeMillis()
    }

    protected void pause(long millis) {
        Thread.sleep(millis)
    }
}

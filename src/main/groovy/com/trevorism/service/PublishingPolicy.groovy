package com.trevorism.service

import groovy.transform.TypeChecked
import io.micronaut.context.annotation.Value
import jakarta.inject.Singleton

@Singleton
@TypeChecked
class PublishingPolicy {

    final BigInteger minBountyLovelace
    final long minPublishIntervalMillis
    final int maxFeedsPerRefresh

    PublishingPolicy(@Value('${cardano.observation.min-bounty-lovelace:5000000}') long minBountyLovelace,
                     @Value('${cardano.observation.min-publish-interval-millis:3600000}') long minPublishInterval,
                     @Value('${cardano.observation.max-feeds-per-refresh:3}') int maxFeedsPerRefresh) {
        this.minBountyLovelace = BigInteger.valueOf(minBountyLovelace)
        this.minPublishIntervalMillis = minPublishInterval
        this.maxFeedsPerRefresh = maxFeedsPerRefresh
    }
}

package com.trevorism.service

import com.bloxbean.cardano.client.common.model.Network
import com.trevorism.contract.CardanoNetwork
import groovy.transform.TypeChecked
import scalus.cardano.ledger.SlotConfig

import java.time.Duration
import java.time.Instant

@TypeChecked
class ValidityWindow {

    static final long LIFETIME_MILLIS = 600_000L
    static final long CLOCK_SKEW_MILLIS = 60_000L
    static final long DEFAULT_MAX_OBSERVATION_AGE_MILLIS = 86_400_000L

    final long fromSlot
    final long toSlot

    private ValidityWindow(long fromSlot, long toSlot) {
        this.fromSlot = fromSlot
        this.toSlot = toSlot
    }

    static void requireObservable(long nowMillis, long observedAt, long maxAgeMillis) {
        if (observedAt > nowMillis + CLOCK_SKEW_MILLIS) {
            throw new IllegalArgumentException(
                    "An attestation cannot be observed in the future, and this one claims ${Instant.ofEpochMilli(observedAt)}")
        }
        if (observedAt < nowMillis - maxAgeMillis) {
            throw new IllegalArgumentException(
                    "This attestation was observed at ${Instant.ofEpochMilli(observedAt)}, more than " +
                            "${Duration.ofMillis(maxAgeMillis)} ago; raise cardano.publisher.max-observation-age-millis " +
                            "to attest to something this old")
        }
    }

    static ValidityWindow around(Network network, long nowMillis, long observedAt, long maxAgeMillis) {
        requireObservable(nowMillis, observedAt, maxAgeMillis)
        long earliest = Math.min(nowMillis, observedAt) - CLOCK_SKEW_MILLIS
        return new ValidityWindow(slotAt(network, earliest), slotAt(network, nowMillis + LIFETIME_MILLIS))
    }

    private static long slotAt(Network network, long posixMillis) {
        SlotConfig config = CardanoNetwork.slotConfig(network)
        return config.instantToSlot(Instant.ofEpochMilli(posixMillis))
    }
}

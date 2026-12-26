package com.trevorism.service

import com.bloxbean.cardano.client.common.model.Network
import com.trevorism.contract.CardanoNetwork
import groovy.transform.TypeChecked
import scalus.cardano.ledger.SlotConfig

import java.time.Instant

@TypeChecked
class ValidityWindow {

    static final long LIFETIME_MILLIS = 600_000L
    static final long CLOCK_SKEW_MILLIS = 60_000L

    final long fromSlot
    final long toSlot

    private ValidityWindow(long fromSlot, long toSlot) {
        this.fromSlot = fromSlot
        this.toSlot = toSlot
    }

    static void requireObservable(long nowMillis, long observedAt) {
        if (observedAt > nowMillis + CLOCK_SKEW_MILLIS) {
            throw new IllegalArgumentException(
                    "An attestation cannot be observed in the future, and this one claims ${Instant.ofEpochMilli(observedAt)}")
        }
        if (observedAt < nowMillis - LIFETIME_MILLIS) {
            throw new IllegalArgumentException(
                    "This attestation was observed at ${Instant.ofEpochMilli(observedAt)}, too long ago to fit in a transaction's validity range")
        }
    }

    static ValidityWindow around(Network network, long nowMillis, long observedAt) {
        requireObservable(nowMillis, observedAt)
        long earliest = Math.min(nowMillis - CLOCK_SKEW_MILLIS, observedAt)
        return new ValidityWindow(slotAt(network, earliest), slotAt(network, nowMillis + LIFETIME_MILLIS))
    }

    private static long slotAt(Network network, long posixMillis) {
        SlotConfig config = CardanoNetwork.slotConfig(network)
        return config.instantToSlot(Instant.ofEpochMilli(posixMillis))
    }
}

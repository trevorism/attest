package com.trevorism.service

import com.bloxbean.cardano.client.common.model.Network
import com.bloxbean.cardano.client.common.model.Networks
import org.junit.jupiter.api.Test
import scalus.cardano.ledger.SlotConfig

import java.time.Instant

import static org.junit.jupiter.api.Assertions.assertEquals
import static org.junit.jupiter.api.Assertions.assertThrows
import static org.junit.jupiter.api.Assertions.assertTrue

class ValidityWindowTest {

    static final Network PREPROD = Networks.preprod()
    static final long NOW = 1767139200000L

    static long slotAt(long posixMillis) {
        return SlotConfig.preprod().instantToSlot(Instant.ofEpochMilli(posixMillis))
    }

    @Test
    void aFreshObservationSitsInsideTheOrdinaryWindow() {
        ValidityWindow window = ValidityWindow.around(PREPROD, NOW, NOW)

        assertEquals(slotAt(NOW - ValidityWindow.CLOCK_SKEW_MILLIS), window.fromSlot)
        assertEquals(slotAt(NOW + ValidityWindow.LIFETIME_MILLIS), window.toSlot)
    }

    @Test
    void anObservationOlderThanTheSkewPullsTheWindowBackToCoverIt() {
        long observedAt = NOW - 300_000L
        ValidityWindow window = ValidityWindow.around(PREPROD, NOW, observedAt)

        assertEquals(slotAt(observedAt), window.fromSlot,
                "the validator requires observed_at to fall inside the range")
    }

    @Test
    void anObservationFromTheFutureIsRefused() {
        IllegalArgumentException thrown = assertThrows(IllegalArgumentException) {
            ValidityWindow.around(PREPROD, NOW, NOW + 3_600_000L)
        }
        assertTrue(thrown.message.contains("cannot be observed in the future"), thrown.message)
    }

    @Test
    void anObservationTooOldToFitInARangeIsRefused() {
        IllegalArgumentException thrown = assertThrows(IllegalArgumentException) {
            ValidityWindow.around(PREPROD, NOW, NOW - 3_600_000L)
        }
        assertTrue(thrown.message.contains("too long ago"), thrown.message)
    }

    @Test
    void theSkewBoundaryItselfIsAccepted() {
        ValidityWindow window = ValidityWindow.around(PREPROD, NOW, NOW + ValidityWindow.CLOCK_SKEW_MILLIS)

        assertEquals(slotAt(NOW - ValidityWindow.CLOCK_SKEW_MILLIS), window.fromSlot)
    }

    @Test
    void eachNetworkCountsSlotsFromItsOwnZero() {
        assertTrue(ValidityWindow.around(PREPROD, NOW, NOW).toSlot
                != ValidityWindow.around(Networks.mainnet(), NOW, NOW).toSlot)
    }
}

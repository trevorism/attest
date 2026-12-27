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

    static final long DAY = ValidityWindow.DEFAULT_MAX_OBSERVATION_AGE_MILLIS

    static ValidityWindow around(long observedAt, long maxAge = DAY) {
        return ValidityWindow.around(PREPROD, NOW, observedAt, maxAge)
    }

    @Test
    void aFreshObservationSitsInsideTheOrdinaryWindow() {
        ValidityWindow window = around(NOW)

        assertEquals(slotAt(NOW - ValidityWindow.CLOCK_SKEW_MILLIS), window.fromSlot)
        assertEquals(slotAt(NOW + ValidityWindow.LIFETIME_MILLIS), window.toSlot)
    }

    @Test
    void anObservationOlderThanTheSkewPullsTheWindowBackToCoverIt() {
        long observedAt = NOW - 300_000L

        assertEquals(slotAt(observedAt - ValidityWindow.CLOCK_SKEW_MILLIS), around(observedAt).fromSlot,
                "the validator requires observed_at to fall inside the range")
    }

    @Test
    void theRangeStartsStrictlyBeforeTheObservationSoRoundingCannotPushItOut() {
        long observedAt = NOW - 7_200_000L

        assertTrue(around(observedAt).fromSlot < slotAt(observedAt),
                "a range starting exactly at observed_at leaves no margin for slot rounding")
    }

    @Test
    void anObservationFromTheFutureIsRefused() {
        IllegalArgumentException thrown = assertThrows(IllegalArgumentException) { around(NOW + 3_600_000L) }
        assertTrue(thrown.message.contains("cannot be observed in the future"), thrown.message)
    }

    @Test
    void anObservationOlderThanTheMaximumAgeIsRefused() {
        IllegalArgumentException thrown = assertThrows(IllegalArgumentException) { around(NOW - DAY - 1000L) }
        assertTrue(thrown.message.contains("more than PT24H ago"), thrown.message)
        assertTrue(thrown.message.contains("max-observation-age-millis"), thrown.message)
    }

    @Test
    void aSuiteThatRanHoursAgoIsStillPublishable() {
        long ranThisMorning = NOW - 7_200_000L

        ValidityWindow window = around(ranThisMorning)

        assertTrue(window.fromSlot < slotAt(ranThisMorning))
        assertEquals(slotAt(NOW + ValidityWindow.LIFETIME_MILLIS), window.toSlot)
    }

    @Test
    void howLongATransactionStaysSubmittableDoesNotLimitHowOldAnObservationMayBe() {
        assertTrue(ValidityWindow.DEFAULT_MAX_OBSERVATION_AGE_MILLIS > ValidityWindow.LIFETIME_MILLIS)

        assertEquals(slotAt(NOW + ValidityWindow.LIFETIME_MILLIS), around(NOW - 50_000_000L).toSlot)
    }

    @Test
    void aTighterMaximumAgeCanStillBeAskedFor() {
        IllegalArgumentException thrown = assertThrows(IllegalArgumentException) {
            around(NOW - 3_600_000L, 600_000L)
        }
        assertTrue(thrown.message.contains("more than PT10M ago"), thrown.message)
    }

    @Test
    void theSkewBoundaryItselfIsAccepted() {
        ValidityWindow window = around(NOW + ValidityWindow.CLOCK_SKEW_MILLIS)

        assertEquals(slotAt(NOW - ValidityWindow.CLOCK_SKEW_MILLIS), window.fromSlot)
    }

    @Test
    void eachNetworkCountsSlotsFromItsOwnZero() {
        assertTrue(around(NOW).toSlot != ValidityWindow.around(Networks.mainnet(), NOW, NOW, DAY).toSlot)
    }
}

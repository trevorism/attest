package com.trevorism.service

import com.trevorism.model.WorkReminder
import org.junit.jupiter.api.Test

import java.util.concurrent.ExecutorService
import java.util.concurrent.RejectedExecutionException

import static org.junit.jupiter.api.Assertions.assertEquals
import static org.junit.jupiter.api.Assertions.assertTrue

class ClaimRemindersTest {

    static final String ITEM = "917267905328938830"

    static class ScriptedDocket extends DocketClient {
        List<List<String>> asked = []
        RuntimeException failure
        WorkReminder answer = new WorkReminder(posted: true, commentUrl: "https://github.com/trevorism/attest/pull/57#issuecomment-9")

        ScriptedDocket() {
            super(null, "https://docket.invalid")
        }

        @Override
        WorkReminder remind(String itemId, String networkName) {
            asked << [itemId, networkName]
            if (failure) {
                throw failure
            }
            return answer
        }
    }

    List<Runnable> queued = []
    RuntimeException refusal
    ExecutorService executor = [execute: { Runnable task ->
        if (refusal) {
            throw refusal
        }
        queued << task
    }] as ExecutorService
    ScriptedDocket docket = new ScriptedDocket()
    ClaimReminders reminders = new ClaimReminders(docket, executor)

    void runQueued() {
        List<Runnable> tasks = new ArrayList<>(queued)
        queued.clear()
        tasks*.run()
    }

    @Test
    void docketIsAskedOffTheCallersThread() {
        reminders.remind(ITEM, "preprod")

        assertTrue(docket.asked.isEmpty())
        runQueued()
        assertEquals([[ITEM, "preprod"]], docket.asked)
    }

    @Test
    void anItemIsAskedAboutOnceWhileItsAnswerStands() {
        reminders.remind(ITEM, "preprod")
        reminders.remind(ITEM, "preprod")
        runQueued()
        reminders.remind(ITEM, "preprod")
        runQueued()

        assertEquals(1, docket.asked.size())
    }

    @Test
    void aSkippedReminderIsAnAnswerToo() {
        docket.answer = new WorkReminder(posted: false, skippedBecause: "its author was already reminded")

        reminders.remind(ITEM, "preprod")
        runQueued()
        reminders.remind(ITEM, "preprod")
        runQueued()

        assertEquals(1, docket.asked.size())
    }

    @Test
    void eachNetworkIsAskedAboutSeparately() {
        reminders.remind(ITEM, "preprod")
        reminders.remind(ITEM, "mainnet")
        runQueued()

        assertEquals([[ITEM, "preprod"], [ITEM, "mainnet"]], docket.asked)
    }

    @Test
    void aFailedAskIsRetriedOnTheNextPass() {
        docket.failure = new IllegalStateException("docket answered 502")
        reminders.remind(ITEM, "preprod")
        runQueued()

        docket.failure = null
        reminders.remind(ITEM, "preprod")
        runQueued()

        assertEquals(2, docket.asked.size())
    }

    @Test
    void anAskThatCouldNotBeScheduledIsRetriedOnTheNextPass() {
        refusal = new RejectedExecutionException("shutting down")
        reminders.remind(ITEM, "preprod")

        refusal = null
        reminders.remind(ITEM, "preprod")
        runQueued()

        assertEquals([[ITEM, "preprod"]], docket.asked)
    }
}

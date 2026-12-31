package com.trevorism.service

import com.trevorism.http.util.HttpResponseBodyException
import com.trevorism.https.SecureHttpClient
import com.trevorism.model.WorkReminder
import com.trevorism.model.WorkResolution
import org.junit.jupiter.api.Test

import static org.junit.jupiter.api.Assertions.assertEquals
import static org.junit.jupiter.api.Assertions.assertFalse
import static org.junit.jupiter.api.Assertions.assertNull
import static org.junit.jupiter.api.Assertions.assertThrows
import static org.junit.jupiter.api.Assertions.assertTrue

class DocketClientTest {

    static final String DOCKET = "https://docket.project.trevorism.com"
    static final String RESOLVED = """{"itemId":"917267905328938830","ref":"github:trevorism/attest#42","resolved":true,
        "resolvedAt":1798349975000,"contribution":{"ref":"github:trevorism/attest/pull/57",
        "url":"https://github.com/trevorism/attest/pull/57","accepted":true,"author":"github:583231",
        "authorLogin":"octocat","claims":[{"url":"https://github.com/trevorism/attest/pull/57#issuecomment-1",
        "body":"payout: addr_test1...","author":"github:583231","createdAt":1798350000000,"editedByOthers":false}]},
        "addedByALaterDocket":"ignored"}"""

    static final String POSTED = """{"itemId":"917267905328938830","contribution":"github:trevorism/attest/pull/57",
        "posted":true,"commentUrl":"https://github.com/trevorism/attest/pull/57#issuecomment-9","addedLater":1}"""

    List<String> requested = []
    List<String> bodies = []

    DocketClient answering(String docketUrl = DOCKET, Closure<String> answer) {
        SecureHttpClient client = [get: { String url ->
            requested << url
            return answer(url)?.toString()
        }, post: { String url, String body ->
            requested << url
            bodies << body
            return answer(url)?.toString()
        }] as SecureHttpClient
        return new DocketClient(client, docketUrl)
    }

    DocketClient refusing(int statusCode) {
        return answering { throw new RuntimeException(new HttpResponseBodyException(statusCode, "refused", "{}")) }
    }

    @Test
    void aResolutionIsReadWithItsContributionAndClaims() {
        WorkResolution resolution = answering { RESOLVED }.resolutionOf("917267905328938830")

        assertEquals("${DOCKET}/api/item/917267905328938830/resolution".toString(), requested[0])
        assertEquals("917267905328938830", resolution.itemId)
        assertTrue(resolution.resolved)
        assertEquals(1798349975000L, resolution.resolvedAt)
        assertEquals("github:583231", resolution.contribution.author)
        assertEquals(1, resolution.contribution.claims.size())
        assertFalse(resolution.contribution.claims[0].editedByOthers)
        assertEquals(1798350000000L, resolution.contribution.claims[0].createdAt)
    }

    @Test
    void aTrailingSlashOnTheConfiguredUrlIsNotDoubled() {
        answering("${DOCKET}/") { RESOLVED }.resolutionOf("1")

        assertEquals("${DOCKET}/api/item/1/resolution".toString(), requested[0])
    }

    @Test
    void anItemDocketDoesNotKnowHasNoResolution() {
        assertNull(refusing(404).resolutionOf("1"))
    }

    @Test
    void anyOtherRefusalIsAFailureThatSaysWhatDocketAnswered() {
        IllegalStateException thrown = assertThrows(IllegalStateException) { refusing(502).resolutionOf("1") }
        assertTrue(thrown.message.contains("502"), thrown.message)
    }

    @Test
    void anUnreachableDocketSaysSo() {
        IllegalStateException thrown = assertThrows(IllegalStateException) {
            answering { throw new RuntimeException("connection refused") }.resolutionOf("1")
        }
        assertTrue(thrown.message.contains("connection refused"), thrown.message)
    }

    @Test
    void anAnswerThatIsNotAResolutionIsAFailure() {
        assertThrows(IllegalStateException) { answering { "<html>oops</html>" }.resolutionOf("1") }
    }

    @Test
    void aReminderIsAskedForWithTheNetworkItsBountiesAreOn() {
        WorkReminder reminder = answering { POSTED }.remind("917267905328938830", "preprod")

        assertEquals("${DOCKET}/api/item/917267905328938830/reminder".toString(), requested[0])
        assertEquals('{"network":"preprod"}', bodies[0])
        assertTrue(reminder.posted)
        assertEquals("posted https://github.com/trevorism/attest/pull/57#issuecomment-9", reminder.describe())
    }

    @Test
    void aSkippedReminderSaysWhy() {
        WorkReminder reminder = answering { '{"posted":false,"skippedBecause":"its author was already reminded"}' }
                .remind("1", "preprod")

        assertFalse(reminder.posted)
        assertEquals("not posted, because its author was already reminded", reminder.describe())
    }

    @Test
    void aRefusedReminderIsAFailureThatSaysWhatDocketAnswered() {
        IllegalStateException thrown = assertThrows(IllegalStateException) { refusing(404).remind("1", "preprod") }
        assertTrue(thrown.message.contains("404"), thrown.message)
    }

    @Test
    void aReminderAnswerThatIsNotAReminderIsAFailure() {
        assertThrows(IllegalStateException) { answering { "<html>oops</html>" }.remind("1", "preprod") }
    }

    @Test
    void withoutADocketUrlNobodyCanBeReminded() {
        assertThrows(IllegalStateException) { answering("") { POSTED }.remind("1", "preprod") }
        assertTrue(requested.isEmpty())
    }

    @Test
    void withoutADocketUrlNothingCanBeDecided() {
        IllegalStateException thrown = assertThrows(IllegalStateException) { answering("") { RESOLVED }.resolutionOf("1") }
        assertTrue(thrown.message.contains("docket.url"), thrown.message)
    }
}

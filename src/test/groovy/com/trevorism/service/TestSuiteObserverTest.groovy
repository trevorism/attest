package com.trevorism.service

import com.trevorism.http.util.HttpResponseBodyException
import com.trevorism.http.util.InvalidRequestException
import com.trevorism.https.SecureHttpClient
import com.trevorism.model.SuiteObservation
import org.junit.jupiter.api.Test

import static org.junit.jupiter.api.Assertions.assertEquals
import static org.junit.jupiter.api.Assertions.assertThrows
import static org.junit.jupiter.api.Assertions.assertTrue

class TestSuiteObserverTest {

    static final String TESTING = "https://testing.trevorism.com"
    static final String SUITE_ID = "6591643121614848"
    static final String ACCEPTANCE_SUITE = """{"id":"${SUITE_ID}","kind":"cucumber",
        "lastRunDate":"2026-12-27T17:30:57.000Z","lastRunSuccess":true,"lastRuntimeSeconds":9,
        "name":"acceptance_attest","source":"attest"}"""

    static List<String> requested = []

    static TestSuiteObserver answering(Closure<String> answer) {
        requested = []
        SecureHttpClient client = [get: { String url ->
            requested << url
            return answer(url)?.toString()
        }] as SecureHttpClient
        return new TestSuiteObserver(client, TESTING)
    }

    static TestSuiteObserver refusing(int statusCode, String body = "{}") {
        return answering { throw new InvalidRequestException(
                new HttpResponseBodyException(statusCode, "refused", body)) }
    }

    @Test
    void aSuiteIsReadFromTheTestingServiceByItsId() {
        TestSuiteObserver observer = answering { ACCEPTANCE_SUITE }

        observer.observe(SUITE_ID)

        assertEquals("${TESTING}/api/suite/${SUITE_ID}".toString(), requested.first())
    }

    @Test
    void aPassingSuiteBecomesAPassAttestationOnItsOwnFeed() {
        SuiteObservation observed = answering { ACCEPTANCE_SUITE }.observe(SUITE_ID)

        assertEquals(SUITE_ID, observed.suiteId)
        assertEquals("acceptance_attest", observed.suiteName)
        assertEquals("testsuite:attest:cucumber", observed.feedId)
        assertEquals("pass", observed.result)
    }

    @Test
    void aFailingSuiteIsAttestedToJustAsPlainly() {
        SuiteObservation observed = answering {
            """{"id":"${SUITE_ID}","kind":"unit","source":"escrow","name":"unit_escrow",
                "lastRunDate":"2026-12-27T17:30:57.000Z","lastRunSuccess":false}"""
        }.observe(SUITE_ID)

        assertEquals("fail", observed.result)
        assertEquals("testsuite:escrow:unit", observed.feedId)
    }

    @Test
    void theSubjectIsTheSuiteIdSoABountyCanPinToItEvenIfTheNameChanges() {
        SuiteObservation observed = answering { ACCEPTANCE_SUITE }.observe(SUITE_ID)

        assertEquals(SUITE_ID, new String(observed.subjectHex.decodeHex()))
    }

    @Test
    void theRunTimeBecomesEpochMillisTheValidatorCanCompare() {
        SuiteObservation observed = answering { ACCEPTANCE_SUITE }.observe(SUITE_ID)

        assertEquals(1798392657000L, observed.observedAt)
    }

    @Test
    void aFeedNameIsCaseInsensitiveSoTheSameSuiteNeverSplitsAcrossTwoFeeds() {
        assertEquals("testsuite:attest:cucumber", TestSuiteObserver.feedIdFor("Attest", "CUCUMBER"))
        assertEquals("testsuite:attest:cucumber", TestSuiteObserver.feedIdFor(" attest ", " cucumber "))
    }

    @Test
    void aSuiteThatHasNeverRunHasNothingToAttestTo() {
        TestSuiteObserver observer = answering {
            """{"id":"${SUITE_ID}","kind":"cucumber","source":"attest","name":"acceptance_attest"}"""
        }

        IllegalArgumentException thrown = assertThrows(IllegalArgumentException) { observer.observe(SUITE_ID) }
        assertTrue(thrown.message.contains("has never run"), thrown.message)
    }

    @Test
    void aSuiteWithNoRepositoryCannotBeGivenAFeedName() {
        TestSuiteObserver observer = answering {
            """{"id":"${SUITE_ID}","kind":"cucumber","lastRunDate":"2026-12-27T17:30:57.000Z"}"""
        }

        IllegalStateException thrown = assertThrows(IllegalStateException) { observer.observe(SUITE_ID) }
        assertTrue(thrown.message.contains("no source"), thrown.message)
    }

    @Test
    void anIdThatCouldClimbOutOfThePathIsRefusedBeforeItIsSent() {
        TestSuiteObserver observer = answering { ACCEPTANCE_SUITE }

        IllegalArgumentException thrown = assertThrows(IllegalArgumentException) {
            observer.observe("../../api/error")
        }
        assertTrue(thrown.message.contains("may only contain letters, digits"), thrown.message)
        assertTrue(requested.isEmpty())
    }

    @Test
    void anEmptyIdSaysWhatIsMissing() {
        IllegalArgumentException thrown = assertThrows(IllegalArgumentException) {
            answering { ACCEPTANCE_SUITE }.observe("  ")
        }
        assertTrue(thrown.message.contains("suite id is required"), thrown.message)
    }

    @Test
    void anUnknownSuiteIsTheCallersMistakeNotAnOutage() {
        IllegalArgumentException thrown = assertThrows(IllegalArgumentException) {
            refusing(404).observe(SUITE_ID)
        }
        assertTrue(thrown.message.contains("No test suite ${SUITE_ID} is registered"), thrown.message)
    }

    @Test
    void missingCredentialsAreReportedAsOursNotTheCallers() {
        IllegalStateException thrown = assertThrows(IllegalStateException) { refusing(403).observe(SUITE_ID) }
        assertTrue(thrown.message.contains("not credentialed"), thrown.message)
    }

    @Test
    void anOutageAtTheTestingServiceSaysToTryAgainRatherThanBlamingTheSuite() {
        IllegalStateException thrown = assertThrows(IllegalStateException) { refusing(503).observe(SUITE_ID) }
        assertTrue(thrown.message.contains("not answering"), thrown.message)
    }

    @Test
    void anUnreachableTestingServiceIsNotMistakenForAMissingSuite() {
        TestSuiteObserver observer = answering { throw new java.net.ConnectException("no route to host") }

        IllegalStateException thrown = assertThrows(IllegalStateException) { observer.observe(SUITE_ID) }
        assertTrue(thrown.message.contains("Could not reach the testing service"), thrown.message)
    }

    @Test
    void anAnswerThatIsNotATestSuiteSaysSo() {
        TestSuiteObserver observer = answering { "<html>login</html>" }

        IllegalStateException thrown = assertThrows(IllegalStateException) { observer.observe(SUITE_ID) }
        assertTrue(thrown.message.contains("not a test suite"), thrown.message)
    }

    @Test
    void anEmptyAnswerMeansTheSuiteIsNotThere() {
        TestSuiteObserver observer = answering { "{}" }

        IllegalArgumentException thrown = assertThrows(IllegalArgumentException) { observer.observe(SUITE_ID) }
        assertTrue(thrown.message.contains("is registered"), thrown.message)
    }

    @Test
    void aRunDateTheServiceCannotHaveMeantIsCalledOut() {
        TestSuiteObserver observer = answering {
            """{"id":"${SUITE_ID}","kind":"cucumber","source":"attest","lastRunDate":"last tuesday"}"""
        }

        IllegalStateException thrown = assertThrows(IllegalStateException) { observer.observe(SUITE_ID) }
        assertTrue(thrown.message.contains("cannot be read as a time"), thrown.message)
    }
}

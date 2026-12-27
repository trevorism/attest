package com.trevorism.service

import com.bloxbean.cardano.client.util.HexUtil
import com.fasterxml.jackson.databind.ObjectMapper
import com.trevorism.http.util.HttpResponseBodyException
import com.trevorism.https.SecureHttpClient
import com.trevorism.model.SuiteObservation
import io.micronaut.context.annotation.Value
import jakarta.inject.Singleton

import java.nio.charset.StandardCharsets
import java.time.Instant
import java.util.regex.Pattern

@Singleton
class TestSuiteObserver {

    static final String PASS = "pass"
    static final String FAIL = "fail"
    static final String FEED_PREFIX = "testsuite"

    private static final int MAX_CAUSE_DEPTH = 10
    private static final Pattern SURVIVES_A_URL_PATH = ~/[A-Za-z0-9._-]+/

    private final SecureHttpClient httpClient
    private final String testingUrl
    private final ObjectMapper objectMapper = new ObjectMapper()

    TestSuiteObserver(SecureHttpClient httpClient, @Value('${testing.url}') String testingUrl) {
        this.httpClient = httpClient
        this.testingUrl = testingUrl
    }

    SuiteObservation observe(String suiteId) {
        String wanted = requireUsableId(suiteId)
        return observationOf(parse(ask(wanted), wanted), wanted)
    }

    static String requireUsableId(String suiteId) {
        if (!suiteId?.trim()) {
            throw new IllegalArgumentException("A suite id is required to know which suite to observe")
        }
        String trimmed = suiteId.trim()
        if (!SURVIVES_A_URL_PATH.matcher(trimmed).matches()) {
            throw new IllegalArgumentException("A suite id may only contain letters, digits and . _ - ; " +
                    "'${trimmed}' is not one the testing service could have issued")
        }
        return trimmed
    }

    static SuiteObservation observationOf(Map suite, String suiteId) {
        String registeredId = text(suite, "id") ?: suiteId
        return new SuiteObservation(
                suiteId: registeredId,
                suiteName: text(suite, "name"),
                feedId: feedIdFor(required(suite, "source", suiteId), required(suite, "kind", suiteId)),
                subjectHex: subjectHexOf(registeredId),
                result: suite["lastRunSuccess"] ? PASS : FAIL,
                observedAt: lastRunOf(suite, suiteId))
    }

    static String feedIdFor(String source, String kind) {
        return "${FEED_PREFIX}:${source.trim().toLowerCase()}:${kind.trim().toLowerCase()}"
    }

    static String subjectHexOf(String suiteId) {
        return HexUtil.encodeHexString(suiteId.getBytes(StandardCharsets.UTF_8))
    }

    private static long lastRunOf(Map suite, String suiteId) {
        String lastRun = text(suite, "lastRunDate")
        if (!lastRun) {
            throw new IllegalArgumentException("Test suite ${suiteId} has never run, so there is nothing to attest")
        }
        try {
            return Instant.parse(lastRun).toEpochMilli()
        } catch (Exception e) {
            throw new IllegalStateException("The testing service reported a last run of '${lastRun}' for " +
                    "${suiteId}, which cannot be read as a time", e)
        }
    }

    private static String required(Map suite, String field, String suiteId) {
        String value = text(suite, field)
        if (!value) {
            throw new IllegalStateException("Test suite ${suiteId} has no ${field}, so the feed it belongs on " +
                    "cannot be named")
        }
        return value
    }

    private static String text(Map suite, String field) {
        Object value = suite[field]
        return value == null ? null : value.toString().trim() ?: null
    }

    private String ask(String suiteId) {
        try {
            return httpClient.get("${testingUrl}/api/suite/${suiteId}")
        } catch (Exception e) {
            throw refusalFor(e, suiteId)
        }
    }

    private RuntimeException refusalFor(Exception e, String suiteId) {
        HttpResponseBodyException refused = responseExceptionIn(e)
        if (!refused) {
            return new IllegalStateException("Could not reach the testing service to observe ${suiteId}: ${e.message}", e)
        }
        if (refused.statusCode == 401 || refused.statusCode == 403) {
            return new IllegalStateException("This deployment is not credentialed to read the testing service, " +
                    "so it cannot observe test suites")
        }
        if (refused.statusCode == 404) {
            return new IllegalArgumentException("No test suite ${suiteId} is registered with the testing service")
        }
        if (refused.statusCode >= 500) {
            return new IllegalStateException("The testing service is not answering, so ${suiteId} cannot be " +
                    "observed right now")
        }
        return new IllegalArgumentException("The testing service refused to report on ${suiteId}")
    }

    private static HttpResponseBodyException responseExceptionIn(Throwable thrown) {
        Throwable candidate = thrown
        for (int depth = 0; candidate && depth < MAX_CAUSE_DEPTH; depth++) {
            if (candidate instanceof HttpResponseBodyException) {
                return (HttpResponseBodyException) candidate
            }
            candidate = candidate.cause === candidate ? null : candidate.cause
        }
        return null
    }

    private Map parse(String body, String suiteId) {
        Map suite
        try {
            suite = objectMapper.readValue(body, Map)
        } catch (Exception e) {
            throw new IllegalStateException("The testing service answered for ${suiteId} with something that is " +
                    "not a test suite", e)
        }
        if (!suite) {
            throw new IllegalArgumentException("No test suite ${suiteId} is registered with the testing service")
        }
        return suite
    }
}

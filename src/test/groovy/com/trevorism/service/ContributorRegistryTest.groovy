package com.trevorism.service

import com.trevorism.http.HeadersHttpResponse
import com.trevorism.https.SecureHttpClient
import org.junit.jupiter.api.Test

import static org.junit.jupiter.api.Assertions.assertEquals
import static org.junit.jupiter.api.Assertions.assertThrows
import static org.junit.jupiter.api.Assertions.assertTrue

class ContributorRegistryTest {

    static final String BILLING = "https://billing.trade.trevorism.com"
    static final String ADDRESS =
            "addr_test1qz2fxv2umyhttkxyxp8x0dlpdt3k6cwng5pxj3jhsydzer3jcu5d8ps7zex2k2xt3uqxgjqnnj83ws8lhrn648jjxtwq2ytjqp"

    static class RecordingClient {
        String requestedUrl
        HeadersHttpResponse response

        RecordingClient(int statusCode, String body) {
            this.response = new HeadersHttpResponse(body, [:], statusCode)
        }
    }

    static ContributorRegistry registryReturning(RecordingClient recorder) {
        SecureHttpClient client = [get: { String url, Map headers ->
            recorder.requestedUrl = url
            return recorder.response
        }] as SecureHttpClient
        return new ContributorRegistry(client, BILLING)
    }

    @Test
    void testAsksBillingForTheCardanoPayoutAddress() {
        RecordingClient recorder = new RecordingClient(200, """{"externalId":"github:trevorism","vendorId":"v1","provider":"cardano","address":"${ADDRESS}"}""")
        ContributorRegistry registry = registryReturning(recorder)

        assertEquals(ADDRESS, registry.cardanoAddressOf("github:trevorism"))
        assertTrue(recorder.requestedUrl.startsWith("${BILLING}/api/payout-address?"), recorder.requestedUrl)
        assertTrue(recorder.requestedUrl.contains("provider=cardano"), recorder.requestedUrl)
    }

    @Test
    void testEncodesAnIdentityThatContainsUrlPunctuation() {
        RecordingClient recorder = new RecordingClient(200, """{"address":"${ADDRESS}"}""")
        ContributorRegistry registry = registryReturning(recorder)

        registry.cardanoAddressOf("github:a b&c")

        assertTrue(recorder.requestedUrl.contains("externalId=github%3Aa+b%26c"), recorder.requestedUrl)
    }

    @Test
    void testPassesBillingsRefusalBackAsTheReason() {
        ContributorRegistry registry = registryReturning(
                new RecordingClient(400, """{"status":400,"message":"No vendor is registered as github:stranger"}"""))

        IllegalArgumentException thrown = assertThrows(IllegalArgumentException) {
            registry.cardanoAddressOf("github:stranger")
        }
        assertTrue(thrown.message.contains("No vendor is registered as github:stranger"), thrown.message)
    }

    @Test
    void testSaysSoWhenThisDeploymentCannotAuthenticate() {
        ContributorRegistry registry = registryReturning(new RecordingClient(401, "Unauthorized"))

        IllegalStateException thrown = assertThrows(IllegalStateException) {
            registry.cardanoAddressOf("github:trevorism")
        }
        assertTrue(thrown.message.contains("not credentialed to read the contributor registry"), thrown.message)
    }

    @Test
    void testTreatsAForbiddenAnswerTheSameWay() {
        ContributorRegistry registry = registryReturning(new RecordingClient(403, "Forbidden"))

        assertThrows(IllegalStateException) { registry.cardanoAddressOf("github:trevorism") }
    }

    @Test
    void testRefusesAnAnswerWithNoAddressInIt() {
        ContributorRegistry registry = registryReturning(new RecordingClient(200, """{"vendorId":"v1"}"""))

        IllegalArgumentException thrown = assertThrows(IllegalArgumentException) {
            registry.cardanoAddressOf("github:trevorism")
        }
        assertTrue(thrown.message.contains("no cardano address"), thrown.message)
    }

    @Test
    void testRefusesAnAnswerThatIsNotJson() {
        ContributorRegistry registry = registryReturning(new RecordingClient(200, "<html>down for maintenance</html>"))

        assertThrows(IllegalStateException) { registry.cardanoAddressOf("github:trevorism") }
    }

    @Test
    void testRequiresAContributorId() {
        ContributorRegistry registry = registryReturning(new RecordingClient(200, "{}"))

        assertThrows(IllegalArgumentException) { registry.cardanoAddressOf(null) }
        assertThrows(IllegalArgumentException) { registry.cardanoAddressOf("   ") }
    }
}

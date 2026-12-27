package com.trevorism.service

import com.trevorism.http.util.HttpResponseBodyException
import com.trevorism.http.util.InvalidRequestException
import com.trevorism.https.SecureHttpClient
import org.junit.jupiter.api.Test

import static org.junit.jupiter.api.Assertions.assertEquals
import static org.junit.jupiter.api.Assertions.assertThrows
import static org.junit.jupiter.api.Assertions.assertTrue

class ContributorRegistryTest {

    static final String BILLING = "https://billing.trade.trevorism.com"
    static final String ADDRESS =
            "addr_test1qz2fxv2umyhttkxyxp8x0dlpdt3k6cwng5pxj3jhsydzer3jcu5d8ps7zex2k2xt3uqxgjqnnj83ws8lhrn648jjxtwq2ytjqp"

    static List<String> requested = []

    static ContributorRegistry answering(Closure<String> answer) {
        requested = []
        SecureHttpClient client = [get: { String url ->
            requested << url
            return answer(url)?.toString()
        }] as SecureHttpClient
        return new ContributorRegistry(client, BILLING)
    }

    static ContributorRegistry refusing(int statusCode, String body) {
        return answering { throw new InvalidRequestException(
                new HttpResponseBodyException(statusCode, "refused", body)) }
    }

    @Test
    void testAsksBillingForTheCardanoPayoutAddress() {
        ContributorRegistry registry = answering {
            """{"externalId":"github:trevorism","vendorId":"v1","provider":"cardano","address":"${ADDRESS}"}"""
        }

        assertEquals(ADDRESS, registry.cardanoAddressOf("github:trevorism", "preprod"))
        assertTrue(requested.first().startsWith("${BILLING}/api/payout-address?"), requested.first())
        assertTrue(requested.first().contains("provider=cardano-preprod"), requested.first())
    }

    @Test
    void testRefusesAnIdentityThatCannotSurviveAQueryString() {
        ContributorRegistry registry = answering { """{"address":"${ADDRESS}"}""" }

        IllegalArgumentException thrown = assertThrows(IllegalArgumentException) {
            registry.cardanoAddressOf("github:a b&c", "preprod")
        }
        assertTrue(thrown.message.contains("may only contain letters, digits"), thrown.message)
        assertTrue(requested.isEmpty())
    }

    @Test
    void testPassesBillingsRefusalBackAsTheReason() {
        ContributorRegistry registry = refusing(400,
                """{"status":400,"message":"No vendor is registered as github:stranger"}""")

        IllegalArgumentException thrown = assertThrows(IllegalArgumentException) {
            registry.cardanoAddressOf("github:stranger", "preprod")
        }
        assertTrue(thrown.message.contains("No vendor is registered as github:stranger"), thrown.message)
    }

    @Test
    void testSaysSoWhenThisDeploymentCannotAuthenticate() {
        ContributorRegistry registry = refusing(401, "Unauthorized")

        IllegalStateException thrown = assertThrows(IllegalStateException) {
            registry.cardanoAddressOf("github:trevorism", "preprod")
        }
        assertTrue(thrown.message.contains("not credentialed to read the contributor registry"), thrown.message)
    }

    @Test
    void testTreatsAForbiddenAnswerTheSameWay() {
        ContributorRegistry registry = refusing(403, "Forbidden")

        assertThrows(IllegalStateException) { registry.cardanoAddressOf("github:trevorism", "preprod") }
    }

    @Test
    void testAnOutageIsNotTheCallersFault() {
        ContributorRegistry registry = refusing(503, "Service Unavailable")

        IllegalStateException thrown = assertThrows(IllegalStateException) {
            registry.cardanoAddressOf("github:trevorism", "preprod")
        }
        assertTrue(thrown.message.contains("not answering"), thrown.message)
    }

    @Test
    void testARefusalWithAnUnreadableBodyStillNamesTheContributor() {
        ContributorRegistry registry = refusing(400, "<html>no</html>")

        IllegalArgumentException thrown = assertThrows(IllegalArgumentException) {
            registry.cardanoAddressOf("github:stranger", "preprod")
        }
        assertTrue(thrown.message.contains("No payout address is registered for github:stranger"), thrown.message)
    }

    @Test
    void testATransportFailureIsReportedAsUnreachable() {
        ContributorRegistry registry = answering { throw new IllegalStateException("connection reset") }

        IllegalStateException thrown = assertThrows(IllegalStateException) {
            registry.cardanoAddressOf("github:trevorism", "preprod")
        }
        assertTrue(thrown.message.contains("Could not reach the contributor registry"), thrown.message)
    }

    @Test
    void testRefusesAnAnswerWithNoAddressInIt() {
        ContributorRegistry registry = answering { """{"vendorId":"v1"}""" }

        IllegalArgumentException thrown = assertThrows(IllegalArgumentException) {
            registry.cardanoAddressOf("github:trevorism", "preprod")
        }
        assertTrue(thrown.message.contains("no address for github:trevorism"), thrown.message)
    }

    @Test
    void testRefusesAnAnswerThatIsNotJson() {
        ContributorRegistry registry = answering { "<html>down for maintenance</html>" }

        assertThrows(IllegalStateException) { registry.cardanoAddressOf("github:trevorism", "preprod") }
    }

    @Test
    void testQualifiesTheProviderByNetworkSoMainnetAndPreprodCannotBeConfused() {
        assertEquals("cardano-preprod", ContributorRegistry.providerFor("preprod"))
        assertEquals("cardano-mainnet", ContributorRegistry.providerFor("mainnet"))
        assertEquals("cardano-preprod", ContributorRegistry.providerFor("  PREPROD "))
    }

    @Test
    void testAsksMainnetForAMainnetAttestation() {
        ContributorRegistry registry = answering { """{"address":"addr1qxmainnet"}""" }

        registry.cardanoAddressOf("github:trevorism", "mainnet")

        assertTrue(requested.first().contains("provider=cardano-mainnet"), requested.first())
    }

    @Test
    void testRequiresANetwork() {
        ContributorRegistry registry = answering { "{}" }

        assertThrows(IllegalArgumentException) { registry.cardanoAddressOf("github:trevorism", null) }
        assertThrows(IllegalArgumentException) { registry.cardanoAddressOf("github:trevorism", "  ") }
    }

    @Test
    void testRequiresAContributorId() {
        ContributorRegistry registry = answering { "{}" }

        assertThrows(IllegalArgumentException) { registry.cardanoAddressOf(null, "preprod") }
        assertThrows(IllegalArgumentException) { registry.cardanoAddressOf("   ", "preprod") }
    }
}

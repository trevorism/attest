package com.trevorism.service

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpHandler
import com.sun.net.httpserver.HttpServer
import com.trevorism.http.JsonHttpClient
import com.trevorism.https.SecureHttpClientBase
import com.trevorism.https.token.ObtainTokenFromParameter
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

import java.nio.charset.StandardCharsets

import static org.junit.jupiter.api.Assertions.assertEquals
import static org.junit.jupiter.api.Assertions.assertThrows
import static org.junit.jupiter.api.Assertions.assertTrue

class ContributorRegistryContractTest {

    static final String TOKEN = "an-issued-jwt"

    static final String REGISTERED_ADDRESS =
            "addr_test1qr9lzxr6amv5ll2wqn7nt2y7spgy0ju70cf85m3pd6cezrrg40525m97e4934s7jhlssyz54pdpcsarxt0cy3t66h67s3xy4cv"

    static final String BILLING_ANSWERS_WITH_AN_ADDRESS =
            """{"address":"${REGISTERED_ADDRESS}","externalId":"github:trevorism",""" +
            """"provider":"cardano-preprod","vendorId":"4854060146491392"}"""

    static final String BILLING_REFUSES_AN_UNKNOWN_IDENTITY =
            """{"status":400,"message":"No vendor is registered as github:stranger"}"""

    static final String BILLING_REFUSES_AN_UNKNOWN_PROVIDER =
            """{"status":400,"message":"Unknown payment provider: cardano. """ +
            """Available: [stripe, xrp-testnet, xrp-mainnet, cardano-preprod, cardano-mainnet]"}"""

    private HttpServer billing
    private String billingUrl
    private List<Map<String, String>> received
    private int respondWithStatus
    private String respondWithBody

    @BeforeEach
    void startBilling() {
        received = []
        respondWithStatus = 200
        respondWithBody = BILLING_ANSWERS_WITH_AN_ADDRESS
        billing = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0)
        billing.createContext("/api/payout-address", { HttpExchange exchange ->
            received << [path         : exchange.requestURI.path,
                         query        : exchange.requestURI.query,
                         authorization: exchange.requestHeaders.getFirst("Authorization")]
            byte[] payload = respondWithBody.getBytes(StandardCharsets.UTF_8)
            exchange.responseHeaders.add("Content-Type", "application/json")
            exchange.sendResponseHeaders(respondWithStatus, payload.length)
            exchange.responseBody.withStream { it.write(payload) }
        } as HttpHandler)
        billing.start()
        billingUrl = "http://127.0.0.1:${billing.address.port}"
    }

    @AfterEach
    void stopBilling() {
        billing?.stop(0)
    }

    private ContributorRegistry registry() {
        return new ContributorRegistry(new TokenBearingSecureHttpClient(TOKEN), billingUrl)
    }

    private void billingAnswers(int status, String body) {
        respondWithStatus = status
        respondWithBody = body
    }

    @Test
    void testTheRequestCarriesTheBearerTokenBillingDemands() {
        registry().cardanoAddressOf("github:trevorism", "preprod")

        assertEquals("Bearer ${TOKEN}".toString(), received.first().authorization)
    }

    @Test
    void testTheRequestAsksForTheNetworkQualifiedProviderAtBillingsPath() {
        registry().cardanoAddressOf("github:trevorism", "preprod")

        assertEquals("/api/payout-address", received.first().path)
        assertEquals("github:trevorism", parametersOf(received.first().query)["externalId"])
        assertEquals("cardano-preprod", parametersOf(received.first().query)["provider"])
    }

    @Test
    void testAnIdentityIsNeverSplitIntoTwoQueryParameters() {
        assertThrows(IllegalArgumentException) { registry().cardanoAddressOf("github:a&b=c", "preprod") }

        assertTrue(received.isEmpty(), "billing should never be asked a question it would misread")
    }

    @Test
    void testAnIdentityThatIsAllowedArrivesWholeAndAlone() {
        registry().cardanoAddressOf("github:org/team-1_x.y@host", "preprod")

        Map<String, String> parameters = parametersOf(received.first().query)
        assertEquals("github:org/team-1_x.y@host", parameters["externalId"])
        assertEquals("cardano-preprod", parameters["provider"])
        assertEquals(2, parameters.size())
    }

    private static Map<String, String> parametersOf(String query) {
        return query.split("&")
                .collect { it.split("=", 2) }
                .collectEntries { [(decode(it[0])): it.size() > 1 ? decode(it[1]) : ""] }
    }

    private static String decode(String value) {
        return URLDecoder.decode(value, StandardCharsets.UTF_8)
    }

    @Test
    void testTheAddressIsReadOutOfTheAnswerBillingActuallySends() {
        assertEquals(REGISTERED_ADDRESS, registry().cardanoAddressOf("github:trevorism", "preprod"))
    }

    @Test
    void testAnUnknownIdentityIsTheCallersFaultAndKeepsBillingsReason() {
        billingAnswers(400, BILLING_REFUSES_AN_UNKNOWN_IDENTITY)

        IllegalArgumentException thrown = assertThrows(IllegalArgumentException) {
            registry().cardanoAddressOf("github:stranger", "preprod")
        }
        assertTrue(thrown.message.contains("No vendor is registered as github:stranger"), thrown.message)
    }

    @Test
    void testAnUnknownProviderIsTheCallersFaultAndKeepsBillingsReason() {
        billingAnswers(400, BILLING_REFUSES_AN_UNKNOWN_PROVIDER)

        IllegalArgumentException thrown = assertThrows(IllegalArgumentException) {
            registry().cardanoAddressOf("github:trevorism", "preprod")
        }
        assertTrue(thrown.message.contains("Unknown payment provider"), thrown.message)
    }

    @Test
    void testAnUncredentialedDeploymentSaysSoRatherThanBlamingTheCaller() {
        billingAnswers(401, """{"status":401,"message":"Unauthorized"}""")

        IllegalStateException thrown = assertThrows(IllegalStateException) {
            registry().cardanoAddressOf("github:trevorism", "preprod")
        }
        assertTrue(thrown.message.contains("not credentialed to read the contributor registry"), thrown.message)
    }

    @Test
    void testAForbiddenAnswerIsTreatedTheSameWay() {
        billingAnswers(403, """{"status":403,"message":"Forbidden"}""")

        assertThrows(IllegalStateException) { registry().cardanoAddressOf("github:trevorism", "preprod") }
    }

    @Test
    void testAnOutageIsNotTheCallersFault() {
        billingAnswers(503, """{"status":503,"message":"Service Unavailable"}""")

        IllegalStateException thrown = assertThrows(IllegalStateException) {
            registry().cardanoAddressOf("github:trevorism", "preprod")
        }
        assertTrue(thrown.message.contains("not answering"), thrown.message)
    }

    @Test
    void testAnAnswerWithoutAnAddressIsRefused() {
        billingAnswers(200, """{"externalId":"github:trevorism","vendorId":"4854060146491392"}""")

        IllegalArgumentException thrown = assertThrows(IllegalArgumentException) {
            registry().cardanoAddressOf("github:trevorism", "preprod")
        }
        assertTrue(thrown.message.contains("no address for github:trevorism"), thrown.message)
    }

    @Test
    void testABillingThatIsNotListeningIsReportedAsUnreachable() {
        ContributorRegistry unreachable =
                new ContributorRegistry(new TokenBearingSecureHttpClient(TOKEN), "http://127.0.0.1:${closedPort()}")

        IllegalStateException thrown = assertThrows(IllegalStateException) {
            unreachable.cardanoAddressOf("github:trevorism", "preprod")
        }
        assertTrue(thrown.message.contains("Could not reach the contributor registry"), thrown.message)
    }

    private static int closedPort() {
        ServerSocket socket = new ServerSocket(0)
        int port = socket.localPort
        socket.close()
        return port
    }

    static class TokenBearingSecureHttpClient extends SecureHttpClientBase {
        TokenBearingSecureHttpClient(String token) {
            super(new JsonHttpClient(), new ObtainTokenFromParameter(token))
        }
    }
}

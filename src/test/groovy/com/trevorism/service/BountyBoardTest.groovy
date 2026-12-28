package com.trevorism.service

import com.trevorism.http.util.HttpResponseBodyException
import com.trevorism.http.util.InvalidRequestException
import com.trevorism.https.SecureHttpClient
import com.trevorism.model.OpenBounty
import org.junit.jupiter.api.Test

import static org.junit.jupiter.api.Assertions.assertEquals
import static org.junit.jupiter.api.Assertions.assertThrows
import static org.junit.jupiter.api.Assertions.assertTrue

class BountyBoardTest {

    static final String ESCROW = "https://escrow.trade.trevorism.com"
    static final String ONE_BOUNTY = """[{"utxo":{"txHash":"${"ab" * 32}","outputIndex":0},
        "lovelace":5000000,"funderKeyHash":"${"cd" * 28}",
        "feedPolicyId":"1dc1eb0482c15bc3bc6b120fa00f9d47953e1cce4482a50c14c74a8f",
        "feedName":"testsuite:attest:cucumber","subjectHex":"36353931363433313231363134383438",
        "required":"pass","deadline":1798500000000,"openedAt":1798400000000,"expired":false}]"""

    static List<String> requested = []

    static BountyBoard answering(String escrowUrl = ESCROW, Closure<String> answer) {
        requested = []
        SecureHttpClient client = [get: { String url ->
            requested << url
            return answer(url)?.toString()
        }] as SecureHttpClient
        return new BountyBoard(client, escrowUrl)
    }

    static BountyBoard refusing(int statusCode) {
        return answering { throw new InvalidRequestException(
                new HttpResponseBodyException(statusCode, "refused", "{}")) }
    }

    @Test
    void openBountiesAreReadFromTheEscrowServiceForOneNetwork() {
        BountyBoard board = answering { ONE_BOUNTY }

        List<OpenBounty> open = board.openOn("preprod")

        assertEquals("${ESCROW}/api/bounty?network=preprod".toString(), requested.first())
        assertEquals(1, open.size())
    }

    @Test
    void everyFieldTheSpendDecisionRestsOnSurvivesTheRoundTrip() {
        OpenBounty bounty = answering { ONE_BOUNTY }.openOn("preprod").first()

        assertEquals("1dc1eb0482c15bc3bc6b120fa00f9d47953e1cce4482a50c14c74a8f", bounty.feedPolicyId)
        assertEquals("testsuite:attest:cucumber", bounty.feedName)
        assertEquals("36353931363433313231363134383438", bounty.subjectHex)
        assertEquals("pass", bounty.required)
        assertEquals(5_000_000L, bounty.lovelace.longValue())
        assertEquals(1798500000000L, bounty.deadline)
        assertEquals(1798400000000L, bounty.openedAt)
        assertEquals("ab" * 32, bounty.utxo.txHash)
        assertEquals(0, bounty.utxo.outputIndex)
        assertEquals(false, bounty.expired)
    }

    @Test
    void anEmptyBoardIsAnEmptyListRatherThanAFailure() {
        assertTrue(answering { "[]" }.openOn("preprod").isEmpty())
    }

    @Test
    void anUnknownNetworkIsRefusedBeforeTheEscrowServiceIsAsked() {
        BountyBoard board = answering { ONE_BOUNTY }

        assertThrows(IllegalArgumentException) { board.openOn("testnet-3") }
        assertTrue(requested.isEmpty())
    }

    @Test
    void aDeploymentThatDoesNotKnowWhereBountiesLiveSaysSo() {
        BountyBoard board = answering("", { ONE_BOUNTY })

        assertTrue(assertThrows(IllegalStateException) { board.openOn("preprod") }
                .message.contains("escrow.url"))
    }

    @Test
    void anUnreachableEscrowServiceStopsTheOracleRatherThanLettingItGuess() {
        BountyBoard board = answering { throw new IllegalStateException("connection refused") }

        assertTrue(assertThrows(IllegalStateException) { board.openOn("preprod") }
                .message.contains("Could not reach the escrow service"))
    }

    @Test
    void anEscrowOutageIsNamedAsAnOutage() {
        assertTrue(assertThrows(IllegalStateException) { refusing(503).openOn("preprod") }
                .message.contains("not answering"))
    }

    @Test
    void anEscrowRefusalCarriesItsStatusCode() {
        assertTrue(assertThrows(IllegalStateException) { refusing(403).openOn("preprod") }
                .message.contains("403"))
    }

    @Test
    void somethingThatIsNotAListOfBountiesIsNotTreatedAsAnEmptyBoard() {
        BountyBoard board = answering { "{\"message\":\"nope\"}" }

        assertTrue(assertThrows(IllegalStateException) { board.openOn("preprod") }
                .message.contains("not a list of bounties"))
    }

    @Test
    void aTrailingSlashOnTheConfiguredUrlDoesNotDoubleUp() {
        answering("${ESCROW}/", { ONE_BOUNTY }).openOn("preprod")

        assertEquals("${ESCROW}/api/bounty?network=preprod".toString(), requested.first())
    }
}

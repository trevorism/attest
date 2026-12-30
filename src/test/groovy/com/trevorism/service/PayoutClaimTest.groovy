package com.trevorism.service

import org.junit.jupiter.api.Test

import static org.junit.jupiter.api.Assertions.assertEquals
import static org.junit.jupiter.api.Assertions.assertThrows
import static org.junit.jupiter.api.Assertions.assertTrue

class PayoutClaimTest {

    static final String PAYEE = "addr_test1qqt490qlx0s8259e4yk2d9rxnv5qgmkq4nrz6n48tlljhuq90y0vqkxpry20pkv2sd7rw26ezkde85jswcahr2k0zpdq3u2ehc"
    static final String OTHER = "addr_test1wq3y6ezg0gw5pfwpklx259xrgh35cjfy8r3lutuftyavurs2a0ygf"

    @Test
    void aPayoutLineNamesTheAddressToPay() {
        assertEquals(PAYEE, PayoutClaim.parse("payout: " + PAYEE).address)
    }

    @Test
    void theLineCanSitAnywhereInADescription() {
        assertEquals(PAYEE, PayoutClaim.parse("Closes #42\r\n\r\nFixes the flaky deploy.\r\npayout: " + PAYEE + "\r\nThanks!").address)
    }

    @Test
    void theLineMayBeWordedAndFormattedTheWayPeopleWriteIt() {
        ["Payout: " + PAYEE,
         "PAYOUT " + PAYEE,
         "Bounty payout: `" + PAYEE + "`",
         "**Payout address:** " + PAYEE,
         "- payout: " + PAYEE,
         "> payout: " + PAYEE,
         "  payout:" + PAYEE + ".  "].each { String line ->
            assertEquals(PAYEE, PayoutClaim.parse(line).address, line)
        }
    }

    @Test
    void aLineThatOnlyMentionsAPayoutAddressIsNotAClaim() {
        ["The payout: " + PAYEE + " is wrong",
         "payout: " + PAYEE + " please",
         "payout:\n" + PAYEE,
         "payout: stake_test1uzm5txe0mvatr3d3q5gwqepm9eqpcdwy3zl6dtk7sj3sy5gx4v2ld",
         "payout: " + PAYEE.toUpperCase(),
         PAYEE].each { String body ->
            assertThrows(IllegalArgumentException, { PayoutClaim.parse(body) }, body)
        }
    }

    @Test
    void theSameAddressGivenTwiceIsOneClaim() {
        assertEquals(PAYEE, PayoutClaim.parse("payout: " + PAYEE + "\npayout: `" + PAYEE + "`").address)
    }

    @Test
    void twoDifferentAddressesAreAmbiguousAndRefused() {
        IllegalArgumentException thrown = assertThrows(IllegalArgumentException) {
            PayoutClaim.parse("payout: " + PAYEE + "\npayout: " + OTHER)
        }
        assertTrue(thrown.message.contains("more than one payout address"), thrown.message)
    }

    @Test
    void aBodyWithoutAPayoutLineSaysWhatOneLooksLike() {
        IllegalArgumentException thrown = assertThrows(IllegalArgumentException) { PayoutClaim.parse("LGTM") }

        assertTrue(thrown.message.contains(PayoutClaim.EXAMPLE), thrown.message)
        assertThrows(IllegalArgumentException) { PayoutClaim.parse(null) }
    }
}

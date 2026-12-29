package com.trevorism.service

import org.junit.jupiter.api.Test

import static org.junit.jupiter.api.Assertions.assertEquals
import static org.junit.jupiter.api.Assertions.assertThrows
import static org.junit.jupiter.api.Assertions.assertTrue

class PayoutClaimTest {

    static final String CLAIM = """trevorism-bounty-claim/v1
contribution: github:trevorism/attest/pull/57
network: preprod
address: addr_test1qr9lzxr6amv5ll2wqn7nt2y7spgy0ju70cf85m3pd6cezrrg40525m97e4934s7jhlssyz54pdpcsarxt0cy3t66h67s3xy4cv
signature: 845846a201276761646472657373
key: a4010103272006215820"""

    @Test
    void theSignedMessageNamesVersionNetworkAndContribution() {
        assertEquals("trevorism-bounty-claim/v1 preprod github:trevorism/attest/pull/57",
                PayoutClaim.messageFor("preprod", "github:trevorism/attest/pull/57"))
    }

    @Test
    void everyFieldIsReadFromTheCommentedLayout() {
        PayoutClaim claim = PayoutClaim.parse(CLAIM)

        assertEquals("github:trevorism/attest/pull/57", claim.contribution)
        assertEquals("preprod", claim.network)
        assertTrue(claim.address.startsWith("addr_test1qr9lz"))
        assertEquals("845846a201276761646472657373", claim.signature)
        assertEquals("a4010103272006215820", claim.key)
    }

    @Test
    void aPreambleACodeFenceAndIndentationAreTolerated() {
        String pasted = "Here is my claim for this one:\n\n```text\n" + CLAIM.readLines().collect { "  ${it}  " }.join("\n") +
                "\n```\nThanks!"

        assertEquals("preprod", PayoutClaim.parse(pasted).network)
    }

    @Test
    void theClaimEndsAtTheFirstLineThatIsNotAField() {
        PayoutClaim claim = PayoutClaim.parse(CLAIM + "\nThanks for merging!\nnetwork: mainnet")

        assertEquals("preprod", claim.network)
    }

    @Test
    void missingFieldsAreNamed() {
        IllegalArgumentException thrown = assertThrows(IllegalArgumentException) {
            PayoutClaim.parse("trevorism-bounty-claim/v1\ncontribution: github:trevorism/attest/pull/57\nnetwork: preprod")
        }
        assertTrue(thrown.message.contains("address, signature, key"), thrown.message)
    }

    @Test
    void aFieldGivenTwiceIsAmbiguousAndRefused() {
        IllegalArgumentException thrown = assertThrows(IllegalArgumentException) {
            PayoutClaim.parse(CLAIM.replace("network: preprod", "network: preprod\nnetwork: mainnet"))
        }
        assertTrue(thrown.message.contains("network more than once"), thrown.message)
    }

    @Test
    void aCommentWithoutTheVersionLineIsNotAClaim() {
        IllegalArgumentException thrown = assertThrows(IllegalArgumentException) {
            PayoutClaim.parse(CLAIM.replace("trevorism-bounty-claim/v1", "trevorism-bounty-claim/v2"))
        }
        assertTrue(thrown.message.contains(PayoutClaim.VERSION), thrown.message)
        assertThrows(IllegalArgumentException) { PayoutClaim.parse(null) }
    }
}

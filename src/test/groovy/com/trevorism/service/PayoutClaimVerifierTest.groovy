package com.trevorism.service

import com.bloxbean.cardano.client.account.Account
import com.bloxbean.cardano.client.common.model.Networks
import com.trevorism.model.ClaimComment
import com.trevorism.model.WorkContribution
import org.junit.jupiter.api.Test

import static org.junit.jupiter.api.Assertions.assertEquals
import static org.junit.jupiter.api.Assertions.assertFalse
import static org.junit.jupiter.api.Assertions.assertNull
import static org.junit.jupiter.api.Assertions.assertThrows
import static org.junit.jupiter.api.Assertions.assertTrue

class PayoutClaimVerifierTest {

    static final String CONTRIBUTION = "github:trevorism/attest/pull/57"
    static final String PULL_URL = "https://github.com/trevorism/attest/pull/57"
    static final String AUTHOR = "github:583231"
    static final String SOLVER = new Account(Networks.testnet()).baseAddress()
    static final String SOMEONE_ELSE = new Account(Networks.testnet()).baseAddress()

    PayoutClaimVerifier verifier = new PayoutClaimVerifier()

    static String line(String address = SOLVER) {
        return "payout: " + address
    }

    static ClaimComment comment(String body, Map options = [:]) {
        return new ClaimComment(url: options.url ?: PULL_URL + "#issuecomment-1", body: body,
                author: options.containsKey("author") ? options.author : AUTHOR, createdAt: (long) (options.createdAt ?: 1_000L),
                editedByOthers: options.containsKey("editedByOthers") ? options.editedByOthers : false)
    }

    static WorkContribution contribution(List<ClaimComment> claims, String author = AUTHOR) {
        return new WorkContribution(ref: CONTRIBUTION, url: PULL_URL, accepted: true, author: author, claims: claims)
    }

    private PayoutClaimVerdict verifying(ClaimComment... comments) {
        return verifier.verify(contribution(comments.toList()), "preprod")
    }

    private static void assertRefusedBecause(PayoutClaimVerdict verdict, String reason) {
        assertFalse(verdict.claimed, verdict.summary)
        assertTrue(verdict.summary.contains(reason), verdict.summary)
    }

    @Test
    void theAuthorsPayoutLineNamesTheAddressToPay() {
        PayoutClaimVerdict verdict = verifying(comment("Closes #42\n\n" + line()))

        assertTrue(verdict.claimed, verdict.summary)
        assertEquals(SOLVER, verdict.payee.address)
        assertEquals(PULL_URL + "#issuecomment-1", verdict.payee.commentUrl)
        assertEquals(1_000L, verdict.payee.claimedAt)
    }

    @Test
    void aCommentOutranksTheDescriptionBecauseItIsNewer() {
        PayoutClaimVerdict verdict = verifying(
                comment("Closes #42\n" + line(), [createdAt: 500L, url: PULL_URL]),
                comment(line(SOMEONE_ELSE), [createdAt: 2_000L, url: "comment"]))

        assertEquals(SOMEONE_ELSE, verdict.payee.address)
        assertEquals("comment", verdict.payee.commentUrl)
    }

    @Test
    void aNewerClaimThatFailsLeavesTheOlderOneStandingAndSaysWhy() {
        PayoutClaimVerdict verdict = verifying(
                comment(line(), [createdAt: 1_000L, url: "older"]),
                comment(line(SOMEONE_ELSE), [createdAt: 2_000L, url: "newer", editedByOthers: true]))

        assertEquals("older", verdict.payee.commentUrl)
        assertEquals(1, verdict.rejections.size())
        assertTrue(verdict.rejections[0].startsWith("newer is refused because someone other than its author"),
                verdict.rejections[0])
    }

    @Test
    void aClaimPostedBySomeoneOtherThanTheAuthorIsRefused() {
        assertRefusedBecause(verifying(comment(line(SOMEONE_ELSE), [author: "github:7"])),
                "someone other than the contribution's author")
    }

    @Test
    void aCommentWithNoIdentifiableAuthorIsRefused() {
        assertRefusedBecause(verifying(comment(line(), [author: null])), "someone other than the contribution's author")
    }

    @Test
    void aClaimSomeoneElseEditedIsRefused() {
        assertRefusedBecause(verifying(comment(line(), [editedByOthers: true])), "someone other than its author has edited it")
    }

    @Test
    void aClaimWhoseEditHistoryDocketDidNotReportIsRefused() {
        assertRefusedBecause(verifying(comment(line(), [editedByOthers: null])), "someone other than its author has edited it")
    }

    @Test
    void aContributionWithoutAnIdentifiableAuthorCannotBeClaimedAtAll() {
        PayoutClaimVerdict verdict = verifier.verify(contribution([comment(line(), [author: null])], null), "preprod")

        assertRefusedBecause(verdict, "no author attest can identify")
    }

    @Test
    void aMainnetAddressCannotBePaidOnPreprod() {
        assertRefusedBecause(verifying(comment(line(new Account(Networks.mainnet()).baseAddress()))), "cannot be paid on preprod")
    }

    @Test
    void anAddressWithABrokenChecksumIsRefused() {
        String broken = SOLVER.substring(0, SOLVER.length() - 1) + (SOLVER.endsWith("q") ? "p" : "q")

        assertRefusedBecause(verifying(comment(line(broken))), "is not a valid Cardano address")
    }

    @Test
    void aCommentWithoutAPayoutLineSaysWhatOneLooksLike() {
        assertRefusedBecause(verifying(comment("I fixed it, " + SOLVER)), "it has no payout line, such as 'payout: addr1...'")
    }

    @Test
    void aClaimNamingTwoAddressesIsRefused() {
        assertRefusedBecause(verifying(comment(line() + "\n" + line(SOMEONE_ELSE))), "more than one payout address")
    }

    @Test
    void withNoClaimAtAllTheVerdictSaysNobodyHasClaimedYet() {
        PayoutClaimVerdict verdict = verifying()

        assertFalse(verdict.claimed)
        assertNull(verdict.payee)
        assertTrue(verdict.summary.contains("nobody has posted a payout line"), verdict.summary)
    }

    @Test
    void anUnknownNetworkIsTheCallersMistake() {
        assertThrows(IllegalArgumentException) { verifier.verify(contribution([]), "testnet-of-my-own") }
    }
}

package com.trevorism.service

import com.bloxbean.cardano.client.account.Account
import com.bloxbean.cardano.client.address.Address
import com.bloxbean.cardano.client.cip.cip30.CIP30DataSigner
import com.bloxbean.cardano.client.cip.cip30.DataSignature
import com.bloxbean.cardano.client.common.model.Networks
import com.trevorism.model.ClaimComment
import com.trevorism.model.WorkContribution
import org.junit.jupiter.api.Test

import java.nio.charset.StandardCharsets

import static org.junit.jupiter.api.Assertions.assertEquals
import static org.junit.jupiter.api.Assertions.assertFalse
import static org.junit.jupiter.api.Assertions.assertNull
import static org.junit.jupiter.api.Assertions.assertThrows
import static org.junit.jupiter.api.Assertions.assertTrue

class PayoutClaimVerifierTest {

    static final String CONTRIBUTION = "github:trevorism/attest/pull/57"
    static final String AUTHOR = "github:583231"
    static final Account SOLVER = new Account(Networks.testnet())
    static final Account SOMEONE_ELSE = new Account(Networks.testnet())

    PayoutClaimVerifier verifier = new PayoutClaimVerifier()

    static String claimBody(Map options = [:]) {
        Account signer = (Account) (options.signer ?: SOLVER)
        String network = options.network ?: "preprod"
        String contribution = options.contribution ?: CONTRIBUTION
        String message = options.message ?: PayoutClaim.messageFor(network, contribution)
        String headerAddress = options.headerAddress ?: signer.baseAddress()
        DataSignature signed = CIP30DataSigner.INSTANCE.signData(new Address(headerAddress).bytes,
                message.getBytes(StandardCharsets.UTF_8), signer, options.hashed as boolean)
        return """trevorism-bounty-claim/v1
contribution: ${options.declaredContribution ?: contribution}
network: ${options.declaredNetwork ?: network}
address: ${options.address ?: signer.baseAddress()}
signature: ${options.signature ?: signed.signature()}
key: ${options.key ?: signed.key()}"""
    }

    static ClaimComment comment(String body, Map options = [:]) {
        return new ClaimComment(url: options.url ?: "https://github.com/trevorism/attest/pull/57#issuecomment-1",
                body: body, author: options.containsKey("author") ? options.author : AUTHOR,
                createdAt: (long) (options.createdAt ?: 1_000L), edited: options.edited as boolean)
    }

    static WorkContribution contribution(List<ClaimComment> claims, String author = AUTHOR) {
        return new WorkContribution(ref: CONTRIBUTION, url: "https://github.com/trevorism/attest/pull/57",
                accepted: true, author: author, claims: claims)
    }

    private PayoutClaimVerdict verifying(ClaimComment... comments) {
        return verifier.verify(contribution(comments.toList()), "preprod")
    }

    private static void assertRefusedBecause(PayoutClaimVerdict verdict, String reason) {
        assertFalse(verdict.claimed, verdict.summary)
        assertTrue(verdict.summary.contains(reason), verdict.summary)
    }

    @Test
    void theAuthorsClaimSignedForThisContributionAndNetworkNamesItsAddress() {
        PayoutClaimVerdict verdict = verifying(comment(claimBody()))

        assertTrue(verdict.claimed, verdict.summary)
        assertEquals(SOLVER.baseAddress(), verdict.payee.address)
        assertEquals("https://github.com/trevorism/attest/pull/57#issuecomment-1", verdict.payee.commentUrl)
        assertEquals(1_000L, verdict.payee.claimedAt)
    }

    @Test
    void aWalletThatSignsTheMessagesHashInsteadStillQualifies() {
        assertTrue(verifying(comment(claimBody(hashed: true))).claimed)
    }

    @Test
    void theNewestQualifyingClaimWins() {
        PayoutClaimVerdict verdict = verifying(
                comment(claimBody(), [createdAt: 1_000L, url: "first"]),
                comment(claimBody(signer: SOMEONE_ELSE), [createdAt: 2_000L, url: "second"]))

        assertEquals(SOMEONE_ELSE.baseAddress(), verdict.payee.address)
        assertEquals("second", verdict.payee.commentUrl)
    }

    @Test
    void aNewerClaimThatFailsLeavesTheOlderOneStandingAndSaysWhy() {
        PayoutClaimVerdict verdict = verifying(
                comment(claimBody(), [createdAt: 1_000L, url: "older"]),
                comment(claimBody(), [createdAt: 2_000L, url: "newer", edited: true]))

        assertEquals("older", verdict.payee.commentUrl)
        assertEquals(1, verdict.rejections.size())
        assertTrue(verdict.rejections[0].startsWith("newer is refused because it has been edited"), verdict.rejections[0])
    }

    @Test
    void aClaimPostedBySomeoneOtherThanTheAuthorIsRefused() {
        assertRefusedBecause(verifying(comment(claimBody(signer: SOMEONE_ELSE), [author: "github:7"])),
                "someone other than the contribution's author")
    }

    @Test
    void aCommentWithNoIdentifiableAuthorIsRefused() {
        assertRefusedBecause(verifying(comment(claimBody(), [author: null])), "someone other than the contribution's author")
    }

    @Test
    void anEditedClaimIsRefusedEvenWhenItsSignatureIsGood() {
        assertRefusedBecause(verifying(comment(claimBody(), [edited: true])), "edited since it was posted")
    }

    @Test
    void aContributionWithoutAnIdentifiableAuthorCannotBeClaimedAtAll() {
        PayoutClaimVerdict verdict = verifier.verify(contribution([comment(claimBody(), [author: null])], null), "preprod")

        assertRefusedBecause(verdict, "no author attest can identify")
    }

    @Test
    void aSignatureForAnotherContributionIsRefused() {
        assertRefusedBecause(verifying(comment(claimBody(message: PayoutClaim.messageFor("preprod",
                "github:trevorism/attest/pull/58")))), "signs something other than")
    }

    @Test
    void aClaimThatDeclaresAnotherContributionIsRefused() {
        assertRefusedBecause(verifying(comment(claimBody(contribution: "github:trevorism/attest/pull/58"))),
                "it claims github:trevorism/attest/pull/58, not ${CONTRIBUTION}")
    }

    @Test
    void aSignatureMadeForAnotherNetworkIsRefused() {
        assertRefusedBecause(verifying(comment(claimBody(message: PayoutClaim.messageFor("mainnet", CONTRIBUTION)))),
                "signs something other than")
        assertRefusedBecause(verifying(comment(claimBody(network: "mainnet"))), "it claims on mainnet, not preprod")
    }

    @Test
    void theDeclaredFieldsMayDifferInCaseFromTheCanonicalReference() {
        assertTrue(verifying(comment(claimBody(declaredContribution: "GitHub:Trevorism/Attest/pull/57",
                declaredNetwork: "Preprod"))).claimed)
    }

    @Test
    void aClaimDeclaringAnAddressOtherThanTheSignersIsRefused() {
        assertRefusedBecause(verifying(comment(claimBody(address: SOMEONE_ELSE.baseAddress()))),
                "signed with an address other than the one it declares")
    }

    @Test
    void aSignatureWhoseHeaderNamesAnAddressItsKeyDoesNotControlIsRefused() {
        String body = claimBody(headerAddress: SOMEONE_ELSE.baseAddress(), address: SOMEONE_ELSE.baseAddress())

        assertRefusedBecause(verifying(comment(body)), "does not verify")
    }

    @Test
    void aTamperedSignatureIsRefused() {
        String signature = CIP30DataSigner.INSTANCE.signData(new Address(SOLVER.baseAddress()).bytes,
                PayoutClaim.messageFor("preprod", CONTRIBUTION).getBytes(StandardCharsets.UTF_8), SOLVER).signature()
        String flipped = signature.substring(0, signature.length() - 2) +
                (signature.endsWith("00") ? "01" : "00")

        assertRefusedBecause(verifying(comment(claimBody(signature: flipped))), "does not verify")
    }

    @Test
    void aKeyFromAnotherWalletIsRefused() {
        String otherKey = CIP30DataSigner.INSTANCE.signData(new Address(SOMEONE_ELSE.baseAddress()).bytes,
                "anything".getBytes(StandardCharsets.UTF_8), SOMEONE_ELSE).key()

        assertRefusedBecause(verifying(comment(claimBody(key: otherKey))), "does not verify")
    }

    @Test
    void aMainnetAddressCannotBePaidOnPreprod() {
        Account mainnet = new Account(Networks.mainnet())

        assertRefusedBecause(verifying(comment(claimBody(signer: mainnet))), "cannot be paid on preprod")
    }

    @Test
    void aStakeAddressCannotBePaid() {
        assertRefusedBecause(verifying(comment(claimBody(address: SOLVER.stakeAddress()))), "cannot be paid on preprod")
    }

    @Test
    void anUnreadableSignatureIsRefusedRatherThanThrown() {
        assertRefusedBecause(verifying(comment(claimBody(signature: "not-hex", key: "zz"))), "cannot be read")
    }

    @Test
    void aMalformedClaimSaysWhatIsMissing() {
        assertRefusedBecause(verifying(comment("trevorism-bounty-claim/v1\nnetwork: preprod")),
                "missing contribution, address, signature, key")
    }

    @Test
    void withNoClaimAtAllTheVerdictSaysNobodyHasClaimedYet() {
        PayoutClaimVerdict verdict = verifying()

        assertFalse(verdict.claimed)
        assertNull(verdict.payee)
        assertTrue(verdict.summary.contains("nobody has posted"), verdict.summary)
    }

    @Test
    void anUnknownNetworkIsTheCallersMistake() {
        assertThrows(IllegalArgumentException) { verifier.verify(contribution([]), "testnet-of-my-own") }
    }
}

package com.trevorism.service

import com.bloxbean.cardano.client.address.Address
import com.bloxbean.cardano.client.common.model.Network
import com.trevorism.contract.CardanoNetwork
import com.trevorism.model.ClaimComment
import com.trevorism.model.WorkContribution
import groovy.transform.TypeChecked
import jakarta.inject.Singleton

@Singleton
@TypeChecked
class PayoutClaimVerifier {

    PayoutClaimVerdict verify(WorkContribution contribution, String networkName) {
        Network network = CardanoNetwork.resolve(networkName)
        String expectedNetwork = networkName.trim().toLowerCase()
        if (!contribution?.author) {
            return new PayoutClaimVerdict(null, [("${contribution?.ref} has no author attest can identify by an " +
                    "immutable account id, so nobody can claim its payout").toString()])
        }
        List<String> rejections = []
        List<ClaimComment> newestFirst = (contribution.claims ?: []).sort(false) { ClaimComment comment -> -comment.createdAt }
        for (ClaimComment comment : newestFirst) {
            String refusal = refusalOf(comment, contribution, expectedNetwork, network)
            if (refusal == null) {
                return new PayoutClaimVerdict(
                        new VerifiedPayee(PayoutClaim.parse(comment.body).address, comment.url, comment.createdAt), rejections)
            }
            rejections << "${comment.url} is refused because ${refusal}".toString()
        }
        return new PayoutClaimVerdict(null, rejections)
    }

    private static String refusalOf(ClaimComment comment, WorkContribution contribution, String networkName,
                                    Network network) {
        if (comment.author != contribution.author) {
            return "it was posted by someone other than the contribution's author"
        }
        if (!Boolean.FALSE.equals(comment.editedByOthers)) {
            return "someone other than its author has edited it; the author can post the payout line again"
        }
        PayoutClaim claim
        try {
            claim = PayoutClaim.parse(comment.body)
        } catch (IllegalArgumentException e) {
            return e.message
        }
        try {
            CardanoNetwork.requireAddressOn("payee", claim.address, network)
        } catch (IllegalArgumentException e) {
            return "its address cannot be paid on ${networkName}: ${e.message}".toString()
        }
        try {
            new Address(claim.address)
        } catch (Exception ignored) {
            return "${claim.address} is not a valid Cardano address".toString()
        }
        return null
    }
}

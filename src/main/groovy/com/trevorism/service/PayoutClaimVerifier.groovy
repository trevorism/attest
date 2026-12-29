package com.trevorism.service

import com.bloxbean.cardano.client.address.Address
import com.bloxbean.cardano.client.cip.cip30.CIP30DataSigner
import com.bloxbean.cardano.client.cip.cip30.DataSignature
import com.bloxbean.cardano.client.common.model.Network
import com.bloxbean.cardano.client.crypto.Blake2bUtil
import com.trevorism.contract.CardanoNetwork
import com.trevorism.model.ClaimComment
import com.trevorism.model.WorkContribution
import groovy.transform.TypeChecked
import jakarta.inject.Singleton

import java.nio.charset.StandardCharsets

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
        if (comment.edited) {
            return "it has been edited since it was posted; to change address, post a new claim"
        }
        PayoutClaim claim
        try {
            claim = PayoutClaim.parse(comment.body)
        } catch (IllegalArgumentException e) {
            return e.message
        }
        if (!claim.network.equalsIgnoreCase(networkName)) {
            return "it claims on ${claim.network}, not ${networkName}".toString()
        }
        if (!claim.contribution.equalsIgnoreCase(contribution.ref)) {
            return "it claims ${claim.contribution}, not ${contribution.ref}".toString()
        }
        try {
            CardanoNetwork.requireAddressOn("payee", claim.address, network)
        } catch (IllegalArgumentException e) {
            return "its address cannot be paid on ${networkName}: ${e.message}".toString()
        }
        byte[] declared
        try {
            declared = new Address(claim.address).bytes
        } catch (Exception ignored) {
            return "its address is not a valid Cardano address"
        }
        return signatureRefusal(claim, declared, PayoutClaim.messageFor(networkName, contribution.ref))
    }

    private static String signatureRefusal(PayoutClaim claim, byte[] declared, String message) {
        try {
            DataSignature signature = new DataSignature(claim.signature, claim.key)
            if (!CIP30DataSigner.INSTANCE.verify(signature)) {
                return "its signature does not verify for the address it was made with"
            }
            if (!Arrays.equals(signature.address(), declared)) {
                return "it was signed with an address other than the one it declares"
            }
            byte[] signed = signature.coseSign1().payload()
            byte[] expected = message.getBytes(StandardCharsets.UTF_8)
            if (!Arrays.equals(signed, expected) && !Arrays.equals(signed, Blake2bUtil.blake2bHash224(expected))) {
                return "it signs something other than '${message}'".toString()
            }
            return null
        } catch (Exception e) {
            return "its signature cannot be read: ${e.message}".toString()
        }
    }
}

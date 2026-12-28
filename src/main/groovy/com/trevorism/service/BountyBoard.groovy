package com.trevorism.service

import com.fasterxml.jackson.databind.ObjectMapper
import com.trevorism.contract.CardanoNetwork
import com.trevorism.http.util.HttpResponseBodyException
import com.trevorism.https.SecureHttpClient
import com.trevorism.model.OpenBounty
import com.trevorism.model.UtxoReference
import io.micronaut.context.annotation.Value
import jakarta.inject.Singleton

@Singleton
class BountyBoard {

    private static final int MAX_CAUSE_DEPTH = 10

    private final SecureHttpClient httpClient
    private final String escrowUrl
    private final ObjectMapper objectMapper = new ObjectMapper()

    BountyBoard(SecureHttpClient httpClient, @Value('${escrow.url:}') String escrowUrl) {
        this.httpClient = httpClient
        this.escrowUrl = escrowUrl?.trim()?.replaceAll("/+\$", "")
    }

    List<OpenBounty> openOn(String networkName) {
        CardanoNetwork.resolve(networkName)
        requireEscrow()
        return bountiesIn(ask(networkName))
    }

    private void requireEscrow() {
        if (!escrowUrl) {
            throw new IllegalStateException("This oracle publishes only where a locked bounty pays for it, so it " +
                    "needs to know where bounties live; set escrow.url")
        }
    }

    private String ask(String networkName) {
        try {
            return httpClient.get("${escrowUrl}/api/bounty?network=${networkName}")
        } catch (Exception e) {
            throw refusalFor(e)
        }
    }

    private static RuntimeException refusalFor(Exception e) {
        HttpResponseBodyException refused = responseExceptionIn(e)
        if (!refused) {
            return new IllegalStateException("Could not reach the escrow service to see which bounties are " +
                    "open: ${e.message}", e)
        }
        if (refused.statusCode >= 500) {
            return new IllegalStateException("The escrow service is not answering, so this oracle cannot tell " +
                    "whether publishing would settle anything")
        }
        return new IllegalStateException("The escrow service refused to list open bounties, answering " +
                "${refused.statusCode}")
    }

    private static HttpResponseBodyException responseExceptionIn(Throwable thrown) {
        Throwable candidate = thrown
        for (int depth = 0; candidate && depth < MAX_CAUSE_DEPTH; depth++) {
            if (candidate instanceof HttpResponseBodyException) {
                return (HttpResponseBodyException) candidate
            }
            candidate = candidate.cause === candidate ? null : candidate.cause
        }
        return null
    }

    private List<OpenBounty> bountiesIn(String body) {
        List raw
        try {
            raw = objectMapper.readValue(body, List)
        } catch (Exception e) {
            throw new IllegalStateException("The escrow service answered with something that is not a list of " +
                    "bounties", e)
        }
        return raw.collect { Object entry -> bountyFrom((Map) entry) }
    }

    private static OpenBounty bountyFrom(Map entry) {
        return new OpenBounty(
                utxo: utxoIn(entry["utxo"]),
                feedPolicyId: text(entry, "feedPolicyId"),
                feedName: text(entry, "feedName"),
                subjectHex: text(entry, "subjectHex"),
                required: text(entry, "required"),
                lovelace: number(entry, "lovelace"),
                deadline: number(entry, "deadline").longValue(),
                openedAt: number(entry, "openedAt").longValue(),
                expired: entry["expired"] as boolean)
    }

    private static UtxoReference utxoIn(Object raw) {
        if (!(raw instanceof Map)) {
            return null
        }
        String txHash = text((Map) raw, "txHash")
        return txHash ? new UtxoReference(txHash: txHash, outputIndex: number((Map) raw, "outputIndex").intValue()) : null
    }

    private static String text(Map entry, String field) {
        Object value = entry[field]
        return value == null ? null : value.toString().trim() ?: null
    }

    private static BigInteger number(Map entry, String field) {
        Object value = entry[field]
        if (value == null) {
            return BigInteger.ZERO
        }
        try {
            return new BigDecimal(value.toString().trim()).toBigInteger()
        } catch (Exception ignored) {
            return BigInteger.ZERO
        }
    }
}

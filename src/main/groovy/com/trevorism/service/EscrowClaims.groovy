package com.trevorism.service

import com.fasterxml.jackson.databind.ObjectMapper
import com.trevorism.http.util.HttpResponseBodyException
import com.trevorism.https.SecureHttpClient
import com.trevorism.model.UtxoReference
import io.micronaut.context.annotation.Value
import jakarta.inject.Singleton

@Singleton
class EscrowClaims {

    private static final int MAX_CAUSE_DEPTH = 10

    private final SecureHttpClient httpClient
    private final String escrowUrl
    private final ObjectMapper objectMapper = new ObjectMapper()

    EscrowClaims(SecureHttpClient httpClient, @Value('${escrow.url:}') String escrowUrl) {
        this.httpClient = httpClient
        this.escrowUrl = escrowUrl?.trim()?.replaceAll("/+\$", "")
    }

    String prepare(String networkName, String claimantAddress, UtxoReference bounty, List<UtxoReference> funding) {
        if (!escrowUrl) {
            throw new IllegalStateException("escrow.url is not configured, so this deployment cannot have a claim built")
        }
        String request = objectMapper.writeValueAsString([
                network        : networkName,
                claimantAddress: claimantAddress,
                bountyUtxo     : referenceOf(bounty),
                fundingUtxos   : funding.collect { UtxoReference utxo -> referenceOf(utxo) }])
        return cborIn(ask(request))
    }

    private static Map referenceOf(UtxoReference utxo) {
        return [txHash: utxo.txHash, outputIndex: utxo.outputIndex]
    }

    private String ask(String request) {
        try {
            return httpClient.post("${escrowUrl}/api/bounty/claim", request)
        } catch (Exception e) {
            throw refusalFor(e)
        }
    }

    private RuntimeException refusalFor(Exception e) {
        HttpResponseBodyException refused = responseExceptionIn(e)
        if (!refused) {
            return new IllegalStateException("Could not reach the escrow service to build a claim: ${e.message}", e)
        }
        if (refused.statusCode == 401 || refused.statusCode == 403) {
            return new IllegalStateException("This deployment is not credentialed to have escrow build a claim")
        }
        if (refused.statusCode >= 500) {
            return new IllegalStateException("The escrow service is not answering, so no claim could be built")
        }
        return new IllegalArgumentException("escrow would not build the claim: ${reasonIn(refused.responseBody)}")
    }

    private String reasonIn(String body) {
        try {
            return objectMapper.readValue(body, Map)["message"] ?: body
        } catch (Exception ignored) {
            return body
        }
    }

    private String cborIn(String body) {
        Map built
        try {
            built = objectMapper.readValue(body, Map)
        } catch (Exception e) {
            throw new IllegalStateException("The escrow service answered with something that is not a transaction", e)
        }
        String cborHex = built?.get("cborHex")?.toString()
        if (!cborHex) {
            throw new IllegalStateException("The escrow service built no transaction for this claim")
        }
        return cborHex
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
}

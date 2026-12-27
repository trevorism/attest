package com.trevorism.service

import com.fasterxml.jackson.databind.ObjectMapper
import com.trevorism.http.util.HttpResponseBodyException
import com.trevorism.https.SecureHttpClient
import io.micronaut.context.annotation.Value
import jakarta.inject.Singleton

import java.nio.charset.StandardCharsets

@Singleton
class ContributorRegistry {

    static final String CARDANO = "cardano"

    private static final int MAX_CAUSE_DEPTH = 10
    private static final java.util.regex.Pattern SURVIVES_A_QUERY_STRING = ~/[A-Za-z0-9:._@\/-]+/

    private final SecureHttpClient httpClient
    private final String billingUrl
    private final ObjectMapper objectMapper = new ObjectMapper()

    ContributorRegistry(SecureHttpClient httpClient, @Value('${billing.url}') String billingUrl) {
        this.httpClient = httpClient
        this.billingUrl = billingUrl
    }

    String cardanoAddressOf(String contributorId, String networkName) {
        if (!contributorId?.trim()) {
            throw new IllegalArgumentException("A contributorId is required so the payee can be looked up")
        }
        String trimmed = contributorId.trim()
        if (!SURVIVES_A_QUERY_STRING.matcher(trimmed).matches()) {
            throw new IllegalArgumentException("A contributorId may only contain letters, digits and : . _ @ / - ; " +
                    "'${trimmed}' would be cut short on the way to the registry and could resolve to someone else")
        }
        return addressIn(ask(trimmed, providerFor(networkName)), trimmed)
    }

    static String providerFor(String networkName) {
        if (!networkName?.trim()) {
            throw new IllegalArgumentException("A network is required to know which payout address to ask for")
        }
        return "${CARDANO}-${networkName.trim().toLowerCase()}"
    }

    private String ask(String contributorId, String provider) {
        String url = "${billingUrl}/api/payout-address?externalId=${encode(contributorId)}&provider=${provider}"
        try {
            return httpClient.get(url)
        } catch (Exception e) {
            throw refusalFor(e, contributorId)
        }
    }

    private RuntimeException refusalFor(Exception e, String contributorId) {
        HttpResponseBodyException refused = responseExceptionIn(e)
        if (!refused) {
            return new IllegalStateException("Could not reach the contributor registry to resolve " +
                    "${contributorId}: ${e.message}", e)
        }
        if (refused.statusCode == 401 || refused.statusCode == 403) {
            return new IllegalStateException("This deployment is not credentialed to read the contributor registry, " +
                    "so it cannot resolve who to pay")
        }
        if (refused.statusCode >= 500) {
            return new IllegalStateException("The contributor registry is not answering, so ${contributorId} " +
                    "cannot be resolved right now")
        }
        return new IllegalArgumentException(messageIn(refused.responseBody)
                ?: "No payout address is registered for ${contributorId}")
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

    private String addressIn(String body, String contributorId) {
        String address = parse(body, contributorId)["address"]
        if (!address?.trim()) {
            throw new IllegalArgumentException("The contributor registry has no address for ${contributorId}")
        }
        return address.trim()
    }

    private Map parse(String body, String contributorId) {
        try {
            return objectMapper.readValue(body, Map)
        } catch (Exception e) {
            throw new IllegalStateException("The contributor registry answered for ${contributorId} with something " +
                    "that is not a payout address", e)
        }
    }

    private String messageIn(String body) {
        try {
            return objectMapper.readValue(body, Map)["message"]
        } catch (Exception ignored) {
            return null
        }
    }

    private static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8)
    }
}

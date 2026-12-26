package com.trevorism.service

import com.fasterxml.jackson.databind.ObjectMapper
import com.trevorism.http.HeadersHttpResponse
import com.trevorism.https.SecureHttpClient
import io.micronaut.context.annotation.Value
import jakarta.inject.Singleton

import java.net.http.HttpTimeoutException
import java.nio.charset.StandardCharsets

@Singleton
class ContributorRegistry {

    static final String CARDANO = "cardano"

    private final SecureHttpClient httpClient
    private final String billingUrl
    private final ObjectMapper objectMapper = new ObjectMapper()

    ContributorRegistry(SecureHttpClient httpClient, @Value('${billing.url}') String billingUrl) {
        this.httpClient = httpClient
        this.billingUrl = billingUrl
    }

    String cardanoAddressOf(String contributorId) {
        if (!contributorId?.trim()) {
            throw new IllegalArgumentException("A contributorId is required so the payee can be looked up")
        }
        HeadersHttpResponse response = ask(contributorId.trim())
        if (response.statusCode == 401 || response.statusCode == 403) {
            throw new IllegalStateException("This deployment is not credentialed to read the contributor registry, " +
                    "so it cannot resolve who to pay")
        }
        if (response.statusCode >= 400) {
            throw new IllegalArgumentException(messageIn(response)
                    ?: "No payout address is registered for ${contributorId.trim()}")
        }
        return addressIn(response, contributorId.trim())
    }

    private HeadersHttpResponse ask(String contributorId) {
        String url = "${billingUrl}/api/payout-address?externalId=${encode(contributorId)}&provider=${CARDANO}"
        try {
            return httpClient.get(url, [:])
        } catch (HttpTimeoutException | IOException e) {
            throw new IllegalStateException("Could not reach the contributor registry to resolve " +
                    "${contributorId}: ${e.message}", e)
        }
    }

    private String addressIn(HeadersHttpResponse response, String contributorId) {
        Map resolved = parse(response, contributorId)
        String address = resolved["address"]
        if (!address?.trim()) {
            throw new IllegalArgumentException("The contributor registry has no cardano address for ${contributorId}")
        }
        return address.trim()
    }

    private Map parse(HeadersHttpResponse response, String contributorId) {
        try {
            return objectMapper.readValue(response.value, Map)
        } catch (Exception e) {
            throw new IllegalStateException("The contributor registry answered for ${contributorId} with something " +
                    "that is not a payout address", e)
        }
    }

    private String messageIn(HeadersHttpResponse response) {
        try {
            return objectMapper.readValue(response.value, Map)["message"]
        } catch (Exception ignored) {
            return null
        }
    }

    private static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8)
    }
}

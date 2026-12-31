package com.trevorism.service

import com.fasterxml.jackson.databind.DeserializationFeature
import com.fasterxml.jackson.databind.ObjectMapper
import com.trevorism.http.util.HttpResponseBodyException
import com.trevorism.https.SecureHttpClient
import com.trevorism.model.WorkReminder
import com.trevorism.model.WorkResolution
import groovy.transform.TypeChecked
import io.micronaut.context.annotation.Value
import jakarta.inject.Singleton

@Singleton
@TypeChecked
class DocketClient {

    private final SecureHttpClient httpClient
    private final String docketUrl
    private final ObjectMapper objectMapper =
            new ObjectMapper().configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false)

    DocketClient(SecureHttpClient httpClient, @Value('${docket.url:}') String docketUrl) {
        this.httpClient = httpClient
        this.docketUrl = docketUrl?.trim()?.replaceAll("/+\$", "")
    }

    WorkResolution resolutionOf(String itemId) {
        String body
        try {
            body = httpClient.get("${base()}/api/item/${itemId}/resolution".toString())
        } catch (Exception e) {
            HttpResponseBodyException refused = HttpRefusal.foundIn(e)
            if (refused?.statusCode == 404) {
                return null
            }
            throw new IllegalStateException("Could not ask docket whether work item ${itemId} resolved: " +
                    (refused ? "it answered ${refused.statusCode}" : e.message), e)
        }
        try {
            return objectMapper.readValue(body, WorkResolution)
        } catch (Exception e) {
            throw new IllegalStateException("docket answered about work item ${itemId} with something that is not " +
                    "a resolution", e)
        }
    }

    WorkReminder remind(String itemId, String networkName) {
        String body
        try {
            body = httpClient.post("${base()}/api/item/${itemId}/reminder".toString(),
                    objectMapper.writeValueAsString([network: networkName]))
        } catch (Exception e) {
            HttpResponseBodyException refused = HttpRefusal.foundIn(e)
            throw new IllegalStateException("Could not ask docket to remind the solver of work item ${itemId}: " +
                    (refused ? "it answered ${refused.statusCode}" : e.message), e)
        }
        try {
            return objectMapper.readValue(body, WorkReminder)
        } catch (Exception e) {
            throw new IllegalStateException("docket answered a reminder about work item ${itemId} with something " +
                    "that is not a reminder", e)
        }
    }

    private String base() {
        if (!docketUrl) {
            throw new IllegalStateException("Work bounties are decided by what docket reports, so set docket.url")
        }
        return docketUrl
    }
}

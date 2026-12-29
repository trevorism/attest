package com.trevorism.gcloud

import com.trevorism.https.AppClientSecureHttpClient
import com.trevorism.https.SecureHttpClient

this.metaClass.mixin(io.cucumber.groovy.Hooks)
this.metaClass.mixin(io.cucumber.groovy.EN)

String observationBaseUrl = System.getenv("ACCEPTANCE_BASE_URL") ?: "https://attest.project.trevorism.com"
String acceptanceSuiteId = "6591643121614848"
String missingAddressRefusal = "publisherAddress is required"
String builderWithoutAnAddress = "An address is required to find outputs to spend"

SecureHttpClient observationClient = new AppClientSecureHttpClient()

def observationStatus
def observationResponse
def publisherKeyHash
def publisherAddress

def onlyMatch = { String json, String field, java.util.regex.Pattern shape ->
    def matcher = json =~ /"${field}"\s*:\s*"(${shape})"/
    assert matcher.find(), "No ${field} in ${json}"
    return matcher.group(1)
}

def callAttest = { String method, String path ->
    HttpURLConnection connection = new URL("${observationBaseUrl}${path}").openConnection()
    connection.requestMethod = method
    connection.setRequestProperty("Authorization", "Bearer ${observationClient.obtainTokenStrategy.token}")
    if (method == "POST") {
        connection.setRequestProperty("Content-Type", "application/json")
        connection.doOutput = true
        connection.setFixedLengthStreamingMode(0)
        connection.outputStream.close()
    }
    observationStatus = connection.responseCode
    observationResponse = observationStatus < 400 ? connection.inputStream.text : connection.errorStream?.text
}

When(/I ask what attest observes for the acceptance suite/) { ->
    callAttest("GET", "/api/observation/suite/${acceptanceSuiteId}")
}

Then(/the observation is on feed {string}/) { String feedId ->
    assert observationStatus == 200, "${observationStatus}: ${observationResponse}"
    assert onlyMatch(observationResponse, "feedId", ~/[^"]+/) == feedId, observationResponse
}

Then(/the observation carries a result/) { ->
    assert onlyMatch(observationResponse, "result", ~/pass|fail/)
}

When(/I build an unsigned publish for the acceptance suite naming that publisher but no wallet/) { ->
    callAttest("POST", "/api/observation/suite/${acceptanceSuiteId}/publish/transaction" +
            "?network=preprod&publisherKeyHash=${publisherKeyHash}")
}

Then(/the request is refused for want of a publisher address/) { ->
    assert observationStatus == 400, "${observationStatus}: ${observationResponse}"
    assert observationResponse.contains(missingAddressRefusal), observationResponse
}

Given(/a publisher with the platform oracle's public key hash and address/) { ->
    publisherKeyHash = "1752bc1f33e07550b9a92ca694669b28046ec0acc62d4ea75fff2bf0"
    publisherAddress = "addr_test1qqt490qlx0s8259e4yk2d9rxnv5qgmkq4nrz6n48tlljhuq90y0vqkxpry20pkv2sd7rw26ezkde85jswcahr2k0zpdq3u2ehc"
}

When(/I build an unsigned publish for the acceptance suite paid for by that publisher/) { ->
    callAttest("POST", "/api/observation/suite/${acceptanceSuiteId}/publish/transaction" +
            "?network=preprod&publisherKeyHash=${publisherKeyHash}&publisherAddress=${publisherAddress}")
}

Then(/the builder is never left without an address to spend from/) { ->
    assert !observationResponse?.contains(builderWithoutAnAddress), observationResponse
    if (observationStatus == 200) {
        assert onlyMatch(observationResponse, "cborHex", ~/[0-9a-f]+/)
        return
    }
    assert observationResponse?.contains("more than") && observationResponse?.contains("ago"),
            "An unsigned publish may only fail here because the last run is too old to attest to, " +
                    "but it answered ${observationStatus}: ${observationResponse}"
}

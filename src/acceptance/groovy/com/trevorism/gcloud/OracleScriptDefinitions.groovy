package com.trevorism.gcloud

this.metaClass.mixin(io.cucumber.groovy.Hooks)
this.metaClass.mixin(io.cucumber.groovy.EN)

String scriptBaseUrl = System.getenv("ACCEPTANCE_BASE_URL") ?: "https://attest.project.trevorism.com"

def scriptResponse
def scriptStatus

When(/I ask for the scripts of publisher {string} on {string}/) { String publisher, String network ->
    HttpURLConnection connection =
            new URL("${scriptBaseUrl}/api/oracle/script?network=${network}&publisherKeyHash=${publisher}").openConnection()
    connection.requestMethod = "GET"
    scriptStatus = connection.responseCode
    scriptResponse = scriptStatus < 400 ? connection.inputStream.text : connection.errorStream?.text
}

Then(/the oracle address is tagged for a test network/) { ->
    assert scriptStatus == 200
    assert scriptResponse.contains('"oracleAddress":"addr_test1')
}

When(/I ask which publisher this oracle signs as on {string}/) { String network ->
    HttpURLConnection connection =
            new URL("${scriptBaseUrl}/api/oracle/publisher?network=${network}").openConnection()
    connection.requestMethod = "GET"
    scriptStatus = connection.responseCode
    scriptResponse = scriptStatus < 400 ? connection.inputStream.text : connection.errorStream?.text
}

Then(/the request is refused because mainnet is not enabled yet/) { ->
    assert scriptStatus == 400, "${scriptStatus}: ${scriptResponse}"
    assert scriptResponse?.contains("mainnet is not enabled here yet"), scriptResponse
}

Then(/the feed policy id is {string}/) { String expected ->
    assert scriptStatus == 200
    assert scriptResponse.contains("\"feedPolicyId\":\"${expected}\"")
}

Then(/the feed policy id is not {string}/) { String unexpected ->
    assert scriptStatus == 200
    assert !scriptResponse.contains("\"feedPolicyId\":\"${unexpected}\"")
}

Then(/the oracle script hash is {string}/) { String expected ->
    assert scriptStatus == 200
    assert scriptResponse.contains("\"oracleScriptHash\":\"${expected}\"")
}

Then(/the request is refused as a bad request/) { ->
    assert scriptStatus == 400
    assert scriptResponse?.contains("Unknown Cardano network")
}

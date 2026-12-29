package com.trevorism.gcloud

this.metaClass.mixin(io.cucumber.groovy.Hooks)
this.metaClass.mixin(io.cucumber.groovy.EN)

String releasedUrl = "https://attest.project.trevorism.com"
String custodyBaseUrl = System.getenv("ACCEPTANCE_BASE_URL") ?: releasedUrl

def custodyStatus
def custodyAnswer

When(/I ask the deployment under test who it publishes as on {string}/) { String network ->
    HttpURLConnection connection =
            new URL("${custodyBaseUrl}/api/oracle/publisher?network=${network}").openConnection() as HttpURLConnection
    custodyStatus = connection.responseCode
    custodyAnswer = custodyStatus < 400 ? connection.inputStream.text : connection.errorStream?.text
}

Then(/a candidate is refused the key, and the released service signs as {string}/) { String keyHash ->
    assert custodyStatus == 200, "${custodyStatus}: ${custodyAnswer}"
    if (custodyBaseUrl == releasedUrl) {
        assert custodyAnswer.contains("\"keyHash\":\"${keyHash}\""),
                "the released service does not sign as the oracle bounties name: ${custodyAnswer}"
        assert !custodyAnswer.contains("\"problem\""), custodyAnswer
    } else {
        assert !custodyAnswer.contains("\"keyHash\""),
                "a candidate running unreviewed code could read the oracle key: ${custodyAnswer}"
        assert custodyAnswer.contains("answered 403"),
                "the candidate missed the key for some reason other than being refused it: ${custodyAnswer}"
    }
}

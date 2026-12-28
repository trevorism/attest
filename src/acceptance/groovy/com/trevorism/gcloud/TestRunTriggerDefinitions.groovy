package com.trevorism.gcloud

this.metaClass.mixin(io.cucumber.groovy.Hooks)
this.metaClass.mixin(io.cucumber.groovy.EN)

String triggerBaseUrl = System.getenv("ACCEPTANCE_BASE_URL") ?: "https://attest.project.trevorism.com"

def triggerStatus
def triggerResponse

When(/a test run finishes with the date {string}/) { String date ->
    byte[] body = """{"service":"acceptance-probe","kind":"nothing-waits-on-this","success":true,
        "numberOfTests":1,"durationMillis":1,"date":"${date}"}""".getBytes("UTF-8")
    HttpURLConnection connection =
            new URL("${triggerBaseUrl}/api/observation/test-finished?network=preprod").openConnection()
    connection.requestMethod = "POST"
    connection.setRequestProperty("Content-Type", "application/json")
    connection.doOutput = true
    connection.setFixedLengthStreamingMode(body.length)
    connection.outputStream.withStream { it.write(body) }
    triggerStatus = connection.responseCode
    triggerResponse = triggerStatus < 400 ? connection.inputStream.text : connection.errorStream?.text
}

Then(/the oracle accepts it and says the run costs nothing/) { ->
    assert triggerStatus == 200, "${triggerStatus}: ${triggerResponse}"
    assert triggerResponse.contains("testsuite:acceptance-probe:nothing-waits-on-this"), triggerResponse
    assert triggerResponse.contains("costs nothing"), triggerResponse
}

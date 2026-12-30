package com.trevorism.gcloud

this.metaClass.mixin(io.cucumber.groovy.Hooks)
this.metaClass.mixin(io.cucumber.groovy.EN)

String workBaseUrl = System.getenv("ACCEPTANCE_BASE_URL") ?: "https://attest.project.trevorism.com"

def workStatus
def workResponse

def postToAttest = { String path, String json, String contentType = "application/json" ->
    byte[] body = (json ?: "").getBytes("UTF-8")
    HttpURLConnection connection = new URL("${workBaseUrl}${path}").openConnection() as HttpURLConnection
    connection.requestMethod = "POST"
    connection.setRequestProperty("Content-Type", contentType)
    connection.doOutput = true
    connection.setFixedLengthStreamingMode(body.length)
    connection.outputStream.withStream { it.write(body) }
    workStatus = connection.responseCode
    workResponse = workStatus < 400 ? connection.inputStream.text : connection.errorStream?.text
}

When(/docket reports that items {string} changed on {string}/) { String itemIds, String tracker ->
    String ids = itemIds.split(",").collect { "\"${it.trim()}\"" }.join(",")
    postToAttest("/api/observation/work-resolved?network=preprod",
            """{"tracker":"${tracker}","itemIds":[${ids}],"cause":"github:issues.closed","date":"2026-12-29T15:00:00Z"}""")
}

Then(/the oracle accepts the event and says it costs nothing/) { ->
    assert workStatus == 200, "${workStatus}: ${workResponse}"
    assert workResponse.contains("costs nothing"), workResponse
}

When(/someone checks the work item {string}/) { String itemId ->
    postToAttest("/api/observation/work/${itemId}/check?network=preprod", "")
}

Then(/the check is refused as a bad request/) { ->
    assert workStatus == 400, "${workStatus}: ${workResponse}"
}

When(/a browser checks the work item {string}, labelling its empty body as a form/) { String itemId ->
    postToAttest("/api/observation/work/${itemId}/check?network=preprod", "", "application/x-www-form-urlencoded")
}

Then(/the check was read, and refused only because {string} is not an item id/) { String itemId ->
    assert workStatus == 400, "${workStatus}: ${workResponse}"
    assert workResponse.contains("'${itemId}' is not a docket item id"), workResponse
}

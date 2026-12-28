package com.trevorism.gcloud

import com.trevorism.https.AppClientSecureHttpClient
import com.trevorism.https.SecureHttpClient

this.metaClass.mixin(io.cucumber.groovy.Hooks)
this.metaClass.mixin(io.cucumber.groovy.EN)

String escrowBaseUrl = System.getenv("ESCROW_BASE_URL") ?: "https://escrow.trade.trevorism.com"
String platformAddress =
        "addr_test1qqt490qlx0s8259e4yk2d9rxnv5qgmkq4nrz6n48tlljhuq90y0vqkxpry20pkv2sd7rw26ezkde85jswcahr2k0zpdq3u2ehc"

SecureHttpClient escrowClient = new AppClientSecureHttpClient()
def escrowStatus
def escrowResponse

When(/this oracle asks escrow to build a claim for a bounty that does not exist/) { ->
    String request = """{"network":"preprod","claimantAddress":"${platformAddress}",
        "bountyUtxo":{"txHash":"${"00" * 32}","outputIndex":0}}"""
    byte[] body = request.getBytes("UTF-8")
    HttpURLConnection connection = new URL("${escrowBaseUrl}/api/bounty/claim").openConnection()
    connection.requestMethod = "POST"
    connection.setRequestProperty("Authorization", "Bearer ${escrowClient.obtainTokenStrategy.token}")
    connection.setRequestProperty("Content-Type", "application/json")
    connection.doOutput = true
    connection.setFixedLengthStreamingMode(body.length)
    connection.outputStream.withStream { it.write(body) }
    escrowStatus = connection.responseCode
    escrowResponse = escrowStatus < 400 ? connection.inputStream.text : connection.errorStream?.text
}

Then(/escrow answers about the bounty rather than refusing the credentials/) { ->
    assert escrowStatus != 401 && escrowStatus != 403, "${escrowStatus}: ${escrowResponse}"
    assert escrowStatus == 400, "${escrowStatus}: ${escrowResponse}"
    assert escrowResponse?.contains("bounty"), escrowResponse
}

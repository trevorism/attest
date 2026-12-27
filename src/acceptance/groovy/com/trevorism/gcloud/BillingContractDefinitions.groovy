package com.trevorism.gcloud

this.metaClass.mixin(io.cucumber.groovy.Hooks)
this.metaClass.mixin(io.cucumber.groovy.EN)

String billingBaseUrl = System.getenv("BILLING_BASE_URL") ?: "https://billing.trade.trevorism.com"

def providerKeys

When(/I ask billing which payment providers it offers/) { ->
    HttpURLConnection connection = new URL("${billingBaseUrl}/api/config").openConnection()
    connection.requestMethod = "GET"
    assert connection.responseCode == 200
    providerKeys = (connection.inputStream.text =~ /"key"\s*:\s*"([^"]+)"/).collect { it[1] }
    assert !providerKeys.isEmpty()
}

Then(/billing offers the provider {string}/) { String provider ->
    assert providerKeys.contains(provider), "billing offers ${providerKeys}"
}

Then(/billing does not offer the provider {string}/) { String provider ->
    assert !providerKeys.contains(provider), "billing offers ${providerKeys}"
}

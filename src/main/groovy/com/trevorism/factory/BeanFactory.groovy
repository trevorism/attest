package com.trevorism.factory

import com.trevorism.https.AppClientSecureHttpClient
import com.trevorism.https.SecureHttpClient
import io.micronaut.context.annotation.Factory
import jakarta.inject.Singleton

@Factory
class BeanFactory {

    @Singleton
    SecureHttpClient secureHttpClient() {
        return new AppClientSecureHttpClient()
    }
}

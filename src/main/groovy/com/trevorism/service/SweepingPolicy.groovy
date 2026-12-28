package com.trevorism.service

import groovy.transform.TypeChecked
import io.micronaut.context.annotation.Value
import jakarta.inject.Singleton

@Singleton
@TypeChecked
class SweepingPolicy {

    final Set<String> networks
    final BigInteger maxSpendLovelace
    final BigInteger maxCollateralLovelace
    final int maxClaimsPerRefresh
    final long confirmationTimeoutMillis
    final long confirmationPollMillis

    SweepingPolicy(@Value('${cardano.sweep.networks:}') String networks,
                   @Value('${cardano.sweep.max-spend-lovelace:1000000}') long maxSpendLovelace,
                   @Value('${cardano.sweep.max-collateral-lovelace:5000000}') long maxCollateralLovelace,
                   @Value('${cardano.sweep.max-claims-per-refresh:3}') int maxClaimsPerRefresh,
                   @Value('${cardano.sweep.confirmation-timeout-millis:120000}') long confirmationTimeoutMillis,
                   @Value('${cardano.sweep.confirmation-poll-millis:5000}') long confirmationPollMillis) {
        this.networks = (networks ?: "").split(",").collect { String name -> name.trim().toLowerCase() }
                .findAll { String name -> name } as Set<String>
        this.maxSpendLovelace = BigInteger.valueOf(maxSpendLovelace)
        this.maxCollateralLovelace = BigInteger.valueOf(maxCollateralLovelace)
        this.maxClaimsPerRefresh = maxClaimsPerRefresh
        this.confirmationTimeoutMillis = confirmationTimeoutMillis
        this.confirmationPollMillis = confirmationPollMillis
    }

    boolean sweeps(String networkName) {
        return networkName?.trim()?.toLowerCase() in networks
    }
}

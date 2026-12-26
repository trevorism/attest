package com.trevorism.contract

import com.bloxbean.cardano.client.plutus.spec.ConstrPlutusData
import com.bloxbean.cardano.client.plutus.spec.PlutusData
import groovy.transform.TypeChecked

@TypeChecked
class FeedActionCodec {

    private static final int MINT_FEED = 0
    private static final int BURN_FEED = 1

    static PlutusData mintFeed() {
        return ConstrPlutusData.of(MINT_FEED)
    }

    static PlutusData burnFeed() {
        return ConstrPlutusData.of(BURN_FEED)
    }
}

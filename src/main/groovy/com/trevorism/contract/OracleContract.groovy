package com.trevorism.contract

import com.bloxbean.cardano.client.address.AddressProvider
import com.bloxbean.cardano.client.common.model.Network
import com.bloxbean.cardano.client.plutus.blueprint.PlutusBlueprintLoader
import com.bloxbean.cardano.client.plutus.blueprint.PlutusBlueprintUtil
import com.bloxbean.cardano.client.plutus.blueprint.model.PlutusContractBlueprint
import com.bloxbean.cardano.client.plutus.blueprint.model.Validator
import com.bloxbean.cardano.client.plutus.spec.BytesPlutusData
import com.bloxbean.cardano.client.plutus.spec.ListPlutusData
import com.bloxbean.cardano.client.plutus.spec.PlutusScript
import com.bloxbean.cardano.client.plutus.spec.PlutusV3Script
import com.bloxbean.cardano.client.util.HexUtil
import groovy.transform.Memoized
import groovy.transform.TypeChecked
import scalus.bloxbean.ScalusScriptUtils

@TypeChecked
class OracleContract {

    static final String BLUEPRINT_RESOURCE = "blueprint/plutus.json"
    static final String ORACLE_TITLE = "attestation_oracle.attestation_oracle.spend"
    static final String MINT_TITLE = "feed_token.feed_token.mint"

    private final String publisherKeyHash

    OracleContract(String publisherKeyHash) {
        if (!publisherKeyHash) {
            throw new IllegalArgumentException("A publisher key hash is required to derive the oracle scripts")
        }
        this.publisherKeyHash = publisherKeyHash
    }

    String getPublisherKeyHash() {
        return publisherKeyHash
    }

    @Memoized
    PlutusScript getFeedPolicyScript() {
        return applyParameters(MINT_TITLE, [HexUtil.decodeHexString(publisherKeyHash)])
    }

    String getFeedPolicyId() {
        return HexUtil.encodeHexString(feedPolicyScript.scriptHash)
    }

    @Memoized
    PlutusScript getOracleScript() {
        return applyParameters(ORACLE_TITLE,
                [HexUtil.decodeHexString(publisherKeyHash), feedPolicyScript.scriptHash])
    }

    String getOracleScriptHash() {
        return HexUtil.encodeHexString(oracleScript.scriptHash)
    }

    String oracleAddress(Network network) {
        return AddressProvider.getEntAddress(oracleScript, network).toBech32()
    }

    private PlutusScript applyParameters(String title, List<byte[]> parameters) {
        Validator validator = blueprint.validators.find { Validator candidate -> candidate.title == title }
        if (!validator) {
            throw new IllegalStateException("Blueprint has no validator titled ${title}")
        }
        PlutusScript unapplied = PlutusBlueprintUtil.getPlutusScriptFromCompiledCode(
                validator.compiledCode, blueprint.preamble.plutusVersion)
        ListPlutusData arguments = ListPlutusData.of(
                parameters.collect { byte[] value -> BytesPlutusData.of(value) } as BytesPlutusData[])
        String applied = ScalusScriptUtils.applyParamsToScript(unapplied.cborHex, arguments)
        return PlutusV3Script.builder().cborHex(applied).build()
    }

    @Memoized
    protected PlutusContractBlueprint getBlueprint() {
        InputStream stream = getClass().classLoader.getResourceAsStream(BLUEPRINT_RESOURCE)
        if (!stream) {
            throw new IllegalStateException("Missing ${BLUEPRINT_RESOURCE}; the onchain blueprint is copied in by processResources")
        }
        return PlutusBlueprintLoader.loadBlueprint(stream)
    }
}

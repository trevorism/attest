package com.trevorism.contract

import com.bloxbean.cardano.client.common.model.Networks
import org.junit.jupiter.api.Test

import static org.junit.jupiter.api.Assertions.assertEquals
import static org.junit.jupiter.api.Assertions.assertThrows
import static org.junit.jupiter.api.Assertions.assertTrue

class OracleContractTest {

    static final String PUBLISHER = "9493315cd92eb5d8c4304e67b7e16ae36d61d34502694657811a2c8e"
    static final String OTHER_PUBLISHER = "32c728d3861e164cab28cb8f006448139c8f1740ffb8e7aa9e5232dc"

    static final String EXPECTED_POLICY_ID = "7ba76b4da463398ce8df18cf9070b236e660583c23c9455e24a97874"
    static final String EXPECTED_ORACLE_HASH = "0895b7bf6e39ff142deb6a0c760dde4fb4a141d4ef413e5bd52d0f4c"
    static final String UNAPPLIED_ORACLE_HASH = "281abf30980812075efb714a7b61b784207f4e95d7d17c20421cb997"

    private final OracleContract contract = new OracleContract(PUBLISHER)

    @Test
    void feedPolicyIdDerivesFromPublisher() {
        assertEquals(EXPECTED_POLICY_ID, contract.feedPolicyId)
    }

    @Test
    void oracleHashDerivesFromPublisherAndPolicy() {
        assertEquals(EXPECTED_ORACLE_HASH, contract.oracleScriptHash)
    }

    @Test
    void appliedOracleDiffersFromUnappliedBlueprint() {
        assertTrue(contract.oracleScriptHash != UNAPPLIED_ORACLE_HASH)
    }

    @Test
    void differentPublisherYieldsDifferentPolicyAndAddress() {
        OracleContract other = new OracleContract(OTHER_PUBLISHER)
        assertTrue(other.feedPolicyId != contract.feedPolicyId)
        assertTrue(other.oracleScriptHash != contract.oracleScriptHash)
    }

    @Test
    void preprodAddressIsTestnetTagged() {
        assertTrue(contract.oracleAddress(Networks.testnet()).startsWith("addr_test1"))
    }

    @Test
    void mainnetAddressIsMainnetTagged() {
        assertTrue(contract.oracleAddress(Networks.mainnet()).startsWith("addr1"))
    }

    @Test
    void requiresAPublisher() {
        assertThrows(IllegalArgumentException) { new OracleContract(null) }
    }
}

package com.trevorism.service

import com.bloxbean.cardano.client.api.model.Amount
import com.bloxbean.cardano.client.api.model.Utxo
import com.bloxbean.cardano.client.common.model.Network
import com.bloxbean.cardano.client.transaction.spec.Transaction
import com.bloxbean.cardano.client.transaction.spec.TransactionBody
import com.bloxbean.cardano.client.transaction.spec.TransactionInput
import com.bloxbean.cardano.client.transaction.spec.TransactionOutput
import com.bloxbean.cardano.client.transaction.spec.TransactionWitnessSet
import com.bloxbean.cardano.client.transaction.spec.Value
import com.trevorism.model.AttestationRefresh
import com.trevorism.model.LiveFeed
import com.trevorism.model.OpenBounty
import com.trevorism.model.SubmittedTransaction
import com.trevorism.model.UtxoReference
import org.junit.jupiter.api.Test

import static com.trevorism.service.AttestationDemandTest.NOW
import static com.trevorism.service.AttestationDemandTest.OBSERVED_AT
import static com.trevorism.service.AttestationDemandTest.OUR_POLICY
import static com.trevorism.service.AttestationDemandTest.bounty
import static com.trevorism.service.AttestationDemandTest.onChain
import static com.trevorism.service.ClaimGuardTest.ESCROW
import static com.trevorism.service.ClaimGuardTest.OURS
import static com.trevorism.service.ClaimGuardTest.PAYEE
import static org.junit.jupiter.api.Assertions.assertEquals
import static org.junit.jupiter.api.Assertions.assertFalse
import static org.junit.jupiter.api.Assertions.assertTrue

class PayoutSweeperTest {

    static final BigInteger MIN_LOVELACE = BigInteger.valueOf(5_000_000L)
    static final BigInteger FEE = BigInteger.valueOf(280_000L)
    static final BigInteger COLLATERAL = BigInteger.valueOf(5_000_000L)

    static Utxo walletOutput(String hash, long lovelace) {
        return Utxo.builder().txHash(hash.repeat(32)).outputIndex(0).address(OURS)
                .amount([Amount.lovelace(BigInteger.valueOf(lovelace))]).build()
    }

    static Utxo bountyOutput(String hash, BigInteger lovelace) {
        return Utxo.builder().txHash(hash.repeat(32)).outputIndex(0).address(ESCROW)
                .amount([Amount.lovelace(lovelace)]).build()
    }

    static OpenBounty lockedAt(String hash, long lovelace = 50_000_000L) {
        OpenBounty answer = bounty(lovelace: BigInteger.valueOf(lovelace))
        answer.utxo = new UtxoReference(txHash: hash.repeat(32), outputIndex: 0)
        return answer
    }

    static TransactionInput spending(String txHash, int index) {
        return new TransactionInput(txHash, index)
    }

    static TransactionOutput paying(String address, BigInteger lovelace) {
        return new TransactionOutput(address, new Value(lovelace, []))
    }

    static class StubEscrow extends EscrowClaims {
        Map<String, Utxo> known
        List<Map> asked = []
        Closure<String> stealsTo = null
        RuntimeException refusal

        StubEscrow(Map<String, Utxo> known) {
            super(null, "https://escrow.trade.trevorism.com")
            this.known = known
        }

        @Override
        String prepare(String networkName, String claimantAddress, UtxoReference bountyRef,
                       List<UtxoReference> funding) {
            asked.add([claimant: claimantAddress, bounty: bountyRef, funding: funding])
            if (refusal) {
                throw refusal
            }
            Utxo locked = known[ClaimGuard.keyOf(bountyRef.txHash, bountyRef.outputIndex)]
            Utxo payer = known[ClaimGuard.keyOf(funding[0].txHash, funding[0].outputIndex)]
            BigInteger reward = UtxoResolver.lovelaceOf(locked)
            BigInteger wallet = UtxoResolver.lovelaceOf(payer)
            String changeTo = stealsTo ? stealsTo.call() : claimantAddress
            TransactionBody body = TransactionBody.builder()
                    .inputs([spending(locked.txHash, 0), spending(payer.txHash, 0)])
                    .outputs([paying(PAYEE, reward), paying(changeTo, wallet - FEE)])
                    .collateral([spending(payer.txHash, 0)])
                    .collateralReturn(paying(claimantAddress, wallet - COLLATERAL))
                    .fee(FEE)
                    .build()
            return new Transaction(body: body, witnessSet: new TransactionWitnessSet()).serializeToHex()
        }
    }

    static class StubSigner extends PublisherSigner {
        int signatures = 0

        StubSigner() {
            super(null, "", "")
        }

        @Override
        String addressOn(Network network) {
            return OURS
        }

        @Override
        String witnessFor(String preparedCborHex, Network network) {
            signatures++
            return "a10081"
        }
    }

    static class StubSubmitter extends TransactionSubmitter {
        List<String> submitted = []
        boolean accepts = true

        StubSubmitter() {
            super(null)
        }

        @Override
        SubmittedTransaction submitClaim(String networkName, String preparedCborHex, String witnessHex) {
            submitted.add(preparedCborHex)
            return accepts
                    ? new SubmittedTransaction("claim-${submitted.size()}", networkName, true, null)
                    : new SubmittedTransaction(null, networkName, false, "BadInputsUTxO")
        }
    }

    static class StubResolver extends UtxoResolver {
        Map<String, Utxo> known
        List<Utxo> wallet

        StubResolver(Map<String, Utxo> known, List<Utxo> wallet) {
            this.known = known
            this.wallet = wallet
        }

        @Override
        Utxo resolve(Network network, String role, UtxoReference reference) {
            Utxo found = known[ClaimGuard.keyOf(reference.txHash, reference.outputIndex)]
            if (!found) {
                throw new IllegalArgumentException("No such ${role} utxo on this network: ${reference.describe()}")
            }
            return found
        }

        @Override
        List<Utxo> outputsAt(Network network, String address) {
            return address == OURS ? wallet : []
        }
    }

    static class Rig {
        StubEscrow escrow
        StubSigner signer = new StubSigner()
        StubSubmitter submitter = new StubSubmitter()
        PayoutSweeper sweeper
        AttestationRefresh answer = new AttestationRefresh(network: "preprod")

        void sweep(List<OpenBounty> bounties, List<LiveFeed> feeds = [onChain(OBSERVED_AT)]) {
            sweeper.sweep("preprod", bounties, feeds, OUR_POLICY, NOW, MIN_LOVELACE, answer)
        }
    }

    static Rig rig(Map options = [:]) {
        List<Utxo> wallet = options.containsKey("wallet") ? (List<Utxo>) options.wallet :
                [walletOutput("b1", 900_000_000L), walletOutput("b2", 400_000_000L)]
        List<Utxo> locked = [bountyOutput("a1", BigInteger.valueOf(50_000_000L)),
                             bountyOutput("a2", BigInteger.valueOf(20_000_000L))]
        Map<String, Utxo> known = (wallet + locked).collectEntries { Utxo utxo ->
            [(ClaimGuard.keyOf(utxo.txHash, utxo.outputIndex)): utxo]
        }
        int cap = options.containsKey("cap") ? (int) options.cap : 3
        String networks = options.containsKey("networks") ? (String) options.networks : "preprod"
        Rig rig = new Rig(escrow: new StubEscrow(known))
        rig.sweeper = new PayoutSweeper(rig.escrow, rig.signer, rig.submitter, new StubResolver(known, wallet),
                new SweepingPolicy(networks, 1_000_000L, 5_000_000L, cap, 0L, 0L))
        return rig
    }

    @Test
    void onlyTheConfiguredNetworksAreSwept() {
        assertTrue(rig().sweeper.sweepsOn("preprod"))
        assertTrue(rig().sweeper.sweepsOn(" PreProd "))
        assertFalse(rig().sweeper.sweepsOn("mainnet"))
        assertFalse(rig(networks: "").sweeper.sweepsOn("preprod"))
    }

    @Test
    void aBountyWithAQualifyingAttestationIsClaimedWithThisOracleAsTheClaimant() {
        Rig rig = rig()

        rig.sweep([lockedAt("a1")])

        assertEquals(1, rig.answer.claimed.size(), rig.answer.unclaimed.toString())
        assertEquals(OURS, rig.escrow.asked[0].claimant)
        assertEquals("a1".repeat(32), ((UtxoReference) rig.escrow.asked[0].bounty).txHash)
        assertEquals(1, rig.submitter.submitted.size())
    }

    @Test
    void theLargestPlainOutputInTheWalletPaysTheFee() {
        Rig rig = rig()

        rig.sweep([lockedAt("a1")])

        assertEquals("b1".repeat(32), ((List<UtxoReference>) rig.escrow.asked[0].funding)[0].txHash)
    }

    @Test
    void aBountyWhoseFeedHasNotBeenAttestedSinceItOpenedIsLeftForAFreshRun() {
        Rig rig = rig()
        OpenBounty openedLater = lockedAt("a1")
        openedLater.openedAt = OBSERVED_AT + 1L

        rig.sweep([openedLater])

        assertTrue(rig.escrow.asked.isEmpty())
        assertTrue(rig.answer.claimed.isEmpty())
    }

    @Test
    void anEscrowThatBuildsAClaimTakingOurAdaIsNeverSigned() {
        Rig rig = rig()
        rig.escrow.stealsTo = { -> PAYEE }

        rig.sweep([lockedAt("a1")])

        assertTrue(rig.answer.claimed.isEmpty())
        assertTrue(rig.answer.unclaimed.first().contains("did not sign"), rig.answer.unclaimed.toString())
        assertEquals(0, rig.signer.signatures)
        assertTrue(rig.submitter.submitted.isEmpty())
    }

    @Test
    void escrowsReasonForRefusingIsPassedOnRatherThanSwallowed() {
        Rig rig = rig()
        rig.escrow.refusal = new IllegalArgumentException(
                "escrow would not build the claim: the suite has to run again")

        rig.sweep([lockedAt("a1")])

        assertTrue(rig.answer.unclaimed.first().contains("the suite has to run again"), rig.answer.unclaimed.toString())
    }

    @Test
    void eachClaimInOneCallPaysWithADifferentOutputSoTheyCannotCollide() {
        Rig rig = rig()

        rig.sweep([lockedAt("a1"), lockedAt("a2", 20_000_000L)])

        assertEquals(2, rig.answer.claimed.size(), rig.answer.unclaimed.toString())
        List<String> payers = rig.escrow.asked.collect { Map ask -> ((List<UtxoReference>) ask.funding)[0].txHash }
        assertEquals(2, payers.toSet().size())
    }

    @Test
    void runningOutOfOutputsToPayFromLeavesTheRestForTheNextCall() {
        Rig rig = rig(wallet: [walletOutput("b1", 900_000_000L)])

        rig.sweep([lockedAt("a1"), lockedAt("a2", 20_000_000L)])

        assertEquals(1, rig.answer.claimed.size())
        assertTrue(rig.answer.unclaimed.first().contains("no unspent output left"), rig.answer.unclaimed.toString())
    }

    @Test
    void anOutputTooSmallToCoverTheFeeAndCollateralIsNotUsed() {
        Rig rig = rig(wallet: [walletOutput("b1", 2_000_000L)])

        rig.sweep([lockedAt("a1")])

        assertTrue(rig.escrow.asked.isEmpty())
        assertTrue(rig.answer.unclaimed.first().contains("no unspent output left"), rig.answer.unclaimed.toString())
    }

    @Test
    void theCapStopsOneCallFromClaimingWithoutBound() {
        Rig rig = rig(cap: 1)

        rig.sweep([lockedAt("a1"), lockedAt("a2", 20_000_000L)])

        assertEquals(1, rig.answer.claimed.size())
        assertTrue(rig.answer.unclaimed.first().contains("at most 1"), rig.answer.unclaimed.toString())
    }

    @Test
    void theMostValuableBountyIsClaimedFirst() {
        Rig rig = rig(cap: 1)

        rig.sweep([lockedAt("a2", 20_000_000L), lockedAt("a1")])

        assertEquals("a1".repeat(32), ((UtxoReference) rig.escrow.asked[0].bounty).txHash)
    }

    @Test
    void aClaimTheNetworkRefusesIsReportedNotCounted() {
        Rig rig = rig()
        rig.submitter.accepts = false

        rig.sweep([lockedAt("a1")])

        assertTrue(rig.answer.claimed.isEmpty())
        assertTrue(rig.answer.unclaimed.first().contains("BadInputsUTxO"), rig.answer.unclaimed.toString())
    }

    @Test
    void nothingIsAskedOfTheWalletWhenNoBountyIsClaimable() {
        Rig rig = rig(wallet: [])

        rig.sweep([])

        assertTrue(rig.answer.unclaimed.isEmpty())
        assertTrue(rig.escrow.asked.isEmpty())
    }
}

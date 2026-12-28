package com.trevorism.service

import com.bloxbean.cardano.client.api.model.Amount
import com.bloxbean.cardano.client.api.model.Utxo
import com.bloxbean.cardano.client.transaction.spec.Asset
import com.bloxbean.cardano.client.transaction.spec.MultiAsset
import com.bloxbean.cardano.client.transaction.spec.Transaction
import com.bloxbean.cardano.client.transaction.spec.TransactionBody
import com.bloxbean.cardano.client.transaction.spec.TransactionInput
import com.bloxbean.cardano.client.transaction.spec.TransactionOutput
import com.bloxbean.cardano.client.transaction.spec.Value
import com.bloxbean.cardano.client.transaction.spec.Withdrawal
import com.bloxbean.cardano.client.transaction.spec.cert.StakeRegistration
import org.junit.jupiter.api.Test

import static org.junit.jupiter.api.Assertions.assertThrows
import static org.junit.jupiter.api.Assertions.assertTrue

class ClaimGuardTest {

    static final String OURS =
            "addr_test1qqt490qlx0s8259e4yk2d9rxnv5qgmkq4nrz6n48tlljhuq90y0vqkxpry20pkv2sd7rw26ezkde85jswcahr2k0zpdq3u2ehc"
    static final String PAYEE =
            "addr_test1qr9lzxr6amv5ll2wqn7nt2y7spgy0ju70cf85m3pd6cezrrg40525m97e4934s7jhlssyz54pdpcsarxt0cy3t66h67s3xy4cv"
    static final String ESCROW = "addr_test1wzql99p0d9u3r6nap6xf39vvrku5rxnufe77lpf6lxydf3sd9xxn2"
    static final String TOKEN_POLICY = "1dc1eb0482c15bc3bc6b120fa00f9d47953e1cce4482a50c14c74a8f"

    static final BigInteger MAX_SPEND = BigInteger.valueOf(1_000_000L)
    static final BigInteger MAX_COLLATERAL = BigInteger.valueOf(5_000_000L)
    static final BigInteger REWARD = BigInteger.valueOf(50_000_000L)
    static final BigInteger WALLET = BigInteger.valueOf(900_000_000L)
    static final BigInteger FEE = BigInteger.valueOf(280_000L)

    static Utxo utxo(String hash, String address, BigInteger lovelace, List<Amount> extra = []) {
        return Utxo.builder().txHash(hash.repeat(32)).outputIndex(0).address(address)
                .amount([Amount.lovelace(lovelace)] + extra).build()
    }

    static TransactionInput input(String hash) {
        return new TransactionInput(hash.repeat(32), 0)
    }

    static TransactionOutput output(String address, BigInteger lovelace) {
        return new TransactionOutput(address, new Value(lovelace, []))
    }

    static Map<String, Utxo> resolved(List<Utxo> utxos) {
        return utxos.collectEntries { Utxo utxo -> [(ClaimGuard.keyOf(utxo.txHash, utxo.outputIndex)): utxo] }
    }

    static final Utxo BOUNTY = utxo("aa", ESCROW, REWARD)
    static final Utxo OUR_WALLET = utxo("bb", OURS, WALLET)

    static TransactionBody honestClaim() {
        return TransactionBody.builder()
                .inputs([input("aa"), input("bb")])
                .outputs([output(PAYEE, REWARD), output(OURS, WALLET - FEE)])
                .collateral([input("bb")])
                .collateralReturn(output(OURS, WALLET - MAX_COLLATERAL))
                .fee(FEE)
                .build()
    }

    static void check(TransactionBody body, List<Utxo> utxos = [BOUNTY, OUR_WALLET]) {
        ClaimGuard.requireOnlyTheFeeLeavesUs(new Transaction(body: body), OURS, resolved(utxos), MAX_SPEND, MAX_COLLATERAL)
    }

    static String refusal(TransactionBody body, List<Utxo> utxos = [BOUNTY, OUR_WALLET]) {
        IllegalStateException thrown = assertThrows(IllegalStateException) { check(body, utxos) }
        assertTrue(thrown.message.contains("did not sign"), thrown.message)
        return thrown.message
    }

    @Test
    void aClaimThatTakesOnlyTheFeeFromUsIsSigned() {
        check(honestClaim())
    }

    @Test
    void aRewardPaidToOurOwnWalletIsNotMistakenForSpending() {
        TransactionBody body = honestClaim()
        body.outputs = [output(OURS, REWARD + WALLET - FEE)]

        check(body)
    }

    @Test
    void aClaimThatSendsOurAdaToSomeoneElseIsRefused() {
        TransactionBody body = honestClaim()
        body.outputs = [output(PAYEE, REWARD + WALLET - FEE)]

        assertTrue(refusal(body).contains("take"))
    }

    @Test
    void justOverTheFeeCapIsRefusedAndJustUnderIsSigned() {
        TransactionBody over = honestClaim()
        over.outputs = [output(PAYEE, REWARD), output(OURS, WALLET - MAX_SPEND - 1)]
        TransactionBody at = honestClaim()
        at.outputs = [output(PAYEE, REWARD), output(OURS, WALLET - MAX_SPEND)]

        refusal(over)
        check(at)
    }

    @Test
    void changeReturnedToAnotherOfOurAddressesStillCountsAsLeaving() {
        TransactionBody body = honestClaim()
        body.outputs = [output(PAYEE, REWARD), output(ESCROW, WALLET - FEE)]

        refusal(body)
    }

    @Test
    void aClaimThatMintsIsRefused() {
        TransactionBody body = honestClaim()
        body.mint = [new MultiAsset(TOKEN_POLICY, [new Asset("feed", BigInteger.ONE)])]

        assertTrue(refusal(body).contains("mints"))
    }

    @Test
    void aClaimCarryingACertificateIsRefused() {
        TransactionBody body = honestClaim()
        body.certs = [new StakeRegistration()]

        assertTrue(refusal(body).contains("certificates"))
    }

    @Test
    void aClaimThatWithdrawsIsRefused() {
        TransactionBody body = honestClaim()
        body.withdrawals = [new Withdrawal("stake_test1uqt490qlx0s8259e4yk2d9rxnv5qgmkq4nrz6n48tlljhuqx9dxp", BigInteger.ONE)]

        assertTrue(refusal(body).contains("withdraws"))
    }

    @Test
    void aClaimThatDonatesToTheTreasuryIsRefused() {
        TransactionBody body = honestClaim()
        body.donation = BigInteger.ONE

        assertTrue(refusal(body).contains("treasury"))
    }

    @Test
    void anInputWhoseContentsCannotBeSeenIsRefusedRatherThanAssumedHarmless() {
        TransactionBody body = honestClaim()
        body.inputs = [input("aa"), input("bb"), input("cc")]

        assertTrue(refusal(body).contains("Could not see"))
    }

    @Test
    void spendingOneOfOurOutputsThatCarriesTokensIsRefused() {
        Utxo tokenBearing = utxo("bb", OURS, WALLET, [new Amount(TOKEN_POLICY + "66656564", BigInteger.ONE)])

        assertTrue(refusal(honestClaim(), [BOUNTY, tokenBearing]).contains("carries tokens"))
    }

    @Test
    void collateralWithNoReturnRisksTheWholeInputAndIsRefused() {
        TransactionBody body = honestClaim()
        body.collateralReturn = null

        assertTrue(refusal(body).contains("collateral"))
    }

    @Test
    void collateralReturnedToSomeoneElseIsCountedAsAtRisk() {
        TransactionBody body = honestClaim()
        body.collateralReturn = output(PAYEE, WALLET - MAX_COLLATERAL)

        assertTrue(refusal(body).contains("collateral"))
    }

    static final String CLAIM_TX_HASH = "7ded1a34c1a6d131d1498b4940b606821c7601c873a581434955d85f12e570ab"

    static Transaction claimEscrowBuiltOnPreprod() {
        String hex = ClaimGuardTest.classLoader.getResourceAsStream("preprod-claim-6a38e59a.cbor.hex").text.trim()
        return TransactionSubmitter.deserialize(hex)
    }

    static Map<String, Utxo> whatThatClaimSpent() {
        return resolved([
                Utxo.builder().txHash(CLAIM_TX_HASH).outputIndex(0).address(ESCROW)
                        .amount([Amount.lovelace(REWARD)]).build(),
                Utxo.builder().txHash(CLAIM_TX_HASH).outputIndex(1).address(PAYEE)
                        .amount([Amount.lovelace(BigInteger.valueOf(7_158_497_579L))]).build()])
    }

    @Test
    void theClaimEscrowActuallyBuiltOnPreprodIsOneThisGuardWouldSign() {
        ClaimGuard.requireOnlyTheFeeLeavesUs(claimEscrowBuiltOnPreprod(), PAYEE, whatThatClaimSpent(),
                MAX_SPEND, MAX_COLLATERAL)
    }

    @Test
    void thatSameRealClaimWithItsChangeRedirectedIsRefused() {
        Transaction tampered = claimEscrowBuiltOnPreprod()
        tampered.body.outputs.each { TransactionOutput output -> output.address = ESCROW }

        IllegalStateException thrown = assertThrows(IllegalStateException) {
            ClaimGuard.requireOnlyTheFeeLeavesUs(tampered, PAYEE, whatThatClaimSpent(), MAX_SPEND, MAX_COLLATERAL)
        }
        assertTrue(thrown.message.contains("7158497579"), thrown.message)
    }
}

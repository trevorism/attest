package com.trevorism.service

import com.bloxbean.cardano.client.api.model.Utxo
import com.bloxbean.cardano.client.transaction.spec.Transaction
import com.bloxbean.cardano.client.transaction.spec.TransactionBody
import com.bloxbean.cardano.client.transaction.spec.TransactionInput
import com.bloxbean.cardano.client.transaction.spec.TransactionOutput
import groovy.transform.TypeChecked

@TypeChecked
class ClaimGuard {

    static final String NOT_SIGNED = "so this oracle did not sign it"

    static void requireOnlyTheFeeLeavesUs(Transaction claim, String ourAddress, Map<String, Utxo> resolved,
                                         BigInteger maxSpend, BigInteger maxCollateral) {
        TransactionBody body = claim.body
        requireNothingButASpend(body)

        BigInteger spent = lovelaceOf(ours(body.inputs, ourAddress, resolved, "input")) - returnedTo(ourAddress, body)
        if (spent > maxSpend) {
            throw new IllegalStateException("This claim would take ${spent} lovelace from this oracle's wallet, more " +
                    "than the ${maxSpend} it will spend on a fee, ${NOT_SIGNED}")
        }

        BigInteger atRisk = lovelaceOf(ours(body.collateral, ourAddress, resolved, "collateral")) -
                collateralReturnedTo(ourAddress, body)
        if (atRisk > maxCollateral) {
            throw new IllegalStateException("This claim puts ${atRisk} lovelace of this oracle's collateral at risk, " +
                    "more than the ${maxCollateral} it will risk, ${NOT_SIGNED}")
        }
    }

    static String keyOf(String txHash, int index) {
        return "${txHash}#${index}".toString()
    }

    private static void requireNothingButASpend(TransactionBody body) {
        if (body.mint) {
            throw new IllegalStateException("This claim mints or burns tokens, ${NOT_SIGNED}")
        }
        if (body.certs) {
            throw new IllegalStateException("This claim carries certificates, ${NOT_SIGNED}")
        }
        if (body.withdrawals) {
            throw new IllegalStateException("This claim withdraws staking rewards, ${NOT_SIGNED}")
        }
        if (body.votingProcedures != null || body.proposalProcedures) {
            throw new IllegalStateException("This claim votes or proposes in governance, ${NOT_SIGNED}")
        }
        if (body.donation || body.currentTreasuryValue) {
            throw new IllegalStateException("This claim touches the treasury, ${NOT_SIGNED}")
        }
    }

    private static List<Utxo> ours(List<TransactionInput> inputs, String ourAddress, Map<String, Utxo> resolved,
                                   String role) {
        List<Utxo> spent = (inputs ?: []).collect { TransactionInput input ->
            String key = keyOf(input.transactionId, input.index)
            Utxo found = resolved[key]
            if (!found) {
                throw new IllegalStateException("Could not see what the ${role} ${key} holds, so there is no telling " +
                        "what signing would spend, ${NOT_SIGNED}")
            }
            return found
        }
        List<Utxo> mine = spent.findAll { Utxo utxo -> utxo.address == ourAddress }
        Utxo carryingTokens = mine.find { Utxo utxo -> UtxoResolver.carriesTokens(utxo) }
        if (carryingTokens) {
            throw new IllegalStateException("This claim spends ${keyOf(carryingTokens.txHash, carryingTokens.outputIndex)}, " +
                    "which carries tokens this oracle only pays fees in ADA from, ${NOT_SIGNED}")
        }
        return mine
    }

    private static BigInteger lovelaceOf(List<Utxo> utxos) {
        return utxos.inject(BigInteger.ZERO) { BigInteger total, Utxo utxo -> total + UtxoResolver.lovelaceOf(utxo) }
    }

    private static BigInteger returnedTo(String ourAddress, TransactionBody body) {
        return (body.outputs ?: []).findAll { TransactionOutput output -> output.address == ourAddress }
                .inject(BigInteger.ZERO) { BigInteger total, TransactionOutput output -> total + coinOf(output) }
    }

    private static BigInteger collateralReturnedTo(String ourAddress, TransactionBody body) {
        TransactionOutput collateralReturn = body.collateralReturn
        return collateralReturn?.address == ourAddress ? coinOf(collateralReturn) : BigInteger.ZERO
    }

    private static BigInteger coinOf(TransactionOutput output) {
        return output.value?.coin ?: BigInteger.ZERO
    }
}

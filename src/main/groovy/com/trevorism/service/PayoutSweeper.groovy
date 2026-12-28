package com.trevorism.service

import com.bloxbean.cardano.client.api.model.Utxo
import com.bloxbean.cardano.client.common.model.Network
import com.bloxbean.cardano.client.transaction.spec.Transaction
import com.bloxbean.cardano.client.transaction.spec.TransactionInput
import com.trevorism.contract.CardanoNetwork
import com.trevorism.model.AttestationRefresh
import com.trevorism.model.LiveFeed
import com.trevorism.model.OpenBounty
import com.trevorism.model.SubmittedTransaction
import com.trevorism.model.UtxoReference
import groovy.transform.TypeChecked
import jakarta.inject.Singleton

@Singleton
@TypeChecked
class PayoutSweeper {

    private final EscrowClaims claims
    private final PublisherSigner signer
    private final TransactionSubmitter submitter
    private final UtxoResolver resolver
    private final SweepingPolicy policy

    PayoutSweeper(EscrowClaims claims, PublisherSigner signer, TransactionSubmitter submitter, UtxoResolver resolver,
                  SweepingPolicy policy) {
        this.claims = claims
        this.signer = signer
        this.submitter = submitter
        this.resolver = resolver
        this.policy = policy
    }

    boolean sweepsOn(String networkName) {
        return policy.sweeps(networkName)
    }

    void sweep(String networkName, List<OpenBounty> bounties, List<LiveFeed> feeds, String feedPolicyId,
               long nowMillis, BigInteger minLovelace, AttestationRefresh answer) {
        List<OpenBounty> settleable = AttestationDemand.mostValuableFirst(bounties).findAll { OpenBounty bounty ->
            AttestationDemand.claimable(bounty, feedFor(bounty, feeds), feedPolicyId, nowMillis, minLovelace)
        }
        if (!settleable) {
            return
        }
        Network network = CardanoNetwork.resolve(networkName)
        String ours = signer.addressOn(network)
        Deque<Utxo> unspent = new ArrayDeque<>(feePayingOutputs(network, ours))

        for (OpenBounty bounty : settleable) {
            String name = "${bounty.feedName} / ${bounty.subjectHex} at ${bounty.utxo.describe()}"
            if (answer.claimed.size() >= policy.maxClaimsPerRefresh) {
                answer.unclaimed.add(("${name} was not reached; this call claims at most " +
                        "${policy.maxClaimsPerRefresh} bounties, so refresh again").toString())
                continue
            }
            if (unspent.isEmpty()) {
                answer.unclaimed.add(("${name} was not claimed; this call has no unspent output left in this " +
                        "oracle's wallet to pay the fee from, so refresh again").toString())
                continue
            }
            claim(network, networkName, ours, bounty, unspent.poll(), name, answer)
        }
    }

    private void claim(Network network, String networkName, String ours, OpenBounty bounty, Utxo payingWith,
                       String name, AttestationRefresh answer) {
        try {
            String cborHex = claims.prepare(networkName, ours, bounty.utxo,
                    [new UtxoReference(txHash: payingWith.txHash, outputIndex: payingWith.outputIndex)])
            Transaction claim = TransactionSubmitter.deserialize(cborHex)
            ClaimGuard.requireOnlyTheFeeLeavesUs(claim, ours, resolvedInputsOf(network, claim),
                    policy.maxSpendLovelace, policy.maxCollateralLovelace)
            SubmittedTransaction submitted = submitter.submitClaim(networkName, cborHex,
                    signer.witnessFor(cborHex, network))
            if (submitted.accepted) {
                answer.claimed.add(submitted)
            } else {
                answer.unclaimed.add("${name} was refused by the network: ${submitted.message}".toString())
            }
        } catch (Exception e) {
            answer.unclaimed.add("${name} could not be claimed: ${e.message}".toString())
        }
    }

    private Map<String, Utxo> resolvedInputsOf(Network network, Transaction claim) {
        List<TransactionInput> spent = (claim.body.inputs ?: []) + (claim.body.collateral ?: [])
        Map<String, Utxo> resolved = [:]
        spent.each { TransactionInput input ->
            String key = ClaimGuard.keyOf(input.transactionId, input.index)
            if (!resolved.containsKey(key)) {
                resolved[key] = resolver.resolve(network, "claim input",
                        new UtxoReference(txHash: input.transactionId, outputIndex: input.index))
            }
        }
        return resolved
    }

    private List<Utxo> feePayingOutputs(Network network, String ours) {
        return resolver.outputsAt(network, ours)
                .findAll { Utxo utxo ->
                    !UtxoResolver.carriesTokens(utxo) &&
                            UtxoResolver.lovelaceOf(utxo) >= UtxoResolver.FUNDING_TARGET_LOVELACE
                }
                .sort { Utxo utxo -> -UtxoResolver.lovelaceOf(utxo) }
    }

    private static LiveFeed feedFor(OpenBounty bounty, List<LiveFeed> feeds) {
        return feeds.find { LiveFeed feed -> feed.feedName == bounty.feedName }
    }
}

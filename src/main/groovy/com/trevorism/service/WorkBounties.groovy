package com.trevorism.service

import com.trevorism.contract.AttestationPayload
import com.trevorism.model.LiveFeed
import com.trevorism.model.OpenBounty
import com.trevorism.model.SubmittedTransaction
import groovy.transform.TypeChecked
import jakarta.inject.Singleton

@Singleton
@TypeChecked
class WorkBounties {

    private final WorkObserver observer
    private final PlatformPublisher platformPublisher
    private final ClaimReminders claimReminders

    WorkBounties(WorkObserver observer, PlatformPublisher platformPublisher, ClaimReminders claimReminders) {
        this.observer = observer
        this.platformPublisher = platformPublisher
        this.claimReminders = claimReminders
    }

    WorkOutcome serve(OpenBounty bounty, LiveFeed current, String networkName, long nowMillis, BigInteger minLovelace) {
        String name = "${bounty.feedName} / ${bounty.subjectHex}"
        String itemId = WorkObserver.itemIdIn(bounty)
        if (!itemId) {
            return WorkOutcome.declinedBecause("${name} names a work feed, but is not about the item that feed is named for")
        }
        WorkObservation observation
        try {
            observation = observer.observe(itemId, networkName)
        } catch (Exception e) {
            return WorkOutcome.declinedBecause("${name} could not be observed: ${e.message}")
        }
        String reason = AttestationDemand.workDeclineReasonBesidesClaim(bounty, observation, current, nowMillis, minLovelace)
        if (reason) {
            return WorkOutcome.declinedBecause(reason)
        }
        String unclaimed = AttestationDemand.claimDeclineReason(bounty, observation)
        if (unclaimed) {
            claimReminders.remind(itemId, networkName)
            return WorkOutcome.declinedBecause(unclaimed)
        }
        SubmittedTransaction submitted
        try {
            WorkAttestation work = attestationOf(observation, current, networkName)
            submitted = current ? platformPublisher.publishWork(work) : platformPublisher.bootstrapWork(work)
        } catch (Exception e) {
            return WorkOutcome.declinedBecause("${name} would have been paid, but publishing failed: ${e.message}")
        }
        if (!submitted.accepted) {
            return WorkOutcome.declinedBecause("${name} would have been paid, but the network refused the attestation: " +
                    "${submitted.message}")
        }
        return WorkOutcome.publishedBy(submitted)
    }

    static WorkAttestation attestationOf(WorkObservation observation, LiveFeed current, String networkName) {
        VerifiedPayee payee = observation.verdict?.payee
        if (!observation.resolved || !payee) {
            throw new IllegalArgumentException("${observation.ref} has no resolution with a qualifying payout claim " +
                    "to attest to")
        }
        return new WorkAttestation(
                network: networkName,
                payload: new AttestationPayload(feedId: observation.feedId, subjectHex: observation.subjectHex,
                        result: WorkObserver.RESOLVED, observedAt: observation.resolvedAt,
                        nonceHex: ObservationPublisher.freshNonce()),
                payee: payee,
                evidence: [contribution: observation.resolution.contribution.url, claim: payee.commentUrl],
                oracleUtxo: current?.utxo)
    }
}

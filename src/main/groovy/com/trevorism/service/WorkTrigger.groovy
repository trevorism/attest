package com.trevorism.service

import com.trevorism.model.AttestationRefresh
import com.trevorism.model.OpenBounty
import com.trevorism.model.WorkResolvedEvent
import groovy.transform.TypeChecked
import jakarta.inject.Singleton

import java.util.regex.Pattern

@Singleton
@TypeChecked
class WorkTrigger {

    private static final Pattern ITEM_ID = ~/^[1-9][0-9]{0,18}$/

    private final BountyBoard board
    private final AttestationRefresher refresher

    WorkTrigger(BountyBoard board, AttestationRefresher refresher) {
        this.board = board
        this.refresher = refresher
    }

    AttestationRefresh check(String networkName, String itemId) {
        if (!(itemId ==~ ITEM_ID)) {
            throw new IllegalArgumentException("'${itemId}' is not a docket item id")
        }
        return refresher.refresh(networkName, [WorkObserver.FEED_PREFIX + itemId] as Set<String>)
    }

    AttestationRefresh resolved(String networkName, WorkResolvedEvent event) {
        Set<String> feeds = (event?.itemIds ?: []).findAll { String itemId -> itemId ==~ ITEM_ID }
                .collect { String itemId -> WorkObserver.FEED_PREFIX + itemId } as Set<String>
        if (!feeds) {
            return costsNothing(networkName, "The event names no work item, so it costs nothing")
        }
        boolean waitedOn = board.openOn(networkName).any { OpenBounty bounty ->
            bounty.feedName in feeds && !bounty.expired
        }
        if (!waitedOn) {
            return costsNothing(networkName, "No open bounty is waiting on ${feeds.sort().join(', ')}, so this " +
                    "costs nothing")
        }
        return refresher.refresh(networkName, feeds)
    }

    private static AttestationRefresh costsNothing(String networkName, String why) {
        return new AttestationRefresh(network: networkName, considered: 0, declined: [why])
    }
}

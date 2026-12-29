package com.trevorism.service

import com.trevorism.model.AttestationRefresh
import com.trevorism.model.OpenBounty
import com.trevorism.model.WorkResolvedEvent
import org.junit.jupiter.api.Test

import static org.junit.jupiter.api.Assertions.assertEquals
import static org.junit.jupiter.api.Assertions.assertThrows
import static org.junit.jupiter.api.Assertions.assertTrue

class WorkTriggerTest {

    static class ScopedRefresher extends AttestationRefresher {
        List<List> refreshed = []

        ScopedRefresher() {
            super(null, null, null, null, null, null, null, null)
        }

        @Override
        AttestationRefresh refresh(String networkName, Set<String> onlyFeeds) {
            refreshed << [networkName, onlyFeeds]
            return new AttestationRefresh(network: networkName, considered: onlyFeeds?.size() ?: 0)
        }
    }

    static class ListedBounties extends BountyBoard {
        List<OpenBounty> open

        ListedBounties(List<OpenBounty> open) {
            super(null, "https://escrow.invalid")
            this.open = open
        }

        @Override
        List<OpenBounty> openOn(String networkName) {
            return open
        }
    }

    ScopedRefresher refresher = new ScopedRefresher()

    WorkTrigger triggerWith(OpenBounty... open) {
        return new WorkTrigger(new ListedBounties(open.toList()), refresher)
    }

    static OpenBounty waitingOn(String feedName, boolean expired = false) {
        return new OpenBounty(feedName: feedName, expired: expired)
    }

    @Test
    void checkingAnItemRefreshesOnlyThatItemsFeed() {
        AttestationRefresh answer = triggerWith().check("preprod", "917267905328938830")

        assertEquals([["preprod", ["work:917267905328938830"] as Set]], refresher.refreshed)
        assertEquals(1, answer.considered)
    }

    @Test
    void checkingSomethingThatIsNotAnItemIdIsRefused() {
        ["abc", "0", "", null, "1; drop"].each { String id ->
            assertThrows(IllegalArgumentException, { triggerWith().check("preprod", id) }, String.valueOf(id))
        }
        assertTrue(refresher.refreshed.isEmpty())
    }

    @Test
    void anEventAboutItemsABountyWaitsOnRefreshesExactlyThoseFeeds() {
        WorkTrigger trigger = triggerWith(waitingOn("work:2"), waitingOn("testsuite:attest:cucumber"))

        trigger.resolved("preprod", new WorkResolvedEvent(tracker: "github:trevorism/attest", itemIds: ["1", "2"]))

        assertEquals([["preprod", ["work:1", "work:2"] as Set]], refresher.refreshed)
    }

    @Test
    void anEventNoOpenBountyWaitsOnCostsNothing() {
        AttestationRefresh answer = triggerWith(waitingOn("work:2", true), waitingOn("work:3"))
                .resolved("preprod", new WorkResolvedEvent(itemIds: ["1", "2"]))

        assertTrue(refresher.refreshed.isEmpty())
        assertTrue(answer.declined[0].contains("No open bounty is waiting on work:1, work:2"), answer.declined[0])
    }

    @Test
    void anEventThatNamesNoUsableItemIsAcknowledgedSoPubSubDoesNotRetryIt() {
        AttestationRefresh answer = triggerWith(waitingOn("work:1")).resolved("preprod",
                new WorkResolvedEvent(itemIds: ["../1", "abc", ""]))

        assertTrue(refresher.refreshed.isEmpty())
        assertTrue(answer.declined[0].contains("names no work item"), answer.declined[0])
        assertTrue(triggerWith().resolved("preprod", null).declined[0].contains("names no work item"))
    }
}

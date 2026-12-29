package com.trevorism.service

import com.trevorism.model.OpenBounty
import com.trevorism.model.WorkContribution
import com.trevorism.model.WorkResolution
import org.junit.jupiter.api.Test

import static org.junit.jupiter.api.Assertions.assertEquals
import static org.junit.jupiter.api.Assertions.assertFalse
import static org.junit.jupiter.api.Assertions.assertNull
import static org.junit.jupiter.api.Assertions.assertThrows
import static org.junit.jupiter.api.Assertions.assertTrue

class WorkObserverTest {

    static final String ITEM = "917267905328938830"

    static class StubDocket extends DocketClient {
        WorkResolution answer

        StubDocket(WorkResolution answer) {
            super(null, "https://docket.invalid")
            this.answer = answer
        }

        @Override
        WorkResolution resolutionOf(String itemId) {
            return answer
        }
    }

    static WorkResolution resolution(Map overrides = [:]) {
        WorkResolution answer = new WorkResolution(itemId: ITEM, ref: "github:trevorism/attest#42", resolved: true,
                resolvedAt: 1798349975000L, contribution: new WorkContribution(ref: "github:trevorism/attest/pull/57",
                url: "https://github.com/trevorism/attest/pull/57", accepted: true, author: "github:583231"))
        overrides.each { Object field, Object value -> answer[(String) field] = value }
        return answer
    }

    static WorkObserver observing(WorkResolution answer) {
        return new WorkObserver(new StubDocket(answer), new PayoutClaimVerifier())
    }

    static OpenBounty bountyOn(String feedName, String subjectHex) {
        return new OpenBounty(feedName: feedName, subjectHex: subjectHex)
    }

    @Test
    void theItemIdIsReadFromAWorkFeedWhoseSubjectIsThatItem() {
        assertEquals(ITEM, WorkObserver.itemIdIn(bountyOn("work:${ITEM}", WorkObserver.subjectHexOf(ITEM))))
        assertEquals("3931373236373930353332383933383833", WorkObserver.subjectHexOf(ITEM).substring(0, 34))
    }

    @Test
    void aBountyWhoseSubjectIsAnotherItemIsNotAboutItsFeed() {
        assertNull(WorkObserver.itemIdIn(bountyOn("work:${ITEM}", WorkObserver.subjectHexOf("12345"))))
    }

    @Test
    void feedsThatAreNotWorkItemsHaveNoItemId() {
        assertNull(WorkObserver.itemIdIn(bountyOn("testsuite:attest:cucumber", WorkObserver.subjectHexOf(ITEM))))
        assertNull(WorkObserver.itemIdIn(bountyOn("work:0123", WorkObserver.subjectHexOf("0123"))))
        assertNull(WorkObserver.itemIdIn(bountyOn("work:abc", WorkObserver.subjectHexOf("abc"))))
        assertNull(WorkObserver.itemIdIn(bountyOn("work:", "")))
        assertNull(WorkObserver.itemIdIn(bountyOn(null, null)))
    }

    @Test
    void aResolvedItemIsObservedOnItsOwnFeedWithAVerdictOnItsClaims() {
        WorkObservation observation = observing(resolution()).observe(ITEM, "preprod")

        assertEquals("work:${ITEM}".toString(), observation.feedId)
        assertEquals(WorkObserver.subjectHexOf(ITEM), observation.subjectHex)
        assertTrue(observation.resolved)
        assertEquals(1798349975000L, observation.resolvedAt)
        assertFalse(observation.verdict.claimed)
        assertTrue(observation.verdict.summary.contains("nobody has posted"), observation.verdict.summary)
    }

    @Test
    void anUnresolvedItemIsNotAskedAboutClaims() {
        WorkObservation observation = observing(resolution(resolved: false, resolvedAt: null,
                unresolvedBecause: "the issue is still open")).observe(ITEM, "preprod")

        assertFalse(observation.resolved)
        assertNull(observation.verdict)
    }

    @Test
    void anItemDocketDoesNotKnowIsObservedAsOffTheDocket() {
        WorkObservation observation = observing(null).observe(ITEM, "preprod")

        assertFalse(observation.onDocket)
        assertFalse(observation.resolved)
        assertEquals("work item ${ITEM}".toString(), observation.ref)
    }

    @Test
    void anAnswerAboutAnotherItemIsNeverAttested() {
        IllegalStateException thrown = assertThrows(IllegalStateException) {
            observing(resolution(itemId: "12345")).observe(ITEM, "preprod")
        }
        assertTrue(thrown.message.contains("answered about 12345"), thrown.message)
    }
}

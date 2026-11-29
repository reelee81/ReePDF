package hu.reelee81.reepdf.core

import hu.reelee81.reepdf.core.WorkspacePresence.Files
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WorkspacePresenceTest {
    private fun assertAnswers(nup: Boolean, parts: Boolean, presence: WorkspacePresence) {
        assertEquals(nup, presence.nup)
        assertEquals(parts, presence.parts)
    }

    @Test
    fun anUnknownWorkspaceAnswersNoForBothFiles() {
        val presence = WorkspacePresence()

        assertFalse(presence.known)
        assertAnswers(nup = false, parts = false, presence)
    }

    @Test
    fun aReadTakenNowIsKept() {
        val presence = WorkspacePresence()

        assertTrue(presence.update(presence.mark(), Files(nup = true, parts = false)))

        assertTrue(presence.known)
        assertAnswers(nup = true, parts = false, presence)
    }

    @Test
    fun theTwoFilesAreKeptApart() {
        val presence = WorkspacePresence()

        presence.update(presence.mark(), Files(nup = false, parts = true))

        assertAnswers(nup = false, parts = true, presence)
    }

    @Test
    fun aClearAnswersNoAtOnce() {
        val presence = WorkspacePresence()
        presence.update(presence.mark(), Files.BOTH)

        presence.cleared()

        assertTrue(presence.known)
        assertAnswers(nup = false, parts = false, presence)
    }

    @Test
    fun aReadStartedBeforeAClearIsDropped() {
        val presence = WorkspacePresence()
        val read = presence.mark()

        presence.cleared()

        assertFalse(presence.update(read, Files.BOTH))
        assertAnswers(nup = false, parts = false, presence)
    }

    @Test
    fun aReadStartedBeforeAnOperationIsDropped() {
        val presence = WorkspacePresence()
        val read = presence.mark()

        presence.operationStarted()

        assertFalse(presence.update(read, Files.BOTH))
        assertFalse(presence.known)
    }

    @Test
    fun anOperationEndIsKeptWhenNothingHappenedSinceItsStart() {
        val presence = WorkspacePresence()
        presence.cleared()
        val operation = presence.operationStarted()

        assertTrue(presence.update(operation, Files.BOTH))

        assertAnswers(nup = true, parts = true, presence)
    }

    @Test
    fun anOperationKeepsTheEarlierAnswerUntilItEnds() {
        val presence = WorkspacePresence()
        presence.update(presence.mark(), Files.BOTH)

        presence.operationStarted()

        assertAnswers(nup = true, parts = true, presence)
    }

    @Test
    fun aClearDuringAnOperationDropsItsEnd() {
        val presence = WorkspacePresence()
        val operation = presence.operationStarted()

        presence.cleared()

        assertFalse(presence.update(operation, Files.BOTH))
        assertAnswers(nup = false, parts = false, presence)
    }

    @Test
    fun aLaterOperationDropsTheEndOfAnEarlierOne() {
        val presence = WorkspacePresence()
        val first = presence.operationStarted()
        val second = presence.operationStarted()

        assertFalse(presence.update(first, Files.BOTH))
        assertTrue(presence.update(second, Files.NONE))

        assertAnswers(nup = false, parts = false, presence)
    }

    @Test
    fun aReadTakenAfterAnOperationEndIsKept() {
        val presence = WorkspacePresence()
        val operation = presence.operationStarted()
        presence.update(operation, Files.BOTH)

        assertTrue(presence.update(presence.mark(), Files(nup = true, parts = false)))

        assertAnswers(nup = true, parts = false, presence)
    }

    @Test
    fun aMarkStaysCurrentOnlyUntilTheNextClearOrOperationStart() {
        val presence = WorkspacePresence()
        val beforeOperation = presence.mark()
        assertTrue(presence.isCurrent(beforeOperation))

        presence.operationStarted()
        assertFalse(presence.isCurrent(beforeOperation))

        val beforeClear = presence.mark()
        presence.update(presence.mark(), Files.BOTH)
        assertTrue(presence.isCurrent(beforeClear))

        presence.cleared()
        assertFalse(presence.isCurrent(beforeClear))
    }

    @Test
    fun aConfirmationTeachesAnUnknownWorkspace() {
        val presence = WorkspacePresence()

        assertTrue(presence.confirm(presence.mark(), Files(nup = true, parts = false)))

        assertTrue(presence.known)
        assertAnswers(nup = true, parts = false, presence)
    }

    @Test
    fun aConfirmationOnlyTakesAwayFromAKnownWorkspace() {
        val presence = WorkspacePresence()
        presence.update(presence.mark(), Files.BOTH)

        presence.confirm(presence.mark(), Files(nup = false, parts = true))
        assertAnswers(nup = false, parts = true, presence)

        presence.confirm(presence.mark(), Files.BOTH)
        assertAnswers(nup = false, parts = true, presence)
    }

    @Test
    fun aConfirmationNeverBringsBackAClearedWorkspace() {
        val presence = WorkspacePresence()
        presence.cleared()

        assertTrue(presence.confirm(presence.mark(), Files.BOTH))

        assertAnswers(nup = false, parts = false, presence)
    }

    @Test
    fun aConfirmationStartedBeforeAnOperationIsDropped() {
        val presence = WorkspacePresence()
        presence.update(presence.mark(), Files.BOTH)
        val read = presence.mark()

        val operation = presence.operationStarted()
        assertFalse(presence.confirm(read, Files.NONE))
        presence.update(operation, Files.BOTH)

        assertAnswers(nup = true, parts = true, presence)
    }

    @Test
    fun operationEndsStartedBeforeAClearOnAnotherThreadAreAllDropped() {
        val presence = WorkspacePresence()
        val started = CountDownLatch(THREADS)
        val clearedNow = CountDownLatch(1)
        val kept = AtomicInteger()

        val workers = (1..THREADS).map {
            thread {
                val operation = presence.operationStarted()
                started.countDown()
                clearedNow.await()
                if (presence.update(operation, Files.BOTH)) kept.incrementAndGet()
            }
        }
        started.await()
        presence.cleared()
        clearedNow.countDown()
        workers.forEach { it.join() }

        assertEquals(0, kept.get())
        assertAnswers(nup = false, parts = false, presence)
    }

    private companion object {
        const val THREADS = 16
    }
}

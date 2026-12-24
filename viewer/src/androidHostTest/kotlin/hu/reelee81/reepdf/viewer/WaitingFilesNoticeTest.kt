package hu.reelee81.reepdf.viewer

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WaitingFilesNoticeTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    private val waiting = MutableStateFlow(0)
    private var settled by mutableStateOf(true)
    private var unsaved = false
    private var left = 0
    private val notice = WaitingFilesNotice({ settled }, { unsaved })

    @After
    fun tearDown() {
        scope.cancel()
    }

    private fun follow() {
        scope.launch { notice.follow(waiting) { left++ } }
    }

    private fun settle() {
        settled = true
        Snapshot.sendApplyNotifications()
    }

    private fun assertDecided(left: Int, tells: Boolean) {
        assertEquals(left, this.left)
        assertEquals(tells, notice.isDue)
    }

    @Test
    fun aScreenWithoutUnsavedChangesLeavesOnce() {
        follow()
        assertDecided(left = 0, tells = false)

        waiting.value = 1
        assertDecided(left = 1, tells = false)

        waiting.value = 2
        assertDecided(left = 1, tells = false)
    }

    @Test
    fun aScreenWithUnsavedChangesStaysAndTellsAtEveryArrival() {
        unsaved = true
        follow()

        waiting.value = 1
        assertDecided(left = 0, tells = true)
        notice.shown()
        assertFalse(notice.isDue)

        waiting.value = 2
        assertDecided(left = 0, tells = true)
        notice.shown()

        unsaved = false
        waiting.value = 3
        assertDecided(left = 1, tells = false)
    }

    @Test
    fun savingAfterTheMessageDoesNotCloseTheScreen() {
        unsaved = true
        follow()
        waiting.value = 1
        notice.shown()

        unsaved = false
        Snapshot.sendApplyNotifications()

        assertDecided(left = 0, tells = false)
    }

    @Test
    fun aFileTakenMeanwhileTellsNothingAndTheNextOneDoes() {
        unsaved = true
        waiting.value = 2
        follow()
        notice.shown()

        waiting.value = 1
        assertDecided(left = 0, tells = false)
        waiting.value = 2
        assertDecided(left = 0, tells = true)
    }

    @Test
    fun aFileThatWaitedBeforeTheScreenOpenedIsDecidedToo() {
        waiting.value = 1

        follow()

        assertDecided(left = 1, tells = false)
    }

    @Test
    fun duringASaveOrARestoreItDecidesOnlyAfterwards() {
        settled = false
        unsaved = true
        follow()
        waiting.value = 1
        assertDecided(left = 0, tells = false)

        unsaved = false
        settle()

        assertDecided(left = 1, tells = false)
    }

    @Test
    fun severalArrivalsDuringAFailedSaveAreToldOnce() {
        settled = false
        unsaved = true
        follow()
        waiting.value = 1
        waiting.value = 2
        settle()
        assertTrue(notice.isDue)

        notice.shown()

        assertDecided(left = 0, tells = false)
    }
}

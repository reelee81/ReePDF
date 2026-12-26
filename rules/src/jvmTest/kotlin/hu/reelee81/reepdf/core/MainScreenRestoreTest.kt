package hu.reelee81.reepdf.core

import hu.reelee81.reepdf.core.MainScreenRestore.Plan
import hu.reelee81.reepdf.core.MainScreenRestore.WorkspaceCheck
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MainScreenRestoreTest {
    private val recreated = saved(MainScreenSaved.Spot(12, -240, 291), selected = setOf(1, 3))

    @Test
    fun aFreshStartReloadsWithoutSpotSelectionOrLock() {
        assertPlan(Plan.Reload(null, 0, null, null, recreated = false), MainScreenRestore.plan(null, operationPending = false))
    }

    @Test
    fun aFreshStartDuringAnOperationWaitsForItWithoutSpot() {
        assertPlan(Plan.AwaitOperation(null, 0, null, null), MainScreenRestore.plan(null, operationPending = true))
    }

    @Test
    fun aRecreatedScreenReloadsAtItsSavedSpotWithItsSelectionBehindTheLock() {
        assertPlan(Plan.Reload(12, -240, setOf(1, 3), 291, recreated = true), MainScreenRestore.plan(recreated, operationPending = false))
    }

    @Test
    fun aRecreatedScreenDuringAnOperationKeepsItsSavedSpotForTheEnd() {
        assertPlan(Plan.AwaitOperation(12, -240, setOf(1, 3), 291), MainScreenRestore.plan(recreated, operationPending = true))
    }

    @Test
    fun aRecreatedEmptyScreenStillReloadsBehindTheLock() {
        val empty = saved(MainScreenSaved.Spot(MainScreenSaved.NO_POSITION, 0, 0))
        assertPlan(Plan.Reload(null, 0, null, 0, recreated = true), MainScreenRestore.plan(empty, operationPending = false))
        assertPlan(Plan.AwaitOperation(null, 0, null, 0), MainScreenRestore.plan(empty, operationPending = true))
    }

    @Test
    fun aRecordReadFromAnEmptyStateCountsAsRecreatedWithoutSpot() {
        val read = MainScreenSaved.read(MapReader(emptyMap()))
        assertPlan(Plan.Reload(null, 0, null, null, recreated = true), MainScreenRestore.plan(read, operationPending = false))
    }

    @Test
    fun anEmptySelectionAndANegativeScrollCountAsNotSaved() {
        assertPlan(
            Plan.Reload(7, 4, null, null, recreated = true),
            MainScreenRestore.plan(saved(MainScreenSaved.Spot(7, 4, -1), selected = emptySet()), operationPending = false)
        )
    }

    @Test
    fun theWorkspaceIsCheckedOnlyOnALiveScreenWithPages() {
        assertCheck(WorkspaceCheck.SKIP, MainScreenRestore.workspaceCheck(ending = true, pages = 4, takesIncoming = true, rebuilding = false))
        assertCheck(WorkspaceCheck.SKIP, MainScreenRestore.workspaceCheck(ending = false, pages = 0, takesIncoming = false, rebuilding = true))
        assertCheck(WorkspaceCheck.READ, MainScreenRestore.workspaceCheck(ending = false, pages = 4, takesIncoming = true, rebuilding = false))
    }

    @Test
    fun aBusyOrRebuildingScreenChecksTheWorkspaceLater() {
        assertCheck(WorkspaceCheck.RETRY, MainScreenRestore.workspaceCheck(ending = false, pages = 4, takesIncoming = false, rebuilding = false))
        assertCheck(WorkspaceCheck.RETRY, MainScreenRestore.workspaceCheck(ending = false, pages = 1, takesIncoming = true, rebuilding = true))
    }

    @Test
    fun theWorkspaceCountsAsMissingOnlyWhenACurrentReadLacksAFile() {
        assertFalse(MainScreenRestore.workspaceMissing(nup = true, parts = true, current = true))
        assertTrue(MainScreenRestore.workspaceMissing(nup = false, parts = true, current = true))
        assertTrue(MainScreenRestore.workspaceMissing(nup = true, parts = false, current = true))
        assertFalse(MainScreenRestore.workspaceMissing(nup = false, parts = false, current = false))
    }

    @Test
    fun aResultAppliesOnlyAfterTheStartupOnAFreeScreen() {
        assertTrue(MainScreenRestore.resultApplies(startupDone = true, free = true))
        assertFalse(MainScreenRestore.resultApplies(startupDone = true, free = false))
        assertFalse(MainScreenRestore.resultApplies(startupDone = false, free = true))
    }

    private fun assertPlan(expected: Plan, actual: Plan) = assertEquals(expected, actual)

    private fun assertCheck(expected: WorkspaceCheck, actual: WorkspaceCheck) = assertEquals(expected, actual)

    private fun saved(spot: MainScreenSaved.Spot?, selected: Set<Int>? = null) = MainScreenSaved(
        spot = spot,
        selection = selected?.let { indices -> PageSelection.of(64, indices.toList()).toLongArray() },
        built = null,
        savePath = null,
        saveName = null,
        placer = null,
        crop = null,
        viewerResult = null,
        fields = null,
        away = false,
        awaySeen = false
    )
}

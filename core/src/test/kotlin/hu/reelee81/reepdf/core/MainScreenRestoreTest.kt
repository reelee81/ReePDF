package hu.reelee81.reepdf.core

import hu.reelee81.reepdf.core.MainScreenRestore.Plan
import hu.reelee81.reepdf.core.MainScreenRestore.Saved
import org.junit.Assert.assertEquals
import org.junit.Test

class MainScreenRestoreTest {
    private val recreated = Saved(
        firstVisible = 12,
        firstOffset = -240,
        selected = setOf(1, 3),
        hasPageArrays = true,
        rootScroll = 291,
        lockUntilReload = true
    )

    @Test
    fun aFreshStartReloadsWithoutSpotSelectionOrLock() {
        assertPlan(
            Plan.Reload(null, 0, null, restorePrevious = true, lockUntilReload = false, rootScroll = null),
            MainScreenRestore.plan(null, operationPending = false)
        )
    }

    @Test
    fun aFreshStartDuringAnOperationWaitsForItWithoutSpot() {
        assertPlan(Plan.AwaitOperation(null, 0, null, null), MainScreenRestore.plan(null, operationPending = true))
    }

    @Test
    fun aRecreatedScreenReloadsAtItsSavedSpotWithItsSelectionBehindTheLock() {
        assertPlan(
            Plan.Reload(12, -240, setOf(1, 3), restorePrevious = false, lockUntilReload = true, rootScroll = 291),
            MainScreenRestore.plan(recreated, operationPending = false)
        )
    }

    @Test
    fun aRecreatedScreenDuringAnOperationKeepsItsSavedSpotForTheEnd() {
        assertPlan(
            Plan.AwaitOperation(12, -240, setOf(1, 3), 291),
            MainScreenRestore.plan(recreated, operationPending = true)
        )
    }

    @Test
    fun anyOneSavedPartRestoresTheSavedSpot() {
        val parts = listOf(
            saved(firstVisible = 5, firstOffset = -10),
            saved(selected = setOf(2)),
            saved(hasPageArrays = true),
            saved(rootScroll = 0)
        )
        val expected = listOf(
            Plan.Reload(5, -10, null, restorePrevious = false, lockUntilReload = true, rootScroll = null),
            Plan.Reload(null, 0, setOf(2), restorePrevious = false, lockUntilReload = true, rootScroll = null),
            Plan.Reload(null, 0, null, restorePrevious = false, lockUntilReload = true, rootScroll = null),
            Plan.Reload(null, 0, null, restorePrevious = false, lockUntilReload = true, rootScroll = 0)
        )
        assertEquals(expected, parts.map { MainScreenRestore.plan(it, operationPending = false) })
    }

    @Test
    fun nothingSavedReloadsLikeAFreshStartButKeepsTheLock() {
        assertPlan(
            Plan.Reload(null, 0, null, restorePrevious = true, lockUntilReload = true, rootScroll = null),
            MainScreenRestore.plan(saved(firstOffset = -30), operationPending = false)
        )
        assertPlan(
            Plan.Reload(null, 0, null, restorePrevious = true, lockUntilReload = false, rootScroll = null),
            MainScreenRestore.plan(saved(lockUntilReload = false), operationPending = false)
        )
    }

    @Test
    fun nothingSavedDuringAnOperationWaitsWithoutSpot() {
        assertPlan(Plan.AwaitOperation(null, 0, null, null), MainScreenRestore.plan(saved(firstOffset = -30), operationPending = true))
    }

    @Test
    fun anEmptySelectionAndANegativeScrollCountAsNotSaved() {
        assertPlan(
            Plan.Reload(null, 0, null, restorePrevious = true, lockUntilReload = true, rootScroll = null),
            MainScreenRestore.plan(saved(selected = emptySet(), rootScroll = -1), operationPending = false)
        )
        assertPlan(
            Plan.Reload(7, 4, null, restorePrevious = false, lockUntilReload = true, rootScroll = null),
            MainScreenRestore.plan(saved(firstVisible = 7, firstOffset = 4, selected = emptySet(), rootScroll = -1), operationPending = false)
        )
    }

    @Test
    fun theLockIsLeftToTheReloadOnly() {
        assertPlan(
            Plan.Reload(12, -240, setOf(1, 3), restorePrevious = false, lockUntilReload = false, rootScroll = 291),
            MainScreenRestore.plan(saved(12, -240, setOf(1, 3), true, 291, lockUntilReload = false), operationPending = false)
        )
    }

    private fun assertPlan(expected: Plan, actual: Plan) = assertEquals(expected, actual)

    private fun saved(
        firstVisible: Int? = null,
        firstOffset: Int = 0,
        selected: Set<Int>? = null,
        hasPageArrays: Boolean = false,
        rootScroll: Int? = null,
        lockUntilReload: Boolean = true
    ) = Saved(firstVisible, firstOffset, selected, hasPageArrays, rootScroll, lockUntilReload)
}

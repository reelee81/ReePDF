package hu.reelee81.reepdf.core

object MainScreenRestore {
    class Saved(
        val firstVisible: Int?,
        val firstOffset: Int,
        val selected: Set<Int>?,
        val hasPageArrays: Boolean,
        val rootScroll: Int?,
        val lockUntilReload: Boolean
    )

    sealed interface Plan {
        val rootScroll: Int?

        data class AwaitOperation(
            val firstVisible: Int?,
            val firstOffset: Int,
            val selected: Set<Int>?,
            override val rootScroll: Int?
        ) : Plan

        data class Reload(
            val firstVisible: Int?,
            val firstOffset: Int,
            val selected: Set<Int>?,
            val restorePrevious: Boolean,
            val lockUntilReload: Boolean,
            override val rootScroll: Int?
        ) : Plan
    }

    fun plan(saved: Saved?, operationPending: Boolean): Plan {
        val selected = saved?.selected?.takeIf { it.isNotEmpty() }
        val rootScroll = saved?.rootScroll?.takeIf { it >= 0 }
        if (saved == null || (saved.firstVisible == null && selected == null && !saved.hasPageArrays && rootScroll == null)) {
            return if (operationPending) Plan.AwaitOperation(null, 0, null, null)
            else Plan.Reload(null, 0, null, restorePrevious = true, lockUntilReload = saved?.lockUntilReload == true, rootScroll = null)
        }
        return if (operationPending) Plan.AwaitOperation(saved.firstVisible, saved.firstOffset, selected, rootScroll)
        else Plan.Reload(saved.firstVisible, saved.firstOffset, selected, restorePrevious = false, lockUntilReload = saved.lockUntilReload, rootScroll = rootScroll)
    }
}

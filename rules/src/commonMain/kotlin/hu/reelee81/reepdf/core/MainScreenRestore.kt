package hu.reelee81.reepdf.core

object MainScreenRestore {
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
            override val rootScroll: Int?,
            val recreated: Boolean
        ) : Plan
    }

    enum class WorkspaceCheck { SKIP, RETRY, READ }

    fun plan(saved: MainScreenSaved?, operationPending: Boolean): Plan {
        val spot = saved?.spot
        val first = spot?.first?.takeIf { it != MainScreenSaved.NO_POSITION }
        val offset = spot?.offset ?: 0
        val selected = saved?.selected
        val rootScroll = spot?.rootScroll?.takeIf { it >= 0 }
        return if (operationPending) Plan.AwaitOperation(first, offset, selected, rootScroll)
        else Plan.Reload(first, offset, selected, rootScroll, recreated = saved != null)
    }

    fun workspaceCheck(ending: Boolean, pages: Int, takesIncoming: Boolean, rebuilding: Boolean): WorkspaceCheck = when {
        ending || pages == 0 -> WorkspaceCheck.SKIP
        !takesIncoming || rebuilding -> WorkspaceCheck.RETRY
        else -> WorkspaceCheck.READ
    }

    fun workspaceMissing(nup: Boolean, parts: Boolean, current: Boolean): Boolean = !(nup && parts) && current

    fun resultApplies(startupDone: Boolean, free: Boolean): Boolean = startupDone && free
}

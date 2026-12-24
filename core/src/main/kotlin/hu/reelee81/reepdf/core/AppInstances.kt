package hu.reelee81.reepdf.core

class AppInstances(val waiting: WaitingFiles) {
    interface Window {
        val isClosing: Boolean

        fun seesEarlier(): Boolean
    }

    private var owner: Window? = null

    private val open: Window?
        get() = owner?.takeUnless { it.isClosing }

    val hasOpen: Boolean
        get() = open != null

    fun begin(window: Window, restored: Boolean): Boolean {
        if (open != null || (!restored && window.seesEarlier())) return false
        if (owner != null) waiting.clear()
        owner = window
        waiting.begin(fresh = !restored)
        return true
    }

    fun end(window: Window): Boolean {
        if (owner !== window) return false
        owner = null
        if (window.isClosing) waiting.clear()
        return true
    }

    fun receive(files: SharedFiles) = waiting.add(files, forOpen = open != null)

    fun take(window: Window): SharedFiles? = if (open === window) waiting.take() else null
}

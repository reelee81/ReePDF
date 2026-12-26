package hu.reelee81.reepdf.viewer

class MainAway internal constructor(private val isCovered: () -> Boolean) {
    private var answersDue = 0

    var isOpen = false
        private set

    internal var isSeen = false
        private set

    fun open(start: () -> Unit): Boolean {
        if (isOpen) return false
        isOpen = true
        answersDue++
        var started = false
        try {
            start()
            started = true
        } finally {
            if (!started) {
                isOpen = false
                answersDue--
            }
        }
        isSeen = isCovered()
        return true
    }

    fun answered() {
        if (answersDue > 0) answersDue--
        if (answersDue == 0 || isGone()) isOpen = false
    }

    internal fun returned() {
        if (isOpen && isGone()) isOpen = false
    }

    internal fun restore(open: Boolean, seen: Boolean) {
        isOpen = open
        isSeen = seen
        answersDue = if (open) 1 else 0
    }

    private fun isGone(): Boolean = isSeen && !isCovered()
}

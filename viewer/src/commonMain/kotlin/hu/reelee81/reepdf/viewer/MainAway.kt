package hu.reelee81.reepdf.viewer

class MainAway internal constructor(private val isCovered: () -> Boolean) {
    private var answersDue = 0
    private var afterReturn: (() -> Unit)? = null

    var isOpen = false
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
        return true
    }

    fun answered() {
        if (answersDue > 0) answersDue--
        if (answersDue == 0 || !isCovered()) isOpen = false
    }

    fun afterReturn(block: () -> Unit) {
        afterReturn = block
    }

    internal fun returned() {
        val next = afterReturn
        if ((!isOpen && next == null) || isCovered()) return
        isOpen = false
        afterReturn = null
        next?.invoke()
    }

    internal fun restore(open: Boolean) {
        isOpen = open
        answersDue = if (open) 1 else 0
    }
}

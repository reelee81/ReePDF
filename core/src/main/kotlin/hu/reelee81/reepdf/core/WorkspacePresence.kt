package hu.reelee81.reepdf.core

class WorkspacePresence {
    data class Files(val nup: Boolean, val parts: Boolean) {
        companion object {
            val NONE = Files(nup = false, parts = false)
            val BOTH = Files(nup = true, parts = true)
        }
    }

    class Mark internal constructor(internal val epoch: Long)

    private val lock = Any()
    private var epoch = 0L
    private var files: Files? = null

    val known: Boolean
        get() = synchronized(lock) { files != null }

    val nup: Boolean
        get() = synchronized(lock) { files?.nup == true }

    val parts: Boolean
        get() = synchronized(lock) { files?.parts == true }

    fun cleared() {
        synchronized(lock) {
            epoch++
            files = Files.NONE
        }
    }

    fun operationStarted(): Mark = synchronized(lock) { Mark(++epoch) }

    fun mark(): Mark = synchronized(lock) { Mark(epoch) }

    fun isCurrent(mark: Mark): Boolean = synchronized(lock) { mark.epoch == epoch }

    fun update(mark: Mark, found: Files): Boolean = synchronized(lock) {
        (mark.epoch == epoch).also { if (it) files = found }
    }

    fun confirm(mark: Mark, found: Files): Boolean = synchronized(lock) {
        (mark.epoch == epoch).also { current ->
            if (current) files = files?.let { Files(it.nup && found.nup, it.parts && found.parts) } ?: found
        }
    }
}

package hu.reelee81.reepdf

import android.content.Context
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull

object ProbeQueue {
    private val LIMIT = 30.seconds

    @Volatile
    private var gate: CompletableDeferred<Unit>? = null

    @Volatile
    var held = false
        private set

    fun hold(context: Context): String {
        if (gate != null) return "error=held"
        val opened = CompletableDeferred<Unit>()
        gate = opened
        val app = context.applicationContext
        PdfOperations.cleaner.clear(dir = { app.cacheDir }, ready = {
            held = true
            try {
                withTimeoutOrNull(LIMIT) { opened.await() }
            } finally {
                held = false
                gate = null
            }
            false
        })
        return "ok=1"
    }

    fun release(): String {
        val opened = gate ?: return "ok=1|was=0"
        opened.complete(Unit)
        return "ok=1|was=1"
    }
}

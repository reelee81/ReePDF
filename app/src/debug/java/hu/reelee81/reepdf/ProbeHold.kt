package hu.reelee81.reepdf

import android.content.Context
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

object ProbeHold {
    private const val LIMIT_SECONDS = 30L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @Volatile
    private var gate: CountDownLatch? = null

    @Volatile
    var held = false
        private set

    fun hold(context: Context): String {
        if (gate != null) return "error=held"
        val latch = CountDownLatch(1)
        gate = latch
        val app = context.applicationContext
        scope.launch {
            try {
                AndroidSettings.of(app).inBackground {
                    held = true
                    latch.await(LIMIT_SECONDS, TimeUnit.SECONDS)
                }
            } finally {
                held = false
                gate = null
            }
        }
        return "ok=1"
    }

    fun release(): String {
        val latch = gate ?: return "ok=1|was=0"
        latch.countDown()
        return "ok=1|was=1"
    }
}

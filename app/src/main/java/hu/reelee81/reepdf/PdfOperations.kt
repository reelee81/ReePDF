package hu.reelee81.reepdf

import android.content.Context
import android.os.SystemClock
import android.util.Log
import hu.reelee81.reepdf.core.PdfOperationKeepAlive
import hu.reelee81.reepdf.core.PdfOperationRequest
import hu.reelee81.reepdf.operations.OperationHost
import hu.reelee81.reepdf.operations.WorkFolder
import java.io.File
import kotlinx.coroutines.Dispatchers

object PdfOperations {
    @Volatile private var instance: OperationHost? = null

    fun of(context: Context): OperationHost {
        val app = context.applicationContext
        return instance ?: synchronized(this) {
            instance ?: OperationHost(
                WorkFolder(File(app.applicationInfo.dataDir, "cache")) { app.cacheDir },
                Dispatchers.Main.immediate,
                ForegroundServiceKeepAlive(app),
                SystemClock::uptimeMillis,
                Log::w
            ).also { instance = it }
        }
    }

    private class ForegroundServiceKeepAlive(private val context: Context) : PdfOperationKeepAlive {
        override fun begin(request: PdfOperationRequest) {
            PdfProcessingForegroundService.startForOperation(context)
        }

        override fun end() {
            PdfProcessingForegroundService.stopForOperation(context)
        }
    }
}

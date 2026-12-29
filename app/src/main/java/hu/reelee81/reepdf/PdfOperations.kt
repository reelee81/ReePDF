package hu.reelee81.reepdf

import android.content.Context
import android.os.SystemClock
import android.os.storage.StorageManager
import android.util.Log
import hu.reelee81.reepdf.core.PdfOperationKeepAlive
import hu.reelee81.reepdf.core.PdfOperationRequest
import hu.reelee81.reepdf.operations.OperationHost
import hu.reelee81.reepdf.operations.WorkFolder
import java.io.File
import java.io.IOException
import kotlinx.coroutines.Dispatchers

object PdfOperations {
    private const val WORK_FOLDER = "work"

    @Volatile private var instance: OperationHost? = null

    fun of(context: Context): OperationHost {
        val app = context.applicationContext
        return instance ?: synchronized(this) {
            instance ?: OperationHost(
                WorkFolder(File(app.applicationInfo.dataDir, "cache/$WORK_FOLDER"), app::getCacheDir) { workFolder(app) },
                Dispatchers.Main.immediate,
                ForegroundServiceKeepAlive(app),
                SystemClock::uptimeMillis,
                Log::w
            ).also { instance = it }
        }
    }

    private fun workFolder(app: Context): File = File(app.cacheDir, WORK_FOLDER).also { folder ->
        folder.mkdirs()
        try {
            app.getSystemService(StorageManager::class.java).setCacheBehaviorGroup(folder, true)
        } catch (e: IOException) {
            Log.w("PdfOperations", "The work files may be deleted one by one", e)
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

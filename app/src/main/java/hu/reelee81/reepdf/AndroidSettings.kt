package hu.reelee81.reepdf

import android.content.Context
import hu.reelee81.reepdf.core.AppSettings
import hu.reelee81.reepdf.core.SettingsFile
import hu.reelee81.reepdf.core.StoredSettings
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

object AndroidSettings {
    private const val NAME = "settings.reepdf"

    @Volatile
    private var instance: AppSettings? = null

    fun of(context: Context): AppSettings {
        val app = context.applicationContext
        return instance ?: synchronized(this) {
            instance ?: StoredSettings(
                CoroutineScope(SupervisorJob() + Dispatchers.IO),
                SettingsFile(File(File(app.applicationInfo.dataDir, "files"), NAME)),
                FormerPreferences(app)
            ).also { instance = it }
        }
    }
}

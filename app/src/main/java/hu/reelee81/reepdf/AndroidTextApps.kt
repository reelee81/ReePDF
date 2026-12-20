package hu.reelee81.reepdf

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import hu.reelee81.reepdf.viewer.ViewerTextApp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class AndroidTextApps(private val screen: Activity) {
    suspend fun list(): List<ViewerTextApp> = withContext(Dispatchers.IO) {
        val packages = screen.packageManager
        packages.queryIntentActivities(request(), 0).filter { accepts(it.activityInfo) }.map { found ->
            ViewerTextApp(found.loadLabel(packages).toString(), ComponentName(found.activityInfo.packageName, found.activityInfo.name).flattenToString())
        }
    }

    fun open(app: ViewerTextApp, text: String): Boolean {
        val target = ComponentName.unflattenFromString(app.target) ?: return false
        val intent = request()
            .setComponent(target)
            .putExtra(Intent.EXTRA_PROCESS_TEXT, text)
            .putExtra(Intent.EXTRA_PROCESS_TEXT_READONLY, true)
        return try {
            screen.startActivity(intent)
            true
        } catch (_: ActivityNotFoundException) {
            false
        } catch (_: SecurityException) {
            false
        }
    }

    private fun request(): Intent = Intent(Intent.ACTION_PROCESS_TEXT).setType("text/plain")

    private fun accepts(target: ActivityInfo): Boolean = target.packageName == screen.packageName ||
        target.exported && target.permission.let { it == null || screen.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }
}

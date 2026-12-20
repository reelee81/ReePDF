package hu.reelee81.reepdf

import android.content.Context
import android.content.Intent
import android.content.pm.ResolveInfo
import android.os.SystemClock
import androidx.lifecycle.ViewModelProvider
import kotlin.math.roundToInt

object ProbeTextApps {
    fun list(): String {
        val screen = ProbeScreens.viewer ?: return "viewer=0"
        val apps = ViewModelProvider(screen)[PdfViewerModel::class.java].state?.textApps?.list ?: return "ok=1|known=0"
        return "ok=1|known=1|n=${apps.size}|apps=${apps.joinToString(";") { "${ProbeWindow.clean(it.label)}@${it.target}" }.ifEmpty { "-" }}"
    }

    fun time(context: Context): String {
        val packages = context.packageManager
        val start = SystemClock.elapsedRealtimeNanos()
        val found = packages.queryIntentActivities(Intent(Intent.ACTION_PROCESS_TEXT).setType("text/plain"), 0)
        val query = since(start)
        val pdf = packages.queryIntentActivities(Intent(Intent.ACTION_SEND).setType("application/pdf"), 0).map { it.activityInfo.packageName }.toSet()
        val (known, added) = found.partition { it.activityInfo.packageName in pdf }
        val first = labels(context, known)
        val second = labels(context, added)
        return listOf(
            "ok=1",
            "query=$query",
            "pdfApps=${known.size}",
            "pdfMs=$first",
            "otherApps=${added.size}",
            "otherMs=$second",
            "againMs=${labels(context, found)}",
            "others=${added.joinToString(";") { it.activityInfo.packageName }.ifEmpty { "-" }}"
        ).joinToString("|")
    }

    private fun labels(context: Context, apps: List<ResolveInfo>): String {
        val start = SystemClock.elapsedRealtimeNanos()
        apps.forEach { it.loadLabel(context.packageManager) }
        return since(start)
    }

    private fun since(start: Long): String = ((SystemClock.elapsedRealtimeNanos() - start) / 100_000f).roundToInt().let { "${it / 10}.${it % 10}" }
}

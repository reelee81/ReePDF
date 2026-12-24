package hu.reelee81.reepdf

import android.app.ActivityManager
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Rect
import android.net.Uri
import android.os.Parcelable
import java.io.File

class ProbeShare(private val context: Context) {
    fun run(intent: Intent): String {
        val items = intent.getStringExtra("b").orEmpty().split(';').filter { it.isNotEmpty() }.map(::item)
        if (items.isEmpty()) return "error=items"
        val share = when (intent.getStringExtra("a")) {
            "one" -> Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, items.first())
            "many" -> Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(items))
            else -> return "error=kind"
        }
        intent.getStringExtra("c")?.let { share.clipData = ClipData.newRawUri(null, uri(it)) }
        share.setType("application/pdf").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or CHOOSER_FLAGS)
        context.startActivity(share.setClass(context, FileEntry::class.java))
        return "ok=1"
    }

    fun raiseLeft(): String {
        val left = context.getSystemService(ActivityManager::class.java).appTasks.firstOrNull { task ->
            val info = task.taskInfo
            info != null && info.numActivities > 0 && info.baseActivity?.packageName != context.packageName
        } ?: return "left=0"
        left.moveToFront()
        return "ok=1|left=1"
    }

    private fun item(name: String): Parcelable = if (name == FOREIGN) Rect() else uri(name)

    private fun uri(path: String): Uri = Uri.fromFile(File(path))

    private companion object {
        const val FOREIGN = "-"
        const val CHOOSER_FLAGS = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NEW_DOCUMENT or Intent.FLAG_ACTIVITY_MULTIPLE_TASK
    }
}

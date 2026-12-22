package hu.reelee81.reepdf

import android.content.ClipData
import android.content.Intent
import android.graphics.Rect
import android.net.Uri
import android.os.Parcelable
import java.io.File

class ProbeShare(private val screen: MainActivity) {
    fun run(intent: Intent): String {
        val items = intent.getStringExtra("b").orEmpty().split(';').filter { it.isNotEmpty() }.map(::item)
        if (items.isEmpty()) return "error=items"
        val share = when (intent.getStringExtra("a")) {
            "one" -> Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, items.first())
            "many" -> Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(items))
            else -> return "error=kind"
        }
        intent.getStringExtra("c")?.let { share.clipData = ClipData.newRawUri(null, uri(it)) }
        share.setType("application/pdf").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        screen.startActivity(share.setClass(screen, MainActivity::class.java))
        return "ok=1"
    }

    private fun item(name: String): Parcelable = if (name == FOREIGN) Rect() else uri(name)

    private fun uri(path: String): Uri = Uri.fromFile(File(path))

    private companion object {
        const val FOREIGN = "-"
    }
}

package hu.reelee81.reepdf

import android.content.Intent
import android.net.Uri
import android.os.Parcelable
import androidx.core.content.IntentCompat
import hu.reelee81.reepdf.core.SharedFiles

internal fun Intent.sharedFiles(): SharedFiles? {
    if (flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return null
    val single = when (action) {
        Intent.ACTION_VIEW -> data
        Intent.ACTION_SEND -> stream()
        else -> null
    }
    val files = when (action) {
        Intent.ACTION_VIEW, Intent.ACTION_SEND -> listOfNotNull(single) + attached()
        Intent.ACTION_SEND_MULTIPLE -> streams().ifEmpty { if (attachedCount > 0) attached() else listOfNotNull(stream()) }
        else -> emptyList()
    }
    if (files.isEmpty()) return null
    return SharedFiles(files.map(Uri::toString).distinct(), single?.toString())
}

private val Intent.attachedCount: Int
    get() = clipData?.itemCount ?: 0

private fun Intent.attached(): List<Uri> = (0 until attachedCount).mapNotNull { clipData?.getItemAt(it)?.uri }

private fun Intent.stream(): Uri? = IntentCompat.getParcelableExtra(this, Intent.EXTRA_STREAM, Uri::class.java)

private fun Intent.streams(): List<Uri> =
    IntentCompat.getParcelableArrayListExtra<Parcelable>(this, Intent.EXTRA_STREAM, Uri::class.java)
        .orEmpty()
        .filterIsInstance<Uri>()

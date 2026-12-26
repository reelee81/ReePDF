package hu.reelee81.reepdf

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import androidx.annotation.WorkerThread
import hu.reelee81.reepdf.operations.ExternalFile
import java.io.InputStream
import java.io.OutputStream

class AndroidExternalFile(context: Context, private val uri: Uri) : ExternalFile {
    private val resolver = context.applicationContext.contentResolver
    private val unnamed = context.getString(R.string.unknown_pdf)

    @WorkerThread
    override fun name(): String {
        var result: String? = null
        try {
            resolver.query(uri, null, null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) result = cursor.getString(idx)
                }
            }
        } catch (_: Exception) { }
        return result ?: uri.lastPathSegment ?: unnamed
    }

    @WorkerThread
    override fun type(): String? = try { resolver.getType(uri) } catch (_: Exception) { null }

    @WorkerThread
    override fun open(): InputStream? = resolver.openInputStream(uri)

    @WorkerThread
    override fun openEmptied(): OutputStream? = resolver.openOutputStream(uri, EMPTY_THEN_WRITE)

    @WorkerThread
    override fun delete() {
        DocumentsContract.deleteDocument(resolver, uri)
    }

    private companion object {
        const val EMPTY_THEN_WRITE = "wt"
    }
}

package hu.reelee81.reepdf

import android.graphics.Bitmap
import android.graphics.Bitmap.createBitmap
import android.os.Debug
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.Density
import hu.reelee81.reepdf.pdf.MuPdfViewerEngine
import hu.reelee81.reepdf.pdf.PdfThumbnailScheduler
import hu.reelee81.reepdf.pdf.PdfViewerDocument
import hu.reelee81.reepdf.viewer.MainThumbnailRenderer
import hu.reelee81.reepdf.viewer.mainThumbnailBox

class AndroidThumbnails(
    path: () -> String,
    private val density: () -> Float,
    private val finished: (key: String, image: ImageBitmap?) -> Unit
) : MainThumbnailRenderer {
    private val documentPath by lazy(path)

    private val cache = object : LruCache<String, ImageBitmap>(CACHE_BYTES) {
        override fun sizeOf(key: String, value: ImageBitmap): Int {
            val bitmap = value.asAndroidBitmap()
            return try { bitmap.allocationByteCount } catch (_: Throwable) { bitmap.byteCount }
        }
    }

    private val scheduler = PdfThumbnailScheduler(
        open = { path ->
            PdfViewerDocument.open({ Debug.getNativeHeapAllocatedSize() - cache.size() }) {
                MuPdfViewerEngine.open(path, pageTreeCache = false)
            }
        },
        newTarget = { width, height -> AndroidBitmapRasterTarget(createBitmap(width, height, Bitmap.Config.ARGB_8888)) },
        release = { target -> target.bitmap.recycle() },
        finished = ::rendered
    )

    private val mainHandler = Handler(Looper.getMainLooper())

    override fun request(key: String, page: Int) {
        val box = mainThumbnailBox(Density(density()))
        scheduler.request(key, documentPath, page, box.width, box.height)
    }

    override fun isPending(key: String): Boolean = scheduler.isPending(key)

    override fun hasFailed(key: String): Boolean = scheduler.hasFailed(key)

    override fun image(key: String): ImageBitmap? {
        val image = cache.get(key) ?: return null
        if (!image.asAndroidBitmap().isRecycled) return image
        cache.remove(key)
        return null
    }

    override fun retainOnly(keys: Set<String>) = scheduler.retainOnly(keys)

    override fun focus(keys: List<String>) = scheduler.focus(keys)

    override fun cancelAll() = scheduler.cancelAll()

    override fun closeDocuments() = scheduler.closeDocuments()

    override fun clear() = cache.evictAll()

    override fun shutdown() {
        scheduler.shutdown()
        cache.evictAll()
    }

    private fun rendered(key: String, result: Result<AndroidBitmapRasterTarget>) {
        val image = result.fold(
            onSuccess = { target -> target.bitmap.asImageBitmap().also { cache.put(key, it) } },
            onFailure = { t ->
                Log.e(TAG, "Thumbnail render error: ${t.message}")
                null
            }
        )
        mainHandler.post { finished(key, image) }
    }

    private companion object {
        const val TAG = "AndroidThumbnails"
        const val CACHE_BYTES = 32 * 1024 * 1024
    }
}

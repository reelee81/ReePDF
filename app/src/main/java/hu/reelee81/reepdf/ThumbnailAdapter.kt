package hu.reelee81.reepdf

import android.content.Context
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Bitmap.createBitmap
import android.os.Debug
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.util.LruCache
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.TextView
import androidx.appcompat.content.res.AppCompatResources
import androidx.appcompat.widget.AppCompatCheckBox
import androidx.core.content.ContextCompat
import androidx.core.widget.CompoundButtonCompat
import androidx.core.widget.ImageViewCompat
import androidx.recyclerview.widget.RecyclerView
import hu.reelee81.reepdf.pdf.MuPdfViewerEngine
import hu.reelee81.reepdf.pdf.PdfThumbnailScheduler
import hu.reelee81.reepdf.pdf.PdfViewerDocument
import hu.reelee81.reepdf.viewer.MainScreenList
import java.lang.ref.WeakReference
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

class ThumbnailAdapter(
    private val list: MainScreenList,
    private val documentPath: String,
    private val deleteListener: (Int) -> Unit,
    private val rotateLeftListener: (Int) -> Unit,
    private val positionListener: (Int) -> Unit,
    private val positionIcon: (Int) -> Int,
    private val cropListener: (Int) -> Unit,
    private val isLandscape: () -> Boolean,
    private val clickListener: (Int) -> Unit,
    private val selectionChanged: (Int, Boolean) -> Unit,
    private val labelViewsCreated: (List<View>) -> Unit
) : RecyclerView.Adapter<ThumbnailAdapter.ViewHolder>() {

    @Volatile private var docKey: String = "init"

    private val waiters = ConcurrentHashMap<String, MutableList<WeakReference<ImageView>>>()

    private val cacheMaxBytes = 32 * 1024 * 1024

    private val cache = object : LruCache<String, Bitmap>(cacheMaxBytes) {
        override fun sizeOf(key: String, value: Bitmap): Int =
            try { value.allocationByteCount } catch (_: Throwable) { value.byteCount }
    }

    private val scheduler = PdfThumbnailScheduler(
        open = { path ->
            PdfViewerDocument.open({ Debug.getNativeHeapAllocatedSize() - cache.size() }) {
                MuPdfViewerEngine.open(path, pageTreeCache = false)
            }
        },
        newTarget = { width, height -> AndroidBitmapRasterTarget(createBitmap(width, height, Bitmap.Config.ARGB_8888)) },
        release = { target -> target.bitmap.recycle() },
        finished = ::onThumbnailRendered
    )

    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile private var onThumbnailFinishedListener: ((String) -> Unit)? = null
    @Volatile private var prefetchPaused = false
    @Volatile private var renderingStopped = false
    @Volatile private var lastScrollNanos: Long = 0L

    init { setHasStableIds(true) }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val v = LayoutInflater.from(parent.context).inflate(R.layout.item_page_thumbnail, parent, false)
        return ViewHolder(v).also { labelViewsCreated(it.labelViews) }
    }

    override fun getItemCount(): Int = list.count

    override fun getItemId(position: Int): Long {
        if (position < 0 || position >= list.count) return RecyclerView.NO_ID
        return ("$docKey|${list.group(position)}").hashCode().toLong()
    }

    fun setOnThumbnailFinishedListener(listener: ((String) -> Unit)?) {
        onThumbnailFinishedListener = listener
    }

    fun getCacheKeyForPosition(position: Int): String? {
        if (position < 0 || position >= list.count) return null
        return "$docKey|${list.group(position)}"
    }

    fun isThumbnailCachedByKey(key: String): Boolean {
        val bmp = cache.get(key)
        return bmp != null && !bmp.isRecycled
    }

    private fun notifyThumbnailFinished(key: String) {
        mainHandler.post {
            onThumbnailFinishedListener?.invoke(key)
        }
    }

    private fun onThumbnailRendered(key: String, result: Result<AndroidBitmapRasterTarget>) {
        result.onSuccess { target ->
            val bmp = target.bitmap
            cache.put(key, bmp)
            dispatchToWaiters(key, bmp)
        }.onFailure { t ->
            Log.e("ThumbnailAdapter", "Thumbnail render error: ${t.message}")
        }
        notifyThumbnailFinished(key)
    }

    fun pausePrefetchAndCancel() {
        prefetchPaused = true
        scheduler.cancelAll()
    }

    fun resumePrefetch() {
        prefetchPaused = false
    }

    fun stopRendering() {
        renderingStopped = true
        scheduler.closeDocuments()
    }

    fun resumeRendering() {
        renderingStopped = false
    }

    private fun request(key: String, filePath: String, pageIndex: Int, density: Float) {
        if (renderingStopped) return
        val boxW = (112f * density).toInt().coerceAtLeast(1)
        val boxH = (158f * density).toInt().coerceAtLeast(1)
        scheduler.request(key, filePath, pageIndex, boxW, boxH)
    }

    private fun showCached(iv: ImageView, key: String): Boolean {
        val cached = cache.get(key)
        if (cached == null || cached.isRecycled) return false
        iv.safeSetBitmap(cached)
        return true
    }

    private fun checkAgainLater(holder: ViewHolder, key: String) {
        holder.iv.postDelayed({
            if (holder.iv.tag != key) return@postDelayed
            when {
                showCached(holder.iv, key) -> Unit
                scheduler.isPending(key) -> checkAgainLater(holder, key)
                scheduler.hasFailed(key) -> Unit
                else -> {
                    val pNow = holder.bindingAdapterPosition
                    if (pNow != RecyclerView.NO_POSITION && pNow in 0 until itemCount) {
                        runCatching { notifyItemChanged(pNow, "retry") }
                    }
                }
            }
        }, 1000L)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        val safePos = holder.bindingAdapterPosition
        if (safePos == RecyclerView.NO_POSITION || safePos < 0 || safePos >= list.count) return
        val cell = list.cell(safePos)
        val group = cell.group

        holder.tvPageNumber.text = cell.label
        holder.iv.safeSetBitmap(null)

        val wCm = cell.width / 72f * 2.54f
        val hCm = cell.height / 72f * 2.54f
        holder.tvSize.text = String.format(
            Locale.getDefault(),
            holder.itemView.context.getString(R.string.page_size_cm_by_cm),
            wCm, hCm
        )

        holder.cbSel.setOnCheckedChangeListener(null)
        holder.cbSel.isChecked = group in list.selection
        holder.cbSel.setOnCheckedChangeListener { _, checked ->
            val posNow = holder.bindingAdapterPosition
            if (posNow != RecyclerView.NO_POSITION && posNow in 0 until list.count) {
                selectionChanged(posNow, checked)
            }
        }
        holder.btnDelete.setOnClickListener {
            val posNow = holder.bindingAdapterPosition
            if (posNow != RecyclerView.NO_POSITION && posNow in 0 until list.count) {
                deleteListener(posNow)
            }
        }
        holder.btnRotateLeft.setOnClickListener {
            val posNow = holder.bindingAdapterPosition
            if (posNow != RecyclerView.NO_POSITION && posNow in 0 until list.count) {
                rotateLeftListener(posNow)
            }
        }
        holder.btnPosition.setImageResource(positionIcon(cell.mark))
        holder.btnPosition.setOnClickListener {
            val posNow = holder.bindingAdapterPosition
            if (posNow != RecyclerView.NO_POSITION && posNow in 0 until list.count) {
                positionListener(posNow)
            }
        }
        holder.btnCrop.setOnClickListener {
            val posNow = holder.bindingAdapterPosition
            if (posNow != RecyclerView.NO_POSITION && posNow in 0 until list.count) {
                cropListener(posNow)
            }
        }
        holder.itemView.setOnClickListener {
            val posNow = holder.bindingAdapterPosition
            if (posNow != RecyclerView.NO_POSITION && posNow in 0 until list.count) {
                clickListener(posNow)
            }
        }

        run {
            val ctx = holder.itemView.context
            val isLight =
                (ctx.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
                        Configuration.UI_MODE_NIGHT_NO

            if (isLight && isLandscape()) {
                val disabled = ContextCompat.getColor(ctx, R.color.dark_light_065)
                val normal   = ContextCompat.getColor(ctx, R.color.dark_light_100)
                val states   = arrayOf(intArrayOf(-android.R.attr.state_enabled), intArrayOf())
                val colors   = intArrayOf(disabled, normal)
                val csl      = ColorStateList(states, colors)

                CompoundButtonCompat.setButtonTintList(holder.cbSel, csl)
                ImageViewCompat.setImageTintList(holder.btnDelete, csl)
                ImageViewCompat.setImageTintList(holder.btnRotateLeft, csl)
                ImageViewCompat.setImageTintList(holder.btnPosition, csl)
                ImageViewCompat.setImageTintList(holder.btnCrop, croppedTint(ctx, csl, cell.cropped))
            } else {
                val cbCsl  = AppCompatResources.getColorStateList(ctx, R.color.ic_checkbox_page_color)
                val delCsl = AppCompatResources.getColorStateList(ctx, R.color.ic_delete_rotate_position_page_crop_color)
                val rotCsl = AppCompatResources.getColorStateList(ctx, R.color.ic_delete_rotate_position_page_crop_color)

                if (cbCsl != null) {
                    CompoundButtonCompat.setButtonTintList(holder.cbSel, cbCsl)
                }
                if (delCsl != null) {
                    ImageViewCompat.setImageTintList(holder.btnDelete, delCsl)
                }
                if (rotCsl != null) {
                    ImageViewCompat.setImageTintList(holder.btnRotateLeft, rotCsl)
                    ImageViewCompat.setImageTintList(holder.btnPosition, rotCsl)
                    ImageViewCompat.setImageTintList(holder.btnCrop, croppedTint(ctx, rotCsl, cell.cropped))
                }
            }
        }

        val key = "$docKey|$group"
        holder.iv.tag = key

        val pending = scheduler.isPending(key)
        val cached = cache.get(key)
        if (cached != null && !cached.isRecycled) {
            holder.iv.safeSetBitmap(cached)
            return
        } else if (cached != null) {
            cache.remove(key)
        }

        registerWaiter(key, holder.iv)
        if (pending) {
            if (!showCached(holder.iv, key)) checkAgainLater(holder, key)
            return
        }

        request(key, documentPath, group, holder.iv.resources.displayMetrics.density)
    }

    override fun onViewRecycled(holder: ViewHolder) {
        super.onViewRecycled(holder)
        holder.iv.tag = null
        holder.iv.safeSetBitmap(null)
        holder.iv.setImageBitmap(null)
        holder.cbSel.setOnCheckedChangeListener(null)
        holder.itemView.removeCallbacks(null)
    }

    fun resetForNewDocument(newDocKey: String) {
        prefetchPaused = true

        scheduler.closeDocuments()

        waiters.clear()
        cache.evictAll()

        docKey = newDocKey
        prefetchPaused = false
    }

    fun close() {
        prefetchPaused = true
        scheduler.shutdown()
    }

    fun notifySelectionChanged(indices: Set<Int>) {
        if (indices.isEmpty()) return
        val sorted = indices.sorted()
        var start = sorted.first()
        var prev = start
        for (i in sorted.drop(1)) {
            if (i == prev + 1) prev = i
            else { notifyItemRangeChanged(start, prev - start + 1); start = i; prev = i }
        }
        notifyItemRangeChanged(start, prev - start + 1)
    }

    fun prefetchAroundVisible(
        context: Context,
        visibleWithPad: IntRange
    ) {
        if (prefetchPaused) return

        lastScrollNanos = System.nanoTime()

        val start = visibleWithPad.first.coerceAtLeast(0)
        val end = visibleWithPad.last.coerceAtMost(itemCount - 1)
        if (start > end) return

        val extraPad = 6

        val allowedStart = (start - extraPad).coerceAtLeast(0)
        val allowedEnd = (end + extraPad).coerceAtMost(itemCount - 1)
        val allowedKeys = HashSet<String>()
        for (i in allowedStart..allowedEnd) {
            allowedKeys += "$docKey|${list.group(i)}"
        }

        scheduler.retainOnly(allowedKeys)
        scheduler.focus((start..end).map { i -> "$docKey|${list.group(i)}" })

        val density = context.resources.displayMetrics.density
        for (i in start..end) {
            if (prefetchPaused) break
            val group = list.group(i)
            val key = "$docKey|$group"
            if (scheduler.isPending(key) || scheduler.hasFailed(key)) continue
            val inCache = cache.get(key)?.takeIf { b -> !b.isRecycled } != null
            if (inCache) continue
            request(key, documentPath, group, density)
        }
    }

    private fun registerWaiter(key: String, iv: ImageView) {
        waiters.compute(key) { _, list ->
            val dst = (list ?: mutableListOf())
            val it = dst.iterator()
            while (it.hasNext()) if (it.next().get() == null) it.remove()
            dst.add(WeakReference(iv))
            dst
        }
    }

    private fun dispatchToWaiters(key: String, bmp: Bitmap) {
        waiters.remove(key)?.forEach { ref ->
            ref.get()?.let { iv ->
                iv.post {
                    if (iv.tag == key && !bmp.isRecycled) iv.safeSetBitmap(bmp)
                }
            }
        }
    }

    private fun croppedTint(context: Context, base: ColorStateList, cropped: Boolean): ColorStateList {
        if (!cropped) return base
        val croppedColor = ContextCompat.getColor(context, R.color.love_50)
        val disabled = intArrayOf(-android.R.attr.state_enabled)
        return ColorStateList(
            arrayOf(disabled, intArrayOf()),
            intArrayOf(base.getColorForState(disabled, croppedColor), croppedColor)
        )
    }

    private fun ImageView.safeSetBitmap(bmp: Bitmap?) {
        if (bmp == null || bmp.isRecycled) setImageDrawable(null) else setImageBitmap(bmp)
    }

    class ViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        val iv: ImageView = itemView.findViewById(R.id.iv_thumbnail)
        val btnDelete: ImageButton = itemView.findViewById(R.id.btn_delete)
        val btnRotateLeft: ImageButton = itemView.findViewById(R.id.btn_rotate_left)
        val btnPosition: ImageButton = itemView.findViewById(R.id.btn_position)
        val btnCrop: ImageButton = itemView.findViewById(R.id.btn_crop)
        val tvSize: TextView = itemView.findViewById(R.id.tv_size_label)
        val cbSel: AppCompatCheckBox = itemView.findViewById(R.id.cb_select)
        val tvPageNumber: TextView = itemView.findViewById(R.id.page_number)
        val labelViews: List<View> = listOf(btnRotateLeft, btnDelete, btnCrop, btnPosition, cbSel)
    }
}

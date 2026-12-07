package hu.reelee81.reepdf

import android.content.Context
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Bitmap
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.TextView
import androidx.appcompat.content.res.AppCompatResources
import androidx.appcompat.widget.AppCompatCheckBox
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.core.content.ContextCompat
import androidx.core.widget.CompoundButtonCompat
import androidx.core.widget.ImageViewCompat
import androidx.recyclerview.widget.RecyclerView
import hu.reelee81.reepdf.viewer.MainScreenList
import hu.reelee81.reepdf.viewer.MainThumbnails
import java.lang.ref.WeakReference
import java.util.Locale

class ThumbnailAdapter(
    private val list: MainScreenList,
    private val thumbnails: MainThumbnails,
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

    private val waiters = HashMap<String, MutableList<WeakReference<ImageView>>>()

    init { setHasStableIds(true) }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val v = LayoutInflater.from(parent.context).inflate(R.layout.item_page_thumbnail, parent, false)
        return ViewHolder(v).also { labelViewsCreated(it.labelViews) }
    }

    override fun getItemCount(): Int = list.count

    override fun getItemId(position: Int): Long {
        if (position < 0 || position >= list.count) return RecyclerView.NO_ID
        return thumbnails.key(position).hashCode().toLong()
    }

    private fun showCached(iv: ImageView, key: String): Boolean {
        val image = thumbnails.image(key) ?: return false
        iv.safeSetImage(image)
        return true
    }

    private fun checkAgainLater(holder: ViewHolder, key: String) {
        holder.iv.postDelayed({
            if (holder.iv.tag != key) return@postDelayed
            when {
                showCached(holder.iv, key) -> Unit
                thumbnails.isPending(key) -> checkAgainLater(holder, key)
                thumbnails.hasFailed(key) -> Unit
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

        val look = thumbnails.look(group)
        val key = look.key
        holder.iv.tag = key

        look.image?.let { image ->
            holder.iv.safeSetImage(image)
            return
        }

        registerWaiter(key, holder.iv)
        if (look.pending) {
            if (!showCached(holder.iv, key)) checkAgainLater(holder, key)
            return
        }

        thumbnails.request(look)
    }

    override fun onViewRecycled(holder: ViewHolder) {
        super.onViewRecycled(holder)
        holder.iv.tag = null
        holder.iv.safeSetBitmap(null)
        holder.iv.setImageBitmap(null)
        holder.cbSel.setOnCheckedChangeListener(null)
        holder.itemView.removeCallbacks(null)
    }

    fun arrived(key: String, image: ImageBitmap) {
        val bitmap = image.asAndroidBitmap()
        waiters.remove(key)?.forEach { ref ->
            ref.get()?.let { iv ->
                if (iv.tag == key && !bitmap.isRecycled) iv.safeSetBitmap(bitmap)
            }
        }
    }

    fun forgetWaiters() {
        waiters.clear()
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

    private fun registerWaiter(key: String, iv: ImageView) {
        waiters.compute(key) { _, list ->
            val dst = (list ?: mutableListOf())
            val it = dst.iterator()
            while (it.hasNext()) if (it.next().get() == null) it.remove()
            dst.add(WeakReference(iv))
            dst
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

    private fun ImageView.safeSetImage(image: ImageBitmap) = safeSetBitmap(image.asAndroidBitmap())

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

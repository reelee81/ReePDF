package hu.reelee81.reepdf

import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.net.Uri
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.CompoundButton
import android.widget.EditText
import android.widget.ImageView
import android.widget.TextView
import androidx.appcompat.content.res.AppCompatResources
import androidx.appcompat.widget.Toolbar
import androidx.core.content.ContextCompat
import androidx.core.graphics.createBitmap
import androidx.core.widget.ImageViewCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import hu.reelee81.reepdf.core.MainDialog
import hu.reelee81.reepdf.core.PdfOperationScreen
import hu.reelee81.reepdf.core.PdfOperationState
import java.io.File
import kotlin.math.abs

class ProbeCommands(private val screen: MainActivity) {
    fun run(intent: Intent): String {
        val first = intent.getStringExtra(FIRST)
        return when (intent.getStringExtra(COMMAND)) {
            "state", "stateBehind" -> state()
            "field" -> field(first, intent.getStringExtra(SECOND).orEmpty())
            "type" -> type(first, intent.getStringExtra(SECOND).orEmpty())
            "edit" -> edit(first, intent.getStringExtra(SECOND).orEmpty(), intent.getStringExtra(START), intent.getStringExtra(END))
            "done" -> done(first)
            "hold" -> ProbeHold.hold(screen)
            "release" -> ProbeHold.release()
            "recreate", "recreateMain" -> recreate()
            "back" -> {
                back()
                "ok=1"
            }
            "tap" -> tap(first)
            "cell" -> cell(first)
            "cellTap" -> cellTap(first, intent.getStringExtra(SECOND))
            "cellBox" -> cellBox(first, intent.getStringExtra(SECOND))
            "listBox" -> ProbeViews.describe(screen.findViewById(R.id.rv_thumbnails))
            "viewBox" -> viewBox(first)
            "tooltip" -> ProbeViews.tooltip()
            "menuClose" -> menuClose()
            "icon" -> iconInfo(first)
            "saveXml" -> file(first, screen::writeSettingsXml)
            "loadXml" -> file(first, screen::readSettingsXml)
            in ProbeDialogs.COMMANDS -> ProbeDialogs(screen).run(intent)
            else -> "error=command"
        }
    }

    private fun state(): String {
        val pages = screen.findViewById<RecyclerView>(R.id.rv_thumbnails).adapter?.itemCount ?: 0
        val selected = screen.screen.list.selectedCount
        val chooser = screen.screen.dialogs.isOpen(MainDialog.SIGNATURE_CHOOSER)
        val chooserRows = ProbeDialogs(screen).chooserRows()
        val windows = screen.screen.operations
        val busy = windows.progressShown || PdfOperationScreen.isPending(PdfOperations.runner(screen).state.value)
        val focus = ProbeDialogs(screen).focus() ?: screen.currentFocus?.id?.takeIf { it != View.NO_ID }?.let(screen.resources::getResourceEntryName)
        val cursor = (screen.currentFocus as? EditText)?.selectionStart ?: -1
        val errors = FIELDS.map { (name, id) -> "${name}Err=${clean(screen.findViewById<EditText>(id).error)}" }
        val buttons = BUTTONS.map { (name, id) -> "$name=${button(id)}" }
        val operation = PdfOperations.runner(screen).state.value
        val progress = windows.operationWindow
        val updating = windows.updateWindow
        val progressText = (progress ?: updating)?.let { clean(it.text) } ?: "-"
        val cancel = progress?.let { flag(it.cancelEnabled) } ?: "-"
        val dialogs = ProbeDialogs(screen).openNames()
        val keepAwake = (screen.window.attributes.flags and WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) != 0
        val operations = listOf(
            "op=${operationName(operation)}",
            "opKind=${operation.request?.kind?.name ?: "-"}",
            "opPercent=${(operation as? PdfOperationState.Running)?.percent?.toString() ?: "-"}",
            "overlay=${(if (progress != null) 1 else 0) + (if (updating != null) 2 else 0)}",
            "overlayText=$progressText",
            "cancelOn=$cancel",
            "lock=${flag(screen.orientationLocked)}",
            "awake=${flag(keepAwake)}",
            "dialogs=$dialogs"
        )
        val list = listOf(
            "allChecked=${checked(R.id.all_select)}",
            "posIcon=${icon(screen.findViewById(R.id.position_select))}"
        ) + ProbeDialogs(screen).positionState()
        return (listOf(
            "main=1",
            "pages=$pages",
            "selected=$selected",
            "busy=${flag(busy)}",
            "chooser=${flag(chooser)}",
            "chooserRows=$chooserRows",
            "rows=${text(R.id.number_of_rows)}",
            "columns=${text(R.id.number_of_columns)}",
            "margin=${text(R.id.margin)}",
            "x=${text(R.id.signature_position_x)}",
            "y=${text(R.id.signature_position_y)}",
            "name=${text(R.id.file_name)}",
            "nameHint=${clean(screen.findViewById<EditText>(R.id.file_name).hint)}",
            "landscape=${checked(R.id.landscape)}",
            "frame=${checked(R.id.drawframe)}",
            "password=${checked(R.id.password_out)}",
            "scale=${screen.findViewById<TriStateSwitch>(R.id.scale).position}",
            "focus=${focus ?: "none"}",
            "cursor=$cursor",
            "hold=${flag(ProbeHold.held)}",
            "menuShown=${flag(screen.findViewById<Toolbar>(R.id.toolbar)?.isOverflowMenuShowing == true)}",
            "instance=${System.identityHashCode(screen)}"
        ) + errors + buttons + list + operations + restored() + ProbeDialogs(screen).state()).joinToString("|")
    }

    private fun restored(): List<String> {
        val list = screen.findViewById<RecyclerView>(R.id.rv_thumbnails)
        val manager = list.layoutManager as? LinearLayoutManager
        val first = manager?.findFirstVisibleItemPosition() ?: RecyclerView.NO_POSITION
        val view = manager?.findViewByPosition(first)
        val offset = if (view == null) 0 else {
            val margin = (view.layoutParams as? RecyclerView.LayoutParams)?.topMargin ?: 0
            manager.getDecoratedTop(view) - margin - list.paddingTop
        }
        val built = screen.screen.list.built?.let { config ->
            listOf(
                config.rows,
                config.cols,
                config.marginMm,
                flag(config.isLandscape),
                flag(config.drawFrame),
                flag(config.scaleIndividually),
                flag(config.fitIndividually)
            ).joinToString(",")
        } ?: "-"
        return listOf(
            "built=$built",
            "listFirst=$first",
            "listOffset=$offset",
            "rootScroll=${screen.findViewById<View>(R.id.root_scroll).scrollY}"
        )
    }

    private fun operationName(state: PdfOperationState): String = when (state) {
        PdfOperationState.Idle -> "idle"
        is PdfOperationState.Running -> "running"
        is PdfOperationState.Cancelling -> "cancelling"
        is PdfOperationState.Done -> "done"
        is PdfOperationState.Cancelled -> "cancelled"
        is PdfOperationState.Failed -> "failed"
    }

    private fun cell(index: String?): String {
        val view = when (val lookup = cellView(index)) {
            is CellLookup.Found -> lookup.view
            is CellLookup.Missing -> return lookup.reply
        }
        return listOf(
            "ok=1",
            "label=${clean(view.findViewById<TextView>(R.id.page_number).text)}",
            "size=${clean(view.findViewById<TextView>(R.id.tv_size_label).text)}",
            "sel=${flag(view.findViewById<CompoundButton>(R.id.cb_select).isChecked)}",
            "pos=${icon(view.findViewById(R.id.btn_position))}",
            "crop=${flag(cropMarked(view.findViewById(R.id.btn_crop)))}"
        ).joinToString("|")
    }

    private fun cellTap(index: String?, target: String?): String {
        val id = CELL_TAPS[target]
        if (id == null && target != OPEN) return "error=tap"
        val view = when (val lookup = cellView(index)) {
            is CellLookup.Found -> if (id == null) lookup.view else lookup.view.findViewById(id)
            is CellLookup.Missing -> return lookup.reply
        }
        if (!view.isShown || !view.isEnabled) return "error=disabled"
        view.performClick()
        return "ok=1"
    }

    private fun cellBox(index: String?, part: String?): String {
        val id = CELL_PARTS[part] ?: return "error=part"
        val view = when (val lookup = cellView(index)) {
            is CellLookup.Found -> lookup.view.findViewById<View>(id)
            is CellLookup.Missing -> return lookup.reply
        }
        return ProbeViews.describe(view)
    }

    private fun viewBox(name: String?): String {
        if (name.isNullOrEmpty()) return "error=name"
        val view = ProbeViews.named(screen.window.decorView, name) ?: return "error=missing"
        return ProbeViews.describe(view)
    }

    private fun menuClose(): String {
        val toolbar = screen.findViewById<Toolbar>(R.id.toolbar) ?: return "error=toolbar"
        val shown = toolbar.isOverflowMenuShowing
        toolbar.hideOverflowMenu()
        return "ok=1|was=${flag(shown)}"
    }

    private sealed interface CellLookup {
        class Found(val view: View) : CellLookup
        class Missing(val reply: String) : CellLookup
    }

    private fun cellView(index: String?): CellLookup {
        val list = screen.findViewById<RecyclerView>(R.id.rv_thumbnails)
        val count = list.adapter?.itemCount ?: 0
        val position = index?.toIntOrNull()?.takeIf { it in 0 until count } ?: return CellLookup.Missing("error=range")
        if (list.hasPendingAdapterUpdates() || list.isComputingLayout) return CellLookup.Missing("error=layout")
        val view = list.findViewHolderForAdapterPosition(position)?.itemView
        if (view == null) {
            list.scrollToPosition(position)
            return CellLookup.Missing("error=scrolling")
        }
        return CellLookup.Found(view)
    }

    private fun cropMarked(view: ImageView): Boolean =
        ImageViewCompat.getImageTintList(view)?.defaultColor == ContextCompat.getColor(screen, R.color.love_50)

    private fun button(id: Int): String {
        val view = screen.findViewById<View>(id)
        return flag(view.isEnabled) + flag(view.isActivated)
    }

    private fun icon(view: ImageView?): String {
        val drawable = view?.drawable ?: return "none"
        val distances = distances(shape(drawable))
        val best = distances.indices.minBy { distances[it] }
        val second = distances.filterIndexed { index, _ -> index != best }.min()
        return if (distances[best] <= ICON_TOLERANCE && distances[best] * 3 < second) best.toString() else "?"
    }

    private fun iconInfo(target: String?): String {
        val view: ImageView = when (target) {
            "main" -> screen.findViewById(R.id.position_select)
            else -> when (val lookup = cellView(target)) {
                is CellLookup.Found -> lookup.view.findViewById(R.id.btn_position)
                is CellLookup.Missing -> return lookup.reply
            }
        }
        val drawable = view.drawable ?: return "ok=1|drawable=none"
        val shape = shape(drawable)
        return listOf(
            "ok=1",
            "drawable=${drawable.javaClass.simpleName}",
            "state=${flag(drawable.constantState != null)}",
            "ink=${shape.count { it.toInt() != 0 }}",
            "refInk=${POSITION_ICONS.joinToString(",") { id -> reference(id)?.let { shape(it).count { a -> a.toInt() != 0 } }?.toString() ?: "-" }}",
            "distance=${distances(shape).joinToString(",")}",
            "icon=${icon(view)}"
        ).joinToString("|")
    }

    private fun reference(id: Int): Drawable? = AppCompatResources.getDrawable(screen, id)

    private fun distances(shape: ByteArray): List<Int> = POSITION_ICONS.map { id ->
        val other = reference(id)?.let(::shape)
        if (other == null || other.size != shape.size) Int.MAX_VALUE
        else shape.indices.count { abs((shape[it].toInt() and 0xFF) - (other[it].toInt() and 0xFF)) > ICON_ALPHA_STEP }
    }

    private fun shape(drawable: Drawable): ByteArray {
        val copy = drawable.constantState?.newDrawable(screen.resources)?.mutate() ?: return ByteArray(0)
        copy.setTintList(null)
        copy.colorFilter = null
        copy.alpha = 255
        copy.setBounds(0, 0, ICON_PX, ICON_PX)
        val bitmap = createBitmap(ICON_PX, ICON_PX)
        bitmap.eraseColor(Color.TRANSPARENT)
        copy.draw(Canvas(bitmap))
        val pixels = IntArray(ICON_PX * ICON_PX)
        bitmap.getPixels(pixels, 0, ICON_PX, 0, 0, ICON_PX, ICON_PX)
        bitmap.recycle()
        return ByteArray(pixels.size) { (pixels[it] ushr 24).toByte() }
    }

    private fun field(name: String?, value: String): String {
        val id = FIELDS[name] ?: return "error=field"
        val edit = screen.findViewById<EditText>(id)
        if (!edit.isShown || !edit.isEnabled) return "error=disabled"
        edit.requestFocus()
        edit.setText(value)
        edit.setSelection(edit.length())
        edit.onEditorAction(EditorInfo.IME_ACTION_DONE)
        return "ok=1|text=${clean(edit.text)}"
    }

    private fun type(name: String?, value: String): String {
        val id = FIELDS[name] ?: return "error=field"
        val edit = screen.findViewById<EditText>(id)
        if (!edit.isShown || !edit.isEnabled) return "error=disabled"
        edit.requestFocus()
        edit.setText(value)
        edit.setSelection(edit.length())
        return "ok=1|text=${clean(edit.text)}|cursor=${edit.selectionStart}"
    }

    private fun edit(name: String?, value: String, start: String?, end: String?): String {
        val id = FIELDS[name] ?: return "error=field"
        val edit = screen.findViewById<EditText>(id)
        if (!edit.isShown || !edit.isEnabled) return "error=disabled"
        val text = edit.text
        val from = start?.toIntOrNull() ?: return "error=range"
        val to = end?.toIntOrNull() ?: return "error=range"
        if (from < 0 || to !in from..text.length) return "error=range"
        edit.requestFocus()
        edit.setSelection(to)
        text.replace(from, to, value)
        return "ok=1|text=${clean(edit.text)}|cursor=${edit.selectionStart}"
    }

    private fun done(name: String?): String {
        val id = FIELDS[name] ?: return "error=field"
        val edit = screen.findViewById<EditText>(id)
        if (!edit.isFocused) return "error=focus"
        edit.onEditorAction(EditorInfo.IME_ACTION_DONE)
        return "ok=1|text=${clean(edit.text)}"
    }

    private fun recreate(): String {
        screen.window.decorView.post {
            if (!screen.isFinishing && !screen.isDestroyed) screen.recreate()
        }
        return "ok=1|resumed=${flag(screen === ProbeScreens.main)}|instance=${System.identityHashCode(screen)}"
    }

    private fun back() {
        screen.onBackPressedDispatcher.onBackPressed()
    }

    private fun tap(name: String?): String {
        ProbeDialogs(screen).tap(name)?.let { return it }
        val id = TAPS[name] ?: return "error=tap"
        val view = screen.findViewById<View>(id) ?: return "error=missing"
        if (!view.isShown || !view.isEnabled) return "error=disabled"
        view.performClick()
        return "ok=1"
    }

    private fun file(path: String?, action: (Uri) -> Unit): String {
        if (path.isNullOrBlank()) return "error=path"
        action(Uri.fromFile(File(path)))
        return "ok=1"
    }

    private fun text(id: Int): String = clean(screen.findViewById<EditText>(id).text)

    private fun checked(id: Int): String = flag(screen.findViewById<CompoundButton>(id).isChecked)

    private fun flag(value: Boolean): String = if (value) "1" else "0"

    private fun clean(text: CharSequence?): String = text?.toString().orEmpty().replace(Regex("[|\"\\n\\r]"), "_")

    private companion object {
        const val COMMAND = "k"
        const val FIRST = "a"
        const val SECOND = "b"
        const val START = "c"
        const val END = "d"
        const val OPEN = "open"

        val FIELDS = mapOf(
            "rows" to R.id.number_of_rows,
            "columns" to R.id.number_of_columns,
            "margin" to R.id.margin,
            "x" to R.id.signature_position_x,
            "y" to R.id.signature_position_y,
            "name" to R.id.file_name
        )

        val TAPS = mapOf(
            "landscape" to R.id.landscape,
            "frame" to R.id.drawframe,
            "scale" to R.id.scale,
            "password" to R.id.password_out,
            "saveOne" to R.id.save_reeprofile1_pages,
            "saveTwo" to R.id.save_reeprofile2_pages,
            "loadOne" to R.id.load_reeprofile1_pages,
            "loadTwo" to R.id.load_reeprofile2_pages,
            "selectAll" to R.id.all_select,
            "signature" to R.id.add_signature,
            "listStart" to R.id.list_start,
            "listEnd" to R.id.list_end,
            "emptyPage" to R.id.empty_page,
            "deleteSelected" to R.id.delete_select,
            "rotateSelected" to R.id.rotate_left_select,
            "positionSelected" to R.id.position_select,
            "print" to R.id.print_pdf,
            "save" to R.id.save_pdf_file,
            "send" to R.id.send_pdf,
            "time" to R.id.add_time
        )

        val BUTTONS = listOf(
            "bStart" to R.id.list_start,
            "bBottom" to R.id.list_end,
            "bEmpty" to R.id.empty_page,
            "bSign" to R.id.add_signature,
            "bPrint" to R.id.print_pdf,
            "bSave" to R.id.save_pdf_file,
            "bSend" to R.id.send_pdf,
            "bSelectAll" to R.id.all_select,
            "bDelete" to R.id.delete_select,
            "bRotate" to R.id.rotate_left_select,
            "bPosition" to R.id.position_select
        )

        val CELL_TAPS = mapOf(
            "select" to R.id.cb_select,
            "rotate" to R.id.btn_rotate_left,
            "delete" to R.id.btn_delete,
            "crop" to R.id.btn_crop,
            "position" to R.id.btn_position
        )

        val CELL_PARTS = CELL_TAPS + ("image" to R.id.iv_thumbnail)

        val POSITION_ICONS = intArrayOf(
            R.drawable.ic_position_00_24,
            R.drawable.ic_position_01_24,
            R.drawable.ic_position_02_24,
            R.drawable.ic_position_03_24,
            R.drawable.ic_position_04_24,
            R.drawable.ic_position_05_24,
            R.drawable.ic_position_06_24,
            R.drawable.ic_position_07_24,
            R.drawable.ic_position_08_24,
            R.drawable.ic_position_09_24,
            R.drawable.ic_position_10_24
        )

        const val ICON_PX = 96
        const val ICON_ALPHA_STEP = 96
        const val ICON_TOLERANCE = 96
    }
}

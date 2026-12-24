package hu.reelee81.reepdf.viewer

import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.dropWhile
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

class ViewerEditor(private val scope: CoroutineScope, private val onPagesChanged: (Set<Int>?) -> Unit) {
    private var document: ViewerDocument? = null
    private var source: ViewerMarkSource? = null
    private val session = ViewerEditSession()
    private val loaded = mutableStateMapOf<Int, ViewerSavedPage>()
    private val raised = mutableStateMapOf<Int, Set<ViewerEditSession.SavedRef>>()
    private val shown = HashMap<Int, State<ViewerMarkOrder.Shown>>()
    private val loading = HashMap<Int, Job>()
    private val applied = HashMap<Int, ViewerStreamEdit>()
    private val mutex = Mutex()
    private var visible = IntRange.EMPTY
    private var appliedBlankAll = false
    private var stroke: Stroke? = null
    private var eraser: Eraser? = null
    private var pendingSaved by mutableStateOf(emptySet<ViewerEditSession.SavedRef>())

    val signatures = ViewerSignatures(scope)
    private var framedDrag: FramedDrag? = null
    private var restyleBase by mutableStateOf<ViewerFramedMark?>(null)

    var textFonts by mutableStateOf<ViewerTextFonts?>(null)
    private var textDrag: TextDrag? = null
    private var weightDrag: ViewerTypingDraft? = null
    private var caretColumn: CaretColumn? = null
    private var textSelecting by mutableStateOf<TextSelecting?>(null)
    private var selectingAt by mutableStateOf<ViewerTextPoint?>(null)
    private var caretHandle by mutableStateOf(false)

    var journal: ViewerEditJournal? = null
    private var journalLive = 0L
    private var journalDead = 0L
    private var journalPad = 0L
    private var journalTyping = 0L

    var onSettingsChanged: (ViewerEditSettings) -> Unit = {}
    var onFailure: (String) -> Unit = {}

    var isActive by mutableStateOf(false)
        private set
    var settings by mutableStateOf(ViewerEditSettings())
        private set
    var state by mutableStateOf(ViewerEditSession.State.EMPTY)
        private set
    var wet by mutableStateOf<ViewerMark?>(null)
        private set
    var panel by mutableStateOf<ViewerEditPanel?>(null)
        private set
    var question by mutableStateOf<ViewerEditQuestion?>(null)
    var paused by mutableStateOf(false)
        private set
    var rowOpen by mutableStateOf(false)
        private set
    val coversPages: Boolean
        get() = panel != null || rowOpen
    var framed by mutableStateOf<ViewerFramedMark?>(null)
        private set
    var movedFramed by mutableStateOf<ViewerMark?>(null)
        private set
    var typing by mutableStateOf<ViewerTypingDraft?>(null)
        private set
    var draggedText by mutableStateOf<ViewerMark?>(null)
        private set
    var caretReveals by mutableIntStateOf(0)
        private set
    internal var isWindowFocused by mutableStateOf(true)
        private set
    private var pendingMarks by mutableStateOf(emptySet<ViewerMark>())

    init {
        signatures.onRecord = ::recordPad
    }

    fun restore(saved: ViewerEditSettings) {
        settings = saved.sanitized()
    }

    fun attach(document: ViewerDocument?) {
        reset()
        this.document = document
        source = document as? ViewerMarkSource
    }

    fun start() {
        if (isActive || source == null) return
        isActive = true
        signatures.load()
        load(visible)
    }

    internal fun resume(resume: ViewerResume, restored: ViewerEditRestore?) {
        if (source == null) return
        if (restored != null) {
            state = session.restore(restored.actions, restored.position)
            restored.pad?.let(signatures::restorePad)
            typing = restored.typing
            if (restored.typing != null) caretReveals++
        }
        start()
        paused = resume.paused
        panel = resume.panel
        rowOpen = resume.rowOpen
        question = resume.question
        resume.deleting?.let(signatures::restoreDeleting)
        if (restored != null) rewriteJournal()
        raise()
    }

    fun onVisible(range: IntRange) {
        visible = range
        if (isActive) load(range)
    }

    val canUndo: Boolean
        get() = state.canUndo || typingStep

    val canRedo: Boolean
        get() = state.canRedo && !typingStep

    val undoSteps: Int
        get() = session.position + if (typingStep) 1 else 0

    internal val hasUnsaved: Boolean
        get() = isActive && (state.hasChanges || typing != null || signatures.pad != null || hasGesture)

    private val hasGesture: Boolean
        get() = stroke != null || eraser != null || framedDrag != null || restyleBase != null

    val showsTypedHandles: Boolean
        get() = isActive && isWindowFocused && typing?.let { it.touch && it.hasSelection } == true

    internal val showsCaret: Boolean
        get() {
            val open = typing ?: return false
            val dragged = draggedText
            return isActive && isWindowFocused && !open.hasSelection && (dragged == null || dragged === open.mark)
        }

    val showsCaretHandle: Boolean
        get() = caretHandle && showsCaret && (!holdsSelection || holdsCaret) && !typing?.mark?.text?.text.isNullOrEmpty()

    internal fun handleIndex(kind: ViewerSelection.Handle): Int? {
        val open = typing ?: return null
        return when (kind) {
            ViewerSelection.Handle.START -> min(open.anchor, open.cursor).takeIf { showsTypedHandles }
            ViewerSelection.Handle.END -> max(open.anchor, open.cursor).takeIf { showsTypedHandles }
            ViewerSelection.Handle.CARET -> open.cursor.takeIf { showsCaretHandle }
        }
    }

    val holdsSelection: Boolean
        get() = textSelecting != null

    internal val holdsCaret: Boolean
        get() = textSelecting?.let { it.fixed == null } == true

    private val heldIndex: Int?
        get() {
            val base = textSelecting ?: return null
            val open = typing ?: return null
            val fixed = base.fixed ?: return open.cursor
            return if (fixed.first == fixed.last && open.cursor == fixed.first) open.anchor else open.cursor
        }

    internal fun heldText(): ViewerHeldText? {
        val index = heldIndex ?: return null
        val mark = typing?.mark ?: return null
        val text = mark.text?.takeIf { it.text.isNotEmpty() } ?: return null
        val font = textFonts?.font(text.weight) ?: return null
        return ViewerTypedLayout.heldText(font, mark.page, text, index, selectingAt, textSelecting?.lift ?: 0f)
    }

    internal suspend fun awaitSelectionRelease() {
        snapshotFlow { holdsSelection }.first { !it }
    }

    internal suspend fun followWindow(isFocused: () -> Boolean) = snapshotFlow(isFocused).dropWhile { !it }.collect { focused ->
        isWindowFocused = focused
        if (!focused) {
            caretHandle = false
            endSelecting()
        }
    }

    private val typingStep: Boolean
        get() {
            val open = typing ?: return false
            return if (open.mark.text?.text.isNullOrBlank()) !open.isNew else isTyped(open)
        }

    private fun isTyped(open: ViewerTypingDraft): Boolean {
        if (open.isNew || !open.changed) return open.isNew
        val fonts = textFonts ?: return true
        val now = open.mark.text ?: return true
        val page = loaded[open.mark.page]
        val saved = page?.entries.orEmpty().filter { it.ref in open.saved }.flatMap { it.copies }
        val openedFrom = saved + open.editing.flatMap { page?.piecesOf(it, state.places[it]) ?: listOf(it) }
        return openedFrom.none { mark ->
            val was = mark.text?.let { it.copy(text = ViewerTypedLayout.accepted(fonts.font(it.weight), it.text)) }
            was != null && mark.color == open.mark.color && was.weight == now.weight && was.text == now.text &&
                ViewerTypedPlacement.standsWhere(was, now, fonts)
        }
    }

    fun addedMarks(page: Int): List<ViewerMark> {
        val pending = pendingMarks
        val edited = typing?.editing.orEmpty()
        return state.added[page]?.filter { it !in pending && it !in edited }.orEmpty()
    }

    internal fun shownMarks(page: Int): List<ViewerMark> = shownOn(page).marks

    private fun shownOn(page: Int): ViewerMarkOrder.Shown {
        if (page !in state.added && movedFramed?.page != page && page !in raised) return ViewerMarkOrder.NOTHING
        return shown.getOrPut(page) { derivedStateOf { drawnOn(page) } }.value
    }

    private fun drawnOn(page: Int): ViewerMarkOrder.Shown {
        val marks = state.added[page].orEmpty()
        val moved = movedFramed?.takeIf { it.page == page }
        val base = if (moved != null) framedDrag?.framed ?: restyleBase else null
        val open = typing
        val place = base?.let { placeOf(it) }.orEmpty()
        return ViewerMarkOrder.shown(
            saved = loaded[page],
            added = when {
                moved == null || base == null -> marks
                base.saved.isEmpty() -> marks.map { if (it === base.added) moved else it }
                else -> listOf(moved) + marks
            },
            places = if (moved != null && place.isNotEmpty()) state.places + (moved to place) else state.places,
            kept = raised[page].orEmpty(),
            hidden = pendingMarks + open?.editing.orEmpty(),
            isVisible = { state.isVisible(it) && it !in pendingSaved && it !in open?.saved.orEmpty() },
            whole = if (moved != null && framedDrag != null) setOf(moved) else emptySet()
        )
    }

    private fun placeOf(base: ViewerFramedMark): Set<ViewerEditSession.SavedRef> = state.places[base.added] ?: base.saved

    private fun placeOf(draft: ViewerTypingDraft): Set<ViewerEditSession.SavedRef> =
        draft.editing.firstNotNullOfOrNull { state.places[it] } ?: draft.saved

    private fun raise() {
        var changed = false
        for (page in (state.places.keys.map { it.page } + listOfNotNull(movedFramed?.page)).toSet()) {
            if (page !in loaded) load(page..page)
            val kept = raised[page].orEmpty()
            val now = shownOn(page).raised - kept
            if (now.isEmpty()) continue
            raised[page] = kept + now
            changed = true
        }
        if (changed) sync()
    }

    internal suspend fun awaitMarks() {
        for (page in state.added.keys) load(page..page)
        loading.values.toList().joinAll()
    }

    fun togglePause() {
        commitTyping()
        releaseFramed()
        cancelGesture()
        closePanel()
        paused = !paused
    }

    fun tapTool(tool: ViewerEditTool) {
        if (!tool.enabled) return
        if (tool != settings.tool) commitTyping()
        if (tool == ViewerEditTool.ERASER) rowOpen = false
        if (tool == settings.tool) {
            when {
                tool == ViewerEditTool.FORM_MARK -> togglePanel(ViewerEditPanel.MARKS)
                tool.palette?.hasWidths == true -> togglePanel(ViewerEditPanel.WIDTH)
                tool == ViewerEditTool.UNDERLINE -> togglePanel(ViewerEditPanel.STYLE)
                tool == ViewerEditTool.SIGNATURE -> togglePanel(ViewerEditPanel.SIGNATURES)
            }
        } else {
            panel = null
            selectTool(tool)
        }
    }

    fun tapGroup() {
        releaseFramedSignature()
        panel = null
        if (settings.tool == ViewerEditTool.ERASER) {
            selectTool(settings.drawingTool)
            return
        }
        rowOpen = !rowOpen
    }

    fun tapSwatch() {
        rowOpen = false
        if (settings.tool.palette != null) togglePanel(ViewerEditPanel.COLORS)
    }

    fun closePanel() {
        panel = null
        rowOpen = false
    }

    fun hidePanel() {
        panel = null
    }

    private fun togglePanel(chosen: ViewerEditPanel) {
        releaseFramedSignature()
        panel = if (panel == chosen) null else chosen
    }

    private fun releaseFramedSignature() {
        if (framed?.mark?.kind == ViewerMarkKind.SIGNATURE) releaseFramed()
    }

    fun selectTool(tool: ViewerEditTool) {
        if (tool != settings.tool) {
            commitTyping()
            releaseFramed()
        }
        update(settings.withTool(tool))
    }

    fun chooseColor(index: Int) {
        update(settings.withColor(settings.swatchTool, index))
        if (settings.swatchTool == ViewerEditTool.FORM_MARK) {
            val color = settings.color(ViewerEditTool.FORM_MARK)
            restyleFramed { ViewerFormMarks.restyled(it, symbolOf(it), color, ViewerFormMarks.width(it)) }
            return
        }
        if (settings.swatchTool != ViewerEditTool.TEXT) return
        val open = settledBox() ?: return
        val color = settings.color(ViewerEditTool.TEXT)
        if (color != open.mark.color) showStepped(open, open.copy(mark = ViewerTypedPlacement.recolored(open.mark, color)))
    }

    fun beginWidthChoice() {
        weightDrag = typing?.takeIf { settings.swatchTool == ViewerEditTool.TEXT }
        if (settings.swatchTool != ViewerEditTool.FORM_MARK) return
        val current = framed?.takeIf { it.mark.kind.formMark && !it.mark.kind.fills } ?: return
        restyleBase = current
        startPreview(current)
    }

    fun chooseWidth(index: Int) {
        update(settings.withWidth(settings.swatchTool, index))
        if (settings.swatchTool == ViewerEditTool.FORM_MARK) {
            val width = settings.width(ViewerEditTool.FORM_MARK)
            val base = restyleBase
            if (base != null) {
                movedFramed = ViewerFormMarks.restyled(base.mark, symbolOf(base.mark), base.mark.color, width)
                raise()
            } else {
                restyleFramed { ViewerFormMarks.restyled(it, symbolOf(it), it.color, width) }
            }
            return
        }
        val open = typing ?: return
        val fonts = textFonts ?: return
        if (settings.swatchTool != ViewerEditTool.TEXT) return
        val weight = settings.weight
        val drag = weightDrag
        if (drag != null) {
            showTyping(if (weight == drag.mark.text?.weight) drag else reweighted(drag, weight, fonts), previewsWeight = true)
            return
        }
        if (weight == open.mark.text?.weight) return
        showStepped(open, reweighted(open, weight, fonts))
    }

    fun endWidthChoice() {
        restyleBase?.let { base ->
            restyleBase = null
            finishPreview(base, movedFramed)
        }
        settledBox()
        weightDrag = null
    }

    private fun settledBox(): ViewerTypingDraft? {
        val open = typing ?: return null
        val drag = weightDrag ?: return open
        if (open.mark.text?.weight != drag.mark.text?.weight) showStepped(drag, open)
        return typing
    }

    private fun reweighted(draft: ViewerTypingDraft, weight: Int, fonts: ViewerTextFonts): ViewerTypingDraft {
        val font = fonts.font(weight)
        val mark = if (loaded[draft.mark.page]?.isCut(draft.mark, placeOf(draft)) == true) {
            ViewerTypedPlacement.reweighted(draft.mark, font, weight)
        } else {
            ViewerTypedPlacement.reweighted(draft.mark, font, weight, draft.pageWidth, draft.pageHeight)
        }
        return draft.copy(mark = mark, cursor = draft.cursor.coerceAtMost(mark.text?.text?.length ?: 0), changed = true)
    }

    fun shownColor(tool: ViewerEditTool): Int = openText(tool)?.mark?.color ?: shownForm(tool)?.color ?: settings.color(tool)

    fun shownColorIndex(tool: ViewerEditTool): Int {
        val mark = openText(tool)?.mark ?: shownForm(tool) ?: return settings.colorIndex(tool)
        val palette = tool.palette ?: return NOT_IN_PALETTE
        return (0 until palette.size).firstOrNull { palette.color(it) == mark.color } ?: NOT_IN_PALETTE
    }

    fun shownWidthIndex(tool: ViewerEditTool): Int {
        shownForm(tool)?.takeIf { !it.kind.fills }?.let { return nearestWidth(ViewerFormMarks.width(it)) }
        val weight = openText(tool)?.mark?.text?.weight ?: return settings.widthIndex(tool)
        return ViewerMarkText.WEIGHTS.indexOf(weight).takeIf { it >= 0 } ?: settings.widthIndex(tool)
    }

    val shownFormSymbol: ViewerFormSymbol
        get() = shownForm(ViewerEditTool.FORM_MARK)?.let(::symbolOf) ?: settings.formSymbol

    private fun openText(tool: ViewerEditTool): ViewerTypingDraft? = typing?.takeIf { tool == ViewerEditTool.TEXT }

    private fun shownForm(tool: ViewerEditTool): ViewerMark? {
        if (tool != ViewerEditTool.FORM_MARK) return null
        val mark = if (restyleBase != null) movedFramed else framed?.mark
        return mark?.takeIf { it.kind.formMark }
    }

    private fun nearestWidth(width: Float): Int {
        val widths = ViewerEditPalettes.formMark.widths
        return widths.indices.minByOrNull { abs(widths[it] - width) } ?: settings.formWidth
    }

    private fun symbolOf(mark: ViewerMark): ViewerFormSymbol = ViewerFormSymbol.of(mark.kind) ?: settings.formSymbol

    fun chooseFormSymbol(symbol: ViewerFormSymbol) {
        update(settings.copy(formSymbol = symbol))
        val width = settings.width(ViewerEditTool.FORM_MARK)
        restyleFramed { ViewerFormMarks.restyled(it, symbol, it.color, if (it.kind.fills) width else ViewerFormMarks.width(it)) }
    }

    private fun rememberForm(mark: ViewerMark) {
        val symbol = ViewerFormSymbol.of(mark.kind) ?: return
        val palette = ViewerEditPalettes.formMark
        val color = (0 until palette.size).firstOrNull { palette.color(it) == mark.color } ?: settings.formColor
        val width = if (mark.kind.fills) settings.formWidth else nearestWidth(ViewerFormMarks.width(mark))
        update(settings.copy(formSymbol = symbol, formColor = color, formWidth = width))
    }

    private fun rememberLook(mark: ViewerMark) {
        val text = mark.text ?: return
        val palette = ViewerEditPalettes.text
        val color = (0 until palette.size).firstOrNull { palette.color(it) == mark.color } ?: settings.textColor
        val weight = ViewerMarkText.WEIGHTS.indexOf(text.weight).takeIf { it >= 0 } ?: settings.textWeight
        update(settings.copy(textColor = color, textWeight = weight))
    }

    fun chooseUnderlineStyle(style: ViewerUnderlineStyle) = update(settings.copy(underlineStyle = style))

    val chosenSignature: Int?
        get() = signatures.chosen(settings.signatureSlot)

    fun chooseSignature(slot: Int) {
        if (signatures.saved.getOrNull(slot) != null) update(settings.copy(signatureSlot = slot))
    }

    fun openSignaturePad(slot: Int) = signatures.openPad(slot, settings.signatureWidth)

    fun editSignaturePad(slot: Int) = signatures.editPad(slot)

    fun chooseSignatureWidth(index: Int) {
        val pad = signatures.pad ?: return
        pad.chooseWidth(index)
        update(settings.copy(signatureWidth = pad.widthIndex))
    }

    fun confirmSignaturePad() {
        val slot = signatures.confirmPad() ?: return
        update(settings.copy(signatureSlot = slot))
    }

    fun tapSignature(page: Int, point: ViewerTextPoint, pageWidth: Float, pageHeight: Float, tolerance: Float) {
        if (!isActive || paused || settings.tool != ViewerEditTool.SIGNATURE) return
        if (framed != null) {
            releaseFramed()
            return
        }
        cancelGesture()
        val found = framedAt(page, point, tolerance) { it == ViewerMarkKind.SIGNATURE }
        if (found != null) {
            framed = found
            return
        }
        val signature = chosenSignature?.let { signatures.saved[it] }
        if (signature == null) {
            panel = ViewerEditPanel.SIGNATURES
            return
        }
        val mark = ViewerSignaturePlacement.place(signature, settings.color(ViewerEditTool.SIGNATURE), page, point, pageWidth, pageHeight)
        perform(ViewerEditSession.Action.Add(mark))
        framed = ViewerFramedMark(mark, emptySet())
    }

    fun tapFormMark(page: Int, point: ViewerTextPoint, pageWidth: Float, pageHeight: Float, tolerance: Float): Boolean {
        if (!isActive || paused || settings.tool != ViewerEditTool.FORM_MARK) return false
        if (framed != null) {
            releaseFramed()
            return false
        }
        cancelGesture()
        val found = framedAt(page, point, tolerance) { it.formMark }
        if (found != null) {
            framed = found
            rememberForm(found.mark)
            return false
        }
        val tool = ViewerEditTool.FORM_MARK
        val mark = ViewerFormMarks.place(
            settings.formSymbol, settings.color(tool), settings.width(tool), ViewerFormMarks.DEFAULT_SIZE, page, point, pageWidth, pageHeight
        )
        perform(ViewerEditSession.Action.Add(mark))
        framed = ViewerFramedMark(mark, emptySet())
        return true
    }

    fun grabFramed(page: Int, point: ViewerTextPoint, handleReach: Float, tolerance: Float, margin: Float): Boolean {
        val current = framed ?: return false
        if (!isActive || paused || current.mark.page != page) return false
        val frame = ViewerSignaturePlacement.framed(current.box, margin)
        val grip = ViewerSignaturePlacement.gripAt(frame, point, handleReach, tolerance, current.mark.kind.stretches) ?: return false
        cancelGesture()
        framedDrag = FramedDrag(current, point, grip)
        startPreview(current)
        return true
    }

    internal val framedGrip: ViewerFrameGrip?
        get() = framedDrag?.grip

    private fun startPreview(base: ViewerFramedMark) {
        movedFramed = base.mark
        if (base.saved.isNotEmpty()) {
            pendingSaved = base.saved
            sync()
        }
        raise()
    }

    fun dragFramed(point: ViewerTextPoint, pageWidth: Float, pageHeight: Float) {
        val drag = framedDrag ?: return
        val base = drag.framed
        val mark = ViewerSignaturePlacement.intoPage(base.mark, base.body, drag.start, pageWidth, pageHeight)
        val body = if (mark === base.mark) base.body else ViewerFramedMark(mark, emptySet()).body
        val corner = ViewerTextPoint(body[2] + point.x - drag.start.x, body[3] + point.y - drag.start.y)
        movedFramed = when (drag.grip) {
            ViewerFrameGrip.MOVE ->
                ViewerSignaturePlacement.moved(mark, body, point.x - drag.start.x, point.y - drag.start.y, pageWidth, pageHeight)
            ViewerFrameGrip.CORNER -> if (mark.kind.formMark) {
                ViewerFormMarks.resized(mark, body, corner, pageWidth, pageHeight)
            } else {
                ViewerSignaturePlacement.resized(mark, body, corner, pageWidth, pageHeight)
            }
            ViewerFrameGrip.WIDTH, ViewerFrameGrip.HEIGHT ->
                ViewerFormMarks.stretched(mark, body, drag.grip, corner, pageWidth, pageHeight)
        }
        raise()
    }

    fun endFramedDrag() {
        val drag = framedDrag ?: return
        framedDrag = null
        finishPreview(drag.framed, movedFramed)
    }

    private fun finishPreview(base: ViewerFramedMark, moved: ViewerMark?) {
        movedFramed = null
        val hidSaved = pendingSaved.isNotEmpty()
        pendingSaved = emptySet()
        if (moved != null) replaceFramed(base, moved)
        if (hidSaved) sync()
    }

    private fun restyleFramed(change: (ViewerMark) -> ViewerMark) {
        val current = framed?.takeIf { it.mark.kind.formMark } ?: return
        if (replaceFramed(current, change(current.mark)) && current.saved.isNotEmpty()) sync()
    }

    private fun replaceFramed(base: ViewerFramedMark, changed: ViewerMark): Boolean {
        val old = base.mark
        val same = changed.kind == old.kind && changed.color == old.color && abs(changed.width - old.width) <= ViewerMarkPath.UNSAVABLE_SHIFT
        if (same && changed.path.standsWhere(old.path, ViewerMarkPath.SAME_PLACE)) return false
        val unsaved = if (base.saved.isEmpty()) setOf(base.added) else emptySet()
        perform(ViewerEditSession.Action.Replace(unsaved, base.saved, changed))
        framed = ViewerFramedMark(changed, emptySet())
        if (changed.kind.formMark) rememberForm(changed)
        return true
    }

    fun releaseFramed() {
        if (framedDrag != null) cancelGesture()
        framed = null
    }

    private fun framedAt(page: Int, point: ViewerTextPoint, tolerance: Float, accepts: (ViewerMarkKind) -> Boolean): ViewerFramedMark? {
        fun hits(mark: ViewerMark) = accepts(mark.kind) && ViewerSignaturePlacement.inside(ViewerFramedMark.boxOf(mark), point, tolerance)
        return when (val top = topmost(page, point, tolerance, ::hits) { accepts(it.kind) && hits(ViewerMark(page, it.kind, it.color, it.width, it.path)) }) {
            null -> null
            is Topmost.Added -> ViewerFramedMark(top.piece, emptySet(), top.mark)
            is Topmost.Saved -> ViewerFramedMark(top.piece.let { ViewerMark(page, it.kind, it.color, it.width, it.path) }, refsOf(page, top.piece.id))
        }
    }

    private fun topmost(
        page: Int,
        point: ViewerTextPoint,
        tolerance: Float,
        hitsAdded: (ViewerMark) -> Boolean,
        hitsSaved: (ViewerSavedMark) -> Boolean
    ): Topmost? {
        var found: Topmost? = null
        ViewerMarkOrder.fromTheBottom(
            loaded[page], addedMarks(page), state.places,
            onSaved = { entry ->
                if (state.isVisible(entry.ref)) {
                    entry.pieces.lastOrNull { hitsSaved(it) && ViewerMarkOrder.reaches(it.kind, lettersOf(it.text) ?: it.path, it.width, it.clip, point, tolerance) }
                        ?.let { found = Topmost.Saved(it) }
                }
            },
            onAdded = { mark, pieces ->
                pieces.lastOrNull { hitsAdded(it) && ViewerMarkOrder.reaches(it.kind, lettersOf(it.text) ?: it.path, it.width, it.raised?.clip, point, tolerance) }
                    ?.let { found = Topmost.Added(mark, it.uncut()) }
            }
        )
        return found
    }

    private fun lettersOf(text: ViewerMarkText?): ViewerMarkPath? = ViewerMarkOrder.lettersOf(text, textFonts)

    private fun refsOf(page: Int, id: String): Set<ViewerEditSession.SavedRef> =
        loaded[page]?.marks.orEmpty().filter { it.id == id }.map { ViewerEditSession.SavedRef(page, it.stream, it.id) }.filter(state::isVisible).toSet()

    fun tapText(page: Int, point: ViewerTextPoint, pageWidth: Float, pageHeight: Float, tolerance: Float) {
        if (!isActive || paused || settings.tool != ViewerEditTool.TEXT) return
        val fonts = textFonts ?: return
        val open = typing
        if (open != null) {
            val text = open.mark.text ?: return
            val box = ViewerTypedPlacement.shown(text, fonts.font(text.weight), open.pageWidth, open.pageHeight)
            if (open.mark.page == page && ViewerSignaturePlacement.inside(box, point, tolerance)) {
                placeCaret(page, point)
            } else {
                commitTyping()
            }
            return
        }
        cancelGesture()
        val found = textAt(page, point, tolerance, fonts, pageWidth, pageHeight)
        if (found != null) {
            rememberLook(found.mark)
            caretHandle = true
            showTyping(found)
            return
        }
        val weight = settings.weight
        val mark = ViewerTypedPlacement.placed(
            page, settings.color(ViewerEditTool.TEXT), "", weight, ViewerMarkText.DEFAULT_SIZE, point, fonts.font(weight), pageWidth, pageHeight
        )
        showTyping(ViewerTypingDraft(mark, 0, pageWidth, pageHeight))
    }

    fun typeText(text: String, cursor: Int, anchor: Int = cursor) {
        val open = settledBox() ?: return
        val fonts = textFonts ?: return
        val current = open.mark.text ?: return
        val font = fonts.font(current.weight)
        val filtered = ViewerTypedLayout.accepted(font, text)
        fun kept(at: Int) = ViewerTypedLayout.accepted(font, text.take(at.coerceIn(0, text.length))).length.coerceAtMost(filtered.length)
        val (accepted, caret) = ViewerTypedLayout.limited(current.text, filtered, kept(cursor))
        val start = if (accepted == filtered) kept(anchor) else caret
        if (accepted == current.text) {
            showSelection(open, start, caret)
            return
        }
        val mark = ViewerTypedPlacement.edited(open.mark, font, accepted, open.pageWidth, open.pageHeight)
        caretHandle = false
        showTyping(open.copy(mark = mark, cursor = caret, anchor = start, touch = false, changed = true))
    }

    fun placeCaret(page: Int, point: ViewerTextPoint) {
        val open = settledBox() ?: return
        val fonts = textFonts ?: return
        val text = open.mark.text ?: return
        if (open.mark.page != page) return
        val caret = ViewerTypedLayout.caretAt(fonts.font(text.weight), text, point)
        caretColumn = null
        caretHandle = true
        showSelection(open, caret, caret)
    }

    fun moveCaret(cursor: Int, anchor: Int = cursor) {
        val open = settledBox() ?: return
        val length = open.mark.text?.text?.length ?: return
        showSelection(open, anchor.coerceIn(0, length), cursor.coerceIn(0, length))
    }

    internal fun moveCaretByLine(step: ViewerLineStep, extends: Boolean) {
        val open = settledBox() ?: return
        val fonts = textFonts ?: return
        val text = open.mark.text ?: return
        val font = fonts.font(text.weight)
        val lines = text.lines(font)
        val (row, x) = ViewerTypedLayout.caret(font, text, open.cursor)
        val column = caretColumn?.takeIf { it.draft === open }?.x ?: x
        val target = step.from(row, lines.lastIndex)
        val cursor = when {
            target < 0 -> 0
            target > lines.lastIndex -> text.text.length
            else -> lines[target].caretNear(column)
        }
        val anchor = if (extends) open.anchor else cursor
        if (cursor != open.cursor || anchor != open.anchor) showSelection(open, anchor, cursor)
        caretColumn = typing?.takeIf { target in lines.indices }?.let { CaretColumn(it, column) }
    }

    private fun showSelection(open: ViewerTypingDraft, anchor: Int, cursor: Int) {
        if (cursor != open.cursor || anchor != open.anchor || open.touch) showTyping(open.copy(cursor = cursor, anchor = anchor, touch = false))
    }

    fun selectText(page: Int, point: ViewerTextPoint) {
        val open = settledBox() ?: return
        val fonts = textFonts ?: return
        val text = open.mark.text ?: return
        if (!isActive || paused || open.mark.page != page) return
        cancelGesture()
        val font = fonts.font(text.weight)
        val word = ViewerTypedWords.wordAt(font, text, point)
        val (low, high) = word ?: ViewerTypedLayout.caretAt(font, text, point).let { it to it }
        selectingAt = point
        caretHandle = word == null
        showTyping(open.copy(anchor = low, cursor = high, touch = true), selecting = TextSelecting(low..high))
    }

    fun longPressText(page: Int, point: ViewerTextPoint, pageWidth: Float, pageHeight: Float, tolerance: Float) {
        tapText(page, point, pageWidth, pageHeight, tolerance)
        selectText(page, point)
    }

    fun beginHandleDrag(handle: ViewerSelection.Handle, lift: Float = 0f) {
        val open = settledBox() ?: return
        if (paused || handleIndex(handle) == null) return
        cancelGesture()
        val fixed = when (handle) {
            ViewerSelection.Handle.START -> max(open.anchor, open.cursor)
            ViewerSelection.Handle.END -> min(open.anchor, open.cursor)
            ViewerSelection.Handle.CARET -> null
        }
        if (fixed == null) caretColumn = null
        selectingAt = null
        textSelecting = TextSelecting(fixed?.let { it..it }, lift)
    }

    fun dragSelection(page: Int, point: ViewerTextPoint) {
        val base = textSelecting ?: return
        val open = typing ?: return
        val fonts = textFonts ?: return
        val text = open.mark.text ?: return
        if (open.mark.page != page) return
        selectingAt = point
        val caret = ViewerTypedLayout.caretAt(fonts.font(text.weight), text, point)
        val fixed = base.fixed
        if (fixed == null) {
            if (caret != open.cursor) showTyping(open.copy(anchor = caret, cursor = caret), selecting = base)
            return
        }
        val (anchor, cursor) = ViewerTypedWords.extended(fixed.first, fixed.last, caret)
        if (anchor != open.anchor || cursor != open.cursor || !open.touch) showTyping(open.copy(anchor = anchor, cursor = cursor, touch = true), selecting = base)
    }

    fun endSelecting() {
        if (textSelecting == null) return
        if (holdsCaret) caretReveals++
        textSelecting = null
        val target = journal ?: return
        target.append(typingRecordFor(typing))
        compactJournal()
    }

    fun copyTyped(): String? {
        val open = settledBox() ?: return null
        val copied = open.selectedText ?: return null
        val end = max(open.anchor, open.cursor)
        showSelection(open, end, end)
        return copied
    }

    fun cutTyped(): String? {
        val open = typing ?: return null
        val text = open.mark.text?.text ?: return null
        if (!open.hasSelection) return null
        val start = min(open.anchor, open.cursor)
        val end = max(open.anchor, open.cursor)
        typeText(text.removeRange(start, end), start)
        return text.substring(start, end)
    }

    fun pasteTyped(clip: String) {
        val open = typing ?: return
        val text = open.mark.text?.text ?: return
        val start = min(open.anchor, open.cursor)
        val end = max(open.anchor, open.cursor)
        typeText(text.substring(0, start) + clip + text.substring(end), start + clip.length)
    }

    fun deselectTyped() {
        val open = settledBox() ?: return
        caretHandle = false
        showSelection(open, open.cursor, open.cursor)
    }

    fun tapCaretHandle() {
        val open = settledBox() ?: return
        if (showsCaretHandle) showTyping(open.copy(touch = !open.touch))
    }

    fun selectAllTyped() {
        val open = settledBox() ?: return
        val length = open.mark.text?.text?.length ?: return
        if (open.anchor != 0 || open.cursor != length || !open.touch) showTyping(open.copy(anchor = 0, cursor = length, touch = true))
    }

    fun leaveTouch() {
        val open = settledBox() ?: return
        if (open.touch) showTyping(open.copy(touch = false))
    }

    val grabsCorner: Boolean
        get() = textDrag?.resize == true

    fun grabText(page: Int, point: ViewerTextPoint, handleReach: Float, tolerance: Float, margin: Float): Boolean {
        val open = typing ?: return false
        val fonts = textFonts ?: return false
        val text = open.mark.text ?: return false
        if (!isActive || paused || open.mark.page != page) return false
        val frame = ViewerSignaturePlacement.framed(ViewerTypedPlacement.shown(text, fonts.font(text.weight), open.pageWidth, open.pageHeight), margin)
        val resize = ViewerSignaturePlacement.onHandle(frame, point, handleReach)
        if (!resize && !ViewerSignaturePlacement.inside(frame, point, tolerance)) return false
        cancelGesture()
        textDrag = TextDrag(open, point, resize)
        draggedText = open.mark
        return true
    }

    fun startTextDragAt(point: ViewerTextPoint) {
        textDrag = textDrag?.let { TextDrag(it.draft, point, it.resize) }
    }

    fun dragText(point: ViewerTextPoint) {
        val drag = textDrag ?: return
        val fonts = textFonts ?: return
        val base = drag.draft
        val font = fonts.font(base.mark.text?.weight ?: return)
        val mark = ViewerTypedPlacement.intoPage(base.mark, font, drag.start, base.pageWidth, base.pageHeight)
        val text = mark.text ?: return
        val dx = point.x - drag.start.x
        val dy = point.y - drag.start.y
        draggedText = if (drag.resize) {
            val frame = ViewerTypedPlacement.shown(text, font, base.pageWidth, base.pageHeight)
            ViewerTypedPlacement.resized(mark, font, ViewerTextPoint(frame[2] + dx, frame[3] + dy), base.pageWidth, base.pageHeight)
        } else {
            ViewerTypedPlacement.moved(mark, font, dx, dy, base.pageWidth, base.pageHeight)
        }
    }

    fun endTextDrag() {
        val drag = textDrag ?: return
        val moved = draggedText
        textDrag = null
        draggedText = null
        if (moved == null || moved === drag.draft.mark || typing !== drag.draft) return
        val fonts = textFonts ?: return
        val before = drag.draft.mark.text ?: return
        val after = moved.text ?: return
        if (ViewerTypedPlacement.standsWhere(before, after, fonts)) return
        showStepped(drag.draft, drag.draft.copy(mark = moved))
    }

    fun commitTyping() {
        val open = settledBox() ?: return
        textDrag = null
        draggedText = null
        val text = open.mark.text?.text.orEmpty()
        val step = when {
            text.isBlank() -> if (open.isNew) null else ViewerEditSession.Action.Erase(open.editing, open.saved)
            open.isNew -> ViewerEditSession.Action.Add(open.mark)
            isTyped(open) -> ViewerEditSession.Action.Replace(open.editing, open.saved, open.mark)
            else -> null
        }
        showTyping(null, step)
    }

    private fun showTyping(
        draft: ViewerTypingDraft?,
        step: ViewerEditSession.Action? = null,
        selecting: TextSelecting? = null,
        previewsWeight: Boolean = false
    ) {
        val before = typing
        val hidden = before?.saved.orEmpty()
        val refs = step?.let(::performed)
        typing = draft
        textSelecting = selecting
        if (weightDrag != null && !previewsWeight) weightDrag = draft
        if (draft != null && selecting == null && (draft.mark !== before?.mark || draft.cursor != before.cursor)) caretReveals++
        val target = journal
        if (target != null && selecting == null) {
            val box = typingRecordFor(draft)
            target.append(if (step == null || refs == null) box else ViewerEditRecord.Performed(step, refs, box))
            compactJournal()
        }
        if (hidden != draft?.saved.orEmpty()) sync()
        if (step != null) raise()
    }

    private fun showStepped(before: ViewerTypingDraft, after: ViewerTypingDraft) {
        if (after.mark.text?.text.isNullOrBlank()) {
            showTyping(after.copy(changed = true))
            return
        }
        var base = before
        if (isTyped(before)) {
            val typed = if (before.isNew) {
                ViewerEditSession.Action.Add(before.mark)
            } else {
                ViewerEditSession.Action.Replace(before.editing, before.saved, before.mark)
            }
            base = before.copy(editing = setOf(before.mark), saved = emptySet(), changed = false)
            showTyping(base, typed)
        }
        val step = ViewerEditSession.Action.Replace(base.editing, base.saved, after.mark)
        showTyping(after.copy(editing = setOf(after.mark), saved = emptySet(), changed = false), step)
    }

    private fun textAt(
        page: Int,
        point: ViewerTextPoint,
        tolerance: Float,
        fonts: ViewerTextFonts,
        pageWidth: Float,
        pageHeight: Float
    ): ViewerTypingDraft? {
        fun hits(text: ViewerMarkText?) =
            text != null && ViewerSignaturePlacement.inside(ViewerTypedPlacement.frame(text, fonts.font(text.weight)), point, tolerance)
        fun draft(mark: ViewerMark, text: ViewerMarkText, editing: Set<ViewerMark>, saved: Set<ViewerEditSession.SavedRef>) =
            ViewerTypingDraft(mark, ViewerTypedLayout.caretAt(fonts.font(text.weight), text, point), pageWidth, pageHeight, editing, saved)
        return when (val top = topmost(page, point, tolerance, { hits(it.text) }) { it.kind == ViewerMarkKind.TYPED && hits(it.text) }) {
            null -> null
            is Topmost.Added -> draft(top.piece, requireNotNull(top.piece.text), editing = setOf(top.mark), saved = emptySet())
            is Topmost.Saved -> {
                val text = requireNotNull(top.piece.text).let { it.copy(text = ViewerTypedLayout.accepted(fonts.font(it.weight), it.text)) }
                val mark = ViewerMark(page, ViewerMarkKind.TYPED, top.piece.color, 0f, top.piece.path, text)
                draft(mark, text, editing = emptySet(), saved = refsOf(page, top.piece.id))
            }
        }
    }

    fun beginStroke(page: Int, point: ViewerTextPoint, minDistance: Float, textTolerance: Float) {
        if (!isActive || paused) return
        cancelGesture()
        val tool = settings.tool
        if (!tool.draws) return
        val wavy = tool == ViewerEditTool.UNDERLINE && settings.underlineStyle == ViewerUnderlineStyle.WAVY
        val started = Stroke(page, tool, settings.color(tool), settings.width(tool), wavy, ViewerStrokeBuilder(minDistance))
        started.builder.add(point.x, point.y)
        stroke = started
        if (tool == ViewerEditTool.PEN) {
            started.mode = Mode.FREE
            wet = started.freehand()
        } else {
            if (!tool.onlyOnText) wet = started.freehand()
            decide(started, point, textTolerance)
        }
    }

    val isStroking: Boolean
        get() = stroke != null

    val isDeciding: Boolean
        get() = stroke?.mode == Mode.UNDECIDED

    fun abandonStroke() {
        stroke = null
        wet = null
    }

    fun extendStroke(point: ViewerTextPoint) {
        val current = stroke ?: return
        current.last = point
        if (!current.builder.add(point.x, point.y)) return
        when (current.mode) {
            Mode.FREE -> wet = current.freehand()
            Mode.TEXT -> requestRectangles(current, point)
            Mode.UNDECIDED -> if (!current.tool.onlyOnText) wet = current.freehand()
        }
    }

    fun endStroke() {
        val current = stroke ?: return
        current.last?.let { current.builder.finish(it.x, it.y) }
        current.ending = true
        when (current.mode) {
            Mode.FREE -> commit(current)
            Mode.TEXT -> if (current.job?.isActive != true) commit(current)
            Mode.UNDECIDED -> Unit
        }
    }

    fun cancelGesture() {
        stroke?.job?.cancel()
        stroke = null
        wet = null
        eraser = null
        framedDrag = null
        restyleBase = null
        movedFramed = null
        textDrag = null
        draggedText = null
        pendingMarks = emptySet()
        if (pendingSaved.isNotEmpty()) {
            pendingSaved = emptySet()
            sync()
        }
        endSelecting()
    }

    fun beginErase(page: Int, point: ViewerTextPoint, tolerance: Float) {
        if (!isActive || paused) return
        cancelGesture()
        eraser = Eraser(page, point, tolerance)
        eraseAt(page, point, tolerance)
    }

    fun extendErase(page: Int, point: ViewerTextPoint) {
        val current = eraser ?: return
        if (page == current.page) {
            for ((x, y) in ViewerMarkHit.sweep(current.last.x, current.last.y, point.x, point.y, current.tolerance)) {
                eraseAt(page, ViewerTextPoint(x, y), current.tolerance)
            }
        } else {
            eraseAt(page, point, current.tolerance)
        }
        current.page = page
        current.last = point
    }

    fun endErase() {
        if (eraser == null) return
        val marks = pendingMarks
        val saved = pendingSaved
        eraser = null
        if (marks.isEmpty() && saved.isEmpty()) return
        perform(ViewerEditSession.Action.Erase(marks, saved))
        pendingMarks = emptySet()
        pendingSaved = emptySet()
    }

    fun eraseVisible(pages: Set<Int>) {
        if (!isActive || pages.isEmpty()) return
        commitTyping()
        releaseFramed()
        cancelGesture()
        val anything = pages.any { page ->
            state.added[page].orEmpty().isNotEmpty() || (!state.isBlank(page) && loaded[page]?.streams?.isNotEmpty() == true)
        }
        if (!anything) return
        perform(ViewerEditSession.Action.Blank(pages))
        sync()
    }

    fun eraseAll() {
        if (!isActive || (state.blankAll && state.added.isEmpty())) return
        commitTyping()
        releaseFramed()
        cancelGesture()
        perform(ViewerEditSession.Action.Blank(null))
        sync()
    }

    fun undo() {
        commitTyping()
        if (!state.canUndo) return
        releaseFramed()
        cancelGesture()
        moved(session.undo())
        sync()
    }

    fun redo() {
        commitTyping()
        if (!state.canRedo) return
        releaseFramed()
        cancelGesture()
        moved(session.redo())
        sync()
    }

    fun plan(): ViewerEditPlan {
        val plan = state.plan()
        val raisedPages = state.places.keys.map { it.page }.toSet()
        val added = LinkedHashMap<Int, List<ViewerMark>>()
        val erased = LinkedHashMap(plan.erased)
        for (page in plan.added.keys + raisedPages) {
            val pieces = if (page in raisedPages) {
                val written = ViewerMarkOrder.written(loaded[page], state.added[page].orEmpty(), state.places, state::isVisible)
                for ((_, stream, id) in written.raised) erased[stream] = erased[stream].orEmpty() + id
                written.marks
            } else {
                plan.added.getValue(page).flatMap { loaded[page]?.piecesOf(it, null) ?: listOf(it) }
            }
            if (pieces.isNotEmpty()) added[page] = pieces
        }
        return ViewerEditPlan(added, erased, plan.blankPages, plan.blankAll, plan.erasedPages)
    }

    fun discard() {
        cancelGesture()
        typing = null
        framed = null
        signatures.close()
        paused = false
        rowOpen = false
        panel = null
        question = null
        state = session.clear()
        raised.clear()
        isActive = false
        forgetJournal()
        journal?.discard()
        sync()
    }

    fun saved() {
        cancelGesture()
        typing = null
        framed = null
        signatures.close()
        paused = false
        rowOpen = false
        panel = null
        question = null
        state = session.clear()
        raised.clear()
        isActive = false
    }

    private fun perform(action: ViewerEditSession.Action) {
        val refs = performed(action)
        raise()
        val target = journal ?: return
        target.append(ViewerEditRecord.Performed(action, refs))
        compactJournal()
    }

    private fun performed(action: ViewerEditSession.Action): IntArray {
        if (journal == null) {
            state = session.perform(action)
            return IntArray(0)
        }
        val dropped = session.redoActions().sumOf(ViewerEditJournalFormat::weight)
        val refs = session.refsOf(action)
        state = session.perform(action)
        journalLive += ViewerEditJournalFormat.weight(action) - dropped
        journalDead += dropped
        return refs
    }

    private fun moved(next: ViewerEditSession.State) {
        state = next
        raise()
        val target = journal ?: return
        journalDead += ViewerEditJournalFormat.MOVE_WEIGHT
        target.append(ViewerEditRecord.Moved(session.position))
        compactJournal()
    }

    private fun recordPad(record: ViewerEditRecord) {
        val target = journal ?: return
        val weight = ViewerEditJournalFormat.weight(record)
        when (record) {
            is ViewerEditRecord.PadOpened, is ViewerEditRecord.PadStroke -> {
                journalPad += weight
                journalLive += weight
            }
            ViewerEditRecord.PadCleared, ViewerEditRecord.PadClosed -> {
                journalLive -= journalPad
                journalDead += journalPad + weight
                journalPad = 0L
            }
            else -> journalDead += weight
        }
        target.append(record)
        compactJournal()
    }

    private fun compactJournal() {
        if (journalDead > journalLive && journalDead > COMPACT_BYTES) rewriteJournal()
    }

    private fun rewriteJournal() {
        val target = journal ?: return
        val records = session.records().toMutableList()
        val padRecord = signatures.pad?.let { ViewerEditRecord.PadOpened(it.slot, it.widthIndex, it.strokes) }
        padRecord?.let(records::add)
        val typingRecord = typing?.let { ViewerEditRecord.Typing(it, session.refsOf(it.editing)) }
        typingRecord?.let(records::add)
        target.rewrite(records)
        journalLive = records.sumOf(ViewerEditJournalFormat::weight)
        journalDead = 0L
        journalPad = padRecord?.let(ViewerEditJournalFormat::weight) ?: 0L
        journalTyping = typingRecord?.let(ViewerEditJournalFormat::weight) ?: 0L
    }

    private fun typingRecordFor(draft: ViewerTypingDraft?): ViewerEditRecord.Typing {
        val record = ViewerEditRecord.Typing(draft, draft?.let { session.refsOf(it.editing) } ?: IntArray(0))
        val weight = ViewerEditJournalFormat.weight(record)
        journalLive -= journalTyping
        journalDead += journalTyping
        if (draft != null) {
            journalTyping = weight
            journalLive += weight
        } else {
            journalTyping = 0L
            journalDead += weight
        }
        return record
    }

    private fun forgetJournal() {
        journalLive = 0L
        journalDead = 0L
        journalPad = 0L
        journalTyping = 0L
    }

    private fun update(next: ViewerEditSettings) {
        if (next == settings) return
        settings = next
        onSettingsChanged(next)
    }

    private fun decide(current: Stroke, start: ViewerTextPoint, tolerance: Float) {
        val doc = document
        if (doc == null) {
            if (current.tool.onlyOnText) stroke = null else current.mode = Mode.FREE
            return
        }
        current.job = scope.launch {
            val anchor = try {
                doc.word(current.page, start, tolerance)?.let { word -> doc.caret(current.page, start)?.point ?: word.from }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
            if (stroke !== current) return@launch
            if (anchor == null) {
                if (current.tool.onlyOnText) {
                    stroke = null
                    return@launch
                }
                current.mode = Mode.FREE
                wet = current.freehand()
                if (current.ending) commit(current)
                return@launch
            }
            current.mode = Mode.TEXT
            current.anchor = anchor
            wet = null
            current.job = null
            val last = current.last
            if (last != null) requestRectangles(current, last) else if (current.ending) commit(current)
        }
    }

    private fun requestRectangles(current: Stroke, point: ViewerTextPoint) {
        current.target = point
        if (current.job?.isActive == true) return
        val doc = document ?: return
        val anchor = current.anchor ?: return
        current.job = scope.launch {
            while (true) {
                val target = current.target ?: break
                current.target = null
                val found = try {
                    doc.caret(current.page, target)?.point?.let { caret ->
                        if (current.tool.onlyOnText) doc.baselines(current.page, anchor, caret) else doc.highlight(current.page, anchor, caret).corners
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    null
                } ?: continue
                if (stroke !== current) return@launch
                current.text = found
                wet = current.textMark()
            }
            if (stroke === current && current.ending) commit(current)
        }
    }

    private fun commit(current: Stroke) {
        if (stroke !== current) return
        stroke = null
        val mark = when (current.mode) {
            Mode.FREE, Mode.UNDECIDED -> current.freehand()
            Mode.TEXT -> current.textMark()
        }
        wet = null
        if (mark != null) perform(ViewerEditSession.Action.Add(mark))
    }

    private fun eraseAt(page: Int, point: ViewerTextPoint, tolerance: Float) {
        val hitMarks = addedMarks(page).filter { mark ->
            (loaded[page]?.piecesOf(mark, state.places[mark]) ?: listOf(mark)).any {
                ViewerMarkOrder.touches(it.kind, it.path, it.width, it.raised?.clip, point, tolerance, lettersOf(it.text))
            }
        }
        if (hitMarks.isNotEmpty()) pendingMarks = pendingMarks + hitMarks
        val marks = loaded[page] ?: return
        val found = LinkedHashSet<ViewerEditSession.SavedRef>()
        for (saved in marks.marks) {
            val ref = ViewerEditSession.SavedRef(page, saved.stream, saved.id)
            if (ref in pendingSaved || ref in found || !state.isVisible(ref)) continue
            if (ViewerMarkOrder.touches(saved.kind, saved.path, saved.width, saved.clip, point, tolerance, lettersOf(saved.text))) {
                marks.marks.filter { it.id == saved.id }.forEach { found += ViewerEditSession.SavedRef(page, it.stream, it.id) }
            }
        }
        if (found.isEmpty()) return
        pendingSaved = pendingSaved + found
        sync()
    }

    private fun desired(page: Int, stream: Int): ViewerStreamEdit {
        val base = state.streamEdit(page, stream)
        if (base.blank) return base
        val hidden = typing?.saved.orEmpty()
        val extra = (pendingSaved + hidden + shownOn(page).raised).filter { it.stream == stream }.map { it.id }
        return if (extra.isEmpty()) base else ViewerStreamEdit(false, base.erased + extra)
    }

    private fun sync() {
        val src = source ?: return
        scope.launch {
            mutex.withLock {
                if (source !== src) return@withLock
                val diff = LinkedHashMap<Int, ViewerStreamEdit>()
                val pages = HashSet<Int>()
                for ((page, marks) in loaded) {
                    for (stream in marks.streams) {
                        val wanted = desired(page, stream)
                        if (wanted != (applied[stream] ?: ViewerStreamEdit.ORIGINAL)) {
                            diff[stream] = wanted
                            pages += page
                        }
                    }
                }
                val blankAll = state.blankAll
                val refreshAll = blankAll != appliedBlankAll
                if (diff.isEmpty() && !refreshAll) return@withLock
                try {
                    if (diff.isNotEmpty()) src.editStreams(diff)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    if (source === src) onFailure(e.message ?: e::class.simpleName.orEmpty())
                    return@withLock
                }
                if (source !== src) return@withLock
                for ((stream, edit) in diff) if (edit.isOriginal) applied.remove(stream) else applied[stream] = edit
                appliedBlankAll = blankAll
                onPagesChanged(if (refreshAll) null else pages)
            }
        }
    }

    private fun load(range: IntRange) {
        val src = source ?: return
        for (page in range) {
            if (page in loaded || page in loading) continue
            val job = scope.launch(start = CoroutineStart.LAZY) {
                try {
                    mutex.withLock {
                        if (source !== src) return@withLock
                        val blank = state.isBlank(page)
                        val marks = try {
                            src.pageMarks(page, blank)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            ViewerPageMarks.NONE
                        }
                        if (source !== src) return@withLock
                        loaded[page] = ViewerSavedPage(page, marks) { textFonts }
                        if (blank) {
                            marks.streams.forEach { applied[it] = ViewerStreamEdit.BLANK }
                            if (marks.streams.isNotEmpty()) onPagesChanged(setOf(page))
                        }
                    }
                } finally {
                    if (source === src) loading.remove(page)
                }
                raise()
                sync()
            }
            loading[page] = job
            job.start()
        }
    }

    private fun reset() {
        loading.values.forEach { it.cancel() }
        loading.clear()
        loaded.clear()
        raised.clear()
        shown.clear()
        applied.clear()
        appliedBlankAll = false
        stroke?.job?.cancel()
        stroke = null
        eraser = null
        wet = null
        pendingMarks = emptySet()
        pendingSaved = emptySet()
        framedDrag = null
        restyleBase = null
        movedFramed = null
        textDrag = null
        weightDrag = null
        caretColumn = null
        caretHandle = false
        textSelecting = null
        draggedText = null
        typing = null
        framed = null
        signatures.close()
        state = session.clear()
        forgetJournal()
        isActive = false
        paused = false
        rowOpen = false
        panel = null
        question = null
        document = null
        source = null
    }

    private enum class Mode { UNDECIDED, FREE, TEXT }

    private class Stroke(
        val page: Int,
        val tool: ViewerEditTool,
        val color: Int,
        val width: Float,
        val wavy: Boolean,
        val builder: ViewerStrokeBuilder
    ) {
        var mode = Mode.UNDECIDED
        var ending = false
        var last: ViewerTextPoint? = null
        var anchor: ViewerTextPoint? = null
        var target: ViewerTextPoint? = null
        var text: FloatArray? = null
        var job: Job? = null

        fun freehand(): ViewerMark {
            val kind = if (tool == ViewerEditTool.PEN) ViewerMarkKind.PEN else ViewerMarkKind.HIGHLIGHTER
            return ViewerMark(page, kind, color, width, builder.path())
        }

        fun textMark(): ViewerMark? {
            val shown = text?.takeIf { it.isNotEmpty() } ?: return null
            if (tool.onlyOnText) {
                val kind = if (tool == ViewerEditTool.UNDERLINE) ViewerMarkKind.UNDERLINE else ViewerMarkKind.STRIKETHROUGH
                return ViewerMark(page, kind, color, 0f, ViewerTextLines.path(shown, kind, wavy, ViewerTextLines.MARKS))
            }
            return ViewerMark(page, ViewerMarkKind.TEXT_HIGHLIGHT, color, 0f, ViewerMarkPath.quads(shown))
        }
    }

    private class Eraser(var page: Int, var last: ViewerTextPoint, val tolerance: Float)

    private sealed interface Topmost {
        class Added(val mark: ViewerMark, val piece: ViewerMark) : Topmost

        class Saved(val piece: ViewerSavedMark) : Topmost
    }

    private class FramedDrag(val framed: ViewerFramedMark, val start: ViewerTextPoint, val grip: ViewerFrameGrip)

    private class TextDrag(val draft: ViewerTypingDraft, val start: ViewerTextPoint, val resize: Boolean)

    private class TextSelecting(val fixed: IntRange?, val lift: Float = 0f)

    private class CaretColumn(val draft: ViewerTypingDraft, val x: Float)

    private companion object {
        const val COMPACT_BYTES = 64L * 1024
        const val NOT_IN_PALETTE = -1
    }
}

enum class ViewerEditPanel { COLORS, WIDTH, STYLE, SIGNATURES, MARKS }

enum class ViewerEditQuestion { EXIT, ERASE_ALL }

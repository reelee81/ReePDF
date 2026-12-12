package hu.reelee81.reepdf.viewer

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.selection.triStateToggleable
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.times
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.toSize
import androidx.compose.ui.zIndex
import hu.reelee81.reepdf.core.MainListButtons
import hu.reelee81.reepdf.core.MainListColumns
import hu.reelee81.reepdf.viewer.resources.Res
import hu.reelee81.reepdf.viewer.resources.crop_title
import hu.reelee81.reepdf.viewer.resources.delete
import hu.reelee81.reepdf.viewer.resources.delete_selected_pages
import hu.reelee81.reepdf.viewer.resources.go_to_list_end
import hu.reelee81.reepdf.viewer.resources.go_to_list_start
import hu.reelee81.reepdf.viewer.resources.page_size_cm_by_cm
import hu.reelee81.reepdf.viewer.resources.position
import hu.reelee81.reepdf.viewer.resources.position_selected_pages
import hu.reelee81.reepdf.viewer.resources.rotate_left
import hu.reelee81.reepdf.viewer.resources.rotate_selected_pages_left
import hu.reelee81.reepdf.viewer.resources.select
import hu.reelee81.reepdf.viewer.resources.selection_partial
import hu.reelee81.reepdf.viewer.resources.selection_select_all
import kotlin.math.roundToInt
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource

interface MainListActions {
    fun open(slot: Int)
    fun crop(slot: Int)
}

@Composable
internal expect fun twoDecimals(value: Float): String

@Composable
fun MainListCard(
    screen: MainScreenState,
    view: MainListView,
    actions: MainListActions,
    fontFamily: FontFamily,
    tooltip: (String, IntRect) -> Unit,
    pressed: () -> Unit,
    modifier: Modifier = Modifier
) {
    val style = rememberMainListStyle(fontFamily)
    val tooltips = remember(tooltip) { ViewerTooltipState(tooltip) }
    val reorder = remember(screen, view, style) { MainListReorder(screen, view, style.metrics) }
    CompositionLocalProvider(LocalViewerTooltip provides tooltips) {
        Column(modifier.fillMaxWidth().onPlaced { tooltips.host = it }.background(style.colors.listCard)) {
            MainListHeader(screen, view, style)
            MainListGrid(screen, view, actions, style, reorder, pressed)
        }
    }
}

fun mainThumbnailBox(density: Density): IntSize = with(density) { IntSize(THUMB_WIDTH.roundToPx(), THUMB_HEIGHT.roundToPx()) }

internal fun fittedThumbnail(image: IntSize, box: IntSize): IntRect {
    val source = image.toSize()
    val scaled = source * ContentScale.Fit.computeScaleFactor(source, box.toSize())
    val size = IntSize(scaled.width.roundToInt(), scaled.height.roundToInt())
    return IntRect(Alignment.Center.align(size, box, LayoutDirection.Ltr), size)
}

@Stable
internal class MainListMetrics(private val density: Density) {
    private val thumb = mainThumbnailBox(density)
    val icon = px(ICON)
    val thumbWidth = thumb.width
    val thumbHeight = thumb.height
    val smallButton = px(SMALL_BUTTON)
    val largeButton = px(LARGE_BUTTON)
    val gap = px(CELL_GAP)
    val bottom = px(CELL_BOTTOM)
    val side = px(LIST_SIDE)
    val maxDragStep = px(MAX_DRAG_STEP)
    val scrollerMargin = px(SCROLLER_MARGIN)
    val scrollerSide = px(SCROLLER_SIDE)
    val scrollerWidth = px(SCROLLER_WIDTH)
    val scrollerHeight = px(SCROLLER_HEIGHT)

    fun track(height: Int): MainListTrack = MainListTrack(scrollerMargin, scrollerSide, scrollerWidth, scrollerHeight, height)

    fun text(color: Color, fontFamily: FontFamily): TextStyle = TextStyle(
        color = color,
        fontSize = with(density) { TEXT.toSp() },
        letterSpacing = LETTER_SPACING,
        fontFamily = fontFamily,
        fontWeight = FontWeight.Normal,
        textAlign = TextAlign.Center
    )

    private fun px(dp: Dp): Int = with(density) { dp.roundToPx() }
}

@Stable
private class MainListStyle(
    val colors: ViewerColors,
    val metrics: MainListMetrics,
    val text: TextStyle,
    val icons: MainListIcons,
    val texts: MainListTexts
)

private data class MainListIcons(
    val rotate: Painter,
    val close: Painter,
    val crop: Painter,
    val checkOn: Painter,
    val checkOff: Painter,
    val checkBox: Painter,
    val checkMark: Painter,
    val listStart: Painter,
    val listEnd: Painter,
    val delete: Painter,
    val scroller: Painter,
    val positions: List<Painter>
)

private data class MainListTexts(
    val rotate: String,
    val delete: String,
    val select: String,
    val crop: String,
    val position: String,
    val selectAll: String,
    val someSelected: String,
    val start: String,
    val end: String,
    val positionSelected: String,
    val rotateSelected: String,
    val deleteSelected: String
)

@Composable
private fun rememberMainListStyle(fontFamily: FontFamily): MainListStyle {
    val density = LocalDensity.current
    val colors = if (isSystemInDarkTheme()) ViewerColors.dark else ViewerColors.light
    val icons = MainListIcons(
        rotate = rememberVectorPainter(ViewerIcons.rotateLeft),
        close = rememberVectorPainter(ViewerIcons.close),
        crop = rememberVectorPainter(ViewerIcons.crop),
        checkOn = rememberVectorPainter(ViewerIcons.checkOn),
        checkOff = rememberVectorPainter(ViewerIcons.checkOff),
        checkBox = rememberVectorPainter(ViewerIcons.checkBox),
        checkMark = rememberVectorPainter(ViewerIcons.checkMark),
        listStart = rememberVectorPainter(ViewerIcons.listStart),
        listEnd = rememberVectorPainter(ViewerIcons.listEnd),
        delete = rememberVectorPainter(ViewerIcons.delete),
        scroller = rememberVectorPainter(ViewerIcons.scrollButton),
        positions = ViewerIcons.POSITION_PATHS.indices.map { rememberVectorPainter(ViewerIcons.position(it)) }
    )
    val texts = MainListTexts(
        rotate = stringResource(Res.string.rotate_left),
        delete = stringResource(Res.string.delete),
        select = stringResource(Res.string.select),
        crop = stringResource(Res.string.crop_title),
        position = stringResource(Res.string.position),
        selectAll = stringResource(Res.string.selection_select_all),
        someSelected = stringResource(Res.string.selection_partial),
        start = stringResource(Res.string.go_to_list_start),
        end = stringResource(Res.string.go_to_list_end),
        positionSelected = stringResource(Res.string.position_selected_pages),
        rotateSelected = stringResource(Res.string.rotate_selected_pages_left),
        deleteSelected = stringResource(Res.string.delete_selected_pages)
    )
    return remember(density, colors, fontFamily, icons, texts) {
        val metrics = MainListMetrics(density)
        MainListStyle(
            colors = colors,
            metrics = metrics,
            text = metrics.text(colors.thumbText, fontFamily),
            icons = icons,
            texts = texts
        )
    }
}

@Composable
private fun MainListHeader(screen: MainScreenState, view: MainListView, style: MainListStyle) {
    val list = screen.list
    val buttons = list.buttons
    val icons = style.icons
    val texts = style.texts
    val end = Modifier.width(HEADER).fillMaxHeight()
    val middle = Modifier.fillMaxHeight()
    Row(Modifier.fillMaxWidth().height(HEADER), horizontalArrangement = Arrangement.spacedBy(HEADER_GAP)) {
        HeaderCheck(list, buttons, style, end)
        HeaderButton("list_start", texts.start, icons.listStart, buttons.hasPages, style, middle.weight(1f)) {
            screen.unlessHeld { view.reveal(0) }
        }
        HeaderButton("position_select", texts.positionSelected, icons.positions[list.mainMark], buttons.selectionActions, style, middle.weight(1f)) {
            screen.dialogs.openPosition(list.selectedSlots(), fromMainWindow = true)
        }
        HeaderButton("rotate_left_select", texts.rotateSelected, icons.rotate, buttons.selectionActions, style, middle.weight(1f)) {
            screen.operations.rotateSelected()
        }
        HeaderButton("list_end", texts.end, icons.listEnd, buttons.hasPages, style, middle.weight(1f)) {
            screen.unlessHeld { if (list.count > 0) view.reveal(list.count - 1) }
        }
        HeaderButton("delete_select", texts.deleteSelected, icons.delete, buttons.selectionActions, style, end) {
            screen.operations.deleteSelected()
        }
    }
}

@Composable
private fun HeaderCheck(list: MainScreenList, buttons: MainListButtons, style: MainListStyle, modifier: Modifier) {
    val label = style.texts.selectAll
    val someSelected = style.texts.someSelected
    val state = headerCheckState(buttons)
    val boxColor = headerBoxColor(buttons, style.colors)
    val markColor = headerMarkColor(buttons, style.colors)
    val icons = style.icons
    val iconSize = style.metrics.icon
    Box(
        modifier.testTag("all_select")
            .viewerTooltip(label)
            .semantics {
                contentDescription = label
                if (state == ToggleableState.Indeterminate) stateDescription = someSelected
            }
            .triStateToggleable(state, enabled = buttons.hasPages, interactionSource = null, indication = null, role = Role.Checkbox) { list.toggleAll() }
            .drawBehind {
                drawIcon(if (state == ToggleableState.Off) icons.checkOff else icons.checkBox, boxColor, iconSize)
                if (state != ToggleableState.Off) drawIcon(icons.checkMark, markColor, iconSize)
            }
    )
}

internal fun headerCheckState(buttons: MainListButtons): ToggleableState = when {
    buttons.allSelected -> ToggleableState.On
    buttons.selectionActions -> ToggleableState.Indeterminate
    else -> ToggleableState.Off
}

internal fun headerBoxColor(buttons: MainListButtons, colors: ViewerColors): Color =
    if (buttons.hasPages) colors.listButton.default else colors.listButton.of(ReeColorState.DISABLED)

internal fun headerMarkColor(buttons: MainListButtons, colors: ViewerColors): Color =
    if (headerCheckState(buttons) == ToggleableState.Indeterminate) colors.listSomeSelected else colors.listButton.default

@Composable
private fun HeaderButton(
    tag: String,
    label: String,
    icon: Painter,
    enabled: Boolean,
    style: MainListStyle,
    modifier: Modifier,
    onClick: () -> Unit
) {
    val color = if (enabled) style.colors.listButton.default else style.colors.listButton.of(ReeColorState.DISABLED)
    val iconSize = style.metrics.icon
    Box(
        modifier.testTag(tag)
            .viewerTooltip(label)
            .semantics { contentDescription = label }
            .clickable(enabled = enabled, interactionSource = null, indication = null, role = Role.Button, onClick = onClick)
            .drawBehind { drawIcon(icon, color, iconSize) }
    )
}

@Composable
private fun MainListGrid(
    screen: MainScreenState,
    view: MainListView,
    actions: MainListActions,
    style: MainListStyle,
    reorder: MainListReorder,
    pressed: () -> Unit
) {
    val list = screen.list
    val density = LocalDensity.current
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val scroller = remember(view, style) { MainListScroller(list, view, style.metrics) }
    LaunchedEffect(view) {
        snapshotFlow { view.grid.layoutInfo }.collect { info ->
            screen.thumbnails.requestShown()
            view.laidOut(info)
        }
    }
    val height = view.height
    Box(Modifier.fillMaxWidth().height(if (height > 0) with(density) { height.toDp() } else LIST_HEIGHT)) {
        LazyVerticalGrid(
            columns = MainListGridCells,
            modifier = Modifier.testTag("list")
                .fillMaxSize()
                .pointerInput(reorder, scroller) { watchList(reorder, scroller, scope, haptics, pressed) },
            state = view.grid,
            contentPadding = PaddingValues(start = LIST_SIDE, top = LIST_TOP, end = LIST_SIDE, bottom = LIST_BOTTOM)
        ) {
            items(list.count, key = list.shownOrder()) { slot -> MainListItem(slot, screen, view, actions, style, reorder) }
        }
        Box(Modifier.matchParentSize().drawBehind { scroller.paint(this, style.icons.scroller, style.colors.listScroller) })
    }
}

private object MainListGridCells : GridCells {
    override fun Density.calculateCrossAxisCellSizes(availableSize: Int, spacing: Int): List<Int> =
        with(GridCells.Fixed(MainListColumns.count(availableSize.toDp().value))) { calculateCrossAxisCellSizes(availableSize, spacing) }
}

@Composable
private fun MainListItem(
    slot: Int,
    screen: MainScreenState,
    view: MainListView,
    actions: MainListActions,
    style: MainListStyle,
    reorder: MainListReorder
) {
    val cell = screen.list.cell(slot)
    val landscape = screen.fields.landscape
    val dragged = reorder.key == cell.group
    val sizeLabel = stringResource(
        Res.string.page_size_cm_by_cm,
        twoDecimals(cell.width / POINTS_PER_INCH * CM_PER_INCH),
        twoDecimals(cell.height / POINTS_PER_INCH * CM_PER_INCH)
    )
    val metrics = style.metrics
    Layout(
        content = {
            BasicText(cell.label, style = style.text)
            MainListThumb(slot, cell, landscape, screen, view, actions, style, reorder)
            BasicText(sizeLabel, style = style.text)
        },
        modifier = Modifier.testTag("cell:$slot")
            .then(if (dragged) Modifier.zIndex(1f).graphicsLayer {
                val shift = reorder.shift()
                translationX = shift.x
                translationY = shift.y
            } else Modifier)
            .clickable(interactionSource = null, indication = null) { screen.list.ifListed(slot) { actions.open(slot) } }
    ) { measurables, constraints ->
        val width = constraints.maxWidth
        val label = measurables[0].measure(Constraints(maxWidth = width))
        val thumb = measurables[1].measure(Constraints.fixed(metrics.thumbWidth, metrics.thumbHeight))
        val sizeText = measurables[2].measure(Constraints(maxWidth = width))
        val thumbTop = label.height + metrics.gap
        val sizeTop = thumbTop + metrics.thumbHeight + metrics.gap
        layout(width, sizeTop + sizeText.height + metrics.bottom) {
            label.place(centered(width, label.width), 0)
            thumb.place(centered(width, metrics.thumbWidth), thumbTop)
            sizeText.place(centered(width, sizeText.width), sizeTop)
        }
    }
}

@Composable
private fun MainListThumb(
    slot: Int,
    cell: MainListCell,
    landscape: Boolean,
    screen: MainScreenState,
    view: MainListView,
    actions: MainListActions,
    style: MainListStyle,
    reorder: MainListReorder
) {
    val list = screen.list
    val colors = style.colors
    val icons = style.icons
    val texts = style.texts
    val metrics = style.metrics
    val icon = if (landscape) colors.thumbIconLandscape else colors.thumbIcon
    val cropColor = if (cell.cropped) colors.thumbCropped else icon
    Layout(
        content = {
            MainListImage(slot, cell.group, screen.thumbnails, view)
            ThumbButton("rotate", texts.rotate, icons.rotate, icon, metrics.icon, reorder) {
                list.ifListed(slot) { screen.operations.rotate(slot) }
            }
            ThumbButton("delete", texts.delete, icons.close, icon, metrics.icon, reorder) {
                list.ifListed(slot) { screen.operations.delete(slot) }
            }
            ThumbCheck(slot, list, texts.select, icons, icon, metrics.icon, reorder)
            ThumbButton("crop", texts.crop, icons.crop, cropColor, metrics.icon, reorder) { list.ifListed(slot) { actions.crop(slot) } }
            ThumbButton("position", texts.position, icons.positions[cell.mark], icon, metrics.icon, reorder) {
                list.ifListed(slot) { screen.dialogs.openPosition(listOf(slot), fromMainWindow = false) }
            }
        }
    ) { measurables, constraints ->
        val width = constraints.maxWidth
        val height = constraints.maxHeight
        val small = metrics.smallButton
        val large = metrics.largeButton
        val image = measurables[0].measure(Constraints.fixed(width, height))
        val rotate = measurables[1].measure(Constraints.fixed(small, small))
        val delete = measurables[2].measure(Constraints.fixed(small, small))
        val check = measurables[3].measure(Constraints.fixed(large, large))
        val cropButton = measurables[4].measure(Constraints.fixed(large, large))
        val position = measurables[5].measure(Constraints.fixed(large, large))
        layout(width, height) {
            image.place(0, 0)
            rotate.place(0, 0)
            delete.place(width - small, 0)
            check.place(0, height - large)
            cropButton.place(centered(width, large), height - large)
            position.place(width - large, height - large)
        }
    }
}

@Composable
private fun MainListImage(slot: Int, group: Int, thumbnails: MainThumbnails, view: MainListView) {
    val key = thumbnails.key(slot)
    var image by remember(key) { mutableStateOf(thumbnails.image(key)) }
    val scope = rememberCoroutineScope()
    DisposableEffect(key, view.bound) {
        val stop = view.waitFor(key) { image = it }
        var recheck: Job? = null
        fun bind() {
            val look = thumbnails.look(group)
            look.image?.let {
                image = it
                return
            }
            if (!look.pending) {
                thumbnails.request(look)
                return
            }
            thumbnails.image(key)?.let {
                image = it
                return
            }
            recheck = scope.launch {
                while (true) {
                    delay(RECHECK_DELAY)
                    thumbnails.image(key)?.let {
                        image = it
                        return@launch
                    }
                    if (thumbnails.isPending(key)) continue
                    if (!thumbnails.hasFailed(key)) bind()
                    return@launch
                }
            }
        }
        bind()
        onDispose {
            stop()
            recheck?.cancel()
        }
    }
    Box(Modifier.testTag("image").drawBehind { image?.let { drawThumbnail(it) } })
}

@Composable
private fun ThumbButton(tag: String, label: String, icon: Painter, color: Color, iconSize: Int, reorder: MainListReorder, onClick: () -> Unit) {
    Box(
        Modifier.testTag(tag)
            .pressMark(reorder)
            .viewerTooltip(label, yieldsToScroll = true)
            .semantics { contentDescription = label }
            .clickable(interactionSource = null, indication = null, role = Role.Button, onClick = onClick)
            .drawBehind { drawIcon(icon, color, iconSize) }
    )
}

@Composable
private fun ThumbCheck(slot: Int, list: MainScreenList, label: String, icons: MainListIcons, color: Color, iconSize: Int, reorder: MainListReorder) {
    val checked = list.isSelected(slot)
    val icon = if (checked) icons.checkOn else icons.checkOff
    Box(
        Modifier.testTag("select")
            .pressMark(reorder)
            .viewerTooltip(label, yieldsToScroll = true)
            .semantics { contentDescription = label }
            .toggleable(checked, interactionSource = null, indication = null, role = Role.Checkbox) {
                list.ifListed(slot) { list.toggle(slot) }
            }
            .drawBehind { drawIcon(icon, color, iconSize) }
    )
}

private inline fun MainScreenList.ifListed(slot: Int, action: () -> Unit) {
    if (slot in 0 until count) action()
}

private inline fun MainScreenState.unlessHeld(action: () -> Unit) {
    if (!isHeld) action()
}

private fun Modifier.pressMark(reorder: MainListReorder): Modifier = pointerInput(reorder) {
    awaitEachGesture {
        awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        reorder.onButton = true
    }
}

private fun DrawScope.drawIcon(icon: Painter, color: Color, iconSize: Int) {
    val space = IntSize(size.width.roundToInt(), size.height.roundToInt())
    val at = Alignment.Center.align(IntSize(iconSize, iconSize), space, LayoutDirection.Ltr)
    translate(at.x.toFloat(), at.y.toFloat()) {
        with(icon) { draw(Size(iconSize.toFloat(), iconSize.toFloat()), colorFilter = ColorFilter.tint(color)) }
    }
}

private fun DrawScope.drawThumbnail(image: ImageBitmap) {
    val place = fittedThumbnail(IntSize(image.width, image.height), IntSize(size.width.roundToInt(), size.height.roundToInt()))
    drawImage(image, dstOffset = place.topLeft, dstSize = place.size)
}

private fun centered(space: Int, size: Int): Int = Alignment.CenterHorizontally.align(size, space, LayoutDirection.Ltr)

private val LIST_HEIGHT = 420.dp
private val LETTER_SPACING = 0.0178571429.em
private val RECHECK_DELAY = 1.seconds
private const val POINTS_PER_INCH = 72f
private const val CM_PER_INCH = 2.54f
private val ICON = 24.dp
private val TEXT = 11.dp
private val HEADER = 32.dp
private val HEADER_GAP = 20.dp
private val THUMB_WIDTH = 112.dp
private val THUMB_HEIGHT = 158.dp
private val SMALL_BUTTON = 26.dp
private val LARGE_BUTTON = 28.dp
private val CELL_GAP = 2.dp
private val CELL_BOTTOM = 10.dp
private val LIST_SIDE = 14.dp
private val LIST_TOP = 2.dp
private val LIST_BOTTOM = 15.dp
private val MAX_DRAG_STEP = 20.dp
private val SCROLLER_MARGIN = 4.dp
private val SCROLLER_SIDE = 7.dp
private val SCROLLER_WIDTH = 18.dp
private val SCROLLER_HEIGHT = 27.dp

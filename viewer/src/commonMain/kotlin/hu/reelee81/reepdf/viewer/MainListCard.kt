package hu.reelee81.reepdf.viewer

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.selection.toggleable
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.zIndex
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
import hu.reelee81.reepdf.viewer.resources.selection_select_all
import kotlin.math.max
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

@Stable
internal class MainListMetrics(private val density: Density) {
    private val scale = density.density
    val icon = dimen(ICON_DP)
    val textSize = dimen(TEXT_DP)
    val header = dimen(HEADER_DP)
    val headerGap = dimen(HEADER_GAP_DP)
    val thumbWidth = dimen(THUMB_WIDTH_DP)
    val thumbHeight = dimen(THUMB_HEIGHT_DP)
    val smallButton = dimen(SMALL_BUTTON_DP)
    val largeButton = dimen(LARGE_BUTTON_DP)
    val gap = dimen(CELL_GAP_DP)
    val bottom = dimen(CELL_BOTTOM_DP)
    val side = dimen(LIST_SIDE_DP)
    val maxDragStep = dimen(MAX_DRAG_STEP_DP)
    val scrollerMargin = (SCROLLER_MARGIN_DP * scale).toInt()
    val scrollerSide = (SCROLLER_SIDE_DP * scale).toInt()
    val scrollerWidth = max(1, (SCROLLER_WIDTH_DP * scale).toInt())
    val scrollerAspect = icon.toFloat() / dimen(SCROLLER_ICON_WIDTH_DP)

    fun track(height: Int): MainListTrack = MainListTrack(scrollerMargin, scrollerSide, scrollerWidth, height)

    fun text(color: Color, fontFamily: FontFamily): TextStyle = TextStyle(
        color = color,
        fontSize = with(density) { textSize.toSp() },
        letterSpacing = LETTER_SPACING,
        fontFamily = fontFamily,
        fontWeight = FontWeight.Normal,
        textAlign = TextAlign.Center
    )

    private fun dimen(dp: Float): Int {
        val px = (dp * scale + 0.5f).toInt()
        return if (px != 0 || dp == 0f) px else 1
    }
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
    val metrics = style.metrics
    Layout(
        content = {
            HeaderCheck(list, buttons.allSelected, buttons.hasPages, style)
            HeaderButton("list_start", texts.start, icons.listStart, buttons.hasPages, style) { screen.unlessHeld { view.reveal(0) } }
            HeaderButton("position_select", texts.positionSelected, icons.positions[list.mainMark], buttons.selectionActions, style) {
                screen.dialogs.openPosition(list.selectedSlots(), fromMainWindow = true)
            }
            HeaderButton("rotate_left_select", texts.rotateSelected, icons.rotate, buttons.selectionActions, style) {
                screen.operations.rotateSelected()
            }
            HeaderButton("list_end", texts.end, icons.listEnd, buttons.hasPages, style) {
                screen.unlessHeld { if (list.count > 0) view.reveal(list.count - 1) }
            }
            HeaderButton("delete_select", texts.deleteSelected, icons.delete, buttons.selectionActions, style) {
                screen.operations.deleteSelected()
            }
        },
        modifier = Modifier.fillMaxWidth()
    ) { measurables, constraints ->
        val width = constraints.maxWidth
        val box = metrics.header
        val spans = MainListGeometry.headerSpans(width, box, metrics.headerGap)
        val check = measurables[0].measure(Constraints.fixed(box, box))
        val middle = spans.mapIndexed { i, span -> measurables[i + 1].measure(Constraints.fixed(span.width, box)) }
        val delete = measurables[5].measure(Constraints.fixed(box, box))
        layout(width, box) {
            check.place(0, 0)
            middle.forEachIndexed { i, placeable -> placeable.place(spans[i].left, 0) }
            delete.place(width - box, 0)
        }
    }
}

@Composable
private fun HeaderCheck(list: MainScreenList, checked: Boolean, enabled: Boolean, style: MainListStyle) {
    val label = style.texts.selectAll
    val color = when {
        !enabled -> style.colors.listCheck.of(ReeColorState.DISABLED)
        checked -> style.colors.listCheck.of(ReeColorState.CHECKED)
        else -> style.colors.listCheck.default
    }
    val icon = if (checked) style.icons.checkOn else style.icons.checkOff
    val iconSize = style.metrics.icon
    Box(
        Modifier.testTag("all_select")
            .viewerTooltip(label)
            .semantics { contentDescription = label }
            .toggleable(checked, enabled = enabled, interactionSource = null, indication = null, role = Role.Checkbox) { list.toggleAll() }
            .drawBehind { drawCheckIcon(icon, color, iconSize) }
    )
}

@Composable
private fun HeaderButton(tag: String, label: String, icon: Painter, enabled: Boolean, style: MainListStyle, onClick: () -> Unit) {
    val color = if (enabled) style.colors.listButton.default else style.colors.listButton.of(ReeColorState.DISABLED)
    val iconSize = style.metrics.icon
    Box(
        Modifier.testTag(tag)
            .viewerTooltip(label)
            .semantics { contentDescription = label }
            .clickable(enabled = enabled, interactionSource = null, indication = null, role = Role.Button, onClick = onClick)
            .drawBehind { drawButtonIcon(icon, color, iconSize) }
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
            contentPadding = PaddingValues(start = LIST_SIDE_DP.dp, top = LIST_TOP_DP.dp, end = LIST_SIDE_DP.dp, bottom = LIST_BOTTOM_DP.dp)
        ) {
            items(list.count, key = list.shownOrder()) { slot -> MainListItem(slot, screen, view, actions, style, reorder) }
        }
        Box(Modifier.matchParentSize().drawBehind { scroller.paint(this, style.icons.scroller, style.colors.listScroller) })
    }
}

private object MainListGridCells : GridCells {
    override fun Density.calculateCrossAxisCellSizes(availableSize: Int, spacing: Int): List<Int> =
        MainListColumns.widths(availableSize, MainListColumns.count(availableSize.toDp().value))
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
            cropButton.place((width - large) / 2, height - large)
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
    Box(Modifier.testTag("image").drawBehind { image?.let { drawFitted(it) } })
}

@Composable
private fun ThumbButton(tag: String, label: String, icon: Painter, color: Color, iconSize: Int, reorder: MainListReorder, onClick: () -> Unit) {
    Box(
        Modifier.testTag(tag)
            .pressMark(reorder)
            .viewerTooltip(label, yieldsToScroll = true)
            .semantics { contentDescription = label }
            .clickable(interactionSource = null, indication = null, role = Role.Button, onClick = onClick)
            .drawBehind { drawButtonIcon(icon, color, iconSize) }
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
            .drawBehind { drawCheckIcon(icon, color, iconSize) }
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

private fun DrawScope.drawButtonIcon(icon: Painter, color: Color, iconSize: Int) {
    val x = ((size.width - iconSize) * 0.5f).roundToInt()
    val y = ((size.height - iconSize) * 0.5f).roundToInt()
    drawIconAt(icon, color, iconSize, x, y)
}

private fun DrawScope.drawCheckIcon(icon: Painter, color: Color, iconSize: Int) {
    val x = (size.width.roundToInt() - iconSize) / 2
    val y = (size.height.roundToInt() - iconSize) / 2
    drawIconAt(icon, color, iconSize, x, y)
}

private fun DrawScope.drawIconAt(icon: Painter, color: Color, iconSize: Int, x: Int, y: Int) {
    translate(x.toFloat(), y.toFloat()) {
        with(icon) { draw(Size(iconSize.toFloat(), iconSize.toFloat()), colorFilter = ColorFilter.tint(color)) }
    }
}

private fun DrawScope.drawFitted(image: ImageBitmap) {
    val width = image.width.toFloat()
    val height = image.height.toFloat()
    if (width <= 0f || height <= 0f) return
    val scale = minOf(size.width / width, size.height / height)
    val left = (size.width - width * scale) / 2f
    val top = (size.height - height * scale) / 2f
    withTransform({
        translate(left, top)
        scale(scale, scale, Offset.Zero)
    }) {
        drawImage(image)
    }
}

private fun centered(space: Int, size: Int): Int = ((space - size) / 2f).roundToInt()

private val LIST_HEIGHT = 420.dp
private val LETTER_SPACING = 0.0178571429.em
private val RECHECK_DELAY = 1.seconds
private const val POINTS_PER_INCH = 72f
private const val CM_PER_INCH = 2.54f
private const val ICON_DP = 24f
private const val TEXT_DP = 11f
private const val HEADER_DP = 32f
private const val HEADER_GAP_DP = 20f
private const val THUMB_WIDTH_DP = 112f
private const val THUMB_HEIGHT_DP = 158f
private const val SMALL_BUTTON_DP = 26f
private const val LARGE_BUTTON_DP = 28f
private const val CELL_GAP_DP = 2f
private const val CELL_BOTTOM_DP = 10f
private const val LIST_SIDE_DP = 14f
private const val LIST_TOP_DP = 2f
private const val LIST_BOTTOM_DP = 15f
private const val MAX_DRAG_STEP_DP = 20f
private const val SCROLLER_MARGIN_DP = 4f
private const val SCROLLER_SIDE_DP = 7f
private const val SCROLLER_WIDTH_DP = 18f
private const val SCROLLER_ICON_WIDTH_DP = 16f

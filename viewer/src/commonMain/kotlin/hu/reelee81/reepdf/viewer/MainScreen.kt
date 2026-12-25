package hu.reelee81.reepdf.viewer

import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.PointerInputModifierNode
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import hu.reelee81.reepdf.core.MainListHeight
import hu.reelee81.reepdf.viewer.resources.Res
import hu.reelee81.reepdf.viewer.resources.app_name
import kotlin.math.roundToInt

object MainScreenTags {
    const val MAIN = "main"
    const val ROOT_SCROLL = "root_scroll"
    const val TOP_PANEL = "top_panel"
    const val LIST_CARD = "list_card"
    const val BOTTOM_PANEL = "bottom_panel"
    const val LAYER = "main_layer"
}

@Composable
fun MainScreen(
    screen: MainScreenState,
    root: MainRootView,
    list: MainListView,
    places: MainPanelPlaces,
    listActions: MainListActions,
    panelActions: MainPanelActions,
    fontFamily: FontFamily,
    columnWidth: Dp,
    gap: Dp,
    relayout: () -> Unit
) {
    val style = rememberMainPanelStyle(fontFamily)
    val name = stringResource(Res.string.app_name)
    Box(Modifier.fillMaxSize().testTag(MainScreenTags.MAIN).semantics { if (screen.own.wasOpen) paneTitle = name }) {
        ViewerTooltipHost(style.colors, fontFamily) {
            MainContent(screen, root, list, places, listActions, panelActions, fontFamily, columnWidth, gap, relayout)
        }
        Box(Modifier.fillMaxSize().touchesPassUnless { screen.layerShown })
        MainLayer(screen, root, fontFamily, columnWidth)
    }
}

@Composable
private fun MainLayer(screen: MainScreenState, root: MainRootView, fontFamily: FontFamily, columnWidth: Dp) {
    if (!root.layerReady && !screen.layerShown) return
    Box(Modifier.fillMaxSize().testTag(MainScreenTags.LAYER).placedWhile { screen.layerShown }) {
        MainDialogLayer(screen.dialogs, screen.menu, screen.signatures, screen.operations, screen.works, fontFamily, columnWidth)
    }
}

@Composable
private fun MainContent(
    screen: MainScreenState,
    root: MainRootView,
    list: MainListView,
    places: MainPanelPlaces,
    listActions: MainListActions,
    panelActions: MainPanelActions,
    fontFamily: FontFamily,
    columnWidth: Dp,
    gap: Dp,
    relayout: () -> Unit
) {
    val column = remember { ViewerTooltipColumn() }
    var bounds by remember { mutableStateOf<IntRect?>(null) }
    val area = remember(places) { MainPanelArea({ bounds }, { places.free }) }
    val inView = remember(root, places, relayout) { MainFieldsInView(root, places, relayout) }
    CompositionLocalProvider(LocalViewerTooltipColumn provides column, LocalMainPanelArea provides area) {
        Column(Modifier.fillMaxSize()) {
            MainTopBar(screen, fontFamily)
            MainScroll(root, places, inView, Modifier.weight(1f)) {
                MainUpperPart(Modifier.testTag(MainScreenTags.TOP_PANEL).mainColumn(columnWidth).onPlaced { root.content = it }) {
                    MainTopPanel(screen, places, inView, fontFamily, gap)
                    MainListCard(screen, list, listActions, fontFamily, Modifier.testTag(MainScreenTags.LIST_CARD).clipToBounds())
                }
            }
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
                MainBottomPanel(
                    screen, places, inView, panelActions, fontFamily, gap,
                    Modifier.testTag(MainScreenTags.BOTTOM_PANEL)
                        .mainColumn(columnWidth)
                        .onPlaced { column.coordinates = it }
                        .onGloballyPositioned {
                            val left = it.positionInWindow().x.roundToInt()
                            bounds = IntRect(left, 0, left + it.size.width, 0)
                        }
                        .padding(bottom = PANEL_BOTTOM)
                )
            }
        }
    }
}

@Composable
private fun MainScroll(
    root: MainRootView,
    places: MainPanelPlaces,
    inView: MainFieldsInView,
    modifier: Modifier,
    content: @Composable () -> Unit
) {
    val outer = LocalBringIntoViewSpec.current
    val spec = remember(outer, places) { MainScrollSpec(outer) { places.focused != null } }
    CompositionLocalProvider(LocalBringIntoViewSpec provides spec) {
        Layout(
            content = { CompositionLocalProvider(LocalBringIntoViewSpec provides outer, content = content) },
            modifier = modifier.fillMaxWidth()
                .testTag(MainScreenTags.ROOT_SCROLL)
                .onPlaced { root.viewport = it }
                .onGloballyPositioned { inView.resized(it.size) }
                .verticalScroll(root.scroll)
        ) { measurables, constraints ->
            val column = measurables.single().measure(constraints.copy(minWidth = 0))
            layout(constraints.maxWidth, column.height) {
                column.place(Alignment.CenterHorizontally.align(column.width, constraints.maxWidth, layoutDirection), 0)
            }
        }
    }
}

@Composable
private fun MainUpperPart(modifier: Modifier, panelAndList: @Composable () -> Unit) {
    Layout(panelAndList, modifier) { measurables, constraints ->
        val width = constraints.maxWidth
        val panel = measurables[0].measure(Constraints.fixedWidth(width))
        val top = panel.height + LIST_GAP.roundToPx()
        val header = MAIN_LIST_HEADER.roundToPx()
        val height = MainListHeight.of(MAIN_LIST_MINIMUM.roundToPx(), top + header, constraints.minHeight)
        val card = measurables[1].measure(Constraints.fixed(width, header + height))
        layout(width, top + card.height) {
            panel.place(0, 0)
            card.place(0, top)
        }
    }
}

internal class MainScrollSpec(private val outer: BringIntoViewSpec, private val fieldFocused: () -> Boolean) : BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float =
        if (fieldFocused()) 0f else outer.calculateScrollDistance(offset, size, containerSize)
}

private fun Modifier.mainColumn(width: Dp): Modifier = widthIn(max = width).fillMaxWidth().padding(horizontal = COLUMN_EDGE)

private fun Modifier.placedWhile(shown: () -> Boolean): Modifier = layout { measurable, constraints ->
    val placed = measurable.measure(constraints)
    layout(placed.width, placed.height) { if (shown()) placed.place(0, 0) }
}

internal fun Modifier.touchesPassUnless(closed: () -> Boolean): Modifier = this then MainTouchGate(closed)

private data class MainTouchGate(val closed: () -> Boolean) : ModifierNodeElement<MainTouchGateNode>() {
    override fun create() = MainTouchGateNode(closed)

    override fun update(node: MainTouchGateNode) {
        node.closed = closed
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "touchesPassUnless"
    }
}

internal class MainTouchGateNode(var closed: () -> Boolean) : Modifier.Node(), PointerInputModifierNode {
    override fun onPointerEvent(pointerEvent: PointerEvent, pass: PointerEventPass, bounds: IntSize) = Unit

    override fun onCancelPointerInput() = Unit

    override fun sharePointerInputWithSiblings(): Boolean = !closed()
}

private val COLUMN_EDGE = 16.dp
private val LIST_GAP = 12.dp
private val PANEL_BOTTOM = 8.dp

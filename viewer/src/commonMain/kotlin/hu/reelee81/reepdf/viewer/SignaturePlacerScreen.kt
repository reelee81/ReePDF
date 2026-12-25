package hu.reelee81.reepdf.viewer

import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import hu.reelee81.reepdf.viewer.resources.Res
import hu.reelee81.reepdf.viewer.resources.shared_file_after_signature_position
import hu.reelee81.reepdf.viewer.resources.signature_position
import hu.reelee81.reepdf.viewer.resources.signature_position_question
import hu.reelee81.reepdf.viewer.resources.viewer_save
import kotlin.math.roundToInt

interface SignaturePlacerActions {
    fun onBack()

    fun onSave()

    fun onDiscard()

    fun onMessage(text: String)
}

@Composable
fun SignaturePlacerScreen(state: SignaturePlacerState, actions: SignaturePlacerActions, fontFamily: FontFamily, mainPanelWidth: Dp) {
    val dark = isSystemInDarkTheme()
    val palette = if (dark) ReePalette.dark else ReePalette.light
    val colors = if (dark) ViewerColors.dark else ViewerColors.light
    val density = LocalDensity.current
    val slop = with(density) { ViewerSelectionHandles.TOUCH_SLOP.toPx() }
    val edge = with(density) { AUTO_SCROLL_EDGE.toPx() }
    val edgeStep = with(density) { AUTO_SCROLL_STEP.toPx() }
    val motion = remember { ViewerMotion() }
    val clock = rememberCoroutineScope()
    val title = stringResource(Res.string.signature_position)
    ViewerTooltipHost(colors, fontFamily, SCREEN_SIDE) {
        Box(Modifier.fillMaxSize().background(colors.background).semantics { paneTitle = title }) {
            Column(Modifier.fillMaxSize()) {
                val save = ViewerBarAction(ViewerIcons.save, stringResource(Res.string.viewer_save)) {
                    if (state.isReady) actions.onSave()
                }
                ViewerTopBar(
                    title = title,
                    actions = listOf(save),
                    colors = colors,
                    background = colors.background,
                    fontFamily = fontFamily,
                    onBack = actions::onBack
                )
                ViewerSurfaceView(
                    surface = state.surface,
                    colors = colors,
                    fontFamily = fontFamily,
                    motion = motion,
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    grab = { position ->
                        if (state.grab(position.x, position.y, slop)) {
                            autoScrollDrag(state.surface, clock, edge, edgeStep, state::dragTo, state::endDrag)
                        } else {
                            null
                        }
                    },
                    drawOver = { drawSignature(state) }
                )
            }
            if (state.asking) {
                ViewerSaveQuestion(
                    text = stringResource(Res.string.signature_position_question),
                    colors = colors,
                    overlayColor = palette.dialogOverlayBackgroundColor,
                    fontFamily = fontFamily,
                    mainPanelWidth = mainPanelWidth,
                    onDismiss = state::dismissQuestion,
                    onDiscard = actions::onDiscard,
                    onSave = actions::onSave
                )
            }
            TellOfWaitingFiles(state.waitingFiles, Res.string.shared_file_after_signature_position, actions::onMessage)
        }
    }
}

private fun DrawScope.drawSignature(state: SignaturePlacerState) {
    val image = state.signature ?: return
    val shown = state.signatureOnScreen() ?: return
    val left = shown.left.roundToInt()
    val top = shown.top.roundToInt()
    drawImage(
        image = image,
        dstOffset = IntOffset(left, top),
        dstSize = IntSize(shown.right.roundToInt() - left, shown.bottom.roundToInt() - top)
    )
}

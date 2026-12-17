package hu.reelee81.reepdf.viewer

import androidx.compose.foundation.Image
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldBuffer
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.then
import androidx.compose.foundation.text.selection.LocalTextSelectionColors
import androidx.compose.foundation.text.selection.TextSelectionColors
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.autofill.ContentDataType
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsPropertyReceiver
import androidx.compose.ui.semantics.contentDataType
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.hintText
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import kotlinx.coroutines.flow.drop

enum class MainFieldKind(internal val lines: Int) { NUMBER(1), FRAMED(1), NAME(2) }

class MainFieldInput(
    val state: TextFieldState,
    val keyboardOptions: KeyboardOptions,
    val onClose: () -> Unit,
    val interactionSource: MutableInteractionSource,
    val onFocusChanged: (Boolean) -> Unit,
    val inputTransformation: InputTransformation? = null
)

@Composable
internal fun MainPanelField(
    kind: MainFieldKind,
    input: MainFieldInput,
    hint: String,
    errorText: String?,
    style: MainPanelStyle,
    modifier: Modifier = Modifier,
    label: String? = null,
    fieldModifier: Modifier = Modifier,
    onTextPlaced: (LayoutCoordinates) -> Unit = {},
    reveal: TextFieldReveal? = null,
    errorBubble: () -> Boolean = { true }
) {
    val density = LocalDensity.current
    val focus = remember { MainFieldFocus() }
    val box = remember { MainFieldBox() }
    val edits = remember(input.state) { MainFieldEdits(input.state) }
    val finger = remember { ViewerFieldFinger() }
    val tab = rememberFieldTab(input.onClose)
    val place = remember { BringIntoViewRequester() }
    LaunchedEffect(edits, place) { edits.follow { if (focus.focused) place.bringIntoView() } }
    val focused = focus.focused
    val text = remember(density, style, kind) {
        TextStyle(
            color = style.viewerColors.fieldText.default,
            fontSize = with(density) { (if (kind == MainFieldKind.NAME) NAME_TEXT else NUMBER_TEXT).toSp() },
            fontFamily = style.fontFamily,
            letterSpacing = TEXT_SPACING.em,
            textAlign = TextAlign.Center
        )
    }
    val framed = kind == MainFieldKind.FRAMED
    val labelLayout = if (framed) framedLabel(label.orEmpty(), style) else null
    val labelSpace = (labelLayout?.size?.height ?: 0) / 2f
    val line = if (focused) style.viewerColors.fieldLine.of(ReeColorState.FOCUSED) else style.viewerColors.fieldLine.default
    val selection = TextSelectionColors(
        handleColor = style.viewerColors.textCursor,
        backgroundColor = style.viewerColors.textSelection
    )
    val errorIcon = rememberVectorPainter(ViewerIcons.error)
    Box(
        modifier.drawBehind {
            if (labelLayout == null) drawUnderline(focused, line) else drawFrame(labelLayout, labelSpace, focused, line)
        }
    ) {
        CompositionLocalProvider(LocalTextSelectionColors provides selection) {
            BasicTextField(
                state = input.state,
                modifier = Modifier.padding(top = with(density) { labelSpace.toDp() })
                    .fillMaxWidth()
                    .height(if (kind == MainFieldKind.NAME) NAME_HEIGHT else NUMBER_HEIGHT)
                    .then(fieldModifier)
                    .onGloballyPositioned { box.coordinates = it }
                    .textFieldInView(reveal)
                    .bringIntoViewRequester(place)
                    .onFocusChanged { if (focus.changed(it.isFocused)) input.onFocusChanged(it.isFocused) }
                    .fieldKeys(input.onClose, enterCloses = kind.lines > 1)
                    .fieldFinger(finger)
                    .semantics { fieldSemantics(kind, label, errorText) },
                inputTransformation = finger.then(tab).then(input.inputTransformation?.let { edits.then(it) } ?: edits),
                textStyle = text,
                keyboardOptions = input.keyboardOptions,
                onKeyboardAction = { input.onClose() },
                lineLimits = if (kind.lines > 1) TextFieldLineLimits.MultiLine(maxHeightInLines = kind.lines) else TextFieldLineLimits.SingleLine,
                interactionSource = input.interactionSource,
                cursorBrush = SolidColor(style.viewerColors.textCursor),
                decorator = { field ->
                    Box(Modifier.fillMaxSize().padding(if (framed) FRAMED_PADDING else UNDERLINED_PADDING)) {
                        Box(
                            Modifier.matchParentSize().padding(end = if (errorText != null) ERROR_CIRCLE else 0.dp),
                            contentAlignment = if (framed) Alignment.Center else Alignment.BottomCenter
                        ) {
                            if (input.state.text.isEmpty()) {
                                BasicText(hint, style = text.copy(color = style.viewerColors.fieldHint), maxLines = kind.lines)
                            }
                            Box(Modifier.fillMaxWidth().onGloballyPositioned(onTextPlaced), propagateMinConstraints = true) { field() }
                        }
                        if (errorText != null) {
                            Box(Modifier.align(Alignment.CenterEnd).offset(x = ERROR_ICON_MARGIN).requiredSize(ERROR_ICON)) {
                                Image(errorIcon, null, Modifier.matchParentSize(), colorFilter = ColorFilter.tint(style.viewerColors.fieldErrorIcon))
                                if (focused && errorBubble()) MainErrorBubblePopup(errorText, box::placed, style)
                            }
                        }
                    }
                }
            )
        }
    }
}

internal fun SemanticsPropertyReceiver.fieldSemantics(kind: MainFieldKind, label: String?, errorText: String?) {
    contentDataType = ContentDataType.None
    if (kind == MainFieldKind.FRAMED && label != null) hintText = label
    if (errorText != null) error(errorText)
}

private class MainFieldBox {
    var coordinates: LayoutCoordinates? = null

    fun placed(): LayoutCoordinates? = coordinates
}

internal class MainFieldFocus {
    var focused by mutableStateOf(false)
        private set

    fun changed(isFocused: Boolean): Boolean {
        if (isFocused == focused) return false
        focused = isFocused
        return true
    }
}

internal class MainFieldEdits(private val field: TextFieldState) : InputTransformation {
    private var inputs by mutableIntStateOf(0)

    override fun TextFieldBuffer.transformInput() {
        if (changes.changeCount > 0) inputs++
    }

    suspend fun follow(onEdit: suspend () -> Unit) {
        snapshotFlow { inputs to field.text.toString() }.drop(1).collect { onEdit() }
    }
}

@Composable
private fun framedLabel(label: String, style: MainPanelStyle): TextLayoutResult {
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer()
    return remember(label, style, density, measurer) {
        measurer.measure(
            label,
            TextStyle(fontSize = with(density) { LABEL_TEXT.toSp() }, fontFamily = style.fontFamily, letterSpacing = LABEL_SPACING.em)
        )
    }
}

private fun DrawScope.drawUnderline(focused: Boolean, color: Color) {
    val thickness = (if (focused) FOCUSED_LINE else LINE).toPx()
    val side = SIDE.toPx()
    val bottom = size.height - LINE_BOTTOM.toPx()
    drawRect(color, Offset(side, bottom - thickness), Size(size.width - 2 * side, thickness))
}

private fun DrawScope.drawFrame(label: TextLayoutResult, labelSpace: Float, focused: Boolean, color: Color) {
    val stroke = (if (focused) FOCUSED_LINE else LINE).toPx()
    val half = stroke / 2
    val radius = RADIUS.toPx() - half
    val center = size.width / 2
    val cutout = label.size.width / 2f + CUTOUT_PADDING.toPx()
    clipRect(center - cutout, 0f, center + cutout, labelSpace + stroke, ClipOp.Difference) {
        drawRoundRect(
            color,
            Offset(half, labelSpace + half),
            Size(size.width - stroke, size.height - labelSpace - stroke),
            CornerRadius(radius, radius),
            style = Stroke(stroke)
        )
    }
    drawText(label, color, Offset(center - label.size.width / 2f, 0f))
}

private val NUMBER_HEIGHT = 40.dp
private val NAME_HEIGHT = 50.dp
private val NUMBER_TEXT = 17.dp
private val NAME_TEXT = 12.dp
private val LABEL_TEXT = 12.dp
private val SIDE = 4.dp
private val UNDERLINED_PADDING = PaddingValues(start = SIDE, top = 10.dp, end = SIDE, bottom = 11.dp)
private val FRAMED_PADDING = PaddingValues(horizontal = SIDE)
private val LINE_BOTTOM = 7.dp
private val LINE = 1.dp
private val FOCUSED_LINE = 2.dp
private val RADIUS = 8.dp
private val CUTOUT_PADDING = 4.dp
private val ERROR_CIRCLE = 20.dp
private val ERROR_ICON = 20.dp
private val ERROR_ICON_MARGIN = 2.dp
private const val TEXT_SPACING = 0.01785714f
private const val LABEL_SPACING = 0.03333333f

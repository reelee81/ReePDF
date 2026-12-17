package hu.reelee81.reepdf.viewer

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.foundation.text.input.then
import androidx.compose.foundation.text.selection.LocalTextSelectionColors
import androidx.compose.foundation.text.selection.TextSelectionColors
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import hu.reelee81.reepdf.viewer.resources.Res
import hu.reelee81.reepdf.viewer.resources.search_match_count
import hu.reelee81.reepdf.viewer.resources.search_next
import hu.reelee81.reepdf.viewer.resources.search_no_match
import hu.reelee81.reepdf.viewer.resources.search_previous
import hu.reelee81.reepdf.viewer.resources.viewer_back
import hu.reelee81.reepdf.viewer.resources.viewer_search

@Composable
internal fun ViewerSearchBar(
    search: ViewerSearch,
    currentPage: () -> Int,
    colors: ReeColors,
    viewerColors: ViewerColors,
    fontFamily: FontFamily,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val focusRequester = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val hideKeyboard = rememberKeyboardHide()
    val closeField = remember(hideKeyboard, focusManager) {
        {
            hideKeyboard()
            focusManager.clearFocus()
        }
    }
    val density = LocalDensity.current
    val iconTint = ColorFilter.tint(viewerColors.toolbarIcon)
    val textStyle = TextStyle(
        color = viewerColors.searchText,
        fontSize = with(density) { TEXT_SIZE.toSp() },
        fontFamily = fontFamily,
        fontWeight = FontWeight.Normal
    )
    val backLabel = stringResource(Res.string.viewer_back)
    val hint = stringResource(Res.string.viewer_search)
    val status = when {
        search.total > 0 -> stringResource(Res.string.search_match_count, search.position, search.total)
        search.noMatch -> stringResource(Res.string.search_no_match)
        else -> null
    }
    val selectionColors = TextSelectionColors(
        handleColor = viewerColors.textCursor,
        backgroundColor = viewerColors.textSelection
    )

    val field = remember { TextFieldState(search.query) }
    val page by rememberUpdatedState(currentPage)
    val finger = remember { ViewerFieldFinger() }
    val tab = rememberFieldTab(closeField)
    val typed = remember(search, finger, tab) { finger.then(tab).then { search.setQuery(asCharSequence().toString(), page()) } }

    LaunchedEffect(Unit) {
        focusRequester.requestFocus()
        keyboard?.show()
    }
    KeyboardClosesFirst { search.isActive }
    LaunchedEffect(search.query) {
        if (field.text.toString() != search.query) field.setTextAndPlaceCursorAtEnd(search.query)
    }
    LaunchedEffect(field, search) {
        snapshotFlow { field.text.toString() }.collect { search.setQuery(it, page()) }
    }

    ViewerBarRow(modifier.fillMaxWidth().height(BAR_HEIGHT).background(colors.pdfViewerSbBgColor.default)) {
        ViewerBarCell(
            ((NAVIGATION_SIZE - ICON_SIZE) / 2).value,
            ICON_SIZE.value,
            Modifier.barSpan(0f, BOX_START.value)
                .viewerTooltip(backLabel, center = NAVIGATION_SIZE / 2)
                .clickable(interactionSource = null, indication = null, role = Role.Button, onClick = onBack)
                .semantics { contentDescription = backLabel }
        ) {
            Image(rememberVectorPainter(ViewerIcons.arrowBack), null, Modifier.size(ICON_SIZE), colorFilter = iconTint)
        }
        CompositionLocalProvider(LocalTextSelectionColors provides selectionColors) {
            BasicTextField(
                state = field,
                modifier = Modifier.barSpan(fill = false) { width -> BOX_START.value..width - BOX_END.value }
                    .fillMaxWidth()
                    .height(BOX_HEIGHT)
                    .background(viewerColors.searchBox, RoundedCornerShape(BOX_RADIUS))
                    .focusRequester(focusRequester)
                    .fieldKeys(closeField)
                    .fieldFinger(finger),
                inputTransformation = typed,
                textStyle = textStyle,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                onKeyboardAction = { closeField() },
                lineLimits = TextFieldLineLimits.SingleLine,
                cursorBrush = SolidColor(viewerColors.textCursor),
                decorator = { innerField ->
                    Row(
                        Modifier.fillMaxSize().padding(start = TEXT_START, end = STATUS_END),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                            if (field.text.isEmpty()) {
                                BasicText(hint, style = textStyle.copy(color = viewerColors.searchHint), maxLines = 1)
                            }
                            Box(Modifier.fillMaxWidth(), propagateMinConstraints = true) { innerField() }
                        }
                        if (status != null) {
                            Spacer(Modifier.width(STATUS_GAP))
                            BasicText(status, style = textStyle, maxLines = 1)
                        }
                    }
                }
            )
        }
        SearchArrow(
            icon = ViewerIcons.previous,
            label = stringResource(Res.string.search_previous),
            areaEnd = SPLIT,
            areaWidth = BOX_END - SPLIT,
            iconEnd = PREVIOUS_CENTER - SPLIT - ICON_SIZE / 2,
            tint = iconTint,
            onClick = search::previous
        )
        SearchArrow(
            icon = ViewerIcons.next,
            label = stringResource(Res.string.search_next),
            areaEnd = 0.dp,
            areaWidth = SPLIT,
            iconEnd = NEXT_CENTER - ICON_SIZE / 2,
            tint = iconTint,
            onClick = search::next
        )
    }
}

@Composable
private fun SearchArrow(
    icon: ImageVector,
    label: String,
    areaEnd: Dp,
    areaWidth: Dp,
    iconEnd: Dp,
    tint: ColorFilter,
    onClick: () -> Unit
) {
    ViewerBarCell(
        (areaWidth - iconEnd - ICON_SIZE).value,
        ICON_SIZE.value,
        Modifier.barSpan { width -> width - (areaEnd + areaWidth).value..width - areaEnd.value }
            .viewerTooltip(label, center = areaWidth - iconEnd - ICON_SIZE / 2)
            .clickable(interactionSource = null, indication = null, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label }
    ) {
        Image(rememberVectorPainter(icon), null, Modifier.size(ICON_SIZE), colorFilter = tint)
    }
}

private val BAR_HEIGHT = 56.dp
private val NAVIGATION_SIZE = 56.dp
private val ICON_SIZE = 24.dp
private val BOX_START = 53.5.dp
private val BOX_END = 86.dp
private val BOX_HEIGHT = 32.dp
private val BOX_RADIUS = 4.dp
private val TEXT_START = 4.dp
private val STATUS_END = 5.dp
private val STATUS_GAP = 14.5.dp
private val PREVIOUS_CENTER = 63.dp
private val NEXT_CENTER = 28.dp
private val SPLIT = (PREVIOUS_CENTER + NEXT_CENTER) / 2
private val TEXT_SIZE = 16.dp

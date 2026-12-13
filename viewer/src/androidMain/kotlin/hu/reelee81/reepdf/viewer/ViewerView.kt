package hu.reelee81.reepdf.viewer

import android.content.Context
import android.content.res.Configuration
import android.graphics.Rect
import android.os.Build
import android.view.View
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.rememberNestedScrollInteropConnection
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntRect
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.findViewTreeLifecycleOwner
import kotlin.math.ceil
import kotlin.math.floor

fun viewerView(
    context: Context,
    state: ViewerState,
    actions: ViewerActions,
    thinFont: Int,
    extraLightFont: Int,
    lightFont: Int,
    regularFont: Int,
    mediumFont: Int,
    semiBoldFont: Int,
    boldFont: Int,
    extraBoldFont: Int,
    blackFont: Int,
    mainPanelWidth: Int
): View {
    val fontFamily = FontFamily(
        Font(thinFont, FontWeight.Thin),
        Font(extraLightFont, FontWeight.ExtraLight),
        Font(lightFont, FontWeight.Light),
        Font(regularFont, FontWeight.Normal),
        Font(mediumFont, FontWeight.Medium),
        Font(semiBoldFont, FontWeight.SemiBold),
        Font(boldFont, FontWeight.Bold),
        Font(extraBoldFont, FontWeight.ExtraBold),
        Font(blackFont, FontWeight.Black)
    )
    return ComposeView(context).apply {
        setContent {
            FieldTextMenus({ state.keyboardCover }) { ViewerScreen(state, actions, fontFamily, dimensionResource(mainPanelWidth)) }
        }
    }
}

fun signaturePlacerView(
    context: Context,
    state: SignaturePlacerState,
    actions: SignaturePlacerActions,
    regularFont: Int,
    mediumFont: Int,
    mainPanelWidth: Int
): View {
    val fontFamily = fontFamily(regularFont, mediumFont)
    return ComposeView(context).apply {
        setContent { SignaturePlacerScreen(state, actions, fontFamily, dimensionResource(mainPanelWidth)) }
    }
}

fun pageCropperView(
    context: Context,
    state: PageCropperState,
    actions: PageCropperActions,
    regularFont: Int,
    mediumFont: Int,
    mainPanelWidth: Int
): View {
    val fontFamily = fontFamily(regularFont, mediumFont)
    return ComposeView(context).apply {
        val view = this
        setContent {
            PageCropperScreen(state, actions, fontFamily, dimensionResource(mainPanelWidth)) { zones ->
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    view.systemGestureExclusionRects = zones.map { zone ->
                        Rect(floor(zone.left).toInt(), floor(zone.top).toInt(), ceil(zone.right).toInt(), ceil(zone.bottom).toInt())
                    }
                }
            }
        }
    }
}

fun mainDialogView(
    context: Context,
    dialogs: MainScreenDialogs,
    menu: MainScreenMenu,
    signatures: MainScreenSignatures,
    operations: MainScreenOperations,
    works: MainScreenWorks,
    regularFont: Int,
    mediumFont: Int,
    mainPanelWidth: Int,
    inflated: Configuration
): View {
    val fontFamily = fontFamily(regularFont, mediumFont)
    return ComposeView(context).apply {
        setContent {
            AsInflated(inflated) {
                AutofillEndsWithTheScreen(dialogs)
                FieldTextMenus { MainDialogLayer(dialogs, menu, signatures, operations, works, fontFamily, dimensionResource(mainPanelWidth)) }
            }
        }
    }
}

fun showMainTopBar(
    view: ComposeView,
    screen: MainScreenState,
    regularFont: Int,
    mediumFont: Int,
    inflated: Configuration,
    tooltip: (String, IntRect) -> Unit
) {
    val fontFamily = fontFamily(regularFont, mediumFont)
    view.setContent {
        AsInflated(inflated) { MainTopBar(screen, fontFamily, tooltip) }
    }
}

fun showMainList(
    view: ComposeView,
    screen: MainScreenState,
    list: MainListView,
    actions: MainListActions,
    regularFont: Int,
    mediumFont: Int,
    inflated: Configuration,
    tooltip: (String, IntRect) -> Unit
) {
    val fontFamily = fontFamily(regularFont, mediumFont)
    view.setContent {
        AsInflated(inflated) {
            MainListCard(
                screen,
                list,
                actions,
                fontFamily,
                tooltip,
                { view.parent?.requestDisallowInterceptTouchEvent(true) },
                Modifier.nestedScroll(rememberNestedScrollInteropConnection())
            )
        }
    }
}

fun showMainPanels(
    top: ComposeView,
    bottom: ComposeView,
    screen: MainScreenState,
    places: MainPanelPlaces,
    actions: MainPanelActions,
    regularFont: Int,
    mediumFont: Int,
    gap: Int,
    inflated: Configuration,
    tooltip: (View, String, IntRect) -> Unit
) {
    val fontFamily = fontFamily(regularFont, mediumFont)
    val topTooltip: (String, IntRect) -> Unit = { text, area -> tooltip(top, text, area) }
    val bottomTooltip: (String, IntRect) -> Unit = { text, area -> tooltip(bottom, text, area) }
    top.setContent {
        AsInflated(inflated) {
            FieldTextMenus { MainTopPanel(screen, places, actions, fontFamily, dimensionResource(gap), topTooltip) }
        }
    }
    bottom.setContent {
        AsInflated(inflated) {
            FieldTextMenus { MainBottomPanel(screen, places, actions, fontFamily, dimensionResource(gap), bottomTooltip) }
        }
    }
}

@Composable
private fun AsInflated(inflated: Configuration, content: @Composable () -> Unit) {
    val live = LocalConfiguration.current
    val shown = remember(live, inflated) {
        Configuration(live).apply {
            uiMode = (live.uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or (inflated.uiMode and Configuration.UI_MODE_NIGHT_MASK)
        }
    }
    CompositionLocalProvider(LocalConfiguration provides shown, LocalInflatedLocale provides inflated.locales[0], content = content)
}

@Composable
private fun AutofillEndsWithTheScreen(dialogs: MainScreenDialogs) {
    val lifecycle = LocalView.current.findViewTreeLifecycleOwner()?.lifecycle
    DisposableEffect(lifecycle) {
        val ending = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_DESTROY) dialogs.destroyed()
        }
        lifecycle?.addObserver(ending)
        onDispose { lifecycle?.removeObserver(ending) }
    }
}

private fun fontFamily(regularFont: Int, mediumFont: Int) =
    FontFamily(Font(regularFont, FontWeight.Normal), Font(mediumFont, FontWeight.Medium))

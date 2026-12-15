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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFontFamilyResolver
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.createFontFamilyResolver
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.findViewTreeLifecycleOwner
import kotlin.math.ceil
import kotlin.math.floor
import kotlinx.coroutines.launch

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
    val pageFonts = fontsWithoutBoldText(context)
    return ComposeView(context).apply {
        setScreen {
            FieldTextMenus({ state.keyboardCover }) { ViewerScreen(state, actions, fontFamily, pageFonts, dimensionResource(mainPanelWidth)) }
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
        setScreen { SignaturePlacerScreen(state, actions, fontFamily, dimensionResource(mainPanelWidth)) }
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
        setScreen {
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

fun mainScreenView(
    context: Context,
    screen: MainScreenState,
    root: MainRootView,
    list: MainListView,
    places: MainPanelPlaces,
    listActions: MainListActions,
    panelActions: MainPanelActions,
    regularFont: Int,
    mediumFont: Int,
    mainPanelWidth: Int,
    gap: Int
): View {
    val fontFamily = fontFamily(regularFont, mediumFont)
    return ComposeView(context).apply {
        setScreen {
            AutofillEndsWithTheScreen(screen.dialogs)
            val relayout = rememberRelayout()
            FieldTextMenus {
                MainScreen(
                    screen, root, list, places, listActions, panelActions, fontFamily, dimensionResource(mainPanelWidth), dimensionResource(gap), relayout
                )
            }
        }
    }
}

private fun ComposeView.setScreen(content: @Composable () -> Unit) = setContent {
    val context = LocalContext.current
    val boldText = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) LocalConfiguration.current.fontWeightAdjustment else 0
    val fonts = remember(context, boldText) { createFontFamilyResolver(context) }
    CompositionLocalProvider(LocalFontFamilyResolver provides fonts, content = content)
}

private fun fontsWithoutBoldText(context: Context): FontFamily.Resolver {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return createFontFamilyResolver(context)
    return createFontFamilyResolver(context.createConfigurationContext(Configuration().apply { fontWeightAdjustment = 0 }))
}

@Composable
private fun rememberRelayout(): () -> Unit {
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    return remember(view, scope) { { scope.launch { view.requestLayout() } } }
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

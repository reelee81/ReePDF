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
import androidx.compose.ui.geometry.Rect as ComposeRect
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFontFamilyResolver
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.createFontFamilyResolver
import androidx.compose.ui.unit.Dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.findViewTreeLifecycleOwner
import kotlin.math.ceil
import kotlin.math.floor
import kotlinx.coroutines.launch

fun mainScreenView(
    context: Context,
    screen: MainScreenState,
    root: MainRootView,
    list: MainListView,
    places: MainPanelPlaces,
    listActions: MainListActions,
    panelActions: MainPanelActions,
    mainPanelWidth: Int,
    gap: Int
): View {
    val fontFamily = RobotoFonts.family(400, 500)
    return ComposeView(context).apply {
        setScreen {
            AutofillEndsWithTheScreen(screen.dialogs)
            val relayout = rememberRelayout()
            val columnWidth = dimensionResource(mainPanelWidth)
            MainWindow(
                screen,
                main = {
                    FieldTextMenus {
                        MainScreen(screen, root, list, places, listActions, panelActions, fontFamily, columnWidth, dimensionResource(gap), relayout)
                    }
                }
            ) { shown ->
                when (shown) {
                    is MainOwnViewer -> OwnViewer(shown, columnWidth)
                    is MainOwnCropper -> OwnCropper(shown, fontFamily, columnWidth)
                    is MainOwnPlacer -> SignaturePlacerScreen(shown.state, shown, fontFamily, columnWidth)
                }
            }
        }
    }
}

@Composable
private fun OwnViewer(viewer: MainOwnViewer, mainPanelWidth: Dp) {
    val context = LocalContext.current
    val fontFamily = remember { RobotoFonts.family(*ViewerMarkText.WEIGHTS) }
    val pageFonts = remember(context) { fontsWithoutBoldText(context) }
    FieldTextMenus({ viewer.state.keyboardCover }) { ViewerScreen(viewer.state, viewer, fontFamily, pageFonts, mainPanelWidth) }
}

@Composable
private fun OwnCropper(cropper: MainOwnCropper, fontFamily: FontFamily, mainPanelWidth: Dp) {
    val view = LocalView.current
    PageCropperScreen(cropper.state, cropper, fontFamily, mainPanelWidth) { zones -> excludeGestures(view, zones) }
    DisposableEffect(view) {
        onDispose { excludeGestures(view, emptyList()) }
    }
}

private fun excludeGestures(view: View, zones: List<ComposeRect>) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return
    view.systemGestureExclusionRects = zones.map { zone ->
        Rect(floor(zone.left).toInt(), floor(zone.top).toInt(), ceil(zone.right).toInt(), ceil(zone.bottom).toInt())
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

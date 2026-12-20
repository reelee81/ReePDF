package hu.reelee81.reepdf.viewer

import android.view.WindowManager
import androidx.compose.ui.window.PopupProperties

internal actual fun overlayPopupProperties(touchable: Boolean): PopupProperties = PopupProperties(
    flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
        if (touchable) 0 else WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
    dismissOnBackPress = false,
    dismissOnClickOutside = false,
    excludeFromSystemGesture = touchable
)

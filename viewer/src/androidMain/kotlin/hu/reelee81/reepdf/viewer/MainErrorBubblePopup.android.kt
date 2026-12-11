package hu.reelee81.reepdf.viewer

import android.view.WindowManager
import androidx.compose.ui.window.PopupProperties

internal actual fun mainErrorBubbleProperties(): PopupProperties = PopupProperties(
    flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
        WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
    dismissOnBackPress = false,
    dismissOnClickOutside = false,
    excludeFromSystemGesture = false
)

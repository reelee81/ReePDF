package hu.reelee81.reepdf

import android.content.Context
import android.graphics.PorterDuff
import android.graphics.Rect
import android.text.method.PasswordTransformationMethod
import android.util.AttributeSet
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.SoundEffectConstants
import android.view.View
import android.view.ViewConfiguration
import android.view.accessibility.AccessibilityEvent
import androidx.appcompat.content.res.AppCompatResources
import androidx.core.view.ViewCompat
import androidx.core.widget.TextViewCompat
import com.google.android.material.textfield.TextInputEditText
import java.io.Closeable

class PasswordToggleEditText @JvmOverloads constructor(
    ctx: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = android.R.attr.editTextStyle
) : TextInputEditText(ctx, attrs, defStyleAttr) {

    private var passwordVisible: Boolean = false
    private var iconTouchActive: Boolean = false
    private var iconLongPressed: Boolean = false

    var onIconLongPress: ((Rect) -> Unit)? = null

    private val iconLongPress = Runnable {
        if (iconTouchActive) {
            iconLongPressed = true
            performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            onIconLongPress?.invoke(iconArea())
        }
    }

    private val asteriskTransformation = object : PasswordTransformationMethod() {
        private inner class AsteriskCharSequence(private val source: CharSequence) : CharSequence {
            override val length: Int get() = source.length
            override fun get(index: Int): Char = '*'
            override fun subSequence(startIndex: Int, endIndex: Int): CharSequence =
                AsteriskCharSequence(source.subSequence(startIndex, endIndex))
            override fun toString(): String = "*".repeat(source.length)
        }

        override fun getTransformation(source: CharSequence?, view: View?): CharSequence {
            return if (source == null) "" else AsteriskCharSequence(source)
        }
    }

    private inner class SavedSelection(private val edit: TextInputEditText) : Closeable {
        private val start = edit.selectionStart
        private val end = edit.selectionEnd
        override fun close() {
            try {
                edit.setSelection(start, end.coerceAtLeast(start))
            } catch (_: Throwable) {
            }
        }
    }

    init {
        setInitialStateMasked()
        ViewCompat.addAccessibilityAction(this, resources.getString(R.string.toggle_password_visibility)) { _, _ ->
            toggleVisibility()
            true
        }
    }

    fun setInitialStateMasked() {
        passwordVisible = false
        transformationMethod = asteriskTransformation

        if (compoundDrawablePadding == 0) {
            compoundDrawablePadding = (8 * resources.displayMetrics.density).toInt()
        }

        updateIcon()
    }

    fun toggleVisibility() {
        SavedSelection(this).use {
            passwordVisible = !passwordVisible
            transformationMethod = if (passwordVisible) null else asteriskTransformation
        }

        updateIcon()
        playSoundEffect(SoundEffectConstants.CLICK)
        sendAccessibilityEvent(AccessibilityEvent.TYPE_VIEW_CLICKED)
    }

    private fun updateIcon() {
        runCatching {
            val resId = if (passwordVisible) R.drawable.ic_visibility_on_24 else R.drawable.ic_visibility_off_24
            val tintId = if (passwordVisible) R.color.ic_visibility_on_color else R.color.ic_visibility_off_color
            val d = AppCompatResources.getDrawable(context, resId)?.mutate()
            setCompoundDrawablesWithIntrinsicBounds(null, null, d, null)
            tintIcon(tintId)
            refreshDrawableState()
            invalidate()
        }.onFailure {
            runCatching {
                val fallback = AppCompatResources.getDrawable(context, R.drawable.ic_visibility_off_24)?.mutate()
                setCompoundDrawablesWithIntrinsicBounds(null, null, fallback, null)
                tintIcon(R.color.ic_visibility_off_color)
                refreshDrawableState()
                invalidate()
            }
        }
    }

    private fun tintIcon(colorId: Int) {
        TextViewCompat.setCompoundDrawableTintList(this, AppCompatResources.getColorStateList(context, colorId))
        TextViewCompat.setCompoundDrawableTintMode(this, PorterDuff.Mode.SRC_IN)
    }

    private fun iconArea(): Rect {
        val iconW = compoundDrawables.getOrNull(2)?.bounds?.width() ?: 0
        return Rect(width - paddingRight - iconW, 0, width - paddingRight, height)
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    override fun onTouchEvent(ev: MotionEvent): Boolean {
        val endAbs = compoundDrawables.getOrNull(2)
        val endDrawable = endAbs ?: return super.onTouchEvent(ev)

        val iconW = endDrawable.bounds.width().takeIf { it > 0 } ?: return super.onTouchEvent(ev)
        val x = ev.x

        fun isInsideIcon(): Boolean {
            val iconLeft = width - paddingRight - iconW
            val iconRight = width - paddingRight
            return x >= iconLeft && x <= iconRight
        }

        when (ev.action) {
            MotionEvent.ACTION_DOWN -> {
                if (isInsideIcon()) {
                    iconTouchActive = true
                    iconLongPressed = false
                    cancelLongPress()
                    cancelPendingInputEvents()
                    postDelayed(iconLongPress, ViewConfiguration.getLongPressTimeout().toLong())
                    return true
                }
            }

            MotionEvent.ACTION_MOVE -> {
                if (iconTouchActive) {
                    if (!isInsideIcon()) {
                        iconTouchActive = false
                        removeCallbacks(iconLongPress)
                    }
                    return true
                }
            }

            MotionEvent.ACTION_UP -> {
                removeCallbacks(iconLongPress)
                if (iconTouchActive && iconLongPressed) {
                    iconTouchActive = false
                    return true
                }
                if (iconTouchActive && isInsideIcon()) {
                    toggleVisibility()
                    performClick()
                    cancelPendingInputEvents()
                    iconTouchActive = false
                    return true
                }
                iconTouchActive = false
            }

            MotionEvent.ACTION_CANCEL -> {
                removeCallbacks(iconLongPress)
                iconTouchActive = false
            }
        }

        return super.onTouchEvent(ev)
    }
}

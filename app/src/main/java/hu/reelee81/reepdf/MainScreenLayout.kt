package hu.reelee81.reepdf

import android.content.Context
import android.util.AttributeSet
import androidx.coordinatorlayout.widget.CoordinatorLayout

class MainScreenLayout(context: Context, attrs: AttributeSet?) : CoordinatorLayout(context, attrs) {
    override fun shouldDelayChildPressedState(): Boolean = false
}

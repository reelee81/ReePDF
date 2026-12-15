package hu.reelee81.reepdf

import android.content.res.Configuration
import android.os.Build
import androidx.activity.ComponentActivity
import androidx.annotation.RequiresApi
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner

internal class LateConfiguration<T>(private val current: () -> T, private val tell: () -> Unit) {
    private var heard = current()

    fun onHeard() {
        heard = current()
    }

    fun onProcessChanged() {
        if (current() != heard) tell()
    }

    companion object {
        private val screens = mutableListOf<LateConfiguration<*>>()

        fun follow(activity: ComponentActivity) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
            val late = LateConfiguration({ processWide(activity.resources.configuration) }) {
                activity.onConfigurationChanged(Configuration(activity.resources.configuration))
                activity.window.decorView.dispatchConfigurationChanged(Configuration(activity.resources.configuration))
            }
            screens += late
            activity.addOnConfigurationChangedListener { late.onHeard() }
            activity.lifecycle.addObserver(object : DefaultLifecycleObserver {
                override fun onDestroy(owner: LifecycleOwner) {
                    screens -= late
                }
            })
        }

        fun onProcessChanged() = screens.toList().forEach { it.onProcessChanged() }

        @RequiresApi(Build.VERSION_CODES.S)
        private fun processWide(config: Configuration): List<Any> =
            listOf(config.uiMode, config.locales, config.fontScale, config.fontWeightAdjustment)
    }
}

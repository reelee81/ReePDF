package hu.reelee81.reepdf

import android.view.Choreographer
import androidx.activity.ComponentActivity
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner

internal class FrameAfterReturn(private val requestFrame: () -> Unit) {
    private var awaitsDraw = false

    fun onStarted() {
        awaitsDraw = true
    }

    fun onDrawn() {
        if (!awaitsDraw) return
        awaitsDraw = false
        requestFrame()
    }

    companion object {
        fun follow(activity: ComponentActivity) {
            val decor = activity.window.decorView
            val frames = FrameAfterReturn { decor.post { Choreographer.getInstance().postFrameCallback { } } }
            decor.viewTreeObserver.addOnDrawListener(frames::onDrawn)
            activity.lifecycle.addObserver(object : DefaultLifecycleObserver {
                override fun onStart(owner: LifecycleOwner) = frames.onStarted()
            })
        }
    }
}

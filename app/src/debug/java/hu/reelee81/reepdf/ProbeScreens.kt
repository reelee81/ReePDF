package hu.reelee81.reepdf

import android.app.Activity
import android.app.Application
import android.os.Bundle
import hu.reelee81.reepdf.viewer.MainOwnCropper
import hu.reelee81.reepdf.viewer.MainOwnPlacer
import hu.reelee81.reepdf.viewer.MainOwnScreen
import hu.reelee81.reepdf.viewer.MainOwnViewer
import java.lang.ref.WeakReference

object ProbeScreens : Application.ActivityLifecycleCallbacks {
    private var resumed: WeakReference<MainActivity>? = null
    private var created = emptyList<WeakReference<MainActivity>>()

    var returns = 0
        private set

    val window: MainActivity?
        get() = resumed?.get()

    private val own: MainOwnScreen?
        get() = window?.screen?.own?.shown

    val main: MainActivity?
        get() = window?.takeIf { own == null }

    val latestMain: MainActivity?
        get() = created.mapNotNull { it.get() }.lastOrNull { !it.isFinishing }

    val cropper: MainOwnCropper?
        get() = own as? MainOwnCropper

    val placer: MainOwnPlacer?
        get() = own as? MainOwnPlacer

    val viewer: MainOwnViewer?
        get() = own as? MainOwnViewer

    fun closeOwn(): String {
        if (window == null) return "main=0"
        when (val open = own) {
            null -> return "ok=1|closed=0"
            is MainOwnViewer -> open.onCancelWait()
            is MainOwnCropper -> open.onDiscard()
            is MainOwnPlacer -> open.onDiscard()
        }
        return "ok=1|closed=1"
    }

    override fun onActivityResumed(activity: Activity) {
        if (activity is MainActivity) {
            resumed = WeakReference(activity)
            returns++
        }
    }

    override fun onActivityPaused(activity: Activity) {
        if (resumed?.get() === activity) resumed = null
    }

    override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {
        if (activity is MainActivity) created += WeakReference(activity)
    }

    override fun onActivityStarted(activity: Activity) = Unit

    override fun onActivityStopped(activity: Activity) = Unit

    override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit

    override fun onActivityDestroyed(activity: Activity) {
        created = created.filter { it.get() != null && it.get() !== activity }
    }
}

package hu.reelee81.reepdf

import android.app.Activity
import android.app.Application
import android.os.Bundle
import java.lang.ref.WeakReference

object ProbeScreens : Application.ActivityLifecycleCallbacks {
    private var resumed: WeakReference<MainActivity>? = null
    private var cropping: WeakReference<PageCropper>? = null

    val main: MainActivity?
        get() = resumed?.get()

    val cropper: PageCropper?
        get() = cropping?.get()

    override fun onActivityResumed(activity: Activity) {
        if (activity is MainActivity) resumed = WeakReference(activity)
        if (activity is PageCropper) cropping = WeakReference(activity)
    }

    override fun onActivityPaused(activity: Activity) {
        if (resumed?.get() === activity) resumed = null
        if (cropping?.get() === activity) cropping = null
    }

    override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit

    override fun onActivityStarted(activity: Activity) = Unit

    override fun onActivityStopped(activity: Activity) = Unit

    override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit

    override fun onActivityDestroyed(activity: Activity) = Unit
}

package hu.reelee81.reepdf

import android.app.Activity
import android.app.Application
import android.os.Bundle
import java.lang.ref.WeakReference

object ProbeScreens : Application.ActivityLifecycleCallbacks {
    private var resumed: WeakReference<MainActivity>? = null
    private var created = emptyList<WeakReference<MainActivity>>()
    private var cropping: WeakReference<PageCropper>? = null
    private var placing: WeakReference<SignaturePlacer>? = null
    private var viewing: WeakReference<PdfViewer>? = null
    private val entered = mutableListOf<String>()

    var returns = 0
        private set

    val main: MainActivity?
        get() = resumed?.get()

    val latestMain: MainActivity?
        get() = created.mapNotNull { it.get() }.lastOrNull { !it.isFinishing }

    val cropper: PageCropper?
        get() = cropping?.get()

    val placer: SignaturePlacer?
        get() = placing?.get()

    val viewer: PdfViewer?
        get() = viewing?.get()

    val front: Activity?
        get() = viewer ?: cropper ?: placer ?: main

    val entries: String
        get() = entered.joinToString(",").ifEmpty { "-" }

    override fun onActivityResumed(activity: Activity) {
        if (activity is MainActivity) {
            resumed = WeakReference(activity)
            returns++
        }
        if (activity is PageCropper) cropping = WeakReference(activity)
        if (activity is SignaturePlacer) placing = WeakReference(activity)
        if (activity is PdfViewer) viewing = WeakReference(activity)
    }

    override fun onActivityPaused(activity: Activity) {
        if (resumed?.get() === activity) resumed = null
        if (cropping?.get() === activity) cropping = null
        if (placing?.get() === activity) placing = null
        if (viewing?.get() === activity) viewing = null
    }

    override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {
        if (activity is MainActivity) created += WeakReference(activity)
        if (activity is FileEntry) entered += if (activity.isTaskRoot) "own" else "in"
    }

    override fun onActivityStarted(activity: Activity) = Unit

    override fun onActivityStopped(activity: Activity) = Unit

    override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit

    override fun onActivityDestroyed(activity: Activity) {
        created = created.filter { it.get() != null && it.get() !== activity }
    }
}

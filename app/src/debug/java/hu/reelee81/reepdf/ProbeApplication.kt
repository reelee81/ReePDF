package hu.reelee81.reepdf

import android.content.res.Configuration

class ProbeApplication : ReePdfApplication() {
    override fun onCreate() {
        super.onCreate()
        registerActivityLifecycleCallbacks(ProbeScreens)
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        ProbeWindow.onProcessChanged()
        super.onConfigurationChanged(newConfig)
    }
}

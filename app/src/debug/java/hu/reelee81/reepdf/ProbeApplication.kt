package hu.reelee81.reepdf

import android.app.Application

class ProbeApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        registerActivityLifecycleCallbacks(ProbeScreens)
    }
}

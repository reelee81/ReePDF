package hu.reelee81.reepdf

import android.app.Application
import android.content.res.Configuration

open class ReePdfApplication : Application() {
    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        LateConfiguration.onProcessChanged()
    }
}

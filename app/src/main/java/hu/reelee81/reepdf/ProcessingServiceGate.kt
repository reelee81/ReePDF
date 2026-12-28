package hu.reelee81.reepdf

import android.app.NotificationManager

object ProcessingServiceGate {
    fun notificationsOn(appEnabled: Boolean, channelImportance: Int?): Boolean =
        appEnabled && channelImportance != NotificationManager.IMPORTANCE_NONE

    fun maySend(running: Boolean, screenShown: Boolean, notificationsOn: () -> Boolean): Boolean =
        (running || screenShown) && notificationsOn()
}

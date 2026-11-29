package hu.reelee81.reepdf

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class ProbeReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val screen = ProbeScreens.main
        resultData = if (screen == null) "main=0" else ProbeCommands(screen).run(intent)
    }
}

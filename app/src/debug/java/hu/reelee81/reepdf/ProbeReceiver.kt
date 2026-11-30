package hu.reelee81.reepdf

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class ProbeReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        resultData = if (intent.getStringExtra("k").orEmpty().startsWith("cropper")) {
            ProbeScreens.cropper?.let { ProbeCropper(it).run(intent) } ?: "cropper=0"
        } else {
            ProbeScreens.main?.let { ProbeCommands(it).run(intent) } ?: "main=0"
        }
    }
}

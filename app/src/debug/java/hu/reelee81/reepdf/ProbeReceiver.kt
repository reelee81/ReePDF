package hu.reelee81.reepdf

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class ProbeReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val command = intent.getStringExtra("k").orEmpty()
        if (command == "touch") {
            ProbeTouch.start(intent, goAsync())
            return
        }
        if (command == "touchState") {
            resultData = ProbeTouch.state()
            return
        }
        val front = ProbeScreens.front
        resultData = when {
            command in ProbeSemantics.COMMANDS && front != null && front !is MainActivity -> ProbeSemantics.run(front, intent)
            command.startsWith("cropper") -> ProbeScreens.cropper?.let { ProbeCropper(it).run(intent) } ?: "cropper=0"
            command.startsWith("placer") -> ProbeScreens.placer?.let { ProbePlacer(it).run(intent) } ?: "placer=0"
            command == "viewer" || command.startsWith("vw") -> ProbeScreens.viewer?.let { ProbeViewer(it).run(intent) } ?: "viewer=0"
            command == "recreateMain" || command == "stateBehind" -> ProbeScreens.latestMain?.let { ProbeCommands(it).run(intent) } ?: "main=0"
            else -> ProbeScreens.main?.let { ProbeCommands(it).run(intent) } ?: "main=0"
        }
    }
}

package hu.reelee81.reepdf

import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.view.Choreographer
import kotlin.concurrent.thread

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
        if (command == "burst") {
            ProbeBurst.start(intent, goAsync())
            return
        }
        if (command == "iconTap") {
            resultData = ProbeBurst.withIcon(intent)
            return
        }
        if (command == "share") {
            resultData = ProbeShare(context).run(intent)
            return
        }
        if (command == "closeOwn") {
            resultData = ProbeScreens.closeOwn()
            return
        }
        if (command == "waiting") {
            resultData = "ok=1|count=${ProbeScreens.latestMain?.screen?.works?.waiting?.value ?: 0}|returns=${ProbeScreens.returns}"
            return
        }
        if (command == "notifications") {
            resultData = notifications(context)
            return
        }
        if (command == "lang") {
            resultData = ProbeWindow.language(intent.getStringExtra("a"))
            return
        }
        if (command == "langProcess") {
            resultData = ProbeWindow.processLanguage(intent.getStringExtra("a"))
            return
        }
        if (command == "textMenu") {
            resultData = ProbeTextMenu.state()
            return
        }
        if (command == "textMenuLabels") {
            resultData = ProbeScreens.window?.let(ProbeTextMenu::labels) ?: "error=screen"
            return
        }
        if (command == "magnifier" || command == "magnifierLook") {
            val read = if (command == "magnifier") ProbeMagnifier::places else ProbeMagnifier::look
            resultData = ProbeScreens.window?.let(read) ?: "error=screen"
            return
        }
        if (command == "textTarget") {
            resultData = ProbeTextTarget.run(context, intent.getStringExtra("a"))
            return
        }
        if (command == "textApps") {
            resultData = ProbeTextApps.list()
            return
        }
        if (command == "textAppsTime") {
            val reply = goAsync()
            thread {
                reply.resultData = ProbeTextApps.time(context)
                reply.finish()
            }
            return
        }
        if (command == "textMenuPress") {
            resultData = ProbeTextMenu.press(intent.getStringExtra("a"))
            return
        }
        if (command == "cell") {
            afterNextFrame(goAsync()) { answer(command, intent) }
            return
        }
        resultData = answer(command, intent)
    }

    private fun answer(command: String, intent: Intent): String {
        val window = ProbeScreens.window
        return when {
            command in ProbeSemantics.COMMANDS && window != null && ProbeScreens.main == null -> ProbeSemantics.run(window, intent)
            command.startsWith("cropper") -> ProbeScreens.cropper?.let { ProbeCropper(checkNotNull(window), it).run(intent) } ?: "cropper=0"
            command.startsWith("placer") -> ProbeScreens.placer?.let { ProbePlacer(checkNotNull(window), it).run(intent) } ?: "placer=0"
            command == "viewer" || command.startsWith("vw") ->
                ProbeScreens.viewer?.let { ProbeViewer(checkNotNull(window), it).run(intent) } ?: "viewer=0"
            command in BEHIND -> ProbeScreens.latestMain?.let { ProbeCommands(it).run(intent) } ?: "main=0"
            else -> ProbeScreens.main?.let { ProbeCommands(it).run(intent) } ?: "main=0"
        }
    }

    private fun notifications(context: Context): String {
        val channels = context.getSystemService(NotificationManager::class.java)?.notificationChannels.orEmpty()
        return "ok=1|on=${ProbeWindow.flag(PdfProcessingNotifications.areOn(context))}|channel=${channels.joinToString(",") { ProbeWindow.clean(it.name) }}"
    }

    private fun afterNextFrame(reply: PendingResult, answer: () -> String) {
        val handler = Handler(Looper.getMainLooper())
        var done = false
        val finish = Runnable {
            if (done) return@Runnable
            done = true
            reply.resultData = answer()
            reply.finish()
        }
        Choreographer.getInstance().postFrameCallback { handler.post(finish) }
        handler.postDelayed(finish, FRAME_WAIT_MS)
    }

    private companion object {
        const val FRAME_WAIT_MS = 500L
        val BEHIND = setOf("recreateMain", "stateBehind", "queueRelease")
    }
}

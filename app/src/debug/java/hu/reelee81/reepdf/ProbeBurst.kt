package hu.reelee81.reepdf

import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.os.SystemClock

object ProbeBurst {
    private const val LIMIT_MS = 8_000L
    private const val ICON_FLAGS = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED
    private val NAMES = listOf("k", "a", "b")
    private val handler = Handler(Looper.getMainLooper())

    fun start(intent: Intent, reply: BroadcastReceiver.PendingResult) {
        val screen = ProbeScreens.main ?: return answer(reply, "main=0")
        val first = command(intent.getStringExtra("a")) ?: return answer(reply, "error=args")
        val next = intent.getStringExtra("b")?.let { command(it) ?: return answer(reply, "error=args") } ?: first
        Run(screen, next, reply, ProbeCommands(screen).run(first)).next()
    }

    fun withIcon(intent: Intent): String {
        val screen = ProbeScreens.main ?: return "main=0"
        val tap = command(intent.getStringExtra("a")) ?: return "error=args"
        screen.startActivity(Intent.makeMainActivity(ComponentName(screen, MainActivity::class.java)).addFlags(ICON_FLAGS))
        return ProbeCommands(screen).run(tap)
    }

    private fun command(line: String?): Intent? {
        val words = line.orEmpty().split(' ').filter { it.isNotEmpty() }
        if (words.isEmpty() || words.size > NAMES.size) return null
        return words.foldIndexed(Intent()) { index, command, word -> command.putExtra(NAMES[index], word) }
    }

    private fun answer(reply: BroadcastReceiver.PendingResult, result: String) {
        reply.resultData = result
        reply.finish()
    }

    private class Run(
        private val screen: MainActivity,
        private val command: Intent,
        private val reply: BroadcastReceiver.PendingResult,
        private val first: String
    ) : Runnable {
        private val end = SystemClock.uptimeMillis() + LIMIT_MS
        private var tries = 0
        private var taken = 0

        fun next() {
            handler.post(this)
        }

        override fun run() {
            val left = ProbeScreens.main !== screen
            if (left || SystemClock.uptimeMillis() > end) {
                answer(reply, "ok=1|first=${first.substringBefore('|')}|tries=$tries|taken=$taken|left=${ProbeWindow.flag(left)}")
                return
            }
            tries++
            if (ProbeCommands(screen).run(command).startsWith("ok=1")) taken++
            next()
        }
    }
}

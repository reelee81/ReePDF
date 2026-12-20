package hu.reelee81.reepdf

import android.app.Activity
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.widget.TextView
import java.lang.ref.WeakReference
import java.security.MessageDigest

class ProbeTextTarget : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        shown = WeakReference(this)
        received = intent
        count += 1
        setContentView(TextView(this).apply { text = intent.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT) })
    }

    override fun onDestroy() {
        if (shown?.get() === this) shown = null
        super.onDestroy()
    }

    companion object {
        private const val HEAD = 200
        private var shown: WeakReference<ProbeTextTarget>? = null
        private var received: Intent? = null
        private var count = 0

        fun run(context: Context, what: String?): String {
            when (what) {
                "on" -> offer(context, PackageManager.COMPONENT_ENABLED_STATE_ENABLED)
                "off" -> offer(context, PackageManager.COMPONENT_ENABLED_STATE_DEFAULT)
                "close" -> shown?.get()?.finish()
                "state" -> Unit
                else -> return "error=target"
            }
            return state(context)
        }

        private fun offer(context: Context, state: Int) {
            received = null
            count = 0
            context.packageManager.setComponentEnabledSetting(name(context), state, PackageManager.DONT_KILL_APP)
        }

        private fun name(context: Context) = ComponentName(context, ProbeTextTarget::class.java)

        private fun state(context: Context): String {
            val screen = shown?.get()
            val text = received?.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT)?.toString()
            val clip = screen?.takeIf { it.hasWindowFocus() }?.getSystemService(ClipboardManager::class.java)?.primaryClip?.getItemAt(0)?.text?.toString()
            return listOf(
                "ok=1",
                "on=${ProbeWindow.flag(context.packageManager.getComponentEnabledSetting(name(context)) == PackageManager.COMPONENT_ENABLED_STATE_ENABLED)}",
                "target=${name(context).flattenToString()}",
                "open=${ProbeWindow.flag(screen != null)}",
                "count=$count",
                "action=${received?.action ?: "-"}",
                "type=${received?.type ?: "-"}",
                "readOnly=${received?.takeIf { it.hasExtra(Intent.EXTRA_PROCESS_TEXT_READONLY) }?.let { ProbeWindow.flag(it.getBooleanExtra(Intent.EXTRA_PROCESS_TEXT_READONLY, false)) } ?: "-"}",
                "len=${text?.length ?: "-"}",
                "hash=${text?.let(::hash) ?: "-"}",
                "clipHash=${clip?.let(::hash) ?: "-"}",
                "head=${text?.take(HEAD)?.let(Uri::encode) ?: "-"}"
            ).joinToString("|")
        }

        private fun hash(text: String): String =
            MessageDigest.getInstance("SHA-256").digest(text.encodeToByteArray()).take(8).joinToString("") { "%02x".format(it) }
    }
}

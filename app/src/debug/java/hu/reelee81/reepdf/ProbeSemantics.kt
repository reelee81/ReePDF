package hu.reelee81.reepdf

import android.app.Activity
import android.content.Intent
import android.view.View
import android.view.ViewGroup
import android.view.textclassifier.TextClassificationManager
import android.view.textclassifier.TextClassifier
import androidx.compose.runtime.CompositionLocalMap
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import kotlin.math.roundToInt

object ProbeSemantics {
    val COMMANDS = setOf("dlgBox", "dlgDesc", "dlgProgress")

    fun run(screen: Activity, intent: Intent): String = find(nodes(screen), intent)

    fun nodes(screen: Activity): List<SemanticsNode> = screenNodes(screen.window.decorView)

    fun find(nodes: List<SemanticsNode>, intent: Intent): String {
        if (intent.getStringExtra(COMMAND) == "dlgProgress") return progress(nodes, intent)
        val text = intent.getStringExtra(FIRST)
        if (text.isNullOrEmpty()) return "error=text"
        val read: (SemanticsNode) -> String? = if (intent.getStringExtra(COMMAND) == "dlgDesc") ::description else ::text
        val found = nodes.filter { read(it) == text }
        return "ok=1|count=${found.size}|box=${box(found.lastOrNull())}|boxes=${found.joinToString(";") { box(it) }.ifEmpty { "-" }}"
    }

    fun text(node: SemanticsNode): String? = node.config.getOrNull(SemanticsProperties.Text)?.joinToString("") { it.text }

    fun classifier(node: SemanticsNode?): String {
        val layout = node?.layoutInfo ?: return "-"
        val locals = layout.javaClass.getMethod("getCompositionLocalMap").invoke(layout) as? CompositionLocalMap ?: return "-"
        val chosen = locals[LocalContext].getSystemService(TextClassificationManager::class.java)?.textClassifier ?: return "-"
        return if (chosen === TextClassifier.NO_OP) "off" else "on"
    }

    fun box(node: SemanticsNode?): String {
        if (node == null) return "-"
        val at = node.positionOnScreen
        val left = at.x.roundToInt()
        val top = at.y.roundToInt()
        return "$left,$top,${left + node.size.width},${top + node.size.height}"
    }

    private fun progress(nodes: List<SemanticsNode>, intent: Intent): String {
        val label = intent.getStringExtra(FIRST)
        if (label.isNullOrEmpty()) return "error=text"
        val value = intent.getStringExtra(SECOND)?.toFloatOrNull() ?: return "error=value"
        val node = nodes.lastOrNull { description(it) == label && SemanticsActions.SetProgress in it.config } ?: return "error=missing"
        val before = node.config.getOrNull(SemanticsProperties.ProgressBarRangeInfo)?.current
        val done = node.config[SemanticsActions.SetProgress].action?.invoke(value) == true
        return "ok=1|done=${ProbeWindow.flag(done)}|before=${before ?: "-"}|box=${box(node)}"
    }

    private fun description(node: SemanticsNode): String? = node.config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString("")

    private fun screenNodes(view: View): List<SemanticsNode> = when (view) {
        is RootForTest -> view.semanticsOwner.getAllSemanticsNodes(mergingEnabled = false).filter { it.layoutInfo.isPlaced }
        is ViewGroup -> (0 until view.childCount).flatMap { screenNodes(view.getChildAt(it)) }
        else -> emptyList()
    }

    private const val COMMAND = "k"
    private const val FIRST = "a"
    private const val SECOND = "b"
}

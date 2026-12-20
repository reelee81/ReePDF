package hu.reelee81.reepdf

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Test
import org.w3c.dom.Element
import org.w3c.dom.NodeList

class ManifestQueriesTest {
    @Test
    fun theAppSeesWhoeverTakesAPdfOrASelectedText() {
        val manifest = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(File("src/main/AndroidManifest.xml")).documentElement
        val asked = manifest.getElementsByTagName("queries").elements().flatMap { it.getElementsByTagName("intent").elements() }.map { intent ->
            val action = intent.getElementsByTagName("action").elements().single().getAttribute("android:name")
            val type = intent.getElementsByTagName("data").elements().single().getAttribute("android:mimeType")
            action to type
        }
        val expected = listOf("android.intent.action.SEND" to "application/pdf", "android.intent.action.PROCESS_TEXT" to "text/plain")
        assertEquals(expected, asked)
    }

    private fun NodeList.elements(): List<Element> = (0 until length).map { item(it) as Element }
}

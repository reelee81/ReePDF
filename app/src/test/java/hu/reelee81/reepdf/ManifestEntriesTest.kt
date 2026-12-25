package hu.reelee81.reepdf

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.w3c.dom.Element
import org.w3c.dom.NodeList

class ManifestEntriesTest {
    private val activities = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(File("src/main/AndroidManifest.xml"))
        .documentElement.getElementsByTagName("activity").elements()
    private val main = activities.first()

    @Test
    fun theAppIsOneScreenInOneTask() {
        assertEquals(listOf("hu.reelee81.reepdf.MainActivity"), activities.map { it.value("name") })
        assertEquals("singleTask", main.value("launchMode"))
        assertEquals("true", main.value("exported"))
        for (name in listOf("taskAffinity", "alwaysRetainTaskState", "clearTaskOnLaunch", "finishOnTaskLaunch", "noHistory", "excludeFromRecents")) {
            assertFalse(name, main.hasAttribute("android:$name"))
        }
    }

    @Test
    fun theIconAndEveryFileOpenTheMainScreen() {
        val opened = listOf("DEFAULT", "BROWSABLE")
        val expected = listOf(
            filter(listOf("MAIN"), listOf("LAUNCHER"), emptyList(), emptyList()),
            filter(listOf("SEND"), listOf("DEFAULT"), emptyList(), listOf("application/pdf")),
            filter(listOf("SEND_MULTIPLE"), listOf("DEFAULT"), emptyList(), listOf("application/pdf")),
            filter(listOf("VIEW"), opened, listOf("content", "file"), listOf("application/pdf")),
            filter(listOf("SEND"), listOf("DEFAULT"), emptyList(), listOf("image/*")),
            filter(listOf("VIEW"), opened, listOf("content", "file"), listOf("image/*"))
        )
        assertEquals(expected, filters(main))
    }

    private fun filter(actions: List<String>, categories: List<String>, schemes: List<String>, types: List<String>) =
        listOf(actions, categories, schemes, types)

    private fun filters(activity: Element) = activity.getElementsByTagName("intent-filter").elements().map { found ->
        val data = found.getElementsByTagName("data").elements()
        filter(
            names(found, "action"),
            names(found, "category"),
            data.map { it.value("scheme") }.filter(String::isNotEmpty),
            data.map { it.value("mimeType") }.filter(String::isNotEmpty)
        )
    }

    private fun names(filter: Element, tag: String) = filter.getElementsByTagName(tag).elements().map { it.value("name").substringAfterLast('.') }

    private fun Element.value(name: String): String = getAttribute("android:$name")

    private fun NodeList.elements(): List<Element> = (0 until length).map { item(it) as Element }
}

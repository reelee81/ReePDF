package hu.reelee81.reepdf.operations

import hu.reelee81.reepdf.viewer.MainImageSize
import java.io.File
import java.io.IOException
import kotlin.coroutines.cancellation.CancellationException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ImagePagesTest {
    @get:Rule
    val temp = TemporaryFolder()

    private val images by lazy { pages(temp.root) }
    private var sizeOf: (File) -> MainImageSize = { error("no size expected") }

    @Test
    fun aConversionThatStopsHalfwayLeavesNoFile() {
        val image = image(png(5, 5000))
        for (stop in listOf(CancellationException("cancelled"), OutOfMemoryError("full"), IllegalStateException("broken"))) {
            var asked = 0
            val thrown = assertThrows(Throwable::class.java) {
                images.toPdf(image) {
                    if (++asked == 2) {
                        assertEquals(1, converted().size)
                        throw stop
                    }
                }
            }
            assertEquals(stop, thrown)
            assertEquals(2, asked)
            assertEquals(emptyList<String>(), converted())
        }

        assertEquals(listOf(5), widths(images.toPdf(image) {}))
        assertEquals(1, converted().size)
    }

    @Test
    fun anUnreadableImageLeavesNoFileAndKeepsItsCause() {
        sizeOf = { MainImageSize(40, 30) }
        for ((content, hasCause) in listOf(png(10, 10).copyOf(8) to true, png(10, 10).copyOf(45) to false, NOTES to true)) {
            val thrown = assertThrows(IOException::class.java) { images.toPdf(image(content)) {} }
            assertEquals("unreadable", thrown.message)
            assertEquals(hasCause, thrown.cause != null)
            assertEquals(emptyList<String>(), converted())
        }
    }

    @Test
    fun anImageThatTheDrawingEngineCannotOpenIsRefusedThoughItCouldBePlaced() {
        val photo = image(PHOTO.readBytes())
        for ((width, height) in listOf(0 to 0, 0 to 30, 40 to -1)) {
            sizeOf = { file ->
                assertEquals(photo, file)
                MainImageSize(width, height)
            }
            assertEquals("unreadable", assertThrows(IOException::class.java) { images.toPdf(photo) {} }.message)
            assertEquals(emptyList<String>(), converted())
        }

        sizeOf = { MainImageSize(8411, 8411) }
        assertEquals(listOf(60), widths(images.toPdf(photo) {}))
    }

    @Test
    fun aTooLargeImageIsRefusedWithoutReadingItIntoTheMemory() {
        for ((width, height) in listOf(8412 to 30, 40 to 8412)) {
            sizeOf = { MainImageSize(width, height) }
            assertEquals("too large", assertThrows(IOException::class.java) { images.toPdf(image(NOTES)) {} }.message)
            assertEquals(emptyList<String>(), converted())
        }
    }

    @Test
    fun aTargetThatCannotBeWrittenIsNotTakenForAnUnreadableImage() {
        val gone = pages(File(temp.root, "gone")) { it }
        sizeOf = { MainImageSize(40, 30) }
        for (content in listOf(png(10, 10), PHOTO.readBytes())) {
            val thrown = assertThrows(IOException::class.java) { gone.toPdf(image(content)) {} }
            assertNotEquals("unreadable", thrown.message)
        }
    }

    private fun pages(root: File, created: (File) -> File = { it.apply { mkdirs() } }) =
        ImagePages(WorkFolder(root) { created(root) }, { sizeOf(it) }, ImagePages.Messages("unreadable", "too large"))

    private fun image(content: ByteArray) = File(temp.root, "image").apply { writeBytes(content) }

    private fun converted(): List<String> = temp.root.list().orEmpty().filter { it.endsWith(".pdf") }

    private companion object {
        val PHOTO = File("src/test/resources/photo.jpg")
        val NOTES = "notes of a meeting".toByteArray()
    }
}

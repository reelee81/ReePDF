package hu.reelee81.reepdf.operations

import com.itextpdf.io.image.ImageData
import com.itextpdf.io.image.ImageDataFactory
import com.itextpdf.kernel.geom.PageSize
import com.itextpdf.kernel.geom.Rectangle
import com.itextpdf.kernel.pdf.PdfDocument
import com.itextpdf.kernel.pdf.PdfWriter
import com.itextpdf.kernel.pdf.canvas.PdfCanvas
import hu.reelee81.reepdf.pdf.PdfIo
import hu.reelee81.reepdf.pdf.PdfPngPage
import hu.reelee81.reepdf.pdf.PngImage
import hu.reelee81.reepdf.viewer.MainImageSize
import java.io.File
import java.io.IOException

class ImagePages(private val folder: WorkFolder, private val sizeOf: (image: File) -> MainImageSize, private val messages: Messages) {
    class Messages(val unreadable: String, val tooLarge: String)

    fun toPdf(image: File, ensureActive: () -> Unit): File {
        val target = folder.newImagePdf()
        try {
            val png = readable { PngImage.open(image) }
            if (png != null) {
                checkSize(png.width, png.height)
                if (!PdfPngPage.write(png, target, ensureActive)) throw IOException(messages.unreadable)
            } else {
                val size = sizeOf(image)
                checkSize(size.width, size.height)
                write(readable { checkNotNull(ImageDataFactory.create(image.readBytes())) }, target)
            }
        } catch (e: Throwable) {
            runCatching { target.delete() }
            throw e
        }
        return target
    }

    private inline fun <T> readable(read: () -> T): T = try {
        read()
    } catch (e: Exception) {
        throw IOException(messages.unreadable, e)
    }

    private fun checkSize(width: Int, height: Int) {
        if (width <= 0 || height <= 0) throw IOException(messages.unreadable)
        if (width > MAX_SIDE || height > MAX_SIDE) throw IOException(messages.tooLarge)
    }

    private fun write(picture: ImageData, target: File) {
        val pageRect = Rectangle(picture.width, picture.height)
        PdfDocument(PdfWriter(target.absolutePath, PdfIo.writerProperties())).use { pdf ->
            pdf.setFlushUnusedObjects(true)
            val page = pdf.addNewPage(PageSize(pageRect))
            PdfCanvas(page).addImageFittedIntoRectangle(picture, pageRect, false)
            page.flush()
        }
    }

    private companion object {
        const val MAX_SIDE = 8411
    }
}

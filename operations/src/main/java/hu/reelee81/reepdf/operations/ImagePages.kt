package hu.reelee81.reepdf.operations

import com.itextpdf.io.image.ImageDataFactory
import com.itextpdf.kernel.geom.PageSize
import com.itextpdf.kernel.geom.Rectangle
import com.itextpdf.kernel.pdf.PdfDocument
import com.itextpdf.kernel.pdf.PdfWriter
import com.itextpdf.kernel.pdf.canvas.PdfCanvas
import hu.reelee81.reepdf.pdf.PdfIo
import java.io.File
import java.io.FileInputStream
import java.io.IOException

class ImagePages(private val folder: WorkFolder, private val platform: OperationPlatform) {
    fun toPdf(image: File): File {
        val out = folder.newImagePdf()

        val size = platform.imageSize(image)
        if (size.width <= 0 || size.height <= 0) throw IOException(platform.text(OperationText.IMAGE_UNREADABLE))

        if (size.width > MAX_IMG_W || size.height > MAX_IMG_H) {
            throw IOException(platform.text(OperationText.IMAGE_TOO_LARGE))
        }

        if (image.isLikelyPng()) platform.pngToPdf(image, out, size) else jpegToPdf(image, out)
        return out
    }

    private fun File.isLikelyPng(): Boolean {
        return try {
            FileInputStream(this).use { fis ->
                val header = ByteArray(8)
                fis.read(header) == 8 &&
                        header[0] == 0x89.toByte() &&
                        header[1] == 0x50.toByte() &&
                        header[2] == 0x4E.toByte() &&
                        header[3] == 0x47.toByte() &&
                        header[4] == 0x0D.toByte() &&
                        header[5] == 0x0A.toByte() &&
                        header[6] == 0x1A.toByte() &&
                        header[7] == 0x0A.toByte()
            }
        } catch (_: Throwable) {
            name.lowercase().endsWith(".png")
        }
    }

    companion object {
        private const val MAX_IMG_W = 8411
        private const val MAX_IMG_H = 8411

        fun jpegToPdf(image: File, target: File) {
            val imageData = ImageDataFactory.create(image.absolutePath)
            val imgW = imageData.width.coerceAtLeast(1f)
            val imgH = imageData.height.coerceAtLeast(1f)
            val pageRect = Rectangle(imgW, imgH)

            PdfDocument(PdfWriter(target.absolutePath, PdfIo.writerProperties())).use { destDoc ->
                destDoc.setFlushUnusedObjects(true)
                val pg = destDoc.addNewPage(PageSize(pageRect))
                PdfCanvas(pg).addImageFittedIntoRectangle(imageData, pageRect, false)
                pg.flush()
            }
        }
    }
}

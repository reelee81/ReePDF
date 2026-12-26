package hu.reelee81.reepdf.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class IncomingFileKindTest {
    @Test
    fun aPdfTypeOrAPdfNameIsAccepted() {
        assertTrue(IncomingFileKind.looksLikePdf("application/pdf", "document"))
        assertTrue(IncomingFileKind.looksLikePdf("application/x-pdf", "document"))
        assertTrue(IncomingFileKind.looksLikePdf("binary/octet-stream", "invoice.pdf"))
    }

    @Test
    fun aMissingOrGenericApplicationTypeIsTriedAsPdf() {
        assertTrue(IncomingFileKind.looksLikePdf(null, ""))
        assertTrue(IncomingFileKind.looksLikePdf(null, "attachment"))
        assertTrue(IncomingFileKind.looksLikePdf("application/octet-stream", "download"))
        assertTrue(IncomingFileKind.looksLikePdf("application/x-download", "download"))
        assertTrue(IncomingFileKind.looksLikePdf("application/zip", "archive.zip"))
        assertTrue(
            IncomingFileKind.looksLikePdf(
                "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                "letter.docx"
            )
        )
    }

    @Test
    fun imageTextAudioAndVideoTypesAreNeverPdfEvenWithAPdfName() {
        assertFalse(IncomingFileKind.looksLikePdf("image/png", "scan.png"))
        assertFalse(IncomingFileKind.looksLikePdf("image/jpeg", "scan.pdf"))
        assertFalse(IncomingFileKind.looksLikePdf("text/plain", "notes.pdf"))
        assertFalse(IncomingFileKind.looksLikePdf("audio/mpeg", "song.mp3"))
        assertFalse(IncomingFileKind.looksLikePdf("video/mp4", "clip.mp4"))
    }

    @Test
    fun anOtherTypeWithoutAPdfNameIsNotPdf() {
        assertFalse(IncomingFileKind.looksLikePdf("binary/octet-stream", "data.bin"))
    }

    @Test
    fun onlyJpegAndPngImageTypesAreSupported() {
        assertTrue(IncomingFileKind.isSupportedImageMime("image/jpeg"))
        assertTrue(IncomingFileKind.isSupportedImageMime("image/jpg"))
        assertTrue(IncomingFileKind.isSupportedImageMime("image/png"))
        assertFalse(IncomingFileKind.isSupportedImageMime("image/webp"))
        assertFalse(IncomingFileKind.isSupportedImageMime("image/PNG"))
        assertFalse(IncomingFileKind.isSupportedImageMime(null))
    }

    @Test
    fun onlyLowerCaseJpegAndPngFileNamesAreSupported() {
        assertTrue(IncomingFileKind.isSupportedImageFileName("photo.jpg"))
        assertTrue(IncomingFileKind.isSupportedImageFileName("photo.jpeg"))
        assertTrue(IncomingFileKind.isSupportedImageFileName("photo.png"))
        assertFalse(IncomingFileKind.isSupportedImageFileName("photo.webp"))
        assertFalse(IncomingFileKind.isSupportedImageFileName("photo.PNG"))
        assertFalse(IncomingFileKind.isSupportedImageFileName("png"))
    }

    @Test
    fun everyPdfIsReadInItsOrderAndTheOtherFilesAreLeftOut() {
        assertChoice(
            IncomingChoice.Read(listOf("b", "d", "e")),
            null,
            IncomingFile("a", "Image/PNG", "scan.pdf"),
            IncomingFile("b", "application/pdf", "invoice"),
            IncomingFile("c", "text/plain", "notes.pdf"),
            IncomingFile("d", null, ""),
            IncomingFile("e", "binary/octet-stream", "Label.PDF")
        )
    }

    @Test
    fun aPdfGoesBeforeTheSingleImage() {
        assertChoice(IncomingChoice.Read(listOf("b")), "a", IncomingFile("a", "image/png", "scan.png"), IncomingFile("b", "application/pdf", "invoice"))
    }

    @Test
    fun withoutAPdfOnlyTheSingleSupportedImageIsRead() {
        val images = arrayOf(IncomingFile("a", "image/png", "scan"), IncomingFile("b", "Image/JPEG", "photo"), IncomingFile("c", "video/mp4", "Photo.JPG"))
        for (single in listOf("a", "b", "c")) assertChoice(IncomingChoice.Read(listOf(single)), single, *images)
        assertChoice(IncomingChoice.Ignored, null, *images)
    }

    @Test
    fun aSingleImageOfAnotherKindIsRefusedWithAMessageAndAnyOtherFileWithoutOne() {
        assertChoice(IncomingChoice.UnsupportedImage, "a", IncomingFile("a", "IMAGE/webp", "scan.webp"))
        assertChoice(IncomingChoice.Ignored, "a", IncomingFile("a", "text/plain", "notes.txt"))
        assertChoice(IncomingChoice.Ignored, "a", IncomingFile("a", "binary/octet-stream", "scan.webp"))
        assertChoice(IncomingChoice.Ignored, null, IncomingFile("a", "image/webp", "scan.webp"))
    }

    @Test
    fun onlyAFileReadAloneIsLookedAtAsAnImage() {
        assertTrue(IncomingChoice.Read(listOf("a")).detectsImages)
        assertFalse(IncomingChoice.Read(listOf("a", "b")).detectsImages)
    }

    @Test
    fun anImageIsSupportedByItsTypeOrByItsNameInAnyCase() {
        assertTrue(IncomingFileKind.isSupportedImage("Image/PNG", "scan"))
        assertTrue(IncomingFileKind.isSupportedImage(null, "Photo.JPEG"))
        assertTrue(IncomingFileKind.isSupportedImage("application/octet-stream", "photo.jpg"))
        assertFalse(IncomingFileKind.isSupportedImage("image/webp", "photo.webp"))
        assertFalse(IncomingFileKind.isSupportedImage(null, "invoice.pdf"))
    }

    private fun assertChoice(expected: IncomingChoice, single: String?, vararg files: IncomingFile) =
        assertEquals(expected, IncomingFileKind.choose(files.toList(), single))
}

package hu.reelee81.reepdf.operations

import hu.reelee81.reepdf.pdf.MuPdfImageSize
import hu.reelee81.reepdf.pdf.MuPdfSignedPageRenderer
import hu.reelee81.reepdf.pdf.PdfImportOperation
import hu.reelee81.reepdf.pdf.PdfMuPdfRepair
import hu.reelee81.reepdf.pdf.SignedPageRenderer
import hu.reelee81.reepdf.viewer.MainImageSize
import java.io.File

class NativePdf(
    val rejectsPassword: (file: File, password: ByteArray?) -> Boolean = PdfMuPdfRepair::rejectsPassword,
    val repair: PdfImportOperation.Repair = PdfImportOperation.Repair(PdfMuPdfRepair::withRepairedParts),
    val imageSize: (image: File) -> MainImageSize = { MuPdfImageSize.of(it).let { (width, height) -> MainImageSize(width, height) } },
    val importsAlone: Boolean = false,
    val signedPages: (warn: (message: String, error: Throwable) -> Unit) -> SignedPageRenderer = ::MuPdfSignedPageRenderer
)

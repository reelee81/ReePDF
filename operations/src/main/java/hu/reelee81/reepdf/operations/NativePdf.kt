package hu.reelee81.reepdf.operations

import hu.reelee81.reepdf.pdf.MuPdfSignedPageRenderer
import hu.reelee81.reepdf.pdf.PdfImportOperation
import hu.reelee81.reepdf.pdf.PdfMuPdfRepair
import hu.reelee81.reepdf.pdf.SignedPageRenderer
import java.io.File

class NativePdf(
    val rejectsPassword: (file: File, password: ByteArray?) -> Boolean = PdfMuPdfRepair::rejectsPassword,
    val repair: PdfImportOperation.Repair = PdfImportOperation.Repair(PdfMuPdfRepair::withRepairedParts),
    val signedPages: (warn: (message: String, error: Throwable) -> Unit) -> SignedPageRenderer = ::MuPdfSignedPageRenderer
)

package hu.reelee81.reepdf.core

class IncomingFile(val address: String, val type: String?, val name: String)

sealed interface IncomingChoice {
    data class Read(val addresses: List<String>) : IncomingChoice {
        val detectsImages: Boolean
            get() = addresses.size == 1
    }

    data object UnsupportedImage : IncomingChoice

    data object Ignored : IncomingChoice
}

object IncomingFileKind {
    fun choose(files: List<IncomingFile>, single: String?): IncomingChoice {
        val pdfs = files.filter { looksLikePdf(it.type?.lowercase(), it.name.lowercase()) }
        if (pdfs.isNotEmpty()) return IncomingChoice.Read(pdfs.map { it.address })
        val image = files.firstOrNull { it.address == single } ?: return IncomingChoice.Ignored
        return when {
            isSupportedImage(image.type, image.name) -> IncomingChoice.Read(listOf(image.address))
            image.type?.lowercase()?.startsWith("image/") == true -> IncomingChoice.UnsupportedImage
            else -> IncomingChoice.Ignored
        }
    }

    fun isSupportedImage(type: String?, name: String): Boolean =
        isSupportedImageMime(type?.lowercase()) || isSupportedImageFileName(name.lowercase())

    fun looksLikePdf(mimeLc: String?, nameLc: String): Boolean {
        val explicitNonPdf =
            (mimeLc?.startsWith("image/") ?: false) ||
                    (mimeLc?.startsWith("text/")  ?: false) ||
                    (mimeLc?.startsWith("audio/") ?: false) ||
                    (mimeLc?.startsWith("video/") ?: false)
        if (explicitNonPdf) return false

        val isPdfMime = mimeLc?.contains("pdf") ?: false
        val isPdfName = nameLc.endsWith(".pdf")

        val isUnknownApp = when (mimeLc) {
            null -> true
            "application/octet-stream" -> true
            else -> mimeLc.startsWith("application/")
        }

        return isPdfMime || isPdfName || isUnknownApp
    }

    fun isSupportedImageMime(mtLc: String?): Boolean {
        return when (mtLc) {
            "image/jpeg", "image/jpg", "image/png" -> true
            else -> false
        }
    }

    fun isSupportedImageFileName(nameLc: String): Boolean {
        return nameLc.endsWith(".jpg") ||
                nameLc.endsWith(".jpeg") ||
                nameLc.endsWith(".png")
    }
}

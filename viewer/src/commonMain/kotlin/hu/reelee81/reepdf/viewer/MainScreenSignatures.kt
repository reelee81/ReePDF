package hu.reelee81.reepdf.viewer

import hu.reelee81.reepdf.core.MainDialog
import hu.reelee81.reepdf.core.MainPlacerResult
import hu.reelee81.reepdf.core.MainSettings
import hu.reelee81.reepdf.core.SignatureGeometry
import kotlin.math.floor

class MainSignatureFile(val path: String, val fileName: String) {
    val name: String = fileName.removePrefix(PREFIX).removeSuffix(SUFFIX).replace('_', ' ')

    internal val accepted: Boolean
        get() = fileName.startsWith(PREFIX) && fileName.endsWith(SUFFIX, ignoreCase = true)

    private companion object {
        const val PREFIX = "sign_"
        const val SUFFIX = ".png"
    }
}

class MainImageSize(val width: Int, val height: Int) {
    internal val valid: Boolean
        get() = width > 0 && height > 0
}

class MainSignRequest(
    val path: String,
    val width: Int,
    val height: Int,
    val xMm: Float,
    val yMm: Float,
    val dpiIndex: Int,
    val scanEffect: Boolean,
    val grayscale: Boolean,
    val starter: MainStarter
)

class MainPlacerRequest(
    val group: Int,
    val path: String,
    val pageWidthMm: Float,
    val pageHeightMm: Float,
    val signatureWidthMm: Float,
    val signatureHeightMm: Float,
    val maxXMm: Float,
    val maxYMm: Float,
    val startXMm: Float,
    val startYMm: Float,
    val dpiIndex: Int,
    val scanEffect: Boolean,
    val grayscale: Boolean
)

interface MainSignatureShell {
    suspend fun signatures(): List<MainSignatureFile>
    suspend fun size(path: String): MainImageSize
    suspend fun delete(path: String): Boolean
    fun pickNew()
    fun openPlacer(request: MainPlacerRequest): Boolean
    fun sign(request: MainSignRequest)
}

class MainScreenSignatures internal constructor(
    private val settings: MainScreenSettings,
    private val shell: MainScreenShell,
    private val files: MainSignatureShell,
    private val screen: MainScreenState
) {
    fun open() {
        if (screen.works.mayStart) show(null)
    }

    suspend fun reopen(work: MainWork) {
        if (screen.list.selectedCount == 0) {
            shell.tell(MainScreenMessage.SelectAPage)
            return
        }
        listAndOpen(work, null)
    }

    private fun show(preselect: String?) {
        if (screen.list.selectedCount == 0) {
            shell.tell(MainScreenMessage.SelectAPage)
            return
        }
        screen.works.start(MainWorkKind.MOMENTARY) { work -> listAndOpen(work, preselect) }
    }

    private suspend fun listAndOpen(work: MainWork, preselect: String?) {
        val signatures = listed()
        val templates = shell.templates
        val chooser = settings.locked { store ->
            MainScreenDialog.SignatureChooser(
                signatures = signatures,
                dpi = MainSettings.readCurrent(store, MainSettings.SIGNATURE_DPI, templates).coerceIn(0, 1),
                scanEffect = MainSettings.readCurrent(store, MainSettings.SCAN_EFFECT, templates),
                grayscale = MainSettings.readCurrent(store, MainSettings.GRAYSCALE, templates),
                selected = signatures.indexOfFirst { it.path == preselect }.takeIf { it >= 0 }
            )
        }
        work.proceed { screen.dialogs.open(chooser) }
    }

    fun selectDpi(index: Int) {
        val chooser = chooser() ?: return
        if (index !in MainScreenDialog.SignatureChooser.DPI_ROWS) return
        chooser.dpi = index
        settings.locked { it.write(MainSettings.currentValue(MainSettings.SIGNATURE_DPI, index)) }
    }

    fun toggleScanEffect() {
        val chooser = chooser() ?: return
        chooser.scanEffect = !chooser.scanEffect
        settings.locked { it.write(MainSettings.currentValue(MainSettings.SCAN_EFFECT, chooser.scanEffect)) }
    }

    fun toggleGrayscale() {
        val chooser = chooser() ?: return
        chooser.grayscale = !chooser.grayscale
        settings.locked { it.write(MainSettings.currentValue(MainSettings.GRAYSCALE, chooser.grayscale)) }
    }

    fun selectSignature(index: Int) {
        val chooser = chooser() ?: return
        if (index !in chooser.signatures.indices) return
        chooser.selected = index
    }

    fun canPlace(chooser: MainScreenDialog.SignatureChooser, index: Int): Boolean =
        screen.list.selectedCount == 1 && chooser.selected == index

    fun accept() {
        val chooser = chooser() ?: return
        val signature = chooser.selectedSignature ?: return
        if (!screen.works.mayStart) return
        val x = typedMm(screen.fields.x)
        val y = typedMm(screen.fields.y)
        if (x == null || y == null) {
            shell.tell(MainScreenMessage.EnterValue0To100)
            return
        }
        val dpi = chooser.dpi
        val scanEffect = chooser.scanEffect
        val grayscale = chooser.grayscale
        screen.works.start(MainWorkKind.MOMENTARY) { work ->
            val size = files.size(signature.path)
            work.awaitStart(MainStarter.USER)
            if (!isOpen(chooser)) return@start
            work.proceed { sign(signature.path, size, x, y, dpi, scanEffect, grayscale, MainStarter.USER) }
        }
    }

    fun place(index: Int) {
        val chooser = chooser() ?: return
        if (!canPlace(chooser, index) || !screen.works.mayStart) return
        val signature = chooser.signatures[index]
        val list = screen.list
        val group = list.selectedSlots().firstOrNull()?.let(list::group) ?: return
        screen.works.start(MainWorkKind.MOMENTARY) { work ->
            val size = files.size(signature.path)
            if (!isOpen(chooser)) return@start
            if (!size.valid) {
                shell.tell(MainScreenMessage.SignatureImageInvalid)
                return@start
            }
            val fields = screen.fields
            val landscape = fields.landscape
            val dpi = chooser.dpi
            val refPx = SignatureGeometry.refPxForSignatureDpi(dpi)
            val (maxX, maxY) = SignatureGeometry.maxPositionMm(size.width, size.height, refPx, landscape)
            if (maxX < 0f || maxY < 0f) {
                work.proceed { screen.dialogs.open(MainScreenDialog.MaxCoordinates(floor(maxX).toInt(), floor(maxY).toInt(), imageTooLarge = true)) }
                return@start
            }
            if (!shell.hasWorkFile) {
                shell.tell(MainScreenMessage.TemporaryPdfNotFound)
                return@start
            }
            val (width, height) = SignatureGeometry.signatureSizeMm(size.width, size.height, refPx, landscape)
            chooser.placerSignature = signature.path
            val request = MainPlacerRequest(
                group = group,
                path = signature.path,
                pageWidthMm = SignatureGeometry.pageWidthMm(landscape),
                pageHeightMm = SignatureGeometry.pageHeightMm(landscape),
                signatureWidthMm = width,
                signatureHeightMm = height,
                maxXMm = floor(maxX),
                maxYMm = floor(maxY),
                startXMm = fields.x.trim().toFloatOrNull() ?: 0f,
                startYMm = fields.y.trim().toFloatOrNull() ?: 0f,
                dpiIndex = dpi,
                scanEffect = chooser.scanEffect,
                grayscale = chooser.grayscale
            )
            if (!files.openPlacer(request)) shell.tell(MainScreenMessage.EditorOpenError)
        }
    }

    fun pickNew() {
        if (chooser() == null || !screen.works.mayStart) return
        files.pickNew()
        screen.dialogs.close(MainDialog.SIGNATURE_CHOOSER)
    }

    fun remove() {
        val chooser = chooser() ?: return
        val signature = chooser.selectedSignature ?: return
        screen.works.start(MainWorkKind.MOMENTARY) {
            val deleted = files.delete(signature.path)
            if (!isOpen(chooser)) return@start
            if (!deleted) {
                shell.tell(MainScreenMessage.SignatureDeleteFailed)
                return@start
            }
            val signatures = listed()
            if (!isOpen(chooser)) return@start
            chooser.signatures = signatures
            chooser.selected = null
            chooser.placerSignature = null
            chooser.listed++
        }
    }

    internal fun placerCancelled(path: String) {
        if (!screen.dialogs.isOpen(MainDialog.SIGNATURE_CHOOSER)) show(path)
    }

    internal fun placerSaved(result: MainPlacerResult, starting: () -> Unit): Boolean =
        screen.works.start(MainWorkKind.MOMENTARY) { work ->
            val size = files.size(result.signaturePath)
            work.awaitStart(MainStarter.RESULT)
            starting()
            work.proceed {
                sign(result.signaturePath, size, result.xMm, result.yMm, result.dpiIndex, result.scanEffect, result.grayscale, MainStarter.RESULT)
            }
        }

    internal fun reopening(): String? = chooser()?.placerSignature

    private fun sign(
        path: String,
        size: MainImageSize,
        x: Float,
        y: Float,
        dpi: Int,
        scanEffect: Boolean,
        grayscale: Boolean,
        starter: MainStarter
    ) {
        if (!size.valid) {
            shell.tell(MainScreenMessage.SignatureImageInvalid)
            return
        }
        val (maxX, maxY) = SignatureGeometry.maxPositionMm(
            size.width, size.height, SignatureGeometry.refPxForSignatureDpi(dpi), screen.fields.landscape
        )
        if (x !in 0f..maxX || y !in 0f..maxY) {
            screen.dialogs.close(MainDialog.SIGNATURE_CHOOSER)
            screen.dialogs.open(MainScreenDialog.MaxCoordinates(floor(maxX).toInt(), floor(maxY).toInt(), imageTooLarge = maxX < 0f || maxY < 0f))
            return
        }
        files.sign(MainSignRequest(path, size.width, size.height, x, y, dpi, scanEffect, grayscale, starter))
        screen.dialogs.close(MainDialog.SIGNATURE_CHOOSER)
    }

    private suspend fun listed(): List<MainSignatureFile> = files.signatures().filter { it.accepted }

    private fun chooser(): MainScreenDialog.SignatureChooser? =
        screen.dialogs.shown.firstNotNullOfOrNull { it as? MainScreenDialog.SignatureChooser }

    private fun isOpen(chooser: MainScreenDialog.SignatureChooser): Boolean = chooser in screen.dialogs.shown

    private fun typedMm(text: String): Float? {
        val trimmed = text.trim()
        return if (trimmed.isEmpty()) 0f else trimmed.toFloatOrNull()
    }
}

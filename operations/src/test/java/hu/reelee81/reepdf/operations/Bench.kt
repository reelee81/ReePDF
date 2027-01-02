package hu.reelee81.reepdf.operations

import androidx.compose.ui.graphics.ImageBitmap
import com.itextpdf.kernel.geom.PageSize
import com.itextpdf.kernel.pdf.PdfDocument
import com.itextpdf.kernel.pdf.PdfWriter
import com.itextpdf.kernel.pdf.WriterProperties
import com.itextpdf.kernel.pdf.canvas.PdfCanvas
import hu.reelee81.reepdf.core.AppSettings
import hu.reelee81.reepdf.core.FileNameTemplates
import hu.reelee81.reepdf.core.MainField
import hu.reelee81.reepdf.core.MainProgressText
import hu.reelee81.reepdf.core.MainTheme
import hu.reelee81.reepdf.core.PdfOperationKind
import hu.reelee81.reepdf.core.SettingsFile
import hu.reelee81.reepdf.core.SettingsStore
import hu.reelee81.reepdf.core.StoredSettings
import hu.reelee81.reepdf.core.WorkFileBackup
import hu.reelee81.reepdf.pdf.PdfImportOperation
import hu.reelee81.reepdf.pdf.PdfIo
import hu.reelee81.reepdf.pdf.PdfSourceParts
import hu.reelee81.reepdf.pdf.SignedPageRenderer
import hu.reelee81.reepdf.viewer.MainDialogShell
import hu.reelee81.reepdf.viewer.MainEditJournal
import hu.reelee81.reepdf.viewer.MainImageSize
import hu.reelee81.reepdf.viewer.MainListShell
import hu.reelee81.reepdf.viewer.MainListSpot
import hu.reelee81.reepdf.viewer.MainOpenedPdf
import hu.reelee81.reepdf.viewer.MainOperationCommon
import hu.reelee81.reepdf.viewer.MainOperationShell
import hu.reelee81.reepdf.viewer.MainOwnScreen
import hu.reelee81.reepdf.viewer.MainOwnShell
import hu.reelee81.reepdf.viewer.MainPlacerRequest
import hu.reelee81.reepdf.viewer.MainScreenDialog
import hu.reelee81.reepdf.viewer.MainScreenMessage
import hu.reelee81.reepdf.viewer.MainScreenSettings
import hu.reelee81.reepdf.viewer.MainScreenShell
import hu.reelee81.reepdf.viewer.MainScreenState
import hu.reelee81.reepdf.viewer.MainSignatureCommon
import hu.reelee81.reepdf.viewer.MainSignatureImage
import hu.reelee81.reepdf.viewer.MainSignatureShell
import hu.reelee81.reepdf.viewer.MainStartupCommon
import hu.reelee81.reepdf.viewer.MainStartupShell
import hu.reelee81.reepdf.viewer.MainThumbnailRenderer
import hu.reelee81.reepdf.viewer.MainWindowSaved
import hu.reelee81.reepdf.viewer.SettingsProfiles
import hu.reelee81.reepdf.viewer.ViewerEditJournalRead
import hu.reelee81.reepdf.viewer.ViewerEditRecord
import hu.reelee81.reepdf.viewer.ViewerPageSource
import hu.reelee81.reepdf.viewer.ViewerTextApp
import hu.reelee81.reepdf.viewer.ViewerTextFonts
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.util.Collections
import java.util.concurrent.Executors
import java.util.zip.CRC32
import java.util.zip.DeflaterOutputStream
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExecutorCoroutineDispatcher
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertFalse

internal class FakeFile(private val fileName: String, private val fileType: String? = null, var content: ByteArray? = null) : ExternalFile {
    val written = ByteArrayOutputStream()
    var opening: () -> InputStream? = { content?.inputStream() }
    var emptying: () -> OutputStream? = { written.also { it.reset() } }
    var isDeleted = false
        private set

    override fun name(): String = fileName

    override fun type(): String? = fileType

    override fun open(): InputStream? = opening()

    override fun openEmptied(): OutputStream? {
        isDeleted = false
        return emptying()
    }

    override fun delete() {
        isDeleted = true
    }
}

internal class FakePlatform(private val files: Map<String, ExternalFile>) : OperationPlatform {
    val calls: MutableList<String> = Collections.synchronizedList(mutableListOf())
    var asking: (OperationText) -> Unit = {}
    var sharing: (File) -> Boolean = { true }
    var printing: (File) -> Unit = {}
    var saving: (String) -> Unit = {}
    var printed: () -> Unit = {}

    override val producer = "ReePDF test"

    override fun text(text: OperationText): String {
        asking(text)
        return text.name
    }

    override fun external(address: String): ExternalFile = files.getValue(address)

    override suspend fun awaitWindow() {
        calls += "window"
    }

    override fun print(file: File, done: () -> Unit) {
        calls += "print ${file.name}"
        printed = done
        printing(file)
    }

    override suspend fun share(file: File): Boolean {
        calls += "share ${file.name}"
        return sharing(file)
    }

    override fun askSaveLocation(name: String) {
        calls += "save $name"
        saving(name)
    }
}

internal fun pdf(file: File, vararg widths: Int, properties: WriterProperties = WriterProperties()): File {
    PdfDocument(PdfWriter(file.absolutePath, properties)).use { pdf ->
        for (width in widths) PdfCanvas(pdf.addNewPage(PageSize(width.toFloat(), 300f))).rectangle(10.0, 10.0, 20.0, 20.0).fill().release()
    }
    return file
}

internal fun png(width: Int, height: Int): ByteArray {
    val file = ByteArrayOutputStream()
    val output = DataOutputStream(file)
    fun chunk(name: Int, content: ByteArray) {
        val named = ByteBuffer.allocate(4 + content.size).putInt(name).put(content).array()
        output.writeInt(content.size)
        output.write(named)
        output.writeInt(CRC32().apply { update(named) }.value.toInt())
    }
    val rows = ByteArrayOutputStream().also { compressed ->
        DeflaterOutputStream(compressed).use { it.write(ByteArray(((width + 7) / 8 + 1) * height)) }
    }
    output.write(byteArrayOf(-119, 80, 78, 71, 13, 10, 26, 10))
    chunk(0x49484452, ByteBuffer.allocate(13).putInt(width).putInt(height).put(1).array())
    chunk(0x49444154, rows.toByteArray())
    return file.toByteArray()
}

internal fun widths(file: File, password: ByteArray? = null): List<Int> =
    PdfIo.document(file.absolutePath, password).use { pdf -> (1..pdf.numberOfPages).map { pdf.getPage(it).pageSize.width.toInt() } }

internal object QuietDialogs : MainDialogShell {
    override fun passwordWindow(shown: Boolean) = Unit

    override fun exitApp() = Unit

    override fun openBatterySettings() = Unit

    override fun openNotificationSettings() = Unit

    override fun openLink(url: String) = Unit

    override fun writeEmail(address: String) = Unit

    override fun applyTheme(theme: MainTheme) = Unit

    override fun chooseSettingsTarget() = Unit

    override fun chooseSettingsFile() = Unit
}

internal class QuietOwnShell(private val stored: () -> AppSettings) : MainOwnShell {
    override val settings: AppSettings
        get() = stored()

    override val journal = object : MainEditJournal {
        override suspend fun begin(path: String, fresh: Boolean) = Unit

        override suspend fun read(path: String): ViewerEditJournalRead = ViewerEditJournalRead.None

        override fun append(record: ViewerEditRecord) = Unit

        override fun rewrite(records: List<ViewerEditRecord>) = Unit

        override fun discard() = Unit
    }

    override suspend fun textFonts(): ViewerTextFonts = awaitCancellation()

    override suspend fun openPdf(path: String): MainOpenedPdf = awaitCancellation()

    override suspend fun openSourcePage(page: Int, quarterTurns: Int): ViewerPageSource = awaitCancellation()

    override suspend fun openSheet(group: Int): ViewerPageSource = awaitCancellation()

    override suspend fun signatureImage(request: MainPlacerRequest): MainSignatureImage? = null

    override fun leaveFields() = Unit

    override fun switched(shown: MainOwnScreen?) = Unit

    override fun tell(text: String) = Unit

    override fun copy(text: String) = Unit

    override fun clipboardHasText(): Boolean = false

    override fun clipboardText(): String? = null

    override suspend fun textApps(): List<ViewerTextApp> = emptyList()

    override fun openTextApp(app: ViewerTextApp, text: String): Boolean = false
}

internal class Bench(
    val root: File,
    files: Map<String, ExternalFile> = emptyMap(),
    native: NativePdf = withoutMuPdf(),
    private val earlier: Bench? = null,
    saved: MainWindowSaved? = null
) : AutoCloseable {
    val main: ExecutorCoroutineDispatcher = earlier?.main ?: Executors.newSingleThreadExecutor().asCoroutineDispatcher()
    val scope = CoroutineScope(SupervisorJob() + main)
    val service: FakeService = earlier?.service ?: FakeService()
    val kinds: MutableList<PdfOperationKind>
        get() = service.kinds
    val renderer = Renderer()
    val told: MutableList<MainScreenMessage> = Collections.synchronizedList(mutableListOf())
    val platform = FakePlatform(files)
    val folder = WorkFolder(File(root, "cache"))
    val signaturesDir = File(root, "files/Signatures")

    private var isStarted = false
    private var isEnding = false
    var kept: MainWindowSaved? = null
        private set

    @Volatile
    var timed: () -> Unit = {}

    val host: OperationHost = earlier?.host ?: OperationHost(folder, main, service, ::time) { _, _, _ -> }
    val operations: ScreenOperations = ScreenOperations(host, platform, signaturesDir, { told += it }, native) { screen }

    private val settings: AppSettings = StoredSettings(CoroutineScope(SupervisorJob() + Dispatchers.IO), SettingsFile(File(root, "settings.reepdf")))
    private val shell = object : MainScreenShell {
        override val templates = FileNameTemplates("Label_1_", "Label_2_")
        override val languages = listOf(templates)
        override val hasWorkFile: Boolean
            get() = operations.hasWorkFile

        override fun clearFocus(fields: List<MainField>) = Unit

        override fun chooseFile() = Unit

        override fun tell(message: MainScreenMessage) {
            told += message
        }
    }
    val screen: MainScreenState by lazy {
        MainScreenState(
            scope,
            object : MainScreenSettings {
                override fun <T> locked(block: (SettingsStore) -> T): T = settings.locked(block)
            },
            SettingsProfiles({ settings }, shell), shell, HostRunner(host.runner), Work(), Startup(), host.stateBackup, QuietDialogs,
            object : MainSignatureShell, MainSignatureCommon by operations {
                override fun pickNew() = Unit
            },
            QuietOwnShell { settings }, ListShell(), renderer, "3.65"
        )
    }

    init {
        service.runner = host.runner
        onMain {
            if (earlier != null && saved == null) screen.operations.freshStart()
            screen.fields.loadCurrent()
            screen.restore(saved)
            start()
            screen.resumed()
        }
        if (earlier == null) free()
    }

    private fun time(): Long {
        timed()
        return System.nanoTime() / 1_000_000
    }

    fun show() = onMain {
        start()
        service.returned(screen.operations)
        screen.resumed()
    }

    fun hide() = onMain {
        screen.paused()
        stop()
    }

    fun exit() = onMain {
        isEnding = true
        screen.paused()
    }

    fun destroy() = onMain {
        scope.cancel()
        screen.destroyed(finishing = false, newest = true)
    }

    fun leave(newest: Boolean) = onMain {
        isEnding = true
        if (isStarted) stop()
        scope.cancel()
        screen.destroyed(finishing = true, newest)
    }

    private fun start() {
        isStarted = true
        screen.started()
    }

    private fun stop() {
        screen.stopped()
        isStarted = false
        kept = screen.saved(null)
    }

    fun <T> onMain(block: suspend () -> T): T = runBlocking { withContext(main) { block() } }

    fun await(what: String, isReached: () -> Boolean) = runBlocking {
        try {
            withTimeout(20.seconds) { while (!withContext(main) { isReached() }) delay(5.milliseconds) }
        } catch (e: IllegalStateException) {
            throw AssertionError("$what: ${host.runner.state.value}, work ${screen.works.current?.kind}, told $told", e)
        }
    }

    fun free() {
        await("the screen is not free") { screen.operations.busy().takesIncoming && screen.works.waiting.value == 0 }
        onMain {}
        runBlocking { host.cleaner.awaitIdle() }
        assertFalse("an operation is left unfinished", File(root, "cache/${WorkFileBackup.UNFINISHED_NAME}").exists())
    }

    fun password(isWrong: Boolean = false): MainScreenDialog.Password {
        await("no password is asked") { asked()?.let { (it.error != null) == isWrong } == true }
        return checkNotNull(asked())
    }

    fun answer(text: String) = onMain {
        checkNotNull(asked()).enter(text)
        screen.dialogs.acceptPassword()
    }

    fun import(vararg addresses: String) {
        for (address in addresses) onMain { operations.fileChosen(address) }
        free()
    }

    fun sources(): List<Int> = if (!PdfSourceParts.exists(folder.source)) emptyList() else PdfSourceParts.open(folder.source).let { parts ->
        parts.layout.runs(0, parts.total - 1).flatMap { (part, _, _) -> widths(parts.file(part)) }
    }

    fun cache(): Set<String> = File(root, "cache").list().orEmpty().toSet()

    fun outputs(): List<File> = folder.output.walk().filter { it.isFile }.toList()

    override fun close() {
        scope.cancel()
        if (earlier == null) main.close()
    }

    private fun asked(): MainScreenDialog.Password? = screen.dialogs.shown.filterIsInstance<MainScreenDialog.Password>().singleOrNull()

    private inner class Work : MainOperationShell, MainOperationCommon by operations {
        override val workingText = "Working"
        override val updatingText = "Updating"

        override fun text(text: MainProgressText): String = text.name

        override fun showNotification(message: String, percent: Int) = service.show(message)

        override fun hideNotification() = service.hide()
    }

    private inner class Startup : MainStartupShell, MainStartupCommon by operations {
        override val ending: Boolean
            get() = isEnding
        override val covered = false

        override fun scrollRoot(y: Int) = Unit
    }

    private inner class ListShell : MainListShell {
        override val now: Long
            get() = host.clock()

        override fun spot() = MainListSpot(0, 0)

        override fun visible(): IntRange? = if (screen.list.count == 0) null else 0 until screen.list.count

        override fun removedAll(count: Int) = Unit

        override fun inserted(count: Int) = Unit

        override fun removed(slots: List<Int>) = Unit

        override fun changed(slots: IntRange) = Unit

        override fun scrollTo(first: Int, offset: Int) = Unit

        override fun later(block: () -> Unit) {
            scope.launch { block() }
        }

        override fun after(delayMs: Long, block: () -> Unit): () -> Unit {
            val job = scope.launch {
                delay(delayMs.milliseconds)
                block()
            }
            return { job.cancel() }
        }

        override fun watchLayout(laidOut: () -> Boolean): () -> Unit {
            later { laidOut() }
            return {}
        }

        override fun redraw() = Unit

        override fun arrived(key: String, image: ImageBitmap) = Unit

        override fun thumbnailsReset() = Unit
    }

    class Renderer : MainThumbnailRenderer {
        @Volatile
        var isDrawing = false

        override fun request(key: String, page: Int) = Unit

        override fun isPending(key: String): Boolean = isDrawing

        override fun hasFailed(key: String): Boolean = !isDrawing

        override fun image(key: String): ImageBitmap? = null

        override fun retainOnly(keys: Set<String>) = Unit

        override fun focus(keys: List<String>) = Unit

        override fun cancelAll() = Unit

        override fun closeDocuments() = Unit

        override fun clear() = Unit

        override fun shutdown() = Unit
    }

    companion object {
        fun withoutMuPdf(
            rejectsPassword: (File, ByteArray?) -> Boolean = { _, _ -> false },
            imageSize: (File) -> MainImageSize = { MainImageSize(40, 30) },
            signing: () -> Unit = {},
            importsAlone: Boolean = false,
            repair: PdfImportOperation.Repair = PdfImportOperation.Repair { _, _, _, _, _, _ -> null }
        ) = NativePdf(rejectsPassword, repair, imageSize, importsAlone) { SignedPageRenderer { layout -> WhitePages(layout, signing) } }
    }

    private class WhitePages(layout: File, private val signing: () -> Unit) : SignedPageRenderer.Pages {
        override val pageCount = widths(layout).size

        override fun render(pageIndex: Int, signature: SignedPageRenderer.Signature): SignedPageRenderer.RgbImage {
            signing()
            return SignedPageRenderer.RgbImage(30, 40, ByteArray(30 * 40 * 3) { 0x7F })
        }

        override fun close() = Unit
    }
}

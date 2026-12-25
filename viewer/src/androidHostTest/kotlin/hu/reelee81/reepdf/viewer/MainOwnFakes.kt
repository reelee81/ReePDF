package hu.reelee81.reepdf.viewer

import java.io.File
import java.io.IOException
import kotlinx.coroutines.CompletableDeferred

internal class FakeOwnShell(private val calls: MutableList<String>) : MainOwnShell {
    var edits: ViewerEditJournalRead = ViewerEditJournalRead.None
    var opening: CompletableDeferred<Unit>? = null
    var openError: String? = null
    var saves: suspend (ViewerEditPlan) -> String? = { null }
    var hasSignature = true
    var leaves: () -> Unit = {}
    var clipboard: String? = null
    val pages = mutableListOf<String>()

    override val settings = MemorySettings()

    override val journal = object : MainEditJournal {
        override suspend fun begin(path: String, fresh: Boolean) {
            calls += "journal begin $path $fresh"
        }

        override suspend fun read(path: String): ViewerEditJournalRead {
            calls += "journal read $path"
            return edits
        }

        override fun append(record: ViewerEditRecord) {
            calls += "journal append"
        }

        override fun rewrite(records: List<ViewerEditRecord>) {
            calls += "journal rewrite ${records.size}"
        }

        override fun discard() {
            calls += "journal discard"
        }
    }

    override suspend fun textFonts() = ViewerTextFonts { File("src/androidMain/res/font/roboto_regular.ttf").readBytes() }

    override suspend fun openPdf(path: String): MainOpenedPdf {
        opened("pdf $path")
        return MainOpenedPdf(FakePdf(pages, closing("pdf $path"))) { plan -> saves(plan) }
    }

    override suspend fun openSourcePage(page: Int, quarterTurns: Int): ViewerPageSource {
        opened("source $page $quarterTurns")
        return FakePage(pages, closing("source"))
    }

    override suspend fun openSheet(group: Int): ViewerPageSource {
        opened("sheet $group")
        return FakePage(pages, closing("sheet"))
    }

    override suspend fun signatureImage(request: MainPlacerRequest): MainSignatureImage? {
        calls += "signature ${request.path}"
        return if (hasSignature) MainSignatureImage(FakeThumbnail()) { calls += "signature released" } else null
    }

    override fun leaveFields() {
        calls += "leave fields"
        leaves()
    }

    override fun switched(shown: MainOwnScreen?) {
        calls += "window " + when (shown) {
            null -> "main"
            is MainOwnViewer -> "viewer"
            is MainOwnCropper -> "cropper"
            is MainOwnPlacer -> "placer"
        }
    }

    override fun tell(text: String) {
        calls += "own tell $text"
    }

    override fun copy(text: String) {
        clipboard = text
    }

    override fun clipboardHasText(): Boolean = clipboard != null

    override fun clipboardText(): String? = clipboard

    override suspend fun textApps(): List<ViewerTextApp> = listOf(ViewerTextApp("Translate", "translate"))

    override fun openTextApp(app: ViewerTextApp, text: String): Boolean {
        calls += "app ${app.label} $text"
        return true
    }

    private suspend fun opened(what: String) {
        calls += "open $what"
        opening?.await()
        openError?.let { throw IOException(it) }
    }

    private fun closing(what: String): () -> Unit = { calls += "close $what" }

    private class FakePage(private val pages: MutableList<String>, private val closed: () -> Unit) : ViewerPageSource {
        override val pageCount = 1

        override suspend fun pageSizes() = ViewerPageSizes(FloatArray(pageCount) { PAGE_WIDTH }, FloatArray(pageCount) { PAGE_HEIGHT })

        override suspend fun render(page: Int, zoom: Float, left: Int, top: Int, width: Int, height: Int): ViewerRender {
            pages += "draw $page"
            return ViewerRender.Aborted
        }

        override suspend fun renderTiles(tiles: List<ViewerTile>) = ViewerTilesRender.Aborted

        override fun release(image: ViewerImage) = Unit

        override fun trimMemory() {
            pages += "trim"
        }

        override fun close() = closed()
    }

    private class FakePdf(private val pages: MutableList<String>, private val closed: () -> Unit) :
        ViewerDocument by FakeTextDocument(PAGES), ViewerMarkSource {
        override suspend fun render(page: Int, zoom: Float, left: Int, top: Int, width: Int, height: Int): ViewerRender {
            pages += "draw $page"
            return ViewerRender.Aborted
        }

        override fun trimMemory() {
            pages += "trim"
        }

        override suspend fun pageMarks(page: Int, blank: Boolean) = ViewerPageMarks.NONE

        override suspend fun editStreams(edits: Map<Int, ViewerStreamEdit>) = Unit

        override fun close() = closed()
    }

    private companion object {
        const val PAGES = 5
        const val PAGE_WIDTH = 595f
        const val PAGE_HEIGHT = 842f
    }
}

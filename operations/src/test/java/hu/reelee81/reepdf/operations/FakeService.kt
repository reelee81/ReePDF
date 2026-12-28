package hu.reelee81.reepdf.operations

import hu.reelee81.reepdf.core.PdfOperationKeepAlive
import hu.reelee81.reepdf.core.PdfOperationKind
import hu.reelee81.reepdf.core.PdfOperationRequest
import hu.reelee81.reepdf.core.PdfOperationRunner
import hu.reelee81.reepdf.viewer.MainScreenOperations
import java.util.Collections

internal class FakeService : PdfOperationKeepAlive {
    lateinit var runner: PdfOperationRunner
    val kinds: MutableList<PdfOperationKind> = Collections.synchronizedList(mutableListOf())
    val story: MutableList<String> = Collections.synchronizedList(mutableListOf())

    @Volatile
    var isRunning = false
        private set

    override fun begin(request: PdfOperationRequest) {
        kinds += request.kind
        send(request.kind.name)
    }

    override fun end() {
        if (isRunning) story += "stop"
        isRunning = false
    }

    fun show(message: String) {
        if (!runner.state.value.isBusy) send(message)
    }

    fun hide() {
        if (!runner.isHolding) end()
    }

    fun returned(operations: MainScreenOperations) {
        if (!isRunning && runner.state.value.isBusy) send("again")
        if (!isRunning && operations.progressShown && operations.notifies()) show(operations.message)
    }

    private fun send(name: String) {
        if (!isRunning && !runner.screenShown) return
        if (!isRunning) story += name
        isRunning = true
    }
}

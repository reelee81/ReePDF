package hu.reelee81.reepdf.operations

import hu.reelee81.reepdf.core.PdfOperationRunner
import hu.reelee81.reepdf.core.PdfOperationState
import hu.reelee81.reepdf.viewer.MainScreenRunner
import kotlinx.coroutines.flow.StateFlow

class HostRunner(private val runner: PdfOperationRunner) : MainScreenRunner {
    override val state: StateFlow<PdfOperationState>
        get() = runner.state

    override val isHolding: Boolean
        get() = runner.isHolding

    override fun screenStarted() = runner.screenStarted()

    override fun screenStopped() = runner.screenStopped()

    override fun cancel(id: Long) = runner.cancel(id)

    override fun discard(id: Long) = runner.discard(id)

    override fun acknowledge(id: Long) = runner.acknowledge(id)

    override fun handOver(id: Long) = runner.handOver(id)

    override fun abandon(id: Long) = runner.abandon(id)
}

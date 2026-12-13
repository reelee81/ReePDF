package hu.reelee81.reepdf.viewer

import androidx.compose.runtime.Stable
import androidx.compose.ui.unit.IntSize
import hu.reelee81.reepdf.core.MainField

@Stable
internal class MainFieldsInView(
    private val root: MainRootView,
    private val places: MainPanelPlaces,
    private val relayout: () -> Unit
) {
    private val reveals = (MainField.entries - MainField.NAME).associateWith(::Reveal)

    fun of(field: MainField): TextFieldReveal? = reveals[field]

    fun resized(size: IntSize) {
        if (root.resized(size) && root.settle(places.focused?.takeIf(reveals::containsKey)?.let(places::box))) relayout()
    }

    private inner class Reveal(private val field: MainField) : TextFieldReveal {
        override val pending: Float
            get() = root.pending

        override fun reveal() {
            if (root.reveal(places.box(field))) relayout()
        }
    }
}

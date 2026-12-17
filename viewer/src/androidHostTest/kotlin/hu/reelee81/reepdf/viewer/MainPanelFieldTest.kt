package hu.reelee81.reepdf.viewer

import androidx.compose.foundation.text.input.TextFieldBuffer
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.insert
import androidx.compose.foundation.text.input.then
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.autofill.ContentDataType
import androidx.compose.ui.semantics.SemanticsConfiguration
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.text.TextRange
import hu.reelee81.reepdf.core.MainField
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test

class MainPanelFieldTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)

    @After
    fun tearDown() {
        scope.cancel()
    }

    @Test
    fun onlyARealFocusChangeIsReported() {
        val focus = MainFieldFocus()
        assertEquals(listOf(false, true, false, true, false), listOf(false, true, true, false, false).map(focus::changed))
    }

    @Test
    fun theFramedFieldGivesItsLabelToTheScreenReader() {
        val framed = SemanticsConfiguration().apply { fieldSemantics(MainFieldKind.FRAMED, "X", null) }
        val number = SemanticsConfiguration().apply { fieldSemantics(MainFieldKind.NUMBER, "X", "Enter a value") }
        assertEquals(
            listOf("X", null, null, "Enter a value", ContentDataType.None, ContentDataType.None),
            listOf(
                framed.getOrElseNullable(SemanticsProperties.HintText) { null },
                framed.getOrElseNullable(SemanticsProperties.Error) { null },
                number.getOrElseNullable(SemanticsProperties.HintText) { null },
                number.getOrElseNullable(SemanticsProperties.Error) { null },
                framed.getOrElseNullable(SemanticsProperties.ContentDataType) { null },
                number.getOrElseNullable(SemanticsProperties.ContentDataType) { null }
            )
        )
    }

    @Test
    fun onlyTheFileNameWrapsToASecondLine() =
        assertEquals(listOf(1, 1, 2), MainFieldKind.entries.map { it.lines })

    @Test
    fun aDigitTypedAfterAZeroAsksForTheFieldThoughTheCursorStays() {
        val field = Typed("0")
        field.type("7")
        field.assertState("7", TextRange(1), asks = 1)
        field.type("5")
        field.assertState("75", TextRange(2), asks = 2)
    }

    @Test
    fun aRefusedDigitAsksForTheFieldToo() {
        val field = Typed("100")
        field.type("5")
        field.assertState("100", TextRange(3), asks = 1)
    }

    @Test
    fun aTextChangedWithoutTypingAsksForTheFieldToo() {
        val field = Typed("7")
        field.state.edit { replace(0, length, "0") }
        field.settle()
        field.assertState("0", TextRange(1), asks = 1)
    }

    @Test
    fun theFileNameFieldReportsTheCharactersItRefused() {
        val refused = mutableListOf<String>()
        val field = TextFieldState("Label", TextRange(5))
        val typing = MainFieldTyping(MainField.NAME) { refused += it }
        field.edit {
            insert(5, "/1:2\t")
            with(typing) { transformInput() }
        }
        field.edit {
            insert(0, "Own")
            with(typing) { transformInput() }
        }
        assertEquals("OwnLabel12 [/:]", "${field.text} $refused")
    }

    @Test
    fun movingOnlyTheCursorLeavesTheAskingToCompose() {
        val field = Typed("155")
        field.keyed { selection = TextRange(0, 2) }
        field.assertState("155", TextRange(0, 2), asks = 0)
    }

    private inner class Typed(text: String) {
        val state = TextFieldState(text)
        private val edits = MainFieldEdits(state)
        private val input = edits.then(MainFieldTyping(MainField.MARGIN))
        private var asks = 0

        init {
            scope.launch { edits.follow { asks++ } }
        }

        fun type(text: String) = keyed { insert(selection.start, text) }

        fun keyed(change: TextFieldBuffer.() -> Unit) {
            state.edit {
                change()
                with(input) { transformInput() }
            }
            settle()
        }

        fun settle() = Snapshot.sendApplyNotifications()

        fun assertState(text: String, selection: TextRange, asks: Int) =
            assertEquals("$text $selection $asks", "${state.text} ${state.selection} ${this.asks}")
    }
}

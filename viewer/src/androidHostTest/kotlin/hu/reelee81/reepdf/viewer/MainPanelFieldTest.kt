package hu.reelee81.reepdf.viewer

import androidx.compose.ui.autofill.ContentDataType
import androidx.compose.ui.semantics.SemanticsConfiguration
import androidx.compose.ui.semantics.SemanticsProperties
import org.junit.Assert.assertEquals
import org.junit.Test

class MainPanelFieldTest {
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
    fun onlyTheFileNameHintMayWrapToASecondLine() =
        assertEquals(listOf(1, 1, 2), MainFieldKind.entries.map { it.hintLines })
}

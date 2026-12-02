package hu.reelee81.reepdf.viewer

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Test

class ViewerDialogFrameTest {
    @Test
    fun anUprightPhoneKeepsTheDialogSixteenDpFromBothEdges() {
        assertWidth(360.dp, available = 392.dp, mainPanel = 9999.dp)
    }

    @Test
    fun aWideWindowGetsTheMainColumnWithoutItsInnerSpace() {
        assertWidth(488.dp, available = 872.dp, mainPanel = 520.dp)
    }

    @Test
    fun aWindowNarrowerThanTheMainColumnLimitsTheDialog() {
        assertWidth(468.dp, available = 500.dp, mainPanel = 520.dp)
    }

    @Test
    fun theDialogEdgeIsSixteenDp() {
        assertEquals(16f, DIALOG_EDGE.value, 0f)
    }

    private fun assertWidth(expected: Dp, available: Dp, mainPanel: Dp) {
        assertEquals(expected.value, dialogWidth(available, mainPanel).value, 0.0001f)
    }
}

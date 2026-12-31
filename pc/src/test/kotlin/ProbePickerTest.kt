package local.openhds.mobile

import androidx.compose.ui.unit.*
import org.junit.Assert.assertEquals
import org.junit.Test

class ProbePickerTest {
    @Test fun selectedRowStaysOverTheAnchorAcrossAllFourSteps() {
        val anchor = IntRect(164, 473, 287, 521)
        assertEquals(listOf("1000X", "100X", "10X", "1X"), probeSteps)
        probeSteps.indices.forEach { index ->
            val position = ProbePosition(index * 48, 48).calculatePosition(
                anchor, IntSize(404, 806), LayoutDirection.Ltr, IntSize(123, 192))
            assertEquals(anchor.top, position.y + index * 48)
            assertEquals(anchor.left, position.x)
        }
    }

    @Test fun shortWindowUsesMeasuredUpperSection() {
        val position = ProbePosition(108, 48).calculatePosition(
            IntRect(650, 115, 773, 163), IntSize(900, 400), LayoutDirection.Ltr, IntSize(123, 156))
        assertEquals(7, position.y)
    }
}

@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
package local.openhds.mobile

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import javax.swing.SwingUtilities
import org.junit.Assert.*
import org.junit.Test

class MeterRangeMenuTest {
    @Test fun selectingAnotherRangeDispatchesOnceAndDismissalNeverChangesRange() = SwingUtilities.invokeAndWait {
        val reading = Reading(Function.DCV, range = "2V", input = "V")
        val ranges = reading.actions().filter { it.targetRange != null }
        val sent = mutableListOf<Action>()
        var enabled by mutableStateOf(true)
        val scene = ImageComposeScene(320, 420, Density(1f)) {
            InstrumentTheme {
                Box(Modifier.fillMaxSize().padding(16.dp), contentAlignment = Alignment.TopEnd) {
                    MeterRangeMenu(reading.range, ranges, enabled) { sent.add(it) }
                }
            }
        }
        var time = 0L
        fun advance() = repeat(8) {
            time += 40_000_000L
            scene.render(time).close()
        }
        fun tap(y: Float, x: Float = 270f) {
            scene.sendPointerEvent(PointerEventType.Press, Offset(x, y))
            scene.sendPointerEvent(PointerEventType.Release, Offset(x, y))
            advance()
        }
        try {
            advance()
            tap(40f)
            tap(96f) // Current 2 V
            tap(40f)
            tap(96f, 20f) // Outside the popup
            tap(40f)
            enabled = false
            advance()
            tap(144f)
            assertTrue(sent.isEmpty())
            enabled = true
            advance()
            tap(144f) // Re-enabling must not reopen the popup
            assertTrue(sent.isEmpty())
            tap(40f)
            tap(144f)
            assertEquals(listOf("20V"), sent.map { it.targetRange })
            assertSame(ranges[1], sent.single())
        } finally {
            scene.close()
        }
    }
}

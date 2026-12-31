@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
package local.openhds.mobile

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.Density
import javax.swing.SwingUtilities
import org.junit.Assert.*
import org.junit.Test

class CapturePanelTest {
    @Test fun animatedCaptureCanReverseAndDoesNotResetOnExit() = SwingUtilities.invokeAndWait {
        var enabled by mutableStateOf(false)
        val sample = CaptureResult("1.20", "V", "1.18", "1.20", "1.23", "0.05")
        var result by mutableStateOf<CaptureResult?>(null)
        var resets = 0
        var height = 0
        val scene = ImageComposeScene(384, 520, Density(1f)) {
            InstrumentTheme {
                Box(Modifier.fillMaxSize()) {
                    Box(Modifier.onSizeChanged { height = it.height }) {
                        CapturePanel(enabled, result) { on ->
                            if (enabled && on) resets++
                            enabled = on
                            result = null
                        }
                    }
                }
            }
        }
        var time = 0L
        fun frames(count: Int) = List(count) {
            time += 16_000_000L
            scene.render(time).close()
            height
        }
        fun tap(x: Float = 330f, y: Float = 31f) {
            scene.sendPointerEvent(PointerEventType.Press, Offset(x, y))
            scene.sendPointerEvent(PointerEventType.Release, Offset(x, y))
        }
        try {
            val closed = frames(3).last()
            tap()
            val opening = frames(24)
            val full = opening.last()
            assertTrue(opening.toString(), opening.distinct().size > 5)
            assertTrue(opening.zipWithNext().all { (a, b) -> b >= a })
            result = sample
            frames(12)
            tap(190f, full - 38f)
            frames(4)
            assertEquals(1, resets)

            result = sample
            frames(12)
            tap()
            val start = frames(2)
            tap(190f, full - 38f)
            val closing = start + frames(22)
            assertFalse(enabled)
            assertEquals(1, resets)
            assertEquals(closed, closing.last())
            assertTrue(closing.toString(), closing.distinct().size > 5)
            assertTrue(closing.zipWithNext().all { (a, b) -> b <= a })

            tap()
            frames(6)
            tap()
            frames(3)
            tap()
            assertEquals(full, frames(45).last())
            assertTrue(enabled)
        } finally {
            scene.close()
        }
    }
}

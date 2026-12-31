@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
package local.openhds.mobile

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.Density
import org.jetbrains.skia.Bitmap
import org.junit.Assert.*
import org.junit.Test
import javax.swing.SwingUtilities

private fun ImageComposeScene.tap(x: Float, y: Float) {
    for (type in listOf(PointerEventType.Press, PointerEventType.Release)) sendPointerEvent(type, Offset(x, y))
}

class ConnectionScreenTest {
    @Test fun instantResultStillFadesInHoldsForHalfASecondAndFadesOut() = SwingUtilities.invokeAndWait {
        val link = UsbLink(initial = UsbPhase.Missing)
        val scene = ImageComposeScene(404, 806, Density(1f)) {
            InstrumentTheme { ConnectionScreen(link, null) }
        }
        // Sample the button behind the scrim using the Compose frame clock, without sleeping.
        var time = 0L
        fun brightness(): Int {
            time += 10_000_000L
            return scene.render(time).use { image ->
                Bitmap.makeFromImage(image).use { it.getColor(60, 740) shr 8 and 255 }
            }
        }
        try {
            val normal = brightness()
            link.retry()
            brightness()
            link.fail(UsbNotFound())
            val levels = List(100) { index ->
                if (index == 40) {
                    scene.tap(202f, 731f)
                    // Compare the same non-hovered button before and after the animation.
                    scene.sendPointerEvent(PointerEventType.Move, Offset(202f, 620f))
                }
                brightness()
            }
            val dim = levels.min()
            assertTrue(dim < normal)
            assertTrue(levels.take(20).any { it in (dim + 1) until normal })
            assertTrue(levels.indexOfLast { it == dim } - levels.indexOf(dim) >= 50)
            assertTrue(levels.drop(65).any { it in (dim + 1) until normal })
            assertEquals(normal, levels.last())
            assertEquals(1, link.revision)
        } finally { scene.close() }
    }

    @Test fun onlyTheLoaderMovesDuringRetryAndTheResultRestoresThePage() = SwingUtilities.invokeAndWait {
        val link = UsbLink(initial = UsbPhase.Missing)
        val scene = ImageComposeScene(404, 806, Density(1f)) {
            InstrumentTheme { ConnectionScreen(link, null) }
        }
        var time = 0L
        fun pixels(): IntArray {
            repeat(4) { time += 40_000_000L; scene.render(time).close() }
            return scene.render(time).use { image ->
                Bitmap.makeFromImage(image).use { bitmap ->
                    IntArray(404 * 806) { bitmap.getColor(it % 404, it / 404) }
                }
            }
        }
        try {
            val result = pixels()
            link.retry()
            repeat(8) { time += 40_000_000L; scene.render(time).close() }
            val checking = pixels()
            link.change(UsbPhase.Opening)
            val opening = pixels()
            assertFalse(checking.contentEquals(opening))
            for (y in 0 until 806) {
                if (y in 353..453) continue
                val row = y * 404
                assertArrayEquals(checking.copyOfRange(row, row + 404), opening.copyOfRange(row, row + 404))
            }
            assertTrue((checking[740 * 404 + 60] and 255) < (result[740 * 404 + 60] and 255))
            link.fail(UsbNotFound())
            repeat(8) { time += 40_000_000L; scene.render(time).close() }
            assertArrayEquals(result, pixels())
        } finally {
            scene.close()
        }
    }

    @Test fun tappingAndDraggingDeflectTheTracesWithoutStoppingTheirClock() = SwingUtilities.invokeAndWait {
        val link = UsbLink(initial = UsbPhase.Idle)
        val scene = ImageComposeScene(404, 806, Density(1f)) {
            InstrumentTheme { ConnectionScreen(link, null) }
        }
        val idle = ImageComposeScene(404, 806, Density(1f)) {
            InstrumentTheme { ConnectionScreen(UsbLink(), null) }
        }
        var time = 0L
        fun advance(count: Int = 3) = repeat(count) {
            time += 40_000_000L
            scene.render(time).close()
            idle.render(time).close()
        }
        fun ImageComposeScene.frame() = render(time).use { image -> image.encodeToData()!!.use { it.bytes } }
        try {
            advance()
            assertArrayEquals(idle.frame(), scene.frame())
            scene.tap(202f, 230f)
            advance()
            assertFalse(idle.frame().contentEquals(scene.frame()))
            val previous = scene.frame()
            advance()
            assertFalse(previous.contentEquals(scene.frame()))
            advance(35)
            assertArrayEquals(idle.frame(), scene.frame())
            scene.sendPointerEvent(PointerEventType.Press, Offset(120f, 200f))
            scene.sendPointerEvent(PointerEventType.Move, Offset(293f, 175f))
            advance()
            assertFalse(idle.frame().contentEquals(scene.frame()))
            scene.sendPointerEvent(PointerEventType.Release, Offset(293f, 175f))
            advance(36)
            assertArrayEquals(idle.frame(), scene.frame())
            scene.tap(202f, 575f)
            scene.tap(202f, 640f)
            advance()
            assertArrayEquals(idle.frame(), scene.frame())
            assertEquals(UsbPhase.Idle, link.phase)
            assertEquals(0, link.revision)
        } finally {
            scene.close()
            idle.close()
        }
    }

    @Test fun onlyConnectedInstrumentsReserveAndUseTheTabBar() = SwingUtilities.invokeAndWait {
        val connected = mutableStateOf(false)
        var selected: Page? = null
        var contentHeight = 0
        val scene = ImageComposeScene(404, 806, Density(1f)) {
            InstrumentTheme {
                InstrumentFrame(Page.OSC, connected.value, select = { selected = it }) {
                    Box(Modifier.fillMaxSize().onSizeChanged { contentHeight = it.height })
                }
            }
        }
        try {
            scene.render(0L).close()
            val offlineHeight = contentHeight
            scene.tap(202f, 780f)
            assertNull(selected)
            connected.value = true
            scene.render(100_000_000L).close()
            assertTrue(offlineHeight - contentHeight >= 48)
            scene.tap(202f, 780f)
            assertEquals(Page.DMM, selected)
            connected.value = false
            scene.render(200_000_000L).close()
            assertEquals(offlineHeight, contentHeight)
        } finally {
            scene.close()
        }
    }

    @Test fun helpActionsAndRetryUseDifferentPaths() = SwingUtilities.invokeAndWait {
        val link = UsbLink(initial = UsbPhase.Idle)
        var dismiss: (() -> Unit)? = null
        val scene = ImageComposeScene(404, 806, Density(1f)) {
            CompositionLocalProvider(LocalDeviceBack provides { close -> dismiss = close }) {
                InstrumentTheme { ConnectionScreen(link, null) }
            }
        }
        var time = 0L
        fun settle() = repeat(30) { time += 32_000_000L; scene.render(time).close() }
        try {
            settle()
            for ((x, y) in listOf(324f to 24f, 202f to 782f)) {
                dismiss = null
                scene.tap(x, y)
                settle()
                assertNotNull(dismiss)
                scene.tap(200f, 100f)
                settle()
                assertEquals(UsbPhase.Idle, link.phase)
            }
            scene.tap(202f, 731f)
            settle()
            assertEquals(UsbPhase.Checking, link.phase)
            scene.tap(202f, 731f)
            assertEquals(1, link.revision)
            link.fail(UsbNotFound())
            repeat(4) { settle() }
            scene.tap(202f, 346f)
            assertEquals(UsbPhase.Missing, link.phase)
            assertEquals(1, link.revision)
            scene.tap(202f, 731f)
            assertEquals(2, link.revision)
            link.fail(IllegalStateException("USB 正在被占用"))
            settle()
            assertNotNull(link.reason)
            scene.tap(32f, 24f)
            settle()
            assertEquals(UsbPhase.Idle, link.phase)
            assertNull(link.reason)
            scene.tap(202f, 731f)
            settle()
            assertEquals(UsbPhase.Checking, link.phase)
            dismiss!!.invoke()
            assertEquals(UsbPhase.Idle, link.phase)
        } finally {
            scene.close()
        }
    }

    @Test fun mainActionsStayReachableAtCompactAndWideSizes() = SwingUtilities.invokeAndWait {
        for ((width, height, scale) in listOf(Triple(320, 568, 2f), Triple(840, 420, 1f),
            Triple(404, 806, 1f), Triple(1024, 768, 1.3f))) {
            val link = UsbLink(phone = true, initial = UsbPhase.Denied)
            val scene = ImageComposeScene(width, height, Density(1f, scale)) {
                InstrumentTheme { ConnectionScreen(link, {}) }
            }
            try {
                // Locate the actual rendered button independently of font scale or navigation height.
                val x = width / 2 - minOf(90, width / 3)
                val rows = scene.render(0L).use { image ->
                    Bitmap.makeFromImage(image).use { bitmap ->
                        (0 until height).filter { bitmap.getColor(x, it) == signalGreen.toArgb() }
                    }
                }
                assertTrue("$width / $height / $scale", rows.size >= 48)
                scene.tap(x.toFloat(), rows[rows.size / 2].toFloat())
                assertEquals(UsbPhase.Checking, link.phase)
            } finally {
                scene.close()
            }
        }
    }
}

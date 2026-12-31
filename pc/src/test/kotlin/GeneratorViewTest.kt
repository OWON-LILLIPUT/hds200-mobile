@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
package local.openhds.mobile

import androidx.compose.runtime.*
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.scene.ComposeScenePointer
import androidx.compose.ui.unit.Density
import org.junit.Assert.*
import org.junit.Test
import javax.swing.SwingUtilities

class GeneratorViewTest {
    private val generator = Generator("SINe", false, 10000.0, 4.0, 0.0, "INF", null)

    @Test fun parametersPreserveUnitsConstraintsAndReadback() {
        assertEquals(10000.0, signalValue("0.01", "MHz"))
        assertEquals(10000.0, signalValue("10", "kHz"))
        assertEquals(10000.0, signalValue("10000", "Hz"))
        assertEquals(-0.1, signalValue("-0,1", "V"))
        assertNull(signalValue("NaN", "Hz"))
        assertNull(signalValue("1e2147483647", "kHz"))
        assertNull(SignalParam.Frequency.setting(generator, 10000.0))
        assertNull(SignalParam.Frequency.setting(generator, 26e6))
        assertNull(SignalParam.Amplitude.setting(generator.copy(load = "50"), 3.0))
        assertNull(SignalParam.Offset.setting(generator, .6))
        assertEquals(Setting(":FUNCtion:OFFSet", "-2.000000e-01", generator),
            SignalParam.Offset.setting(generator, -.2))
        val pulse = generator.copy(shape = "PULSe", extra = 50.0)
        assertNull(SignalParam.Duty.setting(pulse.copy(hz = 1e6), 23.0))
        assertEquals(Setting(":FUNCtion:DTYCycle", "23.0", pulse), SignalParam.Duty.setting(pulse, 23.0))
        val ramp = generator.copy(shape = "RAMP", extra = 50.0)
        assertEquals(Setting(":FUNCtion:SYMMetry", "0.0", ramp), SignalParam.Symmetry.setting(ramp, 0.0))
    }

    private inner class Preview(initial: Generator, width: Int, fontScale: Float) {
        val sent = mutableListOf<Setting>()
        var current by mutableStateOf(initial)
        val queue = GeneratorQueue()
        val scene = ImageComposeScene(width, 806, Density(1f, fontScale)) {
            InstrumentTheme {
                InstrumentFrame(Page.AG, true, select = {}, syncing = queue.queued) {
                    GeneratorView(queue.target(current), current) {
                        sent.add(it)
                        queue.enqueue(it)
                    }
                }
            }
        }
        private var time = 0L
        fun settle() = repeat(6) {
            time += 65_000_000L
            scene.render(time).close()
        }
        fun tap(x: Int, y: Int) {
            val pos = Offset(x.toFloat(), y.toFloat())
            scene.sendPointerEvent(PointerEventType.Move, pos)
            scene.sendPointerEvent(PointerEventType.Press, pos)
            scene.sendPointerEvent(PointerEventType.Release, pos)
            settle()
        }
    }

    private fun preview(initial: Generator = generator, width: Int = 404, fontScale: Float = 1f,
                        block: Preview.() -> Unit) = SwingUtilities.invokeAndWait {
        val preview = Preview(initial, width, fontScale)
        try {
            preview.settle()
            preview.block()
        } finally { preview.scene.close() }
    }

    @Test fun waveformPreviewAndCancellationDoNotWrite() = preview {
        tap(125, 365)
        tap(236, 372)
        tap(90, 603)
        assertTrue(sent.isEmpty())
        tap(125, 365)
        tap(236, 372)
        assertTrue(sent.isEmpty())
        tap(280, 603)
        assertEquals(listOf(Setting(":FUNCtion", "RAMP", generator)), sent)
    }

    @Test fun currentShapeCannotRestartOutput() = preview {
        tap(44, 380)
        tap(280, 603)
        assertTrue(sent.isEmpty())
        tap(236, 372)
        assertTrue(sent.isEmpty())
        tap(280, 603)
        assertEquals(listOf(Setting(":FUNCtion", "RAMP", generator)), sent)
    }

    @Test fun enablingRequiresConfirmation() = preview {
        tap(345, 84)
        assertTrue(sent.isEmpty())
        tap(280, 534)
        assertEquals(listOf(Setting(":CHANnel", "ON", generator)), sent)
    }

    @Test fun disablingIsImmediate() = preview(generator.copy(enabled = true)) {
        tap(345, 84)
        assertEquals(listOf(Setting(":CHANnel", "OFF")), sent)
    }

    @Test fun frequencyDraftIsLocalUntilApplied() = preview {
        tap(320, 510)
        tap(348, 382)
        tap(76, 451)
        assertTrue(sent.isEmpty())
        tap(280, 578)
        assertEquals(listOf(Setting(":FUNCtion:FREQuency", "1.100000e+04", generator)), sent)
    }

    @Test fun deviceChangesInvalidateTheConfirmation() = preview {
        tap(345, 84)
        current = current.copy(hz = 100.0)
        settle()
        tap(280, 534)
        assertTrue(sent.isEmpty())
    }

    @Test fun previousReadbackDoesNotInterruptNextEdit() = preview {
        fun increase() {
            tap(320, 510)
            tap(348, 382)
        }
        increase()
        tap(280, 578)
        val first = requireNotNull(queue.begin())
        // No acknowledgement yet: the next editor must already start at 11 kHz.
        increase()
        tap(280, 578)
        assertEquals(12000.0, queue.target(current).hz, 0.0)
        increase()
        current = current.copy(hz = 11000.0)
        queue.complete(first)
        assertNull(queue.reconcile(current))
        settle()
        tap(280, 578)
        assertEquals(13000.0, queue.target(current).hz, 0.0)
        assertEquals("1.300000e+04", queue.begin()?.value)
    }

    @Test fun stopIsAvailableWhileWaveformIsPending() = preview {
        tap(125, 365)
        tap(280, 603)
        val change = requireNotNull(queue.begin())
        assertEquals(":FUNCtion", change.path)
        tap(345, 84)
        assertFalse(queue.isActive(change))
        assertEquals(Setting(":CHANnel", "OFF"), queue.begin())
        assertFalse(queue.target(current).enabled)
    }

    @Test fun dragUpdatesBeforeReleaseAndDoesNotEnableOutput() = preview {
        scene.sendPointerEvent(PointerEventType.Press, Offset(200f, 260f))
        scene.sendPointerEvent(PointerEventType.Move, Offset(201f, 258f))
        assertTrue(sent.isEmpty())
        scene.sendPointerEvent(PointerEventType.Move, Offset(200f, 254f))
        assertEquals(SignalParam.Offset.setting(generator, .14), sent.single())
        scene.sendPointerEvent(PointerEventType.Move, Offset(200f, 232f))
        assertEquals(SignalParam.Offset.setting(generator, .5), queue.begin())
        settle()
        scene.sendPointerEvent(PointerEventType.Move, Offset(200f, 219f))
        scene.sendPointerEvent(PointerEventType.Release, Offset(200f, 219f))
        settle()
        assertEquals(2, sent.size)
        assertFalse(queue.target(current).enabled)
    }

    @Test fun largeTextDoesNotMoveTheTraceUnderThePointer() = preview(
        generator.copy(enabled = true, hz = 50000.0, amplitude = 1.6, offset = -.1, load = "50"),
        width = 320, fontScale = 2f
    ) {
        scene.sendPointerEvent(PointerEventType.Press, Offset(150f, 369f))
        scene.sendPointerEvent(PointerEventType.Move, Offset(150f, 355f))
        settle()
        scene.sendPointerEvent(PointerEventType.Release, Offset(150f, 355f))
        settle()
        assertEquals(SignalParam.Offset.setting(current, .07), sent.single())
    }

    @Test fun slowReadbackDoesNotInterruptLiveDragOrAccumulateDeltas() = preview(generator.copy(enabled = true)) {
        scene.sendPointerEvent(PointerEventType.Press, Offset(130f, 260f))
        fun move(x: Float) {
            scene.sendPointerEvent(PointerEventType.Move, Offset(x, 260f))
            settle()
        }
        move(166f)
        val first = requireNotNull(queue.begin())
        move(202f)
        move(238f)
        val latest = queue.target(current)
        assertEquals(12340.0, latest.hz, 0.0)
        current = current.project(first)
        queue.complete(first)
        assertNull(queue.reconcile(current, first))
        settle()
        assertEquals(latest, queue.target(current))
        move(130f)
        assertEquals(10000.0, queue.target(current).hz, 0.0)
        scene.sendPointerEvent(PointerEventType.Release, Offset(130f, 260f))
        settle()
        assertEquals(4, sent.size)
        assertTrue(sent.all { it.path == ":FUNCtion:FREQuency" })
        val last = requireNotNull(queue.begin())
        assertEquals(SignalParam.Frequency.setting(current, 10000.0), last)
        queue.complete(last)
        assertFalse(queue.queued)
    }

    @Test fun pinchUpdatesOneParameterDuringMovementOnly() = preview {
        fun pinch(dx: Float, dy: Float) {
            fun point(id: Long, x: Float, y: Float, down: Boolean) =
                ComposeScenePointer(PointerId(id), Offset(x, y), down, PointerType.Touch)
            val first = point(1, 130f, 225f, true)
            val second = point(2, 210f, 290f, true)
            val end = point(2, 210f + dx, 290f + dy, true)
            scene.sendPointerEvent(PointerEventType.Press, listOf(first))
            scene.sendPointerEvent(PointerEventType.Press, listOf(first, second))
            val before = sent.size
            scene.sendPointerEvent(PointerEventType.Move, listOf(first, end))
            assertEquals(before + 1, sent.size)
            scene.sendPointerEvent(PointerEventType.Release, listOf(first, point(2, 210f + dx, 290f + dy, false)))
            scene.sendPointerEvent(PointerEventType.Release, listOf(point(1, 130f, 225f, false)))
            settle()
            assertEquals(before + 1, sent.size)
        }
        pinch(0f, -32f)
        assertEquals(":FUNCtion:AMPLitude", sent.single().path)
        assertEquals(3.23, queue.target(current).amplitude, 1e-9)
        pinch(55f, 1f)
        assertEquals(":FUNCtion:FREQuency", sent[1].path)
        assertEquals(11130.0, queue.target(current).hz, 0.0)
    }

    @Test fun quickPickIsLocalAndOnlyWritesOnApply() = preview {
        tap(320, 510)
        tap(134, 516)
        assertTrue(sent.isEmpty())
        tap(280, 578)
        assertEquals(SignalParam.Frequency.setting(generator, 1000.0), sent.single())
    }

    @Test fun gesturesStayWithinTheAvailableVoltageAndPulseLimits() {
        val loaded = generator.copy(load = "50", amplitude = 1.6, offset = -.1)
        assertEquals(.45, loaded.adjust(SignalParam.Offset, 2.0).value, 1e-9)
        assertEquals(2.3, loaded.adjust(SignalParam.Amplitude, 2.0).value, 1e-9)
        assertEquals(.01, loaded.adjust(SignalParam.Amplitude, -2.0).value, 1e-9)
        val pulse = loaded.copy(shape = "PULSe", hz = 900000.0, extra = 35.0)
        val adjustment = pulse.adjust(SignalParam.Frequency, 1.0)
        assertTrue(adjustment.value in pulse.hz..<1e6)
        assertNotNull(adjustment.param.setting(pulse, adjustment.value))
    }

    @Test fun invalidCombinationsAreRejectedBeforeUsb() {
        val pulse = generator.copy(shape = "PULSe", extra = 35.0)
        val sine = generator.copy(hz = 2e6)
        assertNotNull(sine.outputIssue("RAMP"))
        assertNull(sine.outputIssue("SQUare"))
        assertNull(SignalParam.Frequency.setting(pulse, 1e6))
        assertNotNull(generator.copy(load = "50").outputIssue())
        val wire = object : Wire {
            override fun close() {}
            override fun exchange(command: String): String = error("Unexpected USB command $command")
        }
        assertNotNull(wire.applySetting(Setting(":FUNCtion", "RAMP", sine)))
        assertNotNull(wire.applySetting(Setting(":FUNCtion:FREQuency", "1e6", pulse)))
        assertNotNull(wire.applySetting(Setting(":CHANnel", "ON", generator.copy(load = "50"))))
    }
}

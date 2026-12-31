package local.openhds.mobile

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import org.junit.Assert.*
import org.junit.Test

class ScopePlotDragTest {
    private val area = Size(384f, 256f)
    private val frame = previewScreen(0.0)
    private val time = ScopeDeviceAxis.TIME
    private val ch1 = ScopeDeviceAxis.CH1
    private val ch2 = ScopeDeviceAxis.CH2

    @Test fun topFortyPercentControlsTimeAcrossTheFullWidth() {
        for (size in listOf(area, Size(800f, 400f), Size(300f, 200f))) {
            for (x in listOf(0f, size.width / 2, size.width - 1)) {
                assertEquals(PlotRegion.TIME, plotRegion(Offset(x, size.height * .4f - .01f), size))
            }
        }
    }

    @Test fun bottomIsSplitAtHalfWidthAtAnyScale() {
        for (size in listOf(area, Size(800f, 400f), Size(300f, 200f))) {
            for (y in listOf(size.height * .4f, size.height - 1)) {
                assertEquals(PlotRegion.CHANNEL, plotRegion(Offset(size.width / 2 - .01f, y), size))
                assertEquals(PlotRegion.TRIGGER, plotRegion(Offset(size.width / 2, y), size))
            }
        }
    }

    @Test fun oneDivisionUsesTheActiveTimebaseAndRange() {
        val delta = Offset(32f, -32f)
        val dt = time.dragCodes(delta, area, 1f)
        val dy = ch2.dragCodes(delta, area, 1f)
        assertEquals(-25f, dt, .001f)
        assertEquals(25f, dy, .001f)
        assertEquals(-20e-6, dt * quantity(frame.timebase)!! / codesPerDivision, 1e-9)
        assertEquals(.5, dy * quantity(frame.channels[1].scale)!! / codesPerDivision, 1e-6)
        assertEquals(12.5f, ch1.dragCodes(delta, area, 2f), .001f)
    }

    @Test fun localBoundsStopAtTheGridAndReverseImmediately() {
        val limit = ScopeAxis().panCodes(30, 200, 250)
        assertEquals(100f, limit.positionCodes(30, 200), .001f)
        assertEquals(99f, limit.panCodes(30, 200, -1).positionCodes(30, 200), .001f)
        assertEquals(-150f, ScopeAxis().panCodes(0, 300, -500).positionCodes(0, 300), .001f)
    }

    @Test fun pendingChannelMotionMatchesReadbackWithoutMovingOtherAxes() {
        val queue = ScopeAdjustments()
        val view = ScopeInspection()
        queue.drag(frame, ch2, -25)
        val (x, y) = view.axes(frame, queue)
        assertEquals(ScopeAxis(), x)
        assertEquals(ScopeAxis(), y[0])
        assertEquals(-61f, y[1].positionCodes(-36, 200), .001f)
        assertEquals(0.0, queue.triggerLevel(frame))
        val write = queue.begin()!!
        val updated = frame.copy(channels = listOf(frame.channels[0], frame.channels[1].copy(offset = -61)))
        assertTrue(write.matches(updated, write.setting(frame)!!))
        queue.complete(updated)
        assertEquals(y, view.axes(frame, queue).second)
        assertEquals(ScopeAxis(), view.axes(updated, queue).second[1])
        assertNull(queue.begin())
    }

    @Test fun pendingTimeTranslationRespectsLocalZoom() {
        val queue = ScopeAdjustments()
        val view = ScopeInspection().apply { time = ScopeAxis(2f) }
        queue.drag(frame, time, -25)
        val projected = view.axes(frame, queue).first
        assertEquals(-25f, projected.positionCodes(0, scopeColumns), .001f)
        assertEquals(.5f + 50f / 300f, projected.fractionAt(150), .001f)
        assertEquals(time.offsetPath, queue.begin()!!.setting(frame)!!.path)
        assertNull(queue.begin())
    }
}

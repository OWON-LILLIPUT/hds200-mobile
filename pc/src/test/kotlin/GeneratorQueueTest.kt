package local.openhds.mobile

import org.junit.Assert.*
import org.junit.Test

class GeneratorQueueTest {
    private val gen = Generator("SINe", false, 10000.0, 4.0, 0.0, "INF", null)
    private val queue = GeneratorQueue()
    private val stop = Setting(":CHANnel", "OFF")

    private fun edit(param: SignalParam, value: Double) =
        queue.enqueue(requireNotNull(param.setting(queue.target(gen), value)))

    @Test fun aBurstCoalescesWithoutReorderingRelatedFields() {
        edit(SignalParam.Amplitude, 3.0)
        edit(SignalParam.Amplitude, 2.0)
        edit(SignalParam.Offset, 1.2)
        edit(SignalParam.Frequency, 20000.0)
        edit(SignalParam.Frequency, gen.hz)
        val desired = gen.copy(amplitude = 2.0, offset = 1.2)
        assertEquals(desired, queue.target(gen))
        val amplitude = requireNotNull(queue.begin())
        assertEquals(SignalParam.Amplitude.setting(gen, 2.0), amplitude)
        queue.complete(amplitude)
        val first = gen.copy(amplitude = 2.0)
        assertNull(queue.reconcile(first))
        assertEquals(desired, queue.target(first))
        val offset = requireNotNull(queue.begin())
        assertEquals(SignalParam.Offset.setting(first, 1.2), offset)
        queue.complete(offset)
        assertFalse(queue.queued)
    }

    @Test fun externalChangeInvalidatesAnEnableAndPendingParameters() {
        edit(SignalParam.Frequency, 20000.0)
        queue.enqueue(Setting(":CHANnel", "ON", queue.target(gen)))
        val changed = gen.copy(load = "50")
        assertNotNull(queue.reconcile(changed))
        assertNull(queue.begin())
        assertEquals(changed, queue.target(changed))
    }

    @Test fun rejectedFrequencyDoesNotDiscardNewerFrequency() {
        edit(SignalParam.Frequency, 12000.0)
        val first = requireNotNull(queue.begin())
        edit(SignalParam.Frequency, 13000.0)
        queue.complete(first)
        assertNull(queue.reconcile(gen, first))
        assertEquals(SignalParam.Frequency.setting(gen, 13000.0), queue.begin())
    }

    @Test fun unsentWaveformsCollapseToLastConfirmedChoice() {
        queue.enqueue(Setting(":FUNCtion", "SQUare", gen))
        queue.enqueue(Setting(":FUNCtion", "RAMP", queue.target(gen)))
        val change = requireNotNull(queue.begin())
        assertEquals(Setting(":FUNCtion", "RAMP", gen), change)
        queue.complete(change)
        assertFalse(queue.queued)
    }

    @Test fun stoppingPreservesEditsButDoesNotWriteTheSameValueTwice() {
        val live = gen.copy(enabled = true)
        queue.enqueue(requireNotNull(SignalParam.Frequency.setting(live, 12000.0)))
        val first = requireNotNull(queue.begin())
        queue.enqueue(stop)
        queue.complete(first)
        assertSame(stop, queue.begin())
        queue.complete(stop)
        assertNull(queue.reconcile(gen.copy(hz = 12000.0), stop))
        assertFalse(queue.queued)
    }

    @Test fun confirmedShapeSuppliesRealDutyForFollowingEdits() {
        val change = Setting(":FUNCtion", "PULSe", gen)
        queue.enqueue(change)
        assertNull(queue.target(gen).extra)
        assertSame(change, queue.begin())
        edit(SignalParam.Frequency, 20000.0)
        queue.complete(change)
        val actual = gen.copy(shape = "PULSe", enabled = true, extra = 35.0)
        assertNull(queue.reconcile(actual))
        assertEquals(actual, queue.begin()?.expected)
        assertEquals(actual.copy(hz = 20000.0), queue.target(actual))
    }

    @Test fun stopDuringPreflightBlocksAnEnableBeforeTheUsbWrite() {
        val writes = mutableListOf<String>()
        val wire = object : Wire {
            override fun close() {}
            override fun exchange(command: String) = when (command) {
                ":MODe?" -> "AG"
                ":FUNCtion?" -> "SINe"
                ":FUNCtion:FREQuency?" -> "10000"
                ":FUNCtion:AMPLitude?" -> "4"
                ":FUNCtion:OFFSet?" -> "0"
                ":FUNCtion:LOAD?" -> "INF"
                ":CHANnel?" -> {
                    queue.enqueue(stop)
                    "OFF"
                }
                else -> {
                    writes.add(command)
                    "sent"
                }
            }
        }
        for (change in listOf(Setting(":CHANnel", "ON", gen), Setting(":FUNCtion", "SQUare", gen))) {
            queue.enqueue(change)
            assertSame(change, queue.begin())
            wire.applySetting(change) { queue.isActive(change) }
            queue.complete(change)
            assertTrue(writes.isEmpty())
            assertSame(stop, queue.begin())
            queue.complete(stop)
            assertFalse(queue.queued)
        }
    }

    @Test fun switchingPagesKeepsOnlyStopAndDisconnectClearsEverything() {
        queue.enqueue(Setting(":CHANnel", "ON", gen))
        val stale = requireNotNull(queue.begin())
        queue.enqueue(stop)
        queue.enqueue(Setting(":FUNCtion", "SQUare", gen))
        queue.clear(keepStop = true)
        queue.complete(stale)
        assertSame(stop, queue.begin())
        queue.clear()
        assertFalse(queue.isActive(stop))
        assertFalse(queue.queued)
    }
}

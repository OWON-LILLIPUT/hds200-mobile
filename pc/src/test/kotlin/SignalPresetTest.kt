package local.openhds.mobile

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SignalPresetTest {
    @get:Rule val temp = TemporaryFolder()
    private val sine = Generator("SINe", false, 10000.0, 4.0, 0.0, "INF", null)

    @Test fun savedValuesSurviveReopenAndStayScopedToWaveformAndLoad() {
        val folder = temp.newFolder()
        val store = SignalPresetStore(folder, sine)
        val preset = sine.preset()
        assertTrue(store.read().isEmpty())
        store.update(preset, false)
        store.update(preset, false)
        val reopened = SignalPresetStore(folder, sine.copy(enabled = true))
        assertEquals(listOf(preset), reopened.read())
        assertTrue(SignalPresetStore(folder, sine.copy(load = "50")).read().isEmpty())
        assertTrue(SignalPresetStore(folder, sine.copy(shape = "SINC")).read().isEmpty())
        reopened.update(preset, true)
        assertTrue(store.read().isEmpty())
    }

    private fun replay(from: Generator, to: Generator): List<String> {
        val queue = GeneratorQueue()
        val changes = requireNotNull(to.preset().settings(from))
        changes.forEach(queue::enqueue)
        assertEquals(to, queue.target(from))
        var actual = from
        while (queue.queued) {
            val next = requireNotNull(queue.begin())
            assertTrue(next.path.startsWith(":FUNCtion:"))
            assertEquals(actual, next.expected)
            actual = actual.project(next)
            assertNull(actual.outputIssue())
            assertEquals(from.enabled, actual.enabled)
            queue.complete(next)
            assertNull(queue.reconcile(actual, next))
        }
        assertEquals(to, actual)
        return changes.map { it.path.substringAfterLast(':') }
    }

    @Test fun voltageChangesRespectHeadroomInBothDirections() {
        val shifted = sine.copy(amplitude = 1.0, offset = 1.5)
        assertEquals(listOf("AMPLitude", "OFFSet"), replay(sine, shifted))
        assertEquals(listOf("OFFSet", "AMPLitude"), replay(shifted, sine))
        assertTrue(replay(sine, sine).isEmpty())
        assertNull(sine.copy(offset = 1.5).preset().settings(sine))
    }

    @Test fun pulseLimitsAndLiveOutputArePreserved() {
        val low = sine.copy(shape = "PULSe", extra = 20.0, enabled = true)
        val high = low.copy(hz = 2e6, extra = 50.0)
        assertEquals(listOf("DTYCycle", "FREQuency"), replay(low, high))
        assertEquals(listOf("FREQuency", "DTYCycle"), replay(high, low))
        assertNull(high.copy(extra = 20.0).preset().settings(low))
        val ramp = sine.copy(shape = "RAMP", extra = 80.0)
        assertEquals(listOf("SYMMetry"), replay(ramp, ramp.copy(extra = 30.0)))
    }

    @Test fun corruptDataDoesNotGetOverwritten() {
        val folder = temp.newFolder()
        val store = SignalPresetStore(folder, sine)
        store.update(sine.preset(), false)
        val file = folder.listFiles()!!.single()
        file.writeText("bad data")
        assertTrue(runCatching { store.update(sine.preset(), false) }.isFailure)
        assertEquals("bad data", file.readText())
    }
}

package local.openhds.mobile

import androidx.compose.runtime.Stable
import androidx.compose.runtime.mutableStateListOf

private val Setting.stopsOutput get() = path == ":CHANnel" && value == "OFF"
private val Setting.numeric get() = path.startsWith(":FUNCtion:")

// Project user selections only. Instrument readbacks and output confirmation stay separate.
internal fun Generator.project(change: Setting): Generator = when (change.path) {
    ":CHANnel" -> copy(enabled = change.value == "ON")
    // The instrument determines duty/symmetry when switching shapes.
    ":FUNCtion" -> copy(shape = change.value, enabled = true, extra = null)
    ":FUNCtion:FREQuency" -> copy(hz = change.value.toDouble())
    ":FUNCtion:AMPLitude" -> copy(amplitude = change.value.toDouble())
    ":FUNCtion:OFFSet" -> copy(offset = change.value.toDouble())
    ":FUNCtion:DTYCycle", ":FUNCtion:SYMMetry" -> copy(extra = change.value.toDouble())
    else -> error("Unknown generator setting: ${change.path}")
}

// Owned by the UI coroutine. The USB worker only checks the active token immediately before writing.
@Stable
internal class GeneratorQueue {
    private val commands = mutableStateListOf<Setting>()
    @Volatile private var active: Setting? = null
    val queued get() = commands.isNotEmpty()
    val stopping get() = commands.firstOrNull()?.stopsOutput == true

    fun target(actual: Generator) = commands.fold(actual) { gen, change -> gen.project(change) }

    fun enqueue(change: Setting) {
        if (change.stopsOutput) {
            // Invalidate an enable still checking its preconditions. Keep independent numeric
            // edits, but discard changes that depended on an abandoned waveform or enable.
            val edits = commands.takeWhile { it.numeric }
            clear()
            commands.add(change)
            for (edit in edits) commands.add(edit.copy(expected = edit.expected?.copy(enabled = false)))
            return
        }

        val last = commands.lastOrNull()
        if ((change.numeric || change.path == ":FUNCtion") && last != null && last !== active && last.path == change.path) {
            // Never reorder different fields: offset and amplitude can constrain each other.
            commands.removeAt(commands.lastIndex)
            val before = requireNotNull(last.expected)
            if (before.project(change) != before) commands.add(change.copy(expected = before))
        } else {
            commands.add(change)
        }
    }

    fun begin(): Setting? = commands.firstOrNull()?.also { active = it }

    fun isActive(change: Setting) = active === change

    fun complete(change: Setting) {
        if (!isActive(change)) return
        active = null
        commands.removeAt(0)
    }

    // Validate the next command against the entire readback, including changes made
    // with the physical controls. Never silently rebase an enable onto new settings.
    fun reconcile(actual: Generator, completed: Setting? = null): String? {
        val next = commands.firstOrNull() ?: return null
        val expected = next.expected ?: return null // OFF is unconditional
        if (expected == actual) return null
        if (next.numeric && expected.project(next) == actual) {
            // A write interrupted by OFF may already have reached the instrument.
            commands.removeAt(0)
            return reconcile(actual)
        }
        if (next.numeric && next.path == completed?.path && completed.expected == actual) {
            // A rejected intermediate value did not change the instrument. A more
            // recent edit of that same field is still safe against the original state.
            commands[0] = next.copy(expected = actual)
            return null
        }
        if (expected.extra == null && actual.extra != null && expected.copy(extra = actual.extra) == actual) {
            // A newly selected pulse/ramp just reported its shape-specific parameter.
            for (index in commands.indices) {
                val item = commands[index]
                val base = item.expected ?: break
                if (base.shape != actual.shape || base.extra != null) break
                commands[index] = item.copy(expected = base.copy(extra = actual.extra))
            }
            return null
        }
        clear()
        return "发生器状态已变化，已取消待同步设置"
    }

    fun clear(keepStop: Boolean = false) {
        val stop = commands.firstOrNull()?.takeIf { keepStop && it.stopsOutput }
        if (stop == null || stop !== active) active = null
        commands.clear()
        if (stop != null) commands.add(stop)
    }
}

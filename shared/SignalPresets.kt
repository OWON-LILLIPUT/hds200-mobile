package local.openhds.mobile

import androidx.compose.runtime.staticCompositionLocalOf
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

internal val LocalSignalPresetFolder = staticCompositionLocalOf<File?> { null }

// A preset never stores an output switch, load command or waveform change.
internal data class SignalPreset(val hz: Double, val amplitude: Double, val offset: Double, val extra: Double?) {
    fun target(gen: Generator) = gen.copy(hz = hz, amplitude = amplitude, offset = offset, extra = extra)

    fun settings(gen: Generator): List<Setting>? {
        val target = target(gen)
        if (target.outputIssue() != null || (extra == null) != (gen.extra == null)) return null
        val order = buildList {
            // Release voltage headroom before increasing the other parameter.
            if (amplitude < gen.amplitude) add(SignalParam.Amplitude)
            add(SignalParam.Offset)
            if (amplitude >= gen.amplitude) add(SignalParam.Amplitude)
            // Set duty before crossing 1 MHz upwards, and after crossing downwards.
            if (hz < gen.hz) add(SignalParam.Frequency)
            if (extra != null) add(if (gen.shape == "RAMP") SignalParam.Symmetry else SignalParam.Duty)
            if (hz >= gen.hz) add(SignalParam.Frequency)
        }
        val changes = mutableListOf<Setting>()
        var current = gen
        for (param in order) {
            val value = param.value(target)
            if (value == param.value(current)) continue
            val change = param.setting(current, value) ?: return null
            changes.add(change)
            current = current.project(change)
        }
        return changes.takeIf { current == target }
    }
}

internal fun Generator.preset() = SignalPreset(hz, amplitude, offset, extra)

// One private file per waveform and load. Read and replace on the IO dispatcher.
internal class SignalPresetStore(folder: File, private val gen: Generator) {
    private val file: File
    init {
        require(gen.shape in waves)
        require((gen.shape == "PULSe" || gen.shape == "RAMP") == (gen.extra != null))
        val load = if (gen.load == "INF") "INF" else gen.load.toDouble().also { require(it.isFinite() && it > 0) }.toString()
        file = File(folder, "${gen.shape}-$load.tsv")
    }

    fun read(): List<SignalPreset> {
        if (!file.exists()) return emptyList()
        return file.readLines().map { line ->
            val parts = line.split('\t')
            require(parts.size == 4)
            val item = SignalPreset(parts[0].toDouble(), parts[1].toDouble(), parts[2].toDouble(),
                parts[3].takeUnless { it == "-" }?.toDouble())
            require(item.target(gen).outputIssue() == null && (item.extra == null) == (gen.extra == null))
            item
        }
    }

    fun update(item: SignalPreset, remove: Boolean): List<SignalPreset> = synchronized(SignalPresetStore::class.java) {
        require(remove || item == gen.preset() && gen.outputIssue() == null)
        val old = read()
        val next = if (remove) old - item else listOf(item) + (old - item)
        val folder = file.parentFile!!
        Files.createDirectories(folder.toPath())
        val temp = File.createTempFile("signal-", ".tmp", folder)
        try {
            temp.writeText(next.joinToString("\n") { "${it.hz}\t${it.amplitude}\t${it.offset}\t${it.extra ?: "-"}" })
            Files.move(temp.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } finally {
            temp.delete()
        }
        next
    }
}

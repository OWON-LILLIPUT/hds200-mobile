package local.openhds.mobile

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp

// Fractional ticks are visual only. Both controls share the same quantized target.
internal class TriggerMotion(private val level: () -> Double?, private val adjust: (Double) -> Unit) {
    val actual get() = level()?.let(::triggerReading)
    fun move(target: Double) {
        if (target != actual && target in -1e6..1e6) adjust(target)
    }
    val draft = mutableStateOf<TextFieldValue?>(null)
    var fraction by mutableStateOf<Float?>(null)

    @Composable
    fun position(volts: Double?, step: Double?): Float {
        val ticks = if (volts != null && step != null) (volts / step).toFloat() else 0f
        val target = ticks + (fraction ?: 0f)
        val eased by animateFloatAsState(target, if (fraction != null) snap() else tween(120))
        return if (fraction != null) target else eased
    }
}

@Composable
internal fun rememberPlotTrigger(screen: Screen, view: ScopeInspection, adjustments: ScopeAdjustments?,
                            preview: Boolean, send: (Setting) -> Unit): TriggerMotion {
    val index = screen.channels.indexOfFirst { it.name == screen.source }
    val trace = screen.channels.getOrNull(index)
    val axis = channelAxis(index)
    val device = adjustments.takeUnless { preview }
    val frame by rememberUpdatedState(screen)
    val localChange by rememberUpdatedState(send)
    // Readbacks may arrive during the drag. Only a range or source change ends it.
    return remember(screen.source, trace?.scale, trace?.probe, device) {
        TriggerMotion(
            level = { device?.triggerLevel(frame) ?: quantity(frame.level) },
            adjust = { volts ->
                view.measure = null
                if (device != null && axis != null) device.add(ScopeAdjustment.Trigger(axis, volts))
                else if (preview) localChange(Setting(triggerLevelPath, number(volts) + "V"))
            }
        )
    }
}

@Composable
internal fun TriggerGuide(frame: Screen, view: ScopeInspection, motion: TriggerMotion,
                          pending: String?, adjustments: ScopeAdjustments?) {
    val index = frame.channels.indexOfFirst { it.name == frame.source && it.data.isNotEmpty() }
    val trace = frame.channels.getOrNull(index) ?: return
    val axis = view.axes(frame, adjustments).second[index]
    val step = triggerStep(quantity(trace.scale)?.takeIf { it > 0 } ?: return)
    val level = pending?.let(::quantity) ?: motion.actual ?: return
    val ticks = (level / step.toDouble()).toFloat()
    val active = motion.fraction != null
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val height = constraints.maxHeight.toFloat()
        val pitch = height * axis.zoom / (8 * codesPerDivision)
        if (pitch <= 0f) return@BoxWithConstraints
        val origin = height * (.5f + axis.shift) - (trace.offset ?: 0) * pitch
        val raw = origin - ticks * pitch
        val y = raw.coerceIn(0f, height)
        Canvas(Modifier.fillMaxSize()) {
            if (raw in 0f..height) {
                drawLine(triggerColor.copy(alpha = if (active) .92f else .48f),
                    Offset(0f, y), Offset(size.width, y), 1.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 4.dp.toPx())))
            }
            drawTriggerTag(y, frame.edge)
        }
    }
}

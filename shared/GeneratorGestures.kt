package local.openhds.mobile

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.unit.dp
import java.math.MathContext
import kotlin.math.*

internal data class SignalAdjustment(val param: SignalParam, val value: Double)

private const val gestureSensitivity = 0.5

internal fun Generator.adjust(param: SignalParam, travel: Double): SignalAdjustment {
    val delta = travel * gestureSensitivity
    val base = param.value(this)
    val next = when (param) {
        SignalParam.Frequency -> {
            val limit = if (shape == "PULSe" && extra != null && extra != 50.0) 999999.0 else maxHz
            (hz * 2.0.pow(delta.coerceIn(-6.0, 6.0))).toBigDecimal().round(MathContext(4))
                .toDouble().coerceIn(.1, limit)
        }
        SignalParam.Amplitude -> {
            // Limit gestures to whole 10 mV steps within the available headroom.
            val min = ceil(max(.01, .004 * fullScaleVpp) * 100)
            val max = floor((fullScaleVpp - 2 * abs(offset)) * 100 + 1e-8)
            if (max < min) base else round((amplitude + delta * fullScaleVpp) * 100).coerceIn(min, max) / 100
        }
        SignalParam.Offset -> {
            val bound = floor((fullScaleVpp - amplitude) * 50 + 1e-8).coerceAtLeast(0.0)
            round((offset + delta * fullScaleVpp) * 100).coerceIn(-bound, bound) / 100
        }
        else -> base
    }
    return SignalAdjustment(param, if (delta == 0.0 || validate(param.key, next) != null) base else next)
}

// Keep the gesture anchored to the initial value while the queue projects each move.
@Composable
internal fun Modifier.tuneSignal(gen: Generator, send: (Setting) -> Unit,
                                onTuning: (SignalParam?) -> Unit): Modifier {
    val latest by rememberUpdatedState(gen)
    val enqueue by rememberUpdatedState(send)
    val tuning by rememberUpdatedState(onTuning)
    return pointerInput(gen.shape, gen.enabled, gen.load, gen.extra) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            val start = latest
            var observed = start
            var expected = start
            var axis: SignalParam? = null
            var span: Offset? = null
            val slop = if (down.type == PointerType.Mouse) 3.dp.toPx() else viewConfiguration.touchSlop
            val plotHeight = (size.height - 32.dp.toPx()).coerceAtLeast(1f)
            try {
                while (true) {
                    val event = awaitPointerEvent()
                    if (event.changes.any { it.isConsumed }) break
                    val points = event.changes.filter { it.pressed }
                    if (points.isEmpty() || points.size > 2 || (span != null && points.size < 2)) break
                    // Multiple moves can precede a frame. Stop if a fresh device state
                    // disagrees with our projected target (rejection or front-panel edit).
                    if (latest != observed) {
                        observed = latest
                        if (observed != expected) break
                    }
                    val delta: Float
                    if (points.size == 2) {
                        val distance = points[1].position - points[0].position
                        if (span == null) {
                            if (axis != null) break
                            span = distance
                            continue
                        }
                        val dx = abs(distance.x) - abs(span.x)
                        val dy = abs(distance.y) - abs(span.y)
                        if (axis == null) {
                            if (max(abs(dx), abs(dy)) < slop) continue
                            axis = if (abs(dx) > abs(dy)) SignalParam.Frequency else SignalParam.Amplitude
                        }
                        delta = if (axis == SignalParam.Frequency) 2 * dx / size.width else dy / plotHeight
                    } else {
                        val movement = points.first().position - down.position
                        if (axis == null) {
                            if (movement.getDistance() < slop) continue
                            axis = when {
                                abs(movement.x) > abs(movement.y) -> SignalParam.Frequency
                                event.keyboardModifiers.isShiftPressed -> SignalParam.Amplitude
                                else -> SignalParam.Offset
                            }
                        }
                        delta = if (axis == SignalParam.Frequency) 2 * movement.x / size.width else -movement.y / plotHeight
                    }
                    points.forEach { it.consume() }
                    tuning(axis)
                    val value = start.adjust(axis, delta.toDouble()).value
                    val change = axis.setting(expected, value) ?: continue
                    expected = expected.project(change)
                    enqueue(change)
                }
            } finally {
                if (axis != null) tuning(null)
            }
        }
    }
}

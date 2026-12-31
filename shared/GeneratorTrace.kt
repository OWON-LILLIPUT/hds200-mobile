package local.openhds.mobile

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlin.math.*

// Normalized shape symbols, not samples from the scope or a time/voltage scale.
private fun trace(shape: String, ratio: Float, w: Float, h: Float, periods: Int): Path {
    val path = Path()
    val span = w / periods
    repeat(periods) { cycle ->
        fun point(x: Float, y: Float) {
            val px = (cycle + x) * span
            val py = (1 - y) * .5f * h
            if (cycle == 0 && x == 0f && path.isEmpty) path.moveTo(px, py) else path.lineTo(px, py)
        }
        when (shape) {
            "SQUare", "PULSe" -> {
                point(0f, 1f)
                point(ratio, 1f)
                point(ratio, -1f)
                point(1f, -1f)
            }
            "RAMP" -> { point(0f, -1f); point(ratio, 1f); point(1f, -1f) }
            "STairD", "STairUp", "STairUD" -> {
                val steps = if (shape == "STairUD") 8 else 5
                repeat(steps) { i ->
                    val level = when (shape) {
                        "STairUp" -> i
                        "STairD" -> 4 - i
                        else -> 4 - abs(4 - i)
                    }
                    point(i.toFloat() / steps, level / 2f - 1f)
                    point((i + 1f) / steps, level / 2f - 1f)
                }
            }
            else -> for (i in 0..160) {
                val t = i / 160.0
                val angle = t * 2 * PI
                val y = when (shape) {
                    "AMPalt" -> sin(angle * 4) * t
                    "ATTalt" -> sin(angle * 4) * (1 - t)
                    "BESSelJ" -> cos(angle * 3) / sqrt(1 + 12 * t)
                    "BESSelY" -> sin(angle * 3 - PI / 2) / sqrt(1 + 12 * t)
                    "SINC" -> if (i == 80) 1.0 else sin((angle - PI) * 5) / ((angle - PI) * 5)
                    else -> sin(angle)
                }
                point(t.toFloat(), y.toFloat())
            }
        }
    }
    return path
}

@Composable
internal fun ShapeIcon(shape: String, tint: Color) {
    Canvas(Modifier.size(30.dp, 20.dp).padding(vertical = 2.dp)) {
        if (shape == "more") {
            for (i in -1..1) drawCircle(tint, 1.7.dp.toPx(), center + Offset(i * 8.dp.toPx(), 0f))
        } else if (shape == "SQUare" || shape == "PULSe") {
            val left = size.width * .2f
            val right = size.width * (if (shape == "SQUare") .8f else .42f)
            val path = Path().apply {
                moveTo(0f, size.height)
                lineTo(left, size.height)
                lineTo(left, 0f)
                lineTo(right, 0f)
                lineTo(right, size.height)
                lineTo(size.width, size.height)
            }
            drawPath(path, tint, style = Stroke(1.8.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        } else {
            val path = trace(shape, .5f, size.width, size.height, 1)
            drawPath(path, tint, style = Stroke(1.8.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }
}

@Composable
internal fun GeneratorTrace(gen: Generator, modifier: Modifier, referenceHz: Double = gen.hz, direct: Boolean = false) {
    val shape = gen.shape
    val label = waves[shape] ?: shape
    @Composable fun follow(value: Float, name: String) = if (direct) rememberUpdatedState(value)
        else animateFloatAsState(value, tween(95), label = name)
    val ratio = animateFloatAsState(((gen.extra ?: 50.0) / 100).toFloat().coerceIn(0f, 1f), tween(100), label = "波形比例")
    val amplitude = follow((gen.amplitude / gen.fullScaleVpp).toFloat().coerceIn(0f, 1f), "幅度")
    val offset = follow((gen.offset / gen.fullScaleVpp).toFloat().coerceIn(-.5f, .5f), "偏置")
    val zoom = follow((gen.hz / referenceHz.coerceAtLeast(.1)).toFloat().coerceIn(.5f, 4f), "频率")
    Box(modifier.background(Color(0xff07090a), RoundedCornerShape(14.dp))
        .semantics { contentDescription = "$label 波形示意" }.padding(12.dp)) {
        Canvas(Modifier.fillMaxSize()) {
            val line = Color(0xff82909a)
            for (x in 0..40) {
                val px = x * size.width / 40
                for (y in 0..12) {
                    val major = x % 4 == 0 && y % 3 == 0
                    drawCircle(line.copy(alpha = if (major) .47f else .19f),
                        (if (major) .9f else .65f).dp.toPx(), Offset(px, y * size.height / 12))
                }
                val tick = (if (x % 4 == 0) 3f else 1.5f).dp.toPx()
                drawLine(line.copy(alpha = .48f), Offset(px, center.y - tick), Offset(px, center.y + tick))
            }
            drawLine(line.copy(alpha = .35f), Offset(0f, center.y), Offset(size.width, center.y), 1.dp.toPx())
        }
        if (shape in waves) Crossfade(shape, Modifier.fillMaxSize(), tween(175), label = "波形预览") { kind ->
            Spacer(Modifier.fillMaxSize().padding(vertical = 4.dp).drawWithCache {
                // Keep a fixed zero line and load-dependent range while adjusting the output.
                val height = size.height * amplitude.value
                val y = (size.height - height) / 2 - size.height * offset.value
                val basic = kind in listOf("SINe", "SQUare", "RAMP", "PULSe")
                val cycles = zoom.value * if (basic) 2 else 1
                val count = ceil(cycles).toInt().let { if (!basic && it % 2 == 0) it + 1 else it }
                val width = size.width * count / cycles
                val path = trace(kind, ratio.value, width, height, count)
                val x = if (basic) 0f else (size.width - width) / 2
                onDrawBehind {
                    clipRect(top = -5.dp.toPx(), bottom = size.height + 5.dp.toPx()) {
                        translate(x, y) {
                            for ((stroke, alpha) in listOf(10f to .035f, 5f to .10f, 2f to 1f)) {
                                drawPath(path, signalGreen, alpha,
                                    style = Stroke(stroke.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
                            }
                        }
                    }
                }
            })
        }
    }
}

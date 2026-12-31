package local.openhds.mobile

import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.isActive
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

// Decoration only. No acquisition, USB state or preview samples enter this drawing.
@Composable
internal fun ChannelArt(modifier: Modifier, height: Dp, scroll: ScrollState) {
    val play = remember { WavePlay() }
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    LaunchedEffect(play) {
        val motion = coroutineContext[MotionDurationScale]
        snapshotFlow { motion?.scaleFactor ?: 1f }.collectLatest { speed ->
            play.animate = speed > 0f
            if (!play.animate) {
                play.echoes.clear()
                return@collectLatest
            }
            var previous = withFrameNanos { it }
            while (isActive) {
                val now = withFrameNanos { it }
                val elapsed = (now - previous).coerceAtMost(100_000_000L)
                play.advance((elapsed / speed).toLong())
                previous = now
            }
        }
    }
    Column(modifier.padding(vertical = 8.dp)) {
        val canvas = Modifier.fillMaxWidth().height(height)
            .playWaves(play, scroll).focusable(interactionSource = interaction)
        Spacer(canvas.drawWithCache {
            val field = WaveField()
            val ribbons = traceColors.mapIndexed { index, color ->
                Ribbon(index, color, size.width, size.height)
            }
            val glow = Stroke(7.dp.toPx())
            val beam = Stroke(1.9.dp.toPx())
            val trail = Stroke(.8.dp.toPx())
            val sweep = Brush.horizontalGradient(
                0f to Color.Transparent, .83f to traceColors[1].copy(alpha = .065f), 1f to Color.Transparent,
                startX = -size.width * .21f, endX = size.width * .04f)
            val scanLine = Brush.verticalGradient(listOf(Color.Transparent, traceColors[1], Color.Transparent))
            val dash = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 5.dp.toPx()))
            onDrawBehind {
                // Read time in the draw pass so controls and layout stay still.
                val t = play.phase
                field.update(play)
                val x = size.width * t
                val visibility = (minOf(t, 1f - t) * 8f).coerceIn(0f, 1f)
                drawGrid(dash)
                translate(left = x) {
                    drawRect(sweep, topLeft = Offset(-size.width * .21f, 0f), alpha = visibility)
                    drawLine(scanLine, Offset.Zero, Offset(0f, size.height), 1.dp.toPx(), alpha = visibility * .55f)
                }
                for (ribbon in ribbons) {
                    with(ribbon) { drawTrace(t, visibility, glow, beam, trail, field, play) }
                }
            }
        })
        Row(Modifier.fillMaxWidth().padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(22.dp, Alignment.CenterHorizontally)) {
            traceColors.forEachIndexed { index, color ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Box(Modifier.size(14.dp, 3.dp).background(color, CircleShape))
                    Text("CH${index + 1}", color = if (focused) signalGreen else muted,
                        fontSize = 12.sp, fontWeight = FontWeight.Medium)
                }
            }
        }
    }
}

private fun DrawScope.drawGrid(dash: PathEffect) {
    val grid = Color(0xff808a93)
    val w = size.width
    val h = size.height
    for (i in 1..39) {
        val x = w * i / 40
        val strength = sin(PI * i / 40).toFloat()
        for (j in -10..10) {
            val alpha = .42f * strength * (1f - kotlin.math.abs(j) / 12f)
            drawCircle(grid.copy(alpha = alpha), .78.dp.toPx(), Offset(x, center.y + j * h / 22))
        }
        val tick = if (i % 5 == 0) 4.dp.toPx() else 1.6.dp.toPx()
        drawLine(grid.copy(alpha = strength * .65f), Offset(x, center.y - tick),
            Offset(x, center.y + tick), 1.dp.toPx())
    }
    drawLine(grid.copy(alpha = .26f), Offset(0f, center.y), Offset(w, center.y), .7.dp.toPx())
    drawLine(grid.copy(alpha = .6f), Offset(center.x, 0f), Offset(center.x, h), 1.dp.toPx(), pathEffect = dash)
    val r = 4.dp.toPx()
    drawPath(Path().apply {
        moveTo(center.x - r, 0f)
        lineTo(center.x + r, 0f)
        lineTo(center.x, r * 1.5f)
        close()
    }, triggerColor)
}

private const val segments = 200
private const val echoNanos = 1_250_000_000L

private data class Echo(val at: Offset, val born: Long) {
    fun age(now: Long) = (now - born).toFloat() / echoNanos
}

private class WavePlay {
    var now by mutableLongStateOf(0L)
    val phase get() = (now % 6_000_000_000L) / 6_000_000_000f
    var animate = true
    var held by mutableStateOf<Offset?>(null)
    val echoes = mutableStateListOf<Echo>()

    fun advance(nanos: Long) {
        now += nanos
        while (echoes.isNotEmpty() && now - echoes.first().born >= echoNanos) echoes.removeAt(0)
    }

    fun pluck(point: Offset = Offset(.5f, .5f)) {
        if (!animate) return
        if (echoes.size == 5) echoes.removeAt(0)
        echoes.add(Echo(point, now))
    }
}

private fun Modifier.playWaves(play: WavePlay, scroll: ScrollState) = this
    .semantics {
        contentDescription = "双通道装饰动画，非实时数据"
        onClick("拨动波形") { play.pluck(); true }
    }
    .onKeyEvent {
        if (it.key != Key.Enter && it.key != Key.Spacebar) return@onKeyEvent false
        if (it.type == KeyEventType.KeyUp) play.pluck()
        true
    }
    .pointerHoverIcon(PointerIcon.Hand)
    .pointerInput(play, scroll) {
        awaitEachGesture {
            val down = awaitFirstDown()
            val start = down.position
            fun normalized(p: Offset) = Offset((p.x / size.width).coerceIn(.035f, .965f),
                (p.y / size.height).coerceIn(.07f, .93f))
            play.held = normalized(start)
            var dragging = false
            try {
                while (true) {
                    val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                    if (change.isConsumed) break
                    if (!change.pressed) {
                        play.pluck(normalized(change.position))
                        change.consume()
                        break
                    }
                    val delta = change.position - start
                    if (!dragging && delta.getDistance() >= viewConfiguration.touchSlop) {
                        if (scroll.maxValue > 0 && abs(delta.y) > abs(delta.x)) break
                        dragging = true
                    }
                    if (dragging) change.consume()
                    play.held = normalized(change.position)
                }
            } finally {
                play.held = null
            }
        }
    }

// Compute the displacement once per frame, shared by both channels and their trails.
private class WaveField {
    private val pull = FloatArray(segments + 1)
    private val wave = FloatArray(segments + 1)
    private var target = .5f
    private var active = false

    fun update(play: WavePlay) {
        val latest = play.echoes.lastOrNull()
        val finger = play.held
        active = finger != null || latest != null
        if (!active) return
        val point = finger ?: latest?.at ?: return
        val strength = if (finger == null && latest != null) (1f - latest.age(play.now) * 4f).coerceAtLeast(0f) else 1f
        target = point.y
        wave.fill(0f)
        for (i in 0..segments) {
            val distance = (i.toFloat() / segments - point.x) / .18f
            pull[i] = strength * window(distance)
        }
        for (echo in play.echoes) {
            val age = echo.age(play.now)
            val amplitude = minOf(age * 12f, 1f) * (1f - age) * .34f
            for (i in 0..segments) {
                val x = i.toFloat() / segments - echo.at.x
                wave[i] += amplitude * (pulse(x - age) + pulse(x + age))
            }
        }
    }

    private fun pulse(distance: Float): Float {
        val u = distance / .15f
        return if (abs(u) < 1f) window(u) * cos(u * PI * 1.65).toFloat() else 0f
    }

    private fun window(x: Float): Float {
        val a = (1f - x * x).coerceAtLeast(0f)
        return a * a * a
    }

    fun bend(i: Int, base: Float, height: Float, direction: Float): Float {
        if (!active) return base
        val delta = (wave[i] * direction).coerceIn(-.62f, .62f)
        // A smooth bounded displacement keeps overlapping pulses inside the plot.
        val y = (base / height - .5f) / .47f
        val displaced = base + .47f * height * delta * (1f - y * y) / (1f + y * delta)
        return displaced + pull[i] * ((target + direction * .014f) * height - displaced)
    }
}

private class Ribbon(val channel: Int, val color: Color, val width: Float, val height: Float) {
    private val direction = if (channel == 0) -1f else 1f
    private val baseline = height * if (channel == 0) .41f else .59f
    private val path = Path()
    private val brush = Brush.horizontalGradient(0f to color.copy(alpha = 0f),
        .15f to color.copy(alpha = .76f), .44f to color, .65f to color,
        .9f to color.copy(alpha = .65f), 1f to color.copy(alpha = 0f))
    private val halo = Brush.radialGradient(listOf(color.copy(alpha = .6f), color.copy(alpha = 0f)),
        center = Offset.Zero, radius = width * .056f)
    private val sine = FloatArray(segments + 1)
    private val cosine = FloatArray(segments + 1)

    init {
        // Cache the spatial components. Only the phase coefficients change per trail.
        for (i in 0..segments) {
            val t = i.toDouble() / segments
            val envelope = sin(PI * t).let { .14 + .86 * it * it }
            val angle = 2 * PI * (t - .5) * (if (channel == 0) 2.55 else 3.1)
            val amplitude = height * envelope * if (channel == 0) -.32 else .32
            sine[i] = (sin(angle) * amplitude).toFloat()
            cosine[i] = (cos(angle) * amplitude).toFloat()
        }
    }

    fun DrawScope.drawTrace(t: Float, visibility: Float, glow: Stroke, beam: Stroke, trail: Stroke,
                            field: WaveField, play: WavePlay) {
        val turn = t * 2 * PI
        val phase = turn + (if (channel == 0) .32 else -.44) * sin(turn)
        for (layer in 13 downTo 0) {
            val skew = layer * .10
            val gain = 1 - layer * .014
            val a = (cos(phase - skew) * gain).toFloat()
            val b = (sin(phase - skew) * gain).toFloat()
            fun y(i: Int) = field.bend(i, baseline + sine[i] * a - cosine[i] * b, height, direction)
            path.reset()
            path.moveTo(0f, y(0))
            for (i in 1..segments) path.lineTo(width * i / segments, y(i))
            if (layer > 0) {
                drawPath(path, brush, alpha = .33f * (1f - layer / 14f), style = trail)
            } else {
                drawPath(path, brush, alpha = .12f, style = glow)
                drawPath(path, brush, style = beam)
                fun light(x: Float, intensity: Float, ring: Boolean = false) {
                    if (x !in 0f..1f) return
                    val position = x * segments
                    val i = position.toInt().coerceIn(0, segments - 1)
                    val alpha = minOf(intensity, x * 20f, (1f - x) * 20f)
                    translate(x * width, y(i) + (y(i + 1) - y(i)) * (position - i)) {
                        drawCircle(halo, width * .056f, Offset.Zero, alpha = alpha)
                        if (ring) drawCircle(color, 5.5.dp.toPx(), Offset.Zero, alpha = alpha * .7f, style = trail)
                        drawCircle(Color.White, 2.6.dp.toPx(), Offset.Zero, alpha = alpha)
                    }
                }
                val recovery = if (play.held != null) 0f else play.echoes.lastOrNull()?.age(play.now) ?: 1f
                light(t, visibility * (.25f + .75f * recovery), ring = true)
                play.held?.let { light(it.x, 1f, ring = true) }
                for (echo in play.echoes) {
                    val age = echo.age(play.now)
                    light(echo.at.x - age, 1f - age)
                    light(echo.at.x + age, 1f - age)
                }
            }
        }
    }
}

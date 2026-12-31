package local.openhds.mobile

import androidx.compose.animation.*
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.zIndex
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import kotlin.math.roundToInt
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

internal val triggerColor = Color(0xffffab40)

@Stable
internal class WheelVisibility {
    var axis by mutableStateOf(ScopeDeviceAxis.TIME)
        private set
    var expanded by mutableStateOf(false)
    var held by mutableStateOf(false)
    var menu by mutableStateOf(false)
    var activity by mutableIntStateOf(0)

    fun toggle() {
        expanded = !expanded
        activity++
    }

    fun toggle(target: ScopeDeviceAxis) {
        expanded = !expanded || axis != target
        axis = target
        activity++
    }
}

@Composable
internal fun WheelSlide(modifier: Modifier, state: WheelVisibility,
                        locked: Boolean, waiting: Boolean, content: @Composable () -> Unit) {
    AnimatedVisibility(state.expanded && !locked, modifier,
        enter = slideInHorizontally(tween(220)) { -it } + fadeIn(tween(160)),
        exit = slideOutHorizontally(tween(220)) { -it } + fadeOut(tween(200))) {
        WheelContent(state, waiting, content)
    }
}

@Composable
internal fun WheelContent(state: WheelVisibility, waiting: Boolean, content: @Composable () -> Unit) {
    LaunchedEffect(state.expanded, state.held, state.menu, state.activity, waiting) {
        if (state.expanded && !state.held && !state.menu && !waiting) {
            delay(3000)
            state.expanded = false
        }
    }
    Box(Modifier.onPreviewKeyEvent { state.activity++; false }.pointerInput(state) {
        try {
            awaitPointerEventScope {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    state.held = event.changes.any { it.pressed }
                    if (event.type == PointerEventType.Scroll) state.activity++
                }
            }
        } finally {
            state.held = false
        }
    }) { content() }
}

internal data class TriggerWindow(val center: Float, val width: Float, val secondsPerCode: Double) {
    val interval: String get() {
        fun time(code: Float) = (if (code > 0f) "+" else "") + scopeValue(code * secondsPerCode, "s")
        return time(center - width / 2) + " … " + time(center + width / 2)
    }
}

// HDS272S V11.1.2 trigger glyphs, one byte per row, most significant bit on the left.
private val risingEdge = intArrayOf(0x0f, 0x08, 0x08, 0x1c, 0x3e, 0x08, 0x08, 0xf8)
private val fallingEdge = intArrayOf(0x78, 0x08, 0x08, 0x3e, 0x1c, 0x08, 0x08, 0x0f)

private fun Screen.triggerReading(trigger: Double?): String {
    val raw = level.replace(" ", "")
    val measured = quantity(raw)
    val value = trigger ?: measured ?: return raw
    val unit = raw.lastOrNull()?.takeIf { it == 'V' || it == 'A' }?.toString()
        ?: channels.firstOrNull { it.name == source }?.unit ?: "V"
    if (unit == "V") return triggerDisplay(value).run { digits + this.unit }
    return scopeValue(value, unit).replace(" ", "")
}

@Composable
internal fun ScopeTriggerReading(frame: Screen, trigger: Double?) {
    val level = frame.triggerReading(trigger)
    val coupling = frame.triggerCoupling.trim().ifEmpty { "—" }
    val source = "${frame.source.trim()}:$coupling"
    val rising = frame.edge.equals("RISe", ignoreCase = true)
    val glyph = if (rising) risingEdge else fallingEdge
    val density = LocalDensity.current
    val iconSize = with(density) { ((14.sp.toPx() / 8).roundToInt() * 8).toDp() }
    val style = scopeReadingStyle.copy(fontSize = 13.sp)
    val measurer = rememberTextMeasurer()
    fun slot(sample: String) = with(density) { measurer.measure(sample, style).size.width.toDp() }
    val sourceWidth = slot("CH1:GND")
    val levelWidth = slot("-888.88mV")
    Row(Modifier.padding(start = 12.dp).semantics(mergeDescendants = true) {},
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(source, Modifier.width(sourceWidth), color = triggerColor, style = style,
            textAlign = TextAlign.End, maxLines = 1)
        Canvas(Modifier.size(iconSize).semantics { contentDescription = if (rising) "上升沿" else "下降沿" }) {
            val pixel = size.width / 8
            glyph.forEachIndexed { y, bits ->
                for (x in 0..7) {
                    if (bits and (0x80 shr x) != 0) {
                        drawRect(triggerColor, Offset(x * pixel, y * pixel), Size(pixel, pixel))
                    }
                }
            }
        }
        Text(level, Modifier.width(levelWidth), color = triggerColor, style = style, maxLines = 1)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun ScopeScales(frame: Screen, view: ScopeInspection, locked: Boolean,
                        busy: Boolean, wheel: WheelVisibility, targets: Map<String, String>, send: (Setting) -> Unit) {
    val style = scopeReadingStyle.copy(fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    // Reserve each slot even when a channel is off or the reading changes units.
    fun slot(sample: String) = with(density) {
        maxOf(48.dp, measurer.measure(sample, style, softWrap = false).size.width.toDp() + 10.dp)
    }
    // Zoomed divisions can have four significant digits and a decimal point.
    val scaleLabels = frame.channels.mapIndexed { index, channel ->
        if (channel.data.isEmpty()) null else view.vertical[index].division(channel.scale, channel.unit)
    }
    val channelWidth = slot("CH1  GND")
    val scaleWidth = scaleLabels.fold(slot("888.8 mV/格")) { width, label ->
        if (label == null) width else maxOf(width, slot(label))
    }
    val gap = 4.dp
    val selectedChannel = view.channel(frame)
    val indicator = if (selectedChannel < 0) Modifier else {
        val centerX by animateDpAsState(
            channelWidth / 2 + (channelWidth + scaleWidth + gap) * selectedChannel,
            tween(220), label = "通道指示位置")
        val color by animateColorAsState(traceColors[selectedChannel], tween(220), label = "通道指示颜色")
        val labelHeight = measurer.measure("CH1  DC", style).size.height
        Modifier.drawBehind {
            val x = if (layoutDirection == LayoutDirection.Ltr) centerX.toPx() else size.width - centerX.toPx()
            val y = minOf(center.y + labelHeight / 2f + 4.dp.toPx(), size.height - 3.dp.toPx())
            val half = channelWidth.toPx() * .22f
            drawLine(color, Offset(x - half, y), Offset(x + half, y), 3.dp.toPx(), StrokeCap.Round)
        }
    }
    Row(indicator, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(gap)) {
        @Composable fun value(text: String, tint: Color, action: String, width: Dp, click: () -> Unit) {
            Box(Modifier.width(width).heightIn(min = 48.dp).scopeAction(!locked, action, click)
                .padding(horizontal = 3.dp, vertical = 5.dp),
                contentAlignment = Alignment.Center) {
                Text(text, color = tint, style = style, softWrap = false, maxLines = 1)
            }
        }
        frame.channels.forEachIndexed { i, ch ->
            val scaleLabel = scaleLabels[i]
            val on = targets.channelTarget(ch)
            val active = selectedChannel == i
            val tint = if (on) traceColors[i] else Color(0xff9299a6)
            val canToggle = !locked && !busy && view.measure == null
            val action = (if (on) "关闭" else "开启") + ch.name
            val toggle = {
                if (wheel.axis.channel != null) wheel.expanded = false
                if (!on) view.selected = i
                send(Setting(":${ch.name}:DISPlay", if (on) "OFF" else "ON"))
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.heightIn(min = 48.dp).width(channelWidth)
                    .semantics {
                        selected = active
                        if (canToggle) customActions = listOf(CustomAccessibilityAction(action) {
                            toggle()
                            true
                        })
                    }
                    .combinedClickable(enabled = !locked && (on || canToggle), role = Role.Button,
                        onClickLabel = "选择${ch.name}",
                        onDoubleClick = if (canToggle) toggle else null,
                        onClick = {
                            if (on) {
                                view.selected = i
                                if (wheel.axis.channel != null) wheel.expanded = false
                            }
                        }), contentAlignment = Alignment.Center) {
                    val coupling = targets[":${ch.name}:COUPling"] ?: ch.coupling
                    Text("${ch.name}  " + if (on) coupling else "关闭",
                        color = tint, style = style, maxLines = 1)
                }
                if (!on || scaleLabel == null) Spacer(Modifier.width(scaleWidth))
                else value(scaleLabel, tint, "切换${ch.name}档位滚轮", scaleWidth) {
                    view.selected = i
                    channelAxis(i)?.let { wheel.toggle(it) }
                }
            }
        }
    }
}

@Composable
internal fun ScopeMarkers(frame: Screen, view: ScopeInspection, device: ScopeAdjustments?) {
    val axes = view.axes(frame, device).second
    val live = view.measure == null
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val height = constraints.maxHeight.toFloat()
        if (height <= 0f) return@BoxWithConstraints
        val density = LocalDensity.current
        val edge = with(density) { 9.dp.toPx() }
        val origins = frame.channels.mapIndexed { i, channel ->
            val axis = axes[i]
            height * (.5f + axis.shift - (channel.offset ?: 0) * axis.zoom / (8 * codesPerDivision))
        }
        frame.channels.forEachIndexed { index, trace ->
            if (trace.data.isEmpty()) return@forEachIndexed
            val axis = channelAxis(index) ?: return@forEachIndexed
            val scale = quantity(trace.scale)?.takeIf { it > 0 } ?: return@forEachIndexed
            val transform = axes[index]
            val origin = origins[index]
            val pixels = height * transform.zoom / axis.visibleCodes
            for (trigger in listOf(false, true)) {
                if (trigger && frame.source != trace.name) continue
                val level = if (!trigger) 0.0 else
                    (if (live) device?.triggerLevel(frame) else null) ?: quantity(frame.level) ?: continue
                val raw = origin - (level * codesPerDivision / scale).toFloat() * pixels
                val y = raw.coerceIn(edge, maxOf(edge, height - edge))
                val hitHeight = edge * 2
                val tint = if (trigger) triggerColor else traceColors[index]
                val label = if (trigger) "触发电平" else "${trace.name} 偏置"
                val top = (y - hitHeight / 2).coerceIn(0f, maxOf(0f, height - hitHeight)).roundToInt()
                val dragging = if (trigger) view.dragging == PlotRegion.TRIGGER
                    else view.dragging == PlotRegion.CHANNEL && view.channel(frame) == index
                val position = if (live && device != null) device.projectedPosition(frame, axis)
                    else ((.5f - origin / height) * axis.visibleCodes).roundToInt()
                val value = if (trigger && trace.unit == "V") triggerDisplay(level).run { "$digits $unit" }
                    else scopeValue(if (trigger) level else position * scale / codesPerDivision, trace.unit)
                if (dragging) {
                    Canvas(Modifier.fillMaxSize()) {
                        drawLine(tint.copy(alpha = .75f), Offset(0f, y), Offset(size.width, y), 1.dp.toPx())
                    }
                    Text("$label  $value", Modifier.align(Alignment.TopCenter).background(plotBackground)
                        .padding(6.dp), color = tint, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                }
                Box(Modifier.align(if (trigger) Alignment.TopEnd else Alignment.TopStart)
                    .zIndex(if (!trigger && view.channel(frame) == index) 1f else 0f)
                    .offset { IntOffset(0, top) }
                    .size(48.dp, with(density) { hitHeight.toDp() }).semantics { contentDescription = label; stateDescription = value }) {
                    // Channel tags are drawn with the traces. Retain their accessibility labels.
                }
                if (trigger) Canvas(Modifier.fillMaxSize()) { drawTriggerTag(raw, frame.edge) }
            }
        }
    }
}

internal fun cameraIcon(canvas: DrawScope, color: Color) = with(canvas) {
    drawRoundRect(color, Offset(2f, 6f), Size(20f, 14f),
        androidx.compose.ui.geometry.CornerRadius(3f), style = Stroke(1.7f))
    drawLine(color, Offset(8f, 3.5f), Offset(16f, 3.5f), 1.8f)
    drawCircle(color, 4f, Offset(12f, 13f), style = Stroke(1.7f))
}

internal fun lockIcon(canvas: DrawScope, color: Color, locked: Boolean) = with(canvas) {
    drawRoundRect(color, Offset(4f, 10f), Size(16f, 12f),
        androidx.compose.ui.geometry.CornerRadius(2f), style = Stroke(1.8f))
    drawArc(color, 180f, if (locked) 180f else 155f, false, Offset(7f, 2f), Size(10f, 12f), style = Stroke(1.8f))
    drawLine(color, Offset(7f, 8f), Offset(7f, 10f), 1.8f)
    if (locked) drawLine(color, Offset(17f, 8f), Offset(17f, 10f), 1.8f)
    drawLine(color, Offset(12f, 14f), Offset(12f, 18f), 2f)
}

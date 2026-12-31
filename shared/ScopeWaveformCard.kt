package local.openhds.mobile

import androidx.compose.foundation.background
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import kotlin.math.roundToInt

@Composable
internal fun ScopeWaveformCard(
    screen: Screen?, expand: (() -> Unit)? = null, syncing: Boolean = false,
    view: ScopeInspection = remember { ScopeInspection() },
    measurements: ScopeMeasurements = remember { ScopeMeasurements(initiallyCollapsed = true) },
    trigger: TriggerMotion? = null, waiting: Boolean = false, pendingLevel: String? = null,
    adjustments: ScopeAdjustments? = null
) {
    val frame = screen?.let(view::displayed)
    val channel = frame?.let(view::channel) ?: -1
    val span = view.measure
    if (screen != null) {
        SideEffect {
            measurements.selectChannel(channel)
            measurements.inspecting = span != null
        }
        DisposableEffect(measurements) {
            onDispose {
                measurements.open = false
                measurements.inspecting = false
            }
        }
    }
    InstrumentDisplay(edgeToEdge = true) {
        if (frame != null && expand != null) {
            Box(Modifier.padding(horizontal = 12.dp)) {
                CardTools(frame, channel, view, measurements, expand)
            }
            Row(Modifier.fillMaxWidth().padding(start = 14.dp, end = 12.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                if (span != null) {
                    Text(frame.rate, Modifier.weight(1f), color = muted, fontSize = 13.sp)
                    StatusBadge("定格测量", accent)
                } else {
                    PlotPositions(frame, view, adjustments, channel, trigger?.actual)
                }
            }
        } else Text("波形", Modifier.padding(start = 14.dp).heightIn(min = 60.dp), color = ink, fontSize = 19.sp)
        Box(Modifier.fillMaxWidth().padding(horizontal = 1.dp).aspectRatio(1.5f)
            .background(plotBackground), contentAlignment = Alignment.Center) {
            if (screen == null || frame == null || channel < 0) {
                Text(if (screen == null) "正在读取波形" else "通道已关闭",
                    Modifier.padding(12.dp), color = muted, fontSize = 14.sp)
            } else {
                ScopePlot(screen, view, adjustments, "复位视图", view::reset, waiting || syncing,
                    card = true, preview = measurements.preview, trigger = trigger)
                if (span == null && trigger != null) {
                    TriggerGuide(frame, view, trigger, pendingLevel, adjustments)
                }
            }
            if (frame != null && span == null) {
                ChannelReadings(frame, view, Modifier.align(Alignment.BottomCenter))
                if (channel >= 0) {
                    ScopeMeasurementTray(frame, measurements, channel, false, Modifier)
                }
            }
        }
        if (frame != null) {
            if (span != null) ScopeCursorReadings(frame.channels.getOrNull(channel), span)
            if (measurements.open) {
                Dialog(onDismissRequest = { measurements.open = false }) {
                    BoxWithConstraints(Modifier.widthIn(max = 420.dp).fillMaxWidth()) {
                        val limit = maxHeight * .84f
                        val short = limit < (190 + 45 * LocalDensity.current.fontScale).dp
                        Surface(Modifier.heightIn(max = limit), border = BorderStroke(1.dp, panelLine),
                            color = measurementSurface, shape = panelShape) {
                            MeasurementPanel(frame, measurements, Modifier, compact = true, short = short)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CardTools(frame: Screen, channel: Int, view: ScopeInspection, measurements: ScopeMeasurements,
                      expand: () -> Unit) {
    val span = view.measure
    val timebase = view.time.division(frame.timebase, "s")
    @Composable fun RowScope.tools() {
        TextButton(onClick = {
            if (span != null) view.measure = null
            else {
                measurements.channel = channel
                measurements.open = true
            }
        }, enabled = channel >= 0, modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp),
            contentPadding = PaddingValues(horizontal = 6.dp)) {
            Text(if (span == null) "测量" else "返回", fontSize = 14.sp)
        }
        Box(Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp).scopeAction(true, "全屏查看波形", expand),
            contentAlignment = Alignment.Center) {
            Text("全屏", Modifier.background(accent.copy(alpha = .13f), RoundedCornerShape(12.dp))
                .padding(horizontal = 9.dp, vertical = 4.dp), color = accent, fontSize = 14.sp)
        }
    }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val font = LocalDensity.current.fontScale
        val stack = maxWidth < (48 + 160 * font).dp
        Column {
            if (stack) Text(timebase, color = ink, fontWeight = FontWeight.SemiBold, fontSize = 18.sp)
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween) {
                if (!stack) Text(timebase, Modifier.weight(1f), style = scopeReadingStyle,
                    color = ink, fontWeight = FontWeight.SemiBold, fontSize = 17.sp)
                tools()
            }
        }
    }
}

@Composable
private fun ChannelReadings(frame: Screen, view: ScopeInspection, modifier: Modifier) {
    val measurer = rememberTextMeasurer()
    BoxWithConstraints(modifier.fillMaxWidth().padding(start = 46.dp, end = 9.dp)) {
        val width = maxWidth.value / LocalDensity.current.fontScale
        val size = if (width < 370) 12.sp else 13.sp
        // Fixed slots keep changing frequencies and ranges from shifting adjacent readings.
        @Composable fun RowScope.Value(value: String, weight: Float, color: Color, bold: Boolean = false) {
            BoxWithConstraints(Modifier.weight(weight), contentAlignment = Alignment.CenterStart) {
                val style = scopeReadingStyle.copy(fontSize = size,
                    fontWeight = if (bold) FontWeight.Bold else FontWeight.Medium,
                    shadow = Shadow(Color.Black, blurRadius = 4f))
                val measured = measurer.measure(value, style, softWrap = false).size.width
                val scale = minOf(1f, constraints.maxWidth.toFloat() / (measured + 1))
                Text(value, style = style, color = color, fontSize = size * scale, maxLines = 1, softWrap = false)
            }
        }
        @Composable fun Reading(index: Int, slot: Modifier) {
            val trace = frame.channels[index]
            val enabled = trace.data.isNotEmpty()
            val frequency = trace.frequency.takeIf { enabled && it.isFinite() && it > 0 }
            Row(slot.heightIn(min = 22.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                Value(trace.name, 27f, if (enabled) traceColors[index] else muted, true)
                Value(if (enabled) view.vertical[index].division(trace.scale, trace.unit) else "已关闭", 72f, ink, true)
                Value(frequency?.let { scopeValue(it, "Hz") } ?: "", 59f, muted)
            }
        }
        if (width < 300) Column {
            frame.channels.indices.forEach { Reading(it, Modifier.fillMaxWidth()) }
        } else Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            frame.channels.indices.forEach { Reading(it, Modifier.weight(1f)) }
        }
    }
}

@Composable
private fun PlotPositions(frame: Screen, view: ScopeInspection, device: ScopeAdjustments?,
                          channel: Int, level: Double?) {
    val (time, vertical) = view.axes(frame, device)
    val feedback = when (view.dragging) {
        PlotRegion.TIME -> {
            val seconds = frame.horizontalOffset?.let { time.positionCodes(it, scopeColumns).roundToInt() }
                ?.let { quantity(frame.timebase)?.times(it)?.div(codesPerDivision) }
            "T " + scopeValue(seconds, "s") to ink
        }
        PlotRegion.CHANNEL -> frame.channels.getOrNull(channel)?.let { trace ->
            val position = trace.offset?.let { vertical[channel].positionCodes(it, 8 * codesPerDivision).roundToInt() }
                ?.let { quantity(trace.scale)?.times(it)?.div(codesPerDivision) }
            trace.name + " " + scopeValue(position, trace.unit) to traceColors[channel]
        }
        else -> null
    }
    BoxWithConstraints(Modifier.fillMaxWidth().heightIn(min = 26.dp)) {
        val compact = maxWidth.value / LocalDensity.current.fontScale < 320
        val rate = if (time.zoom != 1f || vertical.any { it.zoom != 1f }) "视图缩放" else frame.rate
        Row(Modifier.fillMaxWidth().align(Alignment.Center), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val active = feedback.takeIf { compact }
            Text(active?.first ?: rate, Modifier.weight(1f), color = active?.second ?: muted,
                fontSize = 12.sp, style = scopeReadingStyle)
            Text("触发 " + scopeValue(level, "V"), color = triggerColor, fontSize = 12.sp, style = scopeReadingStyle)
        }
        if (!compact && feedback != null) {
            Text(feedback.first, Modifier.align(Alignment.Center), color = feedback.second,
                fontSize = 12.sp, style = scopeReadingStyle)
        }
    }
}

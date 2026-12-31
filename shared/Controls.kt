package local.openhds.mobile

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val choiceIndicatorWidth = 12.dp
private val choiceIndicatorSpacing = 7.dp
internal val scopeControlInset = 8.dp
internal val scopeValueInset = scopeControlInset + choiceIndicatorWidth + choiceIndicatorSpacing

@Composable
fun ChoiceIndicator() {
    val color = LocalContentColor.current.copy(alpha = LocalContentAlpha.current)
    Canvas(Modifier.padding(start = choiceIndicatorSpacing).size(choiceIndicatorWidth, 16.dp)) {
        for (sign in listOf(-1, 1)) {
            val tip = center + Offset(0f, sign * 6.dp.toPx())
            val dy = -sign * 3.5.dp.toPx()
            for (side in listOf(-1, 1)) {
                drawLine(color, tip, tip + Offset(side * 3.5.dp.toPx(), dy), 1.6.dp.toPx(), StrokeCap.Round)
            }
        }
    }
}

private val scopeChoiceHeight @Composable get() = maxOf(48.dp, (22 * LocalDensity.current.fontScale + 18).dp)

@Composable
internal fun Modifier.scopeChoiceThumb() = height(scopeChoiceHeight - 14.dp)
    .shadow(2.dp, CircleShape).background(selectionFill, CircleShape)

@Composable
internal fun ScopeChoiceRow(title: String, ruler: Boolean = false, control: @Composable () -> Unit) {
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer()
    val titleWidth = with(density) { measurer.measure(title, MaterialTheme.typography.body1).size.width.toDp() }
    BoxWithConstraints(Modifier.fillMaxWidth().heightIn(min = 50.dp).padding(end = scopeControlInset)) {
        val preferred = maxOf(198.dp, (96 + 80 * density.fontScale).dp)
        val minimum = (96 + 80 * density.fontScale).dp
        val width = (maxWidth - titleWidth - 8.dp).takeIf { it >= minimum }
            ?.coerceAtMost(preferred) ?: preferred.coerceAtMost(maxWidth)
        @Composable fun Control() {
            val height = scopeChoiceHeight
            Box(Modifier.width(width).height(if (ruler) height + 12.dp else height),
                contentAlignment = if (ruler) Alignment.TopCenter else Alignment.Center) {
                // The painted capsule is inset from the full touch target.
                Box(Modifier.fillMaxWidth().height(height).padding(vertical = 3.dp)
                    .background(if (ruler) Color(0xff090a0c) else segmentTrackColor, CircleShape)
                    .border(1.dp, panelLine, CircleShape))
                control()
            }
        }
        if (titleWidth + width + 8.dp <= maxWidth) {
            Row(Modifier.fillMaxWidth().heightIn(min = 50.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween) {
                Text(title)
                Control()
            }
        } else {
            Column(Modifier.fillMaxWidth().padding(vertical = 6.dp), horizontalAlignment = Alignment.End) {
                Text(title, Modifier.align(Alignment.Start))
                Control()
            }
        }
    }
}

@Composable
private fun RangeDivider() {
    Divider(Modifier.padding(vertical = 3.dp), color = panelLine, thickness = .5.dp)
}

@Composable
private fun RangeRow(title: String, label: String, raw: String, unit: String, choices: List<String>,
                     waiting: Boolean, select: (String) -> Unit) {
    val wheel = remember { WheelVisibility() }
    val valid = if (unit == "X") raw in choices else quantity(raw) != null
    RangeDivider()
    ScopeChoiceRow(title, ruler = true) {
        if (valid) key(choices) {
            WheelContent(wheel, waiting) {
                ScopeWheel(label, raw, unit, choices, accent, true, waiting,
                    wheel::toggle, rowWheel = wheel, select = select)
            }
        } else Text(raw, color = muted)
    }
    RangeDivider()
}

internal enum class ScopeSection(val label: String) {
    CAPTURE("采集"), CHANNELS("通道"), TRIGGER("触发")
}

// Keep the plot and section selector outside the settings scroll range.
// On short windows the plot can scroll independently to keep all tools reachable.
@Composable
private fun ScopeLayout(section: MutableState<ScopeSection>, display: @Composable () -> Unit,
                        settings: @Composable ColumnScope.() -> Unit) {
    val gap = 5.dp
    @Composable fun Controls(modifier: Modifier) {
        ScopeSettingsPanel(modifier) {
            SectionTabs(ScopeSection.entries, section.value, true, ScopeSection::label) { section.value = it }
            key(section.value) {
                val fade = remember { androidx.compose.animation.core.Animatable(.65f) }
                LaunchedEffect(Unit) { fade.animateTo(1f, tween(135)) }
                val scroll = rememberScrollState()
                Column(Modifier.weight(1f).fillMaxWidth().graphicsLayer { alpha = fade.value }
                    .drawWithContent {
                        drawContent()
                        val range = scroll.maxValue
                        if (range > 0 && size.height > 0f) {
                            val thumb = (size.height * size.height / (size.height + range))
                                .coerceIn(minOf(22.dp.toPx(), size.height), size.height)
                            val top = (size.height - thumb) * scroll.value / range
                            val x = size.width + 6.dp.toPx()
                            drawLine(Color.White.copy(alpha = .32f), Offset(x, top), Offset(x, top + thumb),
                                3.dp.toPx(), StrokeCap.Round)
                        }
                    }
                    .verticalScroll(scroll).padding(bottom = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp), content = settings)
            }
        }
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val plotScroll = rememberScrollState()
        if (maxWidth >= 720.dp) {
            Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Column(Modifier.weight(1.15f).verticalScroll(plotScroll)) { display() }
                Controls(Modifier.weight(1f).fillMaxHeight())
            }
        } else {
            // Reserve space independently of the selected group's measured height.
            val plotLimit = maxOf(maxHeight * .45f, maxHeight - 212.dp)
            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(gap)) {
                Column(Modifier.fillMaxWidth().heightIn(max = plotLimit).verticalScroll(plotScroll)) { display() }
                Controls(Modifier.weight(1f).fillMaxWidth())
            }
        }
    }
}

@Composable
private fun ChannelHeader(channels: List<Trace>, index: Int, enabled: Boolean, preview: Boolean, probe: String,
                          choose: (Int) -> Unit, changeProbe: (String) -> Unit, toggle: (Boolean) -> Unit) {
    val channel = channels[index]
    val font = LocalDensity.current.fontScale
    @Composable fun Probe(compact: Boolean = false) {
        ProbePicker(probe, traceColors[index], compact, changeProbe)
    }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val showProbe = enabled && !preview
        val compact = maxWidth < (96 + 206 * font).dp
        val inline = maxWidth >= (96 + 162 * font).dp
        val selectorWidth = minOf((if (compact) 102 else 118).dp * font, (maxWidth - 78.dp).coerceAtLeast(0.dp))
        Column {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween) {
                Row(Modifier.width(selectorWidth).height(IntrinsicSize.Max).selectableGroup()) {
                    channels.forEachIndexed { i, trace ->
                        ScopeTabLabel(trace.name, i == index, channelColor = traceColors[i]) { choose(i) }
                    }
                }
                if (showProbe && inline) key(index) { Probe(compact) }
                InstrumentSwitch("${channel.name} 显示", enabled, change = toggle)
            }
            if (showProbe && !inline) key(index) {
                Spacer(Modifier.height(6.dp))
                Box(Modifier.align(Alignment.End)) { Probe() }
            }
        }
    }
}

@Composable
internal fun rememberScopeView(measurements: ScopeMeasurements, session: Any? = null) =
    remember(session) { ScopeInspection().apply { selected = measurements.activeChannel.coerceAtLeast(0) } }

internal fun ScopeInspection.setAcquisition(running: Boolean, send: (Setting) -> Unit) {
    measure = null
    send(Setting(":RUNNing", if (running) "RUN" else "STOP"))
}

@Composable
internal fun ScopeView(screen: Screen, applySetting: (Setting) -> Unit, view: ScopeInspection, preview: Boolean = false, waiting: Boolean = false,
              measurements: ScopeMeasurements, section: MutableState<ScopeSection>,
              liveFrame: () -> Screen = { screen }, targets: Map<String, String> = emptyMap(),
              adjustments: ScopeAdjustments? = null, expand: () -> Unit) {
    val running = targets.runTarget(screen)
    fun send(setting: Setting) {
        // Leave a frozen cursor frame before presenting a new capture or device range.
        view.measure = null
        when (setting.path) {
            scopeAutoSet.path -> view.reset()
            ScopeDeviceAxis.TIME.scalePath -> view.time = ScopeAxis()
            ScopeDeviceAxis.CH1.scalePath -> view.vertical[0] = ScopeAxis()
            ScopeDeviceAxis.CH2.scalePath -> view.vertical[1] = ScopeAxis()
        }
        applySetting(setting)
    }
    val trigger = rememberPlotTrigger(screen, view, adjustments, preview, ::send)
    ScopeLayout(section, display = {
        ScopeWaveformCard(liveFrame(), expand, targets.isNotEmpty(), view, measurements,
            trigger, waiting, targets[triggerLevelPath], adjustments)
    }) {
        when (section.value) {
            ScopeSection.CAPTURE -> {
                Column(Modifier.fillMaxWidth()) {
                    KeyValue("采集") {
                        TextButton(onClick = { send(scopeAutoSet) }, enabled = !waiting && scopeAutoSet.path !in targets,
                            modifier = Modifier.heightIn(min = 48.dp)
                                .semantics { contentDescription = if (preview) "恢复默认波形" else "AUTO 自动设置示波器" }) {
                            Text(if (preview) "重置" else "AUTO", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                        }
                        Spacer(Modifier.width(8.dp))
                        TextButton(onClick = { view.setAcquisition(!running, applySetting) },
                            enabled = !waiting, modifier = Modifier.heightIn(min = 48.dp)) {
                            Text(if (running) "暂停" else "运行", Modifier.background(if (waiting) segmentTrackColor else signalGreen,
                                CircleShape).padding(horizontal = 18.dp, vertical = 7.dp), color = if (waiting) muted else MaterialTheme.colors.onPrimary, fontWeight = FontWeight.SemiBold)
                        }
                    }
                    RangeRow("时基 / 格", "时基", targets[":HORizontal:SCALe"] ?: screen.timebase, "s", timebases, waiting) {
                        send(Setting(":HORizontal:SCALe", it))
                    }
                }
            }
            ScopeSection.CHANNELS -> {
                // Follow the active trace on entry, but allow selecting an off channel to re-enable it.
                LaunchedEffect(Unit) {
                    view.channel(screen).takeIf { it >= 0 }?.let { view.selected = it }
                }
                val index = view.selected
                val trace = screen.channels.getOrNull(index) ?: return@ScopeLayout
                val ch = trace.copy(
                    scale = targets[":${trace.name}:SCALe"] ?: trace.scale,
                    probe = targets[":${trace.name}:PROBe"] ?: trace.probe,
                    coupling = targets[":${trace.name}:COUPling"] ?: trace.coupling)
                val on = targets.channelTarget(ch)
                fun setChannel(parameter: String, value: String) {
                    if (on) send(Setting(":${ch.name}:$parameter", value))
                }
                Column(Modifier.fillMaxWidth()) {
                    ChannelHeader(screen.channels, index, on, preview, ch.probe,
                        choose = { view.selected = it },
                        changeProbe = { setChannel("PROBe", it) },
                        toggle = { send(Setting(":${ch.name}:DISPlay", if (it) "ON" else "OFF")) })
                    // Dispose old gestures and open menus before editing a different input.
                    key(ch.name) {
                        AnimatedVisibility(
                            visible = on,
                            enter = expandVertically(tween(195), expandFrom = Alignment.Top) + fadeIn(tween(135)),
                            exit = shrinkVertically(tween(165), shrinkTowards = Alignment.Top) + fadeOut(tween(110))
                        ) {
                            Column {
                                RangeRow("垂直档位", "${ch.name} 垂直档位", ch.scale, ch.unit, ch.scaleChoices(), waiting) {
                                    setChannel("SCALe", it)
                                }
                                ScopeSegmentedChoice("耦合", ch.coupling, listOf("AC", "DC", "GND"),
                                    groupLabel = "${ch.name} 耦合") {
                                    setChannel("COUPling", it)
                                }
                            }
                        }
                    }
                }
            }
            ScopeSection.TRIGGER -> TriggerPanel(screen, targets, preview, waiting, trigger, ::send)
        }
    }
}

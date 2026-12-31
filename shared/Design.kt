package local.openhds.mobile

import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.graphics.*
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

internal val signalGreen = Color(0xffbbf36e)
val accent: Color @Composable get() = MaterialTheme.colors.primary
val muted: Color @Composable get() = MaterialTheme.colors.secondary
val ink: Color @Composable get() = MaterialTheme.colors.onSurface
internal val selectionFill: Color @Composable get() =
    if (MaterialTheme.colors.isLight) MaterialTheme.colors.surface else Color(0xff373a40)
internal val segmentTrackColor: Color @Composable get() = ink.copy(alpha = .065f)
internal val segmentTrackShape = RoundedCornerShape(13.dp)
internal val segmentSelectionShape = RoundedCornerShape(10.dp)
val panelShape = RoundedCornerShape(18.dp)
internal val scopeOptionFill = Color(0xff272727)
internal val scopeStepFill = Color(0xff343434)

@Composable
internal fun ScopeSettingsPanel(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(modifier.fillMaxWidth().background(Color(0xff191919), RoundedCornerShape(26.dp))
        .padding(horizontal = 15.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp), content = content)
}

@Composable
fun InstrumentTheme(content: @Composable () -> Unit) {
    val colors = darkColors(
        primary = Color(0xffe6ecf3), secondary = Color(0xffb4b7bb), background = Color.Black,
        surface = Color(0xff151619), onSurface = Color(0xfff6f7f8), onPrimary = Color(0xff101609)
    )
    MaterialTheme(colors, typography = Typography(
        body1 = androidx.compose.ui.text.TextStyle(fontSize = 16.sp),
        button = androidx.compose.ui.text.TextStyle(fontSize = 15.sp, fontWeight = FontWeight.Medium)
    ), shapes = Shapes(small = RoundedCornerShape(14.dp), medium = panelShape)) {
        CompositionLocalProvider(LocalContentColor provides ink, content = content)
    }
}

internal const val appDisplayName = "hds200-mobile"

@Composable
internal fun Header(page: Page, connected: Boolean, exitPreview: (() -> Unit)?, running: Boolean?,
                    syncing: Boolean, onResumeScope: (() -> Unit)?, more: () -> Unit) {
    val status = if (syncing) "同步中" else when (running) {
        true -> "运行中"
        false -> "已暂停"
        null -> if (connected) "已连接" else "未连接"
    }
    val resume = onResumeScope?.takeIf { page == Page.OSC && running == false && !syncing }
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val focused by source.collectIsFocusedAsState()
    val hovered by source.collectIsHoveredAsState()
    val tint = if (syncing) Color(0xff91ceff) else when (running) {
        true -> Color(0xff78e6ba)
        false -> if (resume != null && (pressed || focused || hovered)) Color(0xffffdfad) else Color(0xffffc274)
        null -> if (connected) Color(0xff78e6ba) else muted
    }
    val scale = LocalDensity.current.fontScale
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val available = maxWidth.value / scale
        val stacked = exitPreview != null && available < 315
        @Composable fun Brand(modifier: Modifier) {
            Row(modifier.padding(start = 5.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(if (page == Page.OSC) "OWON" else page.label, color = ink,
                    fontSize = 20.sp, fontWeight = if (page == Page.OSC) FontWeight.Bold else FontWeight.SemiBold)
                if (exitPreview != null && !stacked) Text("模拟", color = muted, fontSize = 13.sp)
            }
        }
        @Composable fun Usb() {
            if (exitPreview != null) TextButton(onClick = exitPreview, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(if (!stacked && available < 345) "转 USB" else "切换到 USB")
            }
        }
        Column {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Brand(Modifier.weight(1f))
                if (!stacked) Usb()
                // Reserve the same slot for every status, including while reconnecting.
                Row(Modifier.width((40 + 42 * scale).dp)
                    .then(if (resume == null) Modifier else Modifier.clickable(source, indication = null,
                        role = Role.Button, onClickLabel = "恢复采集", onClick = resume))
                    .heightIn(min = 48.dp).wrapContentHeight().height((12 + 16 * scale).dp)
                    .background(tint.copy(alpha = .14f), CircleShape)
                    .border(1.dp, tint.copy(alpha = if (resume != null && focused) .8f else .17f), CircleShape),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally)) {
                    Box(Modifier.size(6.dp).background(tint, CircleShape))
                    Text(status, Modifier.semantics { if (syncing) contentDescription = "设置同步中" },
                        color = tint, fontSize = 13.sp, maxLines = 1, fontWeight = FontWeight.SemiBold)
                }
                DeviceIcon("设备信息", more, dots = true)
            }
            if (stacked) Row(Modifier.fillMaxWidth().padding(start = 5.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                Text("模拟数据", color = muted, fontSize = 13.sp)
                Usb()
            }
        }
    }
}

// Keep pointer feedback on the label, independent of its larger touch target.
@Composable
internal fun RowScope.ScopeTabLabel(text: String, active: Boolean, enabled: Boolean = true,
                                    channelColor: Color? = null, select: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val hovered by source.collectIsHoveredAsState()
    val pressed by source.collectIsPressedAsState()
    val focused by source.collectIsFocusedAsState()
    var pointerFocus by remember { mutableStateOf(false) }
    val sectionFocus = if (channelColor != null) Modifier else Modifier
        .pointerInput(Unit) {
            awaitPointerEventScope {
                while (true) {
                    if (awaitPointerEvent(PointerEventPass.Initial).type == PointerEventType.Press) {
                        pointerFocus = true
                    }
                }
            }
        }
        .onFocusChanged { if (!it.isFocused) pointerFocus = false }
        .onPreviewKeyEvent { pointerFocus = false; false }
    val tint = channelColor ?: ink
    val label = when {
        active || (enabled && (hovered || focused || pressed)) -> tint
        else -> muted
    }
    Box(Modifier.weight(1f).fillMaxHeight().heightIn(min = 48.dp)
        .then(sectionFocus)
        .selectable(active, interactionSource = source, indication = null,
            enabled = enabled, role = Role.Tab, onClick = select),
        contentAlignment = Alignment.Center) {
        val shape = segmentSelectionShape
        Text(text, Modifier.graphicsLayer {
            scaleX = if (pressed) .94f else 1f
            scaleY = scaleX
        }.background(if (active && channelColor != null) tint.copy(alpha = .14f) else Color.Transparent, shape)
            .then(if (focused && channelColor != null) Modifier.border(1.dp, tint, shape) else Modifier)
            .padding(horizontal = 8.dp, vertical = 6.dp),
            color = label, fontSize = if (channelColor == null) 15.sp else 14.sp,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium)
        if (channelColor == null && focused && !pointerFocus) {
            Spacer(Modifier.align(Alignment.BottomCenter).padding(bottom = 7.dp)
                .size(18.dp, 2.dp).background(signalGreen, CircleShape))
        }
    }
}

@Composable
internal fun <T> SectionTabs(tabs: List<T>, selected: T, enabled: Boolean, label: (T) -> String, select: (T) -> Unit) {
    val position by animateFloatAsState(tabs.indexOf(selected).toFloat(), spring(.84f, 520f), label = "选项位置")
    val direction = if (LocalLayoutDirection.current == LayoutDirection.Ltr) 1 else -1
    Box(Modifier.fillMaxWidth().background(scopeOptionFill, CircleShape)) {
        Box(Modifier.matchParentSize()) {
            Box(Modifier.fillMaxHeight().fillMaxWidth(1f / tabs.size)
                .graphicsLayer { translationX = direction * size.width * position }
                .padding(4.dp).background(Color(0xff505050), CircleShape))
        }
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Max).selectableGroup()) {
            for (tab in tabs) {
                ScopeTabLabel(label(tab), tab == selected, enabled) { select(tab) }
            }
        }
    }
}

private val switchSlide = spring<Float>(dampingRatio = .84f, stiffness = 780f)

@Composable
fun InstrumentSwitch(label: String, checked: Boolean, enabled: Boolean = true, change: (Boolean) -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val target = if (checked) 1f else 0f
    val position by animateFloatAsState(target, switchSlide, label = "$label 滑块")
    val spread by animateFloatAsState(target, tween(155), label = "$label 填充")
    val light = MaterialTheme.colors.isLight
    val off = if (light) Color(0xff686d78) else Color(0xff555862)
    val on = if (light) Color(0xff21834b) else Color(0xff538016)
    val direction = if (LocalLayoutDirection.current == LayoutDirection.Ltr) 1 else -1
    Box(Modifier.size(72.dp, 48.dp).semantics { contentDescription = label }
        .toggleable(checked, interactionSource = interaction, indication = null, enabled = enabled,
            role = Role.Switch, onValueChange = change),
        contentAlignment = Alignment.CenterEnd) {
        Box(Modifier.size(66.dp, 30.dp).clip(CircleShape).background(off)
            .indication(interaction, LocalIndication.current),
            contentAlignment = Alignment.Center) {
            Canvas(Modifier.matchParentSize()) {
                val travel = (size.width - size.height) * direction
                val origin = center.copy(x = center.x + travel * (position - .5f))
                drawCircle(on, size.width * spread, origin)
                drawRect(Brush.verticalGradient(listOf(Color.Black.copy(alpha = .18f), Color.Transparent),
                    endY = 5.dp.toPx()))
                drawCircle(Color.White.copy(alpha = .78f), 1.5.dp.toPx(),
                    center.copy(x = center.x + travel * (.5f - position)))
            }
            Canvas(Modifier.size(24.dp).graphicsLayer {
                translationX = 36.dp.toPx() * direction * (position - .5f)
            }.shadow(2.dp, CircleShape).background(Color.White)) {
                drawCircle(lerp(off, on, spread), 4.dp.toPx())
            }
        }
    }
}

@Composable
fun InstrumentLayout(display: @Composable () -> Unit, controls: @Composable ColumnScope.() -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val spacing = Arrangement.spacedBy(14.dp)
        if (maxWidth >= 720.dp) {
            Row(horizontalArrangement = spacing) {
                Column(Modifier.weight(1.15f).verticalScroll(rememberScrollState())) { display() }
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), spacing, content = controls)
            }
        } else {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), spacing) {
                display()
                controls()
                Spacer(Modifier.height(4.dp))
            }
        }
    }
}

internal val panelLine: Color @Composable get() = ink.copy(alpha = .085f)

@Composable
internal fun StatusBadge(text: String, color: Color, modifier: Modifier = Modifier) {
    Row(modifier.background(color.copy(alpha = .11f), RoundedCornerShape(12.dp))
        .padding(horizontal = 9.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(Modifier.size(7.dp).background(color, CircleShape))
        Text(text, color = color, fontSize = 13.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
internal fun InstrumentDisplay(edgeToEdge: Boolean = false, content: @Composable ColumnScope.() -> Unit) {
    InstrumentTheme {
        Column(Modifier.fillMaxWidth().clip(panelShape)
            .background(Brush.linearGradient(listOf(Color(0xff22252a), scopePanelBackground, Color(0xff0e0f11))))
            .border(1.dp, Brush.verticalGradient(listOf(Color(0xff414349), Color(0xff1c1e21))), panelShape)
            .padding(horizontal = if (edgeToEdge) 0.dp else 14.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp), content = content)
    }
}

@Composable
fun Group(shape: Shape = panelShape, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().shadow(1.dp, shape).background(MaterialTheme.colors.surface)
        .border(1.dp, panelLine, shape)
        .padding(horizontal = 16.dp, vertical = 6.dp), content = content)
}

@Composable
fun Heading(text: String) {
    Text(text, Modifier.padding(start = 4.dp), fontWeight = FontWeight.SemiBold, fontSize = 17.sp)
}

@Composable
fun KeyValue(label: String, labelWeight: FontWeight = FontWeight.Normal, control: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 50.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), fontSize = 16.sp, fontWeight = labelWeight)
        control()
    }
}

@Composable
fun Hairline() = Divider(color = ink.copy(alpha = .13f), thickness = .5.dp)

@Composable
private fun Placeholder(width: Int, height: Int = 14) {
    Box(Modifier.width(width.dp).height(height.dp).background(ink.copy(alpha = .09f), RoundedCornerShape(8.dp)))
}

@Composable
fun InstrumentSkeleton(page: Page) {
    InstrumentLayout(display = {
        when (page) {
            Page.OSC -> ScopeWaveformCard(null)
            Page.DMM -> InstrumentDisplay {
                KeyValue("测量值") { Placeholder(40) }
                Box(Modifier.fillMaxWidth().height(70.dp), contentAlignment = Alignment.Center) {
                    Placeholder(166, 42)
                }
                Trend(emptyList())
                KeyValue("量程") { Placeholder(108, 30) }
            }
            Page.AG -> InstrumentDisplay {
                KeyValue("信号输出") { Placeholder(50, 30) }
                Hairline()
                Box(Modifier.height(75.dp), contentAlignment = Alignment.CenterStart) { Placeholder(130, 36) }
                Placeholder(184, 18)
                Spacer(Modifier.height(88.dp))
            }
        }
    }) {
        when (page) {
            Page.DMM -> {
                Row(Modifier.fillMaxWidth().height(76.dp).background(MaterialTheme.colors.surface, panelShape),
                    horizontalArrangement = Arrangement.SpaceAround, verticalAlignment = Alignment.CenterVertically) {
                    repeat(4) { Placeholder(40, 30) }
                }
                Group { KeyValue("自动捕获") { Placeholder(40, 22) } }
            }
            Page.OSC -> {
                ScopeSettingsPanel {
                    SectionTabs(ScopeSection.entries, ScopeSection.CAPTURE, false, ScopeSection::label) {}
                    KeyValue("采集") {
                        Placeholder(48)
                        Spacer(Modifier.width(24.dp))
                        Placeholder(48)
                    }
                    KeyValue("时基 / 格") { Placeholder(72) }
                }
            }
            Page.AG -> {
                Group {
                    KeyValue("波形") { Placeholder(60) }
                    KeyValue("负载") { Placeholder(52) }
                }
                Heading("信号参数")
                Group {
                    for (label in listOf("频率 (Hz)", "幅度 (Vpp)", "偏置 (V)")) {
                        Row(Modifier.fillMaxWidth().height(68.dp), horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically) {
                            Text(label, color = muted)
                            Placeholder(90, 24)
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun MeterFooter(status: String, rawMode: Boolean, selectRaw: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 54.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f)) { StatusBadge(status, accent) }
        val position by animateFloatAsState(
            targetValue = if (rawMode) 1f else 0f,
            animationSpec = spring(dampingRatio = .74f, stiffness = 520f),
            visibilityThreshold = .001f, label = "Meter mode"
        )
        Box(Modifier.clip(segmentTrackShape).background(segmentTrackColor)) {
            val direction = if (LocalLayoutDirection.current == LayoutDirection.Ltr) 1 else -1
            Box(Modifier.matchParentSize()) {
                Box(Modifier.fillMaxHeight().fillMaxWidth(.5f).graphicsLayer {
                    translationX = direction * size.width * position
                    val progress = position.coerceIn(0f, 1f)
                    val stretch = 4f * progress * (1f - progress)
                    scaleX = 1f + .14f * stretch
                    scaleY = 1f - .04f * stretch
                }.padding(4.dp).shadow(1.dp, segmentSelectionShape)
                    .background(selectionFill))
            }
            Row(Modifier.selectableGroup().width(IntrinsicSize.Max)) {
                for (raw in listOf(false, true)) {
                    val emphasis = if (raw) position else 1f - position
                    Box(Modifier.weight(1f).selectable(rawMode == raw, role = Role.RadioButton) { selectRaw(raw) }
                        .sizeIn(minWidth = 66.dp, minHeight = 48.dp).padding(horizontal = 12.dp),
                        contentAlignment = Alignment.Center) {
                        Text(if (raw) "原始" else "防抖", color = lerp(muted, accent, emphasis.coerceIn(0f, 1f)),
                            fontSize = 14.sp, fontWeight = FontWeight.Medium)
                    }
                }
            }
        }
    }
}

@Composable
fun MeterTrend(state: Reading, tick: Int, nearZero: Boolean) {
    if (nearZero || state.value.toBigDecimalOrNull() == null) {
        Trend(emptyList())
        return
    }
    key(state.unit, state.range) { LiveTrend(state, tick) }
}

@Composable
private fun LiveTrend(state: Reading, tick: Int) {
    val samples = remember { mutableStateListOf<Double>() }
    val progress = remember { Animatable(1f) }
    LaunchedEffect(tick) {
        val sample = state.value.toDoubleOrNull()
        if (sample == null || !sample.isFinite()) {
            samples.clear()
        } else if (!state.hold || samples.isEmpty()) {
            // Keep the departing sample until it has scrolled past the left edge.
            if (samples.size == 61) samples.removeAt(0)
            samples.add(sample)
            if (samples.size > 1) {
                progress.snapTo(0f)
                progress.animateTo(1f, tween(245, easing = LinearEasing))
            }
        }
    }
    val resolution = state.value.toBigDecimalOrNull()?.ulp()?.toDouble() ?: 1.0
    Trend(samples, resolution) { progress.value }
}

@Composable
fun Trend(values: List<Double>, resolution: Double = 1.0, progress: () -> Float = { 1f }) {
    val color = signalGreen
    val line = muted.copy(alpha = .16f)
    Canvas(Modifier.fillMaxWidth().height(84.dp).background(plotBackground, MaterialTheme.shapes.small)
        .padding(horizontal = 10.dp, vertical = 12.dp)) {
        for (index in 0..20) {
            val x = size.width * index / 20f
            val half = if (index % 5 == 0) 5.dp.toPx() else 2.dp.toPx()
            drawLine(line, Offset(x, center.y - half), Offset(x, center.y + half), 1.dp.toPx())
        }
        drawLine(line, Offset(0f, center.y), Offset(size.width, center.y), 1.dp.toPx())
        if (values.isEmpty()) return@Canvas
        val t = progress().toDouble()
        val before = values.dropLast(1).ifEmpty { values }
        val after = values.takeLast(60)
        val low = before.min() * (1 - t) + after.min() * t
        val high = before.max() * (1 - t) + after.max() * t
        val span = maxOf(10 * resolution, (high - low) * 1.2)
        val mid = (high + low) * .5
        val points = values.mapIndexed { index, v ->
            val newest = index == values.lastIndex && index > 0
            val level = if (newest) values[index - 1] * (1 - t) + v * t else v
            val y = (.5 - (level - mid) / span).coerceIn(0.0, 1.0)
            val distance = if (newest || values.size == 1) 0f else values.lastIndex - index - 1 + t.toFloat()
            Offset(size.width * (1f - distance / 59f), size.height * y.toFloat())
        }
        val path = Path().apply {
            moveTo(points.first().x, points.first().y)
            for (i in 1..points.lastIndex) {
                val a = points[i - 1]
                val b = points[i]
                val x = (a.x + b.x) * .5f
                cubicTo(x, a.y, x, b.y, b.x, b.y)
            }
        }
        drawPath(path, color, style = androidx.compose.ui.graphics.drawscope.Stroke(2.dp.toPx(), join = StrokeJoin.Round))
        path.lineTo(size.width, size.height)
        path.lineTo(points.first().x, size.height)
        path.close()
        drawPath(path, Brush.verticalGradient(listOf(color.copy(alpha = .18f), Color.Transparent)))
        drawCircle(color.copy(alpha = .2f), 8.dp.toPx(), points.last())
        drawCircle(color, 4.dp.toPx(), points.last())
    }
}

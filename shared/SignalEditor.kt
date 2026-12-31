package local.openhds.mobile

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import java.util.Locale

internal fun signalValue(text: String, unit: String): Double? {
    val value = text.trim().replace(',', '.').toBigDecimalOrNull() ?: return null
    if (value.scale() !in -308..308) return null
    return value.scaleByPowerOfTen(unitPower(unit)).toDouble().takeIf { it.isFinite() }
}

internal fun SignalParam.setting(gen: Generator, value: Double): Setting? {
    if (gen.validate(key, value) != null || value == this.value(gen)) return null
    val format = if (unit == "%") "%.1f" else "%.6e"
    val argument = String.format(Locale.US, format, value)
    if (gen.validate(key, argument.toDouble()) != null || argument.toDouble() == this.value(gen)) return null
    return Setting(":FUNCtion:$key", argument, gen)
}

@Composable
internal fun SignalEditor(gen: Generator, edit: SignalEdit, dismiss: () -> Unit, submit: (List<Setting>) -> Unit) {
    val send: (Setting) -> Unit = { submit(listOf(it)) }
    val title = when (edit) {
        SignalEdit.Output -> "开启信号输出"
        SignalEdit.Presets -> "常用参数"
        is SignalEdit.Shape -> "选择波形"
        is SignalEdit.Parameter -> "设置${edit.param.title}"
    }
    Popup(alignment = Alignment.Center, onDismissRequest = dismiss, properties = PopupProperties(focusable = true)) {
        val reveal = remember { Animatable(0f) }
        LaunchedEffect(Unit) { reveal.animateTo(1f, tween(165)) }
        BoxWithConstraints(Modifier.fillMaxSize().onPreviewKeyEvent {
            if (it.key == Key.Escape && it.type == KeyEventType.KeyDown) {
                dismiss()
                true
            } else false
        }, contentAlignment = Alignment.Center) {
            val available = maxHeight
            val compactOutput = edit == SignalEdit.Output &&
                minOf(maxWidth.value - 60, 402f) < 190 * LocalDensity.current.fontScale
            Box(Modifier.matchParentSize().graphicsLayer { alpha = reveal.value }
                .background(Color.Black.copy(alpha = .65f))
                .clickable(remember { MutableInteractionSource() }, null, onClick = dismiss))
            InstrumentMenuPane(Modifier.imePadding().padding(12.dp).widthIn(max = 438.dp).fillMaxWidth()
                .graphicsLayer {
                    alpha = reveal.value
                    scaleX = .96f + .04f * reveal.value
                    scaleY = scaleX
                }.semantics { paneTitle = title }, 1f, rimWidth = .8.dp) {
                Column(Modifier.padding(horizontal = 10.dp).padding(bottom = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(if (compactOutput) 8.dp else 14.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(if (compactOutput) "开启输出" else title, Modifier.weight(1f).semantics { heading() },
                            fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
                        DeviceIcon("关闭$title", dismiss)
                    }
                    when (edit) {
                        SignalEdit.Presets -> PresetEditor(gen, submit)
                        SignalEdit.Output -> {
                            val problem = gen.outputIssue()
                            GeneratorTrace(gen, Modifier.fillMaxWidth().height(if (compactOutput) 64.dp else 96.dp))
                            OutputSummary(gen, compactOutput)
                            OutputWarning(problem ?: "仪器将立即输出信号，请确认接线和负载")
                            EditorActions("开启输出", problem == null, dismiss) { send(Setting(":CHANnel", "ON", gen)) }
                        }
                        is SignalEdit.Shape -> ShapeEditor(gen, edit.initial, available, dismiss, send)
                        is SignalEdit.Parameter -> ParameterEditor(gen, edit.param, available, dismiss, send)
                    }
                }
            }
        }
    }
}

@Composable
private fun OutputSummary(gen: Generator, compact: Boolean) {
    val frequencyUnit = gen.frequencyUnit()
    val valueStyle = scopeReadingStyle.copy(color = ink, fontWeight = FontWeight.SemiBold, fontSize = 20.sp)
    val unitStyle = SpanStyle(color = muted, fontWeight = FontWeight.Medium, fontSize = 14.sp)
    fun reading(value: String, unit: String = "") = buildAnnotatedString {
        append(value)
        if (unit.isNotEmpty()) withStyle(unitStyle) { append(" $unit") }
    }
    val name = waves[gen.shape] ?: gen.shape
    val readings = buildList {
        if (compact) {
            add("波形" to reading(name))
            add("负载" to reading(gen.loadLabel))
        }
        add("频率" to reading(gen.hz.displayIn(frequencyUnit), frequencyUnit))
        add("幅度" to reading(number(gen.amplitude), "Vpp"))
        add("偏置" to reading(number(gen.offset), "V"))
        gen.extra?.let {
            add((if (gen.shape == "RAMP") "对称度" else "占空比") to reading(number(it), "%"))
        }
    }
    val measurer = rememberTextMeasurer()
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (!compact) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (gen.shape in waves) ShapeIcon(gen.shape, signalGreen)
                Text(name, Modifier.weight(1f), fontWeight = FontWeight.SemiBold, fontSize = 17.sp)
                Text("负载", color = muted, fontSize = 14.sp)
                Text(gen.loadLabel, style = scopeReadingStyle, fontSize = 16.sp, fontWeight = FontWeight.Medium)
            }
            Hairline()
        }
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val gap = with(LocalDensity.current) { 14.dp.roundToPx() }
            val fits = !compact && readings.all { (_, value) ->
                measurer.measure(value, valueStyle).size.width + gap <= constraints.maxWidth / readings.size
            }
            if (fits) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    readings.forEachIndexed { index, (label, value) ->
                        if (index > 0) Spacer(Modifier.width(1.dp).height(30.dp).background(panelLine))
                        Column(Modifier.weight(1f).semantics(mergeDescendants = true) {},
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(label, color = muted, fontSize = 14.sp)
                            Text(value, style = valueStyle)
                        }
                    }
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    for ((label, value) in readings) {
                        Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {},
                            verticalAlignment = Alignment.CenterVertically) {
                            Text(label, color = muted, fontSize = 14.sp)
                            Text(value, Modifier.weight(1f).padding(start = 8.dp), style = valueStyle,
                                fontSize = if (compact) 15.sp else 17.sp, textAlign = TextAlign.End)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ShapeEditor(gen: Generator, initial: String, height: Dp, dismiss: () -> Unit, send: (Setting) -> Unit) {
    var selected by remember { mutableStateOf(initial) }
    val scale = LocalDensity.current.fontScale
    val showPreview = height.value >= 370 + 180 * scale
    if (showPreview) GeneratorTrace(if (selected == gen.shape) gen else gen.copy(shape = selected, extra = null),
        Modifier.fillMaxWidth().height(92.dp))
    val problem = gen.outputIssue(selected)
    val errorHeight = if (problem == null) 0.dp else (14 + 20 * scale).dp
    val limit = (height - (114 + 96 * scale).dp - errorHeight - if (showPreview) 106.dp else 0.dp).coerceAtLeast(106.dp)
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val columns = (maxWidth.value / (59 * scale + 8)).toInt().coerceIn(1, 4)
        Column(Modifier.heightIn(max = limit).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(6.dp)) {
            for (row in waves.keys.chunked(columns)) {
                Row(Modifier.height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (shape in row) WaveTile(shape, selected == shape, true, Modifier.weight(1f).fillMaxHeight()) {
                        selected = shape
                    }
                }
            }
        }
    }
    if (problem != null) OutputWarning(problem)
    val action = when {
        scale > 1.3f -> "立即输出"
        gen.enabled -> "立即更改输出"
        else -> "切换并立即输出"
    }
    EditorActions(action, selected != gen.shape && problem == null, dismiss) {
        send(Setting(":FUNCtion", selected, gen))
    }
}

@Composable
private fun OutputWarning(message: String) {
    Text(message, color = Color(0xffffc274), fontSize = 15.sp, fontWeight = FontWeight.Medium)
}

@Composable
private fun ParameterEditor(gen: Generator, param: SignalParam, height: Dp, dismiss: () -> Unit, send: (Setting) -> Unit) {
    val frequency = param == SignalParam.Frequency
    var unit by remember { mutableStateOf(if (frequency) gen.frequencyUnit() else param.unit) }
    val original = param.value(gen)
    var input by remember {
        val text = original.displayIn(unit)
        mutableStateOf(TextFieldValue(text, TextRange(0, text.length)))
    }
    val value = signalValue(input.text, unit)
    val issue = if (value == null) "请输入有效数值" else gen.validate(param.key, value)
    val setting = value?.let { param.setting(gen, it) }
    val focus = remember { FocusRequester() }
    val manager = LocalFocusManager.current
    fun nextValue(direction: Int): String? {
        val current = value ?: return null
        val step = if (param == SignalParam.Amplitude || param == SignalParam.Offset) .1 else 1.0
        val next = current.toBigDecimal() + (direction * step).toBigDecimal().movePointRight(unitPower(unit))
        if (issue == null && gen.validate(param.key, next.toDouble()) != null) return null
        return next.movePointLeft(unitPower(unit)).stripTrailingZeros().toPlainString()
    }
    @Composable fun Adjust(plus: Boolean) {
        val text = nextValue(if (plus) 1 else -1)
        NudgeButton(plus, text != null) {
            if (text != null) input = TextFieldValue(text, TextRange(text.length))
        }
    }
    val roomy = height.value > 260 + 230 * LocalDensity.current.fontScale
    if (roomy) GeneratorTrace(setting?.let { gen.project(it) } ?: gen,
        Modifier.fillMaxWidth().height(82.dp), referenceHz = gen.hz)
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val stacked = maxWidth.value < 280 * LocalDensity.current.fontScale
        LaunchedEffect(Unit) { focus.requestFocus() }
        Column {
            Row(Modifier.fillMaxWidth().background(Color.Black, RoundedCornerShape(14.dp)),
                verticalAlignment = Alignment.CenterVertically) {
                if (!stacked) Adjust(false)
                TextField(input, { if (it.text.length <= 24) input = it },
                    Modifier.weight(1f).focusRequester(focus).semantics { contentDescription = "${param.title} $unit" },
                    singleLine = true, isError = issue != null,
                    textStyle = scopeReadingStyle.copy(fontSize = 24.sp, textAlign = TextAlign.End,
                        fontWeight = FontWeight.SemiBold, color = ink),
                    trailingIcon = { Text(unit, Modifier.padding(end = 8.dp), color = muted) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { manager.clearFocus() }),
                    colors = TextFieldDefaults.textFieldColors(backgroundColor = Color.Transparent,
                        cursorColor = signalGreen, focusedIndicatorColor = Color.Transparent,
                        unfocusedIndicatorColor = Color.Transparent))
                if (!stacked) Adjust(true)
            }
            if (stacked) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                Adjust(false)
                Adjust(true)
            }
        }
    }
    if (frequency) SectionTabs(listOf("Hz", "kHz", "MHz"), unit, true, { it }) { next ->
        if (unit != next) {
            if (value != null) {
                val text = value.displayIn(next)
                input = TextFieldValue(text, TextRange(0, text.length))
            }
            unit = next
        }
    }
    if (roomy && (frequency || param == SignalParam.Amplitude)) {
        val options = if (frequency) listOf(100.0, 1e3, 1e4, 1e5, 1e6) else listOf(.1, .5, 1.0, 2.0, 4.0)
        val valid = options.filter { gen.validate(param.key, it) == null }
        if (valid.isNotEmpty()) BoxWithConstraints(Modifier.fillMaxWidth()) {
            Row(Modifier.horizontalScroll(rememberScrollState()).widthIn(min = maxWidth),
                horizontalArrangement = Arrangement.SpaceBetween) {
                for (choice in valid) {
                    val suffix = if (frequency) gen.copy(hz = choice).frequencyUnit() else unit
                    val text = choice.displayIn(suffix)
                    val active = value == choice
                    val source = remember(choice) { MutableInteractionSource() }
                    val hover by source.collectIsHoveredAsState()
                    val focused by source.collectIsFocusedAsState()
                    val pressed by source.collectIsPressedAsState()
                    Box(Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp).semantics { selected = active }
                        .clickable(source, null, role = Role.Button) {
                            unit = suffix
                            input = TextFieldValue(text, TextRange(0, text.length))
                        }.padding(horizontal = 7.dp), contentAlignment = Alignment.Center) {
                        Text("$text $suffix", color = if (active || hover || focused || pressed) signalGreen else accent,
                            fontSize = 14.sp, fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                            textDecoration = if (focused) androidx.compose.ui.text.style.TextDecoration.Underline else null)
                    }
                }
            }
        }
    }
    if (param == SignalParam.Offset) {
        TextButton(onClick = {
            val text = if (input.text.startsWith("-")) input.text.drop(1) else "-" + input.text
            input = TextFieldValue(text, TextRange(text.length))
        }, modifier = Modifier.heightIn(min = 48.dp)) { Text("±  切换正负") }
    }
    if (issue != null) Text(issue, Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        color = MaterialTheme.colors.error, fontSize = 15.sp)
    if (gen.enabled) OutputWarning("参数生效时，输出信号将立即改变")
    EditorActions("应用", setting != null, dismiss) { setting?.let(send) }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun NudgeButton(plus: Boolean, enabled: Boolean, click: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val hover by source.collectIsHoveredAsState()
    val pressed by source.collectIsPressedAsState()
    val focused by source.collectIsFocusedAsState()
    val latestClick by rememberUpdatedState(click)
    var repeating by remember { mutableStateOf(false) }
    LaunchedEffect(pressed, repeating, enabled) {
        if (!pressed || !enabled) repeating = false
        else if (repeating) {
            var interval = 185L
            var last = withFrameMillis { it }
            while (repeating) {
                val now = withFrameMillis { it }
                if (!repeating) break
                if (now - last < interval) continue
                last = now
                latestClick()
                interval = (interval - 18L).coerceAtLeast(55L)
            }
        }
    }
    val tint = if (!enabled) muted else if (hover || pressed || focused) signalGreen else ink
    Canvas(Modifier.size(48.dp).semantics { contentDescription = if (plus) "增加" else "减少" }
        .pointerInput(Unit) {
            // Stop before the pressed-state animation/recomposition, even if a tick is already due.
            awaitPointerEventScope {
                while (true) {
                    val pointers = awaitPointerEvent(PointerEventPass.Initial).changes
                    if (pointers.none { it.pressed }) repeating = false
                }
            }
        }
        .combinedClickable(source, null, enabled, role = Role.Button,
            onLongClick = { latestClick(); repeating = true }, onClick = click)) {
        val radius = (if (pressed) 6 else 8).dp.toPx()
        val x = Offset(radius, 0f)
        val y = Offset(0f, radius)
        drawLine(tint, center - x, center + x, 2.dp.toPx())
        if (plus) drawLine(tint, center - y, center + y, 2.dp.toPx())
    }
}

@Composable
private fun EditorActions(label: String, ready: Boolean, dismiss: () -> Unit, apply: () -> Unit) {
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        val shape = RoundedCornerShape(16.dp)
        val padding = PaddingValues(horizontal = 5.dp, vertical = 10.dp)
        Button(onClick = dismiss, Modifier.weight(1f).fillMaxHeight().heightIn(min = 50.dp), contentPadding = padding,
            colors = ButtonDefaults.buttonColors(backgroundColor = selectionFill, contentColor = ink),
            elevation = null, shape = shape) { Text("取消", fontSize = 16.sp) }
        Button(onClick = apply, Modifier.weight(1.75f).fillMaxHeight().heightIn(min = 50.dp), enabled = ready,
            contentPadding = padding,
            colors = ButtonDefaults.buttonColors(backgroundColor = signalGreen, contentColor = Color(0xff101609)),
            elevation = null, shape = shape) { Text(label, fontSize = 16.sp, fontWeight = FontWeight.SemiBold) }
    }
}

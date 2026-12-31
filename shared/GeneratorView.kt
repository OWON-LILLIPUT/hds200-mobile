package local.openhds.mobile

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.*

internal enum class SignalParam(val title: String, val key: String, val unit: String) {
    Frequency("频率", "FREQuency", "Hz"), Amplitude("幅度", "AMPLitude", "Vpp"), Offset("偏置", "OFFSet", "V"),
    Duty("占空比", "DTYCycle", "%"), Symmetry("对称度", "SYMMetry", "%");

    fun value(gen: Generator) = when (this) {
        Frequency -> gen.hz
        Amplitude -> gen.amplitude
        Offset -> gen.offset
        Duty, Symmetry -> requireNotNull(gen.extra)
    }
}

internal fun Generator.frequencyUnit() = when {
    hz >= 1e6 -> "MHz"
    hz >= 1e3 -> "kHz"
    else -> "Hz"
}

internal fun unitPower(unit: String) = when (unit) {
    "MHz" -> 6
    "kHz" -> 3
    else -> 0
}

internal fun Double.displayIn(unit: String) =
    toBigDecimal().movePointLeft(unitPower(unit)).stripTrailingZeros().toPlainString()

internal val Generator.loadLabel get() = if (load == "INF") "高阻" else "$load Ω"

internal sealed interface SignalEdit {
    data object Output : SignalEdit
    data object Presets : SignalEdit
    data class Shape(val initial: String) : SignalEdit
    data class Parameter(val param: SignalParam) : SignalEdit
}

@Composable
fun GeneratorView(gen: Generator, actual: Generator = gen, stopping: Boolean = false, send: (Setting) -> Unit) {
    // An acknowledgement can arrive mid-edit. Only a change to the projected values
    // invalidates the draft, not a change to the confirmed output status.
    var draft by remember(gen.copy(extra = null)) { mutableStateOf<Pair<SignalEdit, Double?>?>(null) }
    // The first pulse/ramp readback can supply a previously unknown duty/symmetry.
    // Don't close an unrelated editor when that happens.
    val edit = draft?.takeIf { it.second == null || it.second == gen.extra }?.first
    SideEffect {
        if (draft != null && draft?.second != gen.extra) draft = edit?.let { it to gen.extra }
    }
    val switching = stopping || gen.enabled != actual.enabled
    var tuning by remember { mutableStateOf<SignalParam?>(null) }
    fun openEditor(action: SignalEdit) {
        draft = action to gen.extra
    }
    InstrumentLayout(display = {
        InstrumentDisplay {
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val title = waves[gen.shape] ?: gen.shape
                val stacked = maxWidth.value < 236 * LocalDensity.current.fontScale
                Column {
                    if (stacked) Text(title, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        if (!stacked) Text(title, Modifier.weight(1f), fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                        else Spacer(Modifier.weight(1f))
                        StatusBadge(when {
                            switching -> if (gen.enabled) "开启中" else "关闭中"
                            actual.enabled -> "实时输出中"
                            else -> "输出已关闭"
                        }, if (switching) Color(0xff91ceff) else if (actual.enabled) Color(0xff78e6ba) else muted)
                        InstrumentSwitch("信号输出", gen.enabled) { on ->
                            if (on) openEditor(SignalEdit.Output) else send(Setting(":CHANnel", "OFF"))
                        }
                    }
                }
            }
            // Recenter only after a coarse change is applied, never during a gesture.
            var referenceHz by remember(gen.shape) { mutableDoubleStateOf(gen.hz) }
            LaunchedEffect(gen.hz, tuning) {
                if (tuning == null && gen.hz / referenceHz !in .5..4.0) referenceHz = gen.hz
            }
            SignalReadout(gen, tuning)
            GeneratorTrace(gen, Modifier.fillMaxWidth().height(136.dp)
                .tuneSignal(gen, send) { tuning = it }, referenceHz, direct = tuning != null)
            Spacer(Modifier.height(4.dp))
        }
    }) {
        Surface(shape = panelShape, border = BorderStroke(1.dp, panelLine)) {
            BoxWithConstraints(Modifier.fillMaxWidth().padding(5.dp)) {
                val columns = if (maxWidth.value >= 245 * LocalDensity.current.fontScale) 5 else 3
                val options = waves.keys.take(4) + "more"
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    for (row in options.chunked(columns)) {
                        Row(Modifier.height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            for (shape in row) {
                                val more = shape == "more"
                                val active = if (more) gen.shape !in options else gen.shape == shape
                                WaveTile(shape, active, true, Modifier.weight(1f).fillMaxHeight()) {
                                    openEditor(SignalEdit.Shape(if (more) gen.shape else shape))
                                }
                            }
                        }
                    }
                }
            }
        }
        Column {
            ParameterHeading(gen) { openEditor(SignalEdit.Presets) }
            Group {
                val params = listOfNotNull(SignalParam.Frequency, SignalParam.Amplitude, SignalParam.Offset,
                    if (gen.extra == null) null else if (gen.shape == "RAMP") SignalParam.Symmetry else SignalParam.Duty)
                for (param in params) {
                    if (param != params.first()) Hairline()
                    SignalValue(gen, param) { openEditor(SignalEdit.Parameter(param)) }
                }
            }
        }
    }
    edit?.let { action ->
        SignalEditor(gen, action, dismiss = { draft = null }) { settings ->
            if (draft?.first == action) {
                draft = null
                settings.forEach(send)
            }
        }
    }
}

@Composable
private fun SignalReadout(gen: Generator, tuning: SignalParam?) {
    val param = tuning ?: SignalParam.Frequency
    val unit = if (param == SignalParam.Frequency) gen.frequencyUnit() else param.unit
    val digits = param.value(gen).displayIn(unit)
    val tint = if (tuning == null) ink else if (gen.enabled) Color(0xffffc274) else signalGreen
    BoxWithConstraints(Modifier.fillMaxWidth().padding(top = 2.dp, bottom = 12.dp),
        contentAlignment = Alignment.Center) {
        // Reserve one full-sized line. Shrinking long values must never move the
        // gesture surface or change the pointer's local coordinates mid-drag.
        val density = LocalDensity.current
        val fullSize = minOf(44f * density.fontScale, maxWidth.value / 3.6f)
        Text("0", Modifier.clearAndSetSemantics {}, style = scopeReadingStyle, color = Color.Transparent,
            fontSize = with(density) { fullSize.dp.toSp() }, fontWeight = FontWeight.SemiBold)
        val size = with(density) {
            minOf(fullSize, maxWidth.value / (digits.length * .65f + 2.3f)).dp.toSp()
        }
        Row(Modifier.clearAndSetSemantics { contentDescription = "${param.title} $digits $unit" },
            verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            Text(digits, Modifier.alignByBaseline(), style = scopeReadingStyle, fontSize = size,
                fontWeight = FontWeight.SemiBold, color = tint)
            Text(unit, Modifier.alignByBaseline(), fontSize = (size.value * .5f).sp, color = muted)
        }
    }
}

@Composable
internal fun WaveTile(shape: String, active: Boolean, enabled: Boolean, modifier: Modifier, click: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    val hovered by source.collectIsHoveredAsState()
    val pressed by source.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) .94f else 1f, tween(95), label = "波形按压")
    val color by animateColorAsState(when {
        !enabled -> muted
        active || focused || pressed || hovered -> signalGreen
        else -> accent
    }, tween(130), label = "波形选择")
    val outline = RoundedCornerShape(13.dp)
    Column(modifier.heightIn(min = 72.dp)
        .semantics { selected = active }
        .clickable(source, null, enabled = enabled, role = Role.Button, onClick = click)
        .graphicsLayer { scaleX = scale; scaleY = scale }
        .background(if (active) signalGreen.copy(alpha = .12f) else segmentTrackColor, outline)
        .then(if (focused || active) Modifier.border(1.dp, signalGreen.copy(alpha = if (focused) 1f else .35f), outline)
            else Modifier)
        .padding(vertical = 9.dp), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterVertically)) {
        ShapeIcon(shape, color)
        Text(waves[shape] ?: "更多", color = color, fontSize = 14.sp, textAlign = TextAlign.Center,
            fontWeight = if (active) FontWeight.Bold else FontWeight.Medium)
    }
}

@Composable
private fun SignalValue(gen: Generator, param: SignalParam, edit: () -> Unit) {
    val unit = if (param == SignalParam.Frequency) gen.frequencyUnit() else param.unit
    val value = param.value(gen).displayIn(unit)
    val source = remember { MutableInteractionSource() }
    val focus by source.collectIsFocusedAsState()
    val hover by source.collectIsHoveredAsState()
    val press by source.collectIsPressedAsState()
    val color = if (focus || hover || press) signalGreen else ink
    BoxWithConstraints(Modifier.fillMaxWidth().heightIn(min = 60.dp)
        .clickable(source, null, role = Role.Button, onClickLabel = "编辑${param.title}", onClick = edit)
        .padding(vertical = 10.dp), contentAlignment = Alignment.CenterStart) {
        val stacked = maxWidth.value < (137 + value.length * 12) * LocalDensity.current.fontScale
        Column {
            if (stacked) Text(param.title, color = muted)
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                if (!stacked) Text(param.title, color = muted)
                Text(value, Modifier.weight(1f).alignByBaseline(), style = scopeReadingStyle,
                    fontSize = 19.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.End, color = color)
                Text(unit, Modifier.padding(start = 5.dp).alignByBaseline(), fontSize = 15.sp, color = muted)
                val arrow = if (focus || hover) color else muted
                Canvas(Modifier.padding(start = 14.dp).size(8.dp, 14.dp)) {
                    for (y in listOf(0f, size.height)) drawLine(arrow,
                        Offset(0f, y), Offset(size.width * .8f, center.y), 1.6.dp.toPx(), StrokeCap.Round)
                }
            }
        }
    }
}

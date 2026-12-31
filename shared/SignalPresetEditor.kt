package local.openhds.mobile

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.*
import androidx.compose.foundation.layout.*
import androidx.compose.material.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
private fun PresetAction(text: String, color: Color = signalGreen, enabled: Boolean = true, click: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val focus by source.collectIsFocusedAsState()
    val hover by source.collectIsHoveredAsState()
    val pressed by source.collectIsPressedAsState()
    Box(Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp)
        .clickable(source, null, enabled, role = Role.Button, onClick = click)
        .padding(horizontal = 6.dp), contentAlignment = Alignment.Center) {
        Text(text, color = when {
            !enabled -> muted
            hover || pressed || focus -> ink
            else -> color
        }, fontWeight = FontWeight.SemiBold, fontSize = 15.sp,
            textDecoration = if (focus) TextDecoration.Underline else null)
    }
}

@Composable
internal fun ParameterHeading(gen: Generator, open: () -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth().padding(start = 5.dp)) {
        val compact = maxWidth.value < (203 + gen.loadLabel.length * 9) * LocalDensity.current.fontScale
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("信号参数", fontWeight = FontWeight.SemiBold, fontSize = 17.sp)
                if (compact) Text("负载  ${gen.loadLabel}", color = muted, fontSize = 14.sp)
            }
            if (!compact) Text("负载  ${gen.loadLabel}", Modifier.padding(end = 10.dp), color = muted, fontSize = 14.sp)
            PresetAction("常用", click = open)
        }
    }
}

@Composable
internal fun PresetEditor(gen: Generator, submit: (List<Setting>) -> Unit) {
    val folder = LocalSignalPresetFolder.current
    val scope = rememberCoroutineScope()
    val current = gen.preset()
    var saved by remember { mutableStateOf(emptyList<SignalPreset>()) }
    var busy by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var managing by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<SignalPreset?>(null) }

    fun refresh(item: SignalPreset? = null, remove: Boolean = false) {
        busy = true
        error = null
        scope.launch {
            try {
                saved = withContext(Dispatchers.IO) {
                    val store = SignalPresetStore(requireNotNull(folder), gen)
                    if (item == null) store.read() else store.update(item, remove)
                }
                if (saved.isEmpty()) managing = false
                deleting = null
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                error = if (item == null) "常用参数读取失败" else "常用参数未更新"
            } finally {
                busy = false
            }
        }
    }
    LaunchedEffect(Unit) { refresh() }

    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ShapeIcon(gen.shape, signalGreen)
        val load = gen.loadLabel.replace(' ', '\u00a0')
        Text("${waves[gen.shape] ?: gen.shape} · $load", Modifier.weight(1f), color = ink, fontSize = 16.sp)
        if (saved.isNotEmpty()) PresetAction(if (managing) "完成" else "管理", enabled = !busy) {
            managing = !managing
            deleting = null
        }
    }
    if (error != null) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(error.orEmpty(), Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite },
                color = Color(0xffffc274))
            PresetAction("重试") { refresh() }
        }
        return
    }
    val items = if (managing) saved else listOf(current) + (saved - current)
    Column {
        for (item in items) key(item) {
            Hairline()
            val target = item.target(gen)
            val plan = item.settings(gen)
            PresetRow(target, item == current, gen.enabled && item != current && !managing) {
                when {
                    managing -> PresetAction(if (deleting == item) "确认移除" else "移除",
                        Color(0xffff958c), !busy) {
                        if (deleting == item) refresh(item, remove = true) else deleting = item
                    }
                    item == current -> {
                        val stored = item in saved
                        val label = when {
                            busy -> "处理中"
                            stored -> "已保存"
                            plan == null -> "不可保存"
                            else -> "保存当前"
                        }
                        PresetAction(label, enabled = !stored && !busy && plan != null) { refresh(current) }
                    }
                    plan.isNullOrEmpty() -> Text("参数不兼容", color = muted, fontSize = 14.sp)
                    gen.enabled -> PresetAction("立即更改输出", Color(0xffffc274), !busy) { submit(plan) }
                    else -> PresetAction("载入", enabled = !busy) { submit(plan) }
                }
            }
        }
    }
}

@Composable
private fun PresetRow(target: Generator, current: Boolean, live: Boolean, action: @Composable () -> Unit) {
    val unit = target.frequencyUnit()
    val details = buildList {
        add("${number(target.amplitude)}\u00a0Vpp")
        add("偏置 ${number(target.offset)}\u00a0V")
        target.extra?.let { add("${if (target.shape == "RAMP") "对称度" else "占空比"} ${number(it)}%") }
    }
    val measurer = rememberTextMeasurer()
    BoxWithConstraints(Modifier.fillMaxWidth().padding(vertical = 12.dp)) {
        val stack = maxWidth.value < (if (live) 294 else 253) * LocalDensity.current.fontScale
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).semantics(mergeDescendants = true) {},
                    verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("${target.hz.displayIn(unit)} $unit", style = scopeReadingStyle, fontSize = 20.sp,
                        fontWeight = FontWeight.SemiBold, color = if (current) signalGreen else ink)
                    BoxWithConstraints(Modifier.fillMaxWidth()) {
                        val style = scopeReadingStyle.copy(color = muted, fontSize = 14.sp)
                        val text = details.joinToString(" · ")
                        val fits = measurer.measure(text, style).size.width <= constraints.maxWidth
                        Text(if (fits) text else details.joinToString("\n"), style = style)
                    }
                }
                if (!stack) action()
            }
            if (stack) Box(Modifier.align(Alignment.End)) { action() }
        }
    }
}

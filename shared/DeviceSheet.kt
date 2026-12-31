package local.openhds.mobile

import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.key.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

internal data class DeviceIdentity(val model: String, val serial: String?, val firmware: String?) {
    companion object {
        fun parse(reply: String): DeviceIdentity {
            val fields = reply.trim().split(',').map { it.trim() }
            require(fields.first() == "OWON" && fields.getOrNull(1) == "HDS272S") { "请连接 OWON HDS272S" }
            return DeviceIdentity(fields[1], fields.getOrNull(2)?.ifBlank { null }, fields.getOrNull(3)?.ifBlank { null })
        }
    }
}

internal enum class DeviceQuery(val command: String) {
    IDENTITY("*IDN?"), MODE(":MODe?"), REFRESH("*IDN?")
}

internal class DeviceSession {
    var identity by mutableStateOf<DeviceIdentity?>(null)
    var pending by mutableStateOf<DeviceQuery?>(null)
        private set
    var result by mutableStateOf<String?>(null)
        private set

    fun request(query: DeviceQuery) {
        if (pending != null) return
        result = null
        pending = query
    }

    fun complete(query: DeviceQuery, response: String) {
        if (query != DeviceQuery.MODE) identity = DeviceIdentity.parse(response)
        result = if (query == DeviceQuery.REFRESH) null else response.trim().ifBlank { "—" }
        pending = null
    }
}

internal val LocalDeviceBack = staticCompositionLocalOf<@Composable (() -> Unit) -> Unit> { {} }
private val actionBlue = Color(0xffa2d6ff)

@Composable
internal fun DeviceIcon(label: String, click: () -> Unit, dots: Boolean = false) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val hovered by interaction.collectIsHoveredAsState()
    val pressed by interaction.collectIsPressedAsState()
    val tint = if (pressed || focused || hovered) actionBlue else muted
    Box(Modifier.size(48.dp).semantics { contentDescription = label }
        .clickable(interaction, null, role = Role.Button, onClick = click), contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(20.dp)) {
            if (dots) for (i in -1..1) drawCircle(tint, 1.8.dp.toPx(), center + Offset(i * 6.dp.toPx(), 0f))
            else for (i in listOf(-1, 1)) {
                val delta = Offset(5.dp.toPx(), i * 5.dp.toPx())
                drawLine(tint, center - delta, center + delta, 1.6.dp.toPx(), StrokeCap.Round)
            }
        }
    }
}

@OptIn(ExperimentalMaterialApi::class)
@Composable
internal fun DeviceSheetHost(modifier: Modifier, device: DeviceSession?, disconnect: (() -> Unit)?,
                             help: (@Composable (() -> Unit) -> Unit)? = null,
                             content: @Composable (() -> Unit) -> Unit) {
    val state = rememberModalBottomSheetState(ModalBottomSheetValue.Hidden, skipHalfExpanded = true)
    val scope = rememberCoroutineScope()
    val dismiss: () -> Unit = { scope.launch { state.hide() } }
    if (state.isVisible) LocalDeviceBack.current(dismiss)
    var expanded by remember { mutableStateOf(false) }
    val scroll = rememberScrollState()
    ModalBottomSheetLayout(
        modifier = modifier.clipToBounds().onPreviewKeyEvent {
            if (state.isVisible && it.key == Key.Escape && it.type == KeyEventType.KeyDown) {
                dismiss()
                true
            } else false
        },
        sheetState = state, sheetShape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        sheetBackgroundColor = Color(0xff151517), scrimColor = Color.Black.copy(alpha = .62f),
        sheetContent = {
            if (help != null) help(dismiss) else
            Column(Modifier.fillMaxWidth().verticalScroll(scroll).padding(start = 20.dp, end = 10.dp, bottom = 18.dp)) {
                Box(Modifier.align(Alignment.CenterHorizontally).padding(top = 16.dp, bottom = 14.dp)
                    .size(34.dp, 4.dp).background(muted, RoundedCornerShape(2.dp)))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("设备信息", Modifier.weight(1f).semantics { heading() }, fontSize = 19.sp,
                        fontWeight = FontWeight.SemiBold, color = ink)
                    DeviceIcon("关闭设备信息", dismiss)
                }
                val id = device?.identity
                InfoRow("型号", id?.model)
                InfoRow("序列号", id?.serial)
                InfoRow("固件版本", id?.firmware)
                Spacer(Modifier.height(12.dp))
                Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
                    .semantics { stateDescription = if (expanded) "已展开" else "已收起" }
                    .clickable(remember { MutableInteractionSource() }, null, role = Role.Button) { expanded = !expanded },
                    verticalAlignment = Alignment.CenterVertically) {
                    Text("指令调试", Modifier.weight(1f), fontSize = 15.sp, color = ink)
                    Canvas(Modifier.padding(horizontal = 18.dp).size(12.dp, 6.dp)) {
                        val y = if (expanded) 0f else size.height
                        for (x in listOf(0f, size.width)) drawLine(Color.LightGray, Offset(x, size.height - y),
                            Offset(center.x, y), 1.8.dp.toPx(), StrokeCap.Round)
                    }
                }
                val ready = device != null && device.pending == null
                if (expanded) {
                    Row {
                        listOf(DeviceQuery.IDENTITY, DeviceQuery.MODE).forEach { query ->
                            TextButton({ device?.request(query) }, enabled = ready, modifier = Modifier.heightIn(min = 48.dp)) {
                                Text(query.command)
                            }
                        }
                    }
                    Text(device?.result ?: if (device == null) "未连接" else "—", color = muted, fontSize = 14.sp)
                }
                Spacer(Modifier.height(10.dp))
                Row(Modifier.fillMaxWidth()) {
                    TextButton({ device?.request(DeviceQuery.REFRESH) }, enabled = ready,
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp)) {
                        Text(if (device?.pending == DeviceQuery.REFRESH) "刷新中" else "↻  刷新设置")
                    }
                    TextButton({ dismiss(); disconnect?.invoke() }, enabled = device != null && disconnect != null,
                        colors = ButtonDefaults.textButtonColors(contentColor = actionBlue),
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp)) { Text("断开设备") }
                }
            }
        }
    ) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            content {
                expanded = false
                scope.launch { scroll.scrollTo(0); state.show() }
            }
        }
    }
}

@Composable
private fun InfoRow(label: String, value: String?) {
    Row(Modifier.fillMaxWidth().padding(vertical = 5.dp, horizontal = 1.dp)) {
        Text(label, Modifier.widthIn(min = 84.dp).padding(end = 12.dp), color = muted, fontSize = 14.sp)
        Text(value ?: "—", Modifier.weight(1f), color = ink, fontSize = 14.sp)
    }
}

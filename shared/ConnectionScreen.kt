package local.openhds.mobile

import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.*
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
internal fun ConnectionScreen(link: UsbLink, preview: (() -> Unit)?, overlay: UsbOverlay? = rememberUsbOverlay(link)) {
    val home = link.phase == UsbPhase.Idle
    if (!home) LocalDeviceBack.current(link::home)
    key(home) {
        var help by remember { mutableStateOf(!home) }
        DeviceSheetHost(Modifier.fillMaxSize().background(MaterialTheme.colors.background), null, null,
            help = if (help) { close -> PreparationSheet(link.phone, close) } else null
        ) { open ->
            val showHelp = { help = true; open() }
            if (home) {
                HomeScreen(link.phone, preview, showHelp, more = { help = false; open() }, connect = { link.detect() })
            } else {
                UsbConnectionScreen(link, showHelp, overlay)
            }
        }
    }
}

@Composable
private fun HomeScreen(phone: Boolean, preview: (() -> Unit)?, help: () -> Unit, more: () -> Unit, connect: () -> Unit) {
    Column(Modifier.widthIn(max = 980.dp).fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(Modifier.fillMaxWidth().padding(start = 24.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("OWON", Modifier.weight(1f), color = ink, fontSize = 21.sp, fontWeight = FontWeight.Bold)
            HelpIcon(help)
            DeviceIcon("设备信息", more, dots = true)
        }
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val wide = maxWidth >= 640.dp && maxWidth > maxHeight
            val compact = maxHeight < 440.dp || LocalDensity.current.fontScale > 1.5f
            val scroll = rememberScrollState()
            val body = Modifier.fillMaxWidth().verticalScroll(scroll).heightIn(min = maxHeight)
            if (wide) {
                val height = (maxHeight * .72f).coerceAtLeast(112.dp)
                Row(body, verticalAlignment = Alignment.CenterVertically) {
                    ChannelArt(Modifier.weight(1.35f), height, scroll)
                    HomeWiring(phone, Modifier.weight(1f))
                }
            } else {
                val height = minOf(maxHeight * if (compact) .33f else .57f, maxWidth).coerceAtLeast(108.dp)
                Column(body, horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.SpaceEvenly) {
                    ChannelArt(Modifier.fillMaxWidth(), height, scroll)
                    HomeWiring(phone, Modifier.fillMaxWidth())
                }
            }
        }
        HomeActions(connect, help, preview)
    }
}

@Composable
private fun HomeWiring(phone: Boolean, modifier: Modifier) {
    BoxWithConstraints(modifier.padding(horizontal = 20.dp, vertical = 8.dp), contentAlignment = Alignment.Center) {
        val narrow = maxWidth < 280.dp * LocalDensity.current.fontScale
        val caption = when {
            narrow && phone -> "仪器开机后\n用 OTG 连接手机"
            narrow -> "仪器开机后\n用 USB 连接电脑"
            phone -> "开启仪器，通过 USB / OTG 连接手机"
            else -> "开启仪器，用 USB 数据线连接电脑"
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(if (narrow) 8.dp else 14.dp)) {
            Box(Modifier.widthIn(max = if (narrow) 184.dp else 278.dp)) { CableDiagram(phone) }
            Text(caption, color = ink, fontSize = 17.sp, lineHeight = 24.sp, textAlign = TextAlign.Center)
        }
    }
}

@Composable
private fun UsbConnectionScreen(link: UsbLink, help: () -> Unit, overlay: UsbOverlay?) {
    Box(Modifier.fillMaxSize()) {
        UsbConnectionContent(link, help, overlay)
        if (overlay != null) {
            Box(Modifier.matchParentSize().graphicsLayer { alpha = overlay.opacity.value }
                .background(Color.Black.copy(alpha = .52f)),
                contentAlignment = Alignment.Center) {
                // Keep the fine orbit lines distinct over dividers and large text.
                Spacer(Modifier.size(156.dp).background(Brush.radialGradient(
                    .57f to Color.Black, 1f to Color.Transparent)))
                OrbitDots(if (link.phase == UsbPhase.Opening) UsbPhase.Opening.title else UsbPhase.Checking.title)
            }
        }
    }
}

@Composable
private fun UsbConnectionContent(link: UsbLink, help: () -> Unit, overlay: UsbOverlay?) {
    val display = overlay?.background ?: link.display
    val back = remember { FocusRequester() }
    LaunchedEffect(Unit) { back.requestFocus() }
    Column(Modifier.fillMaxSize().onPreviewKeyEvent {
        if (it.type == KeyEventType.KeyDown && it.key == Key.Escape) {
            link.home()
            true
        } else false
    }, horizontalAlignment = Alignment.CenterHorizontally) {
        Row(Modifier.widthIn(max = 980.dp).fillMaxWidth().padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            LinkAction("返回首页", link::home, Modifier.widthIn(min = 48.dp).focusRequester(back)) { tint ->
                Text("返回", Modifier.padding(horizontal = 12.dp), fontSize = 16.sp, color = tint)
            }
            LinkAction(null, help, Modifier.widthIn(min = 48.dp)) { tint ->
                Text("连接帮助", Modifier.padding(horizontal = 12.dp), fontSize = 16.sp, color = tint)
            }
        }
        BoxWithConstraints(Modifier.widthIn(max = 520.dp).fillMaxWidth().weight(1f).padding(horizontal = 24.dp)) {
            val stacked = maxWidth < 238.dp * LocalDensity.current.fontScale
            val compact = maxHeight < 420.dp || stacked
            val lift = if (compact) 0.dp else maxHeight * .16f
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).heightIn(min = maxHeight)
                .padding(top = 12.dp, bottom = 12.dp + lift), verticalArrangement = Arrangement.Center) {
                UsbStatus(display)
                Spacer(Modifier.height(if (compact) 20.dp else 40.dp))
                UsbFact("目标型号", "OWON HDS272S", stacked)
                Divider(color = ink.copy(alpha = .14f), thickness = 1.dp)
                UsbFact("连接方式", if (link.phone) "USB / OTG" else "USB 有线", stacked)
            }
        }
        Box(Modifier.widthIn(max = 520.dp).fillMaxWidth().padding(start = 24.dp, end = 24.dp,
            top = 12.dp, bottom = 32.dp)) {
            ConnectButton(display.phase, link::retry, detecting = overlay != null)
        }
    }
}

@Composable
private fun UsbFact(label: String, value: String, stacked: Boolean) {
    val row = Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}
    if (stacked) {
        Column(row.padding(vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(label, color = muted, fontSize = 15.sp)
            Text(value, color = ink, fontSize = 16.sp, fontWeight = FontWeight.Medium)
        }
    } else {
        Row(row.padding(vertical = 18.dp), horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically) {
            Text(label, color = muted, fontSize = 16.sp)
            Text(value, color = ink, fontSize = 16.sp, fontWeight = FontWeight.Medium)
        }
    }
}

@Composable
private fun UsbStatus(status: UsbPresentation) {
    val title = when (status.phase) {
        UsbPhase.Idle -> "连接设备"
        UsbPhase.Missing -> "未发现仪器"
        UsbPhase.Denied -> "授权被拒绝"
        UsbPhase.Ready -> "已发现设备"
        else -> status.phase.title
    }
    val detail = when (status.phase) {
        UsbPhase.Denied -> "请在系统弹窗中允许访问仪器"
        UsbPhase.Permission -> "请在系统弹窗中允许 USB 访问"
        UsbPhase.Ready -> "允许 USB 访问后可识别仪器"
        UsbPhase.Failed, UsbPhase.Lost -> status.reason
        UsbPhase.Disconnected -> "请检查仪器电源和数据线"
        else -> null
    }
    Column(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {
        heading()
        liveRegion = LiveRegionMode.Polite
    }, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        val largeText = LocalDensity.current.fontScale > 1.5f
        Text(title, fontSize = if (largeText) 24.sp else 30.sp,
            lineHeight = if (largeText) 30.sp else 38.sp, fontWeight = FontWeight.SemiBold,
            color = when (status.phase) {
                UsbPhase.Denied, UsbPhase.Failed, UsbPhase.Lost -> triggerColor
                else -> ink
            })
        if (detail != null) Text(detail, fontSize = 16.sp, lineHeight = 24.sp, color = muted)
    }
}

@Composable
private fun HomeActions(action: () -> Unit, help: () -> Unit, preview: (() -> Unit)?) {
    BoxWithConstraints(Modifier.widthIn(max = 520.dp).fillMaxWidth().padding(top = 8.dp)) {
        val shortLabels = preview != null && maxWidth.value / LocalDensity.current.fontScale < 280
        Column(Modifier.fillMaxWidth().padding(horizontal = if (maxWidth < 360.dp) 16.dp else 24.dp)) {
            ConnectButton(UsbPhase.Idle, action)
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                LinkAction(null, help, Modifier.weight(1f)) { tint ->
                    Text(if (shortLabels) "连接帮助" else "连接遇到问题？", fontSize = 14.sp,
                        color = tint, textAlign = TextAlign.Center)
                }
                if (preview != null) LinkAction(null, preview, Modifier.weight(1f)) { tint ->
                    Text(if (shortLabels) "模拟模式" else "进入示波器模拟", fontSize = 14.sp,
                        color = tint, textAlign = TextAlign.Center)
                }
            }
        }
    }
}

@Composable
private fun HelpIcon(showHelp: () -> Unit) {
    LinkAction("连接帮助", showHelp, Modifier.size(48.dp)) { color ->
        Canvas(Modifier.size(21.dp)) {
            scale(size.width / 24f, pivot = Offset.Zero) {
                val stroke = Stroke(1.9f, cap = StrokeCap.Round)
                drawCircle(color, 10f, Offset(12f, 12f), style = stroke)
                drawPath(Path().apply {
                    moveTo(9f, 9f)
                    cubicTo(9f, 5f, 15f, 5f, 15f, 9f)
                    cubicTo(15f, 11.5f, 12f, 11.5f, 12f, 14f)
                }, color, style = stroke)
                drawCircle(color, 1.15f, Offset(12f, 17f))
            }
        }
    }
}

// One continuous illustration. The host changes with the actual USB transport.
@Composable
private fun CableDiagram(phone: Boolean) {
    val width = if (phone) 246f else 278f
    Canvas(Modifier.widthIn(max = width.dp).fillMaxWidth().aspectRatio(width / 80f)) {
        scale(size.width / width, pivot = Offset.Zero) {
            val edge = Color(0xff929ba5)
            val shell = Color(0xff262a30)
            val glass = Color(0xff090b0e)
            val trim = Color(0xff565d66)
            val outline = Stroke(1.35f, cap = StrokeCap.Round, join = StrokeJoin.Round)
            fun rect(x: Float, y: Float, w: Float, h: Float, r: Float, fill: Color, border: Color? = null) {
                val origin = Offset(x, y)
                val bounds = Size(w, h)
                drawRoundRect(fill, origin, bounds, CornerRadius(r))
                if (border != null) drawRoundRect(border, origin, bounds, CornerRadius(r), style = outline)
            }

            // Handheld scope with two input terminals, a screen and function keys.
            for (x in listOf(9f, 32f)) {
                rect(x, 2f, 7f, 8f, 1.5f, edge)
                rect(x - 1f, 5f, 9f, 5f, 1f, trim)
            }
            rect(2f, 9f, 44f, 68f, 7f, shell, edge)
            rect(6f, 14f, 36f, 27f, 3f, glass, trim)
            drawPath(Path().apply {
                moveTo(9f, 28f)
                cubicTo(14f, 28f, 14f, 18f, 18f, 18f)
                cubicTo(23f, 18f, 24f, 36f, 29f, 36f)
                cubicTo(34f, 36f, 34f, 26f, 39f, 26f)
            }, traceColors[0], style = outline)
            for (i in 0..3) rect(7f + i * 9f, 45f, 7f, 3f, 1f, edge)
            drawCircle(trim, 7f, Offset(24f, 58f))
            drawCircle(glass, 3f, Offset(24f, 58f))
            for (x in listOf(7f, 34f)) {
                rect(x, 53f, 7f, 3f, 1f, trim)
                rect(x, 60f, 7f, 3f, 1f, trim)
            }
            for (i in 0..3) drawCircle(glass, 2.4f, Offset(10.5f + i * 9f, 70f))

            // Leave a gap at each socket to show the connection to make.
            val cable = Path().apply {
                moveTo(76f, 41f)
                cubicTo(100f, 41f, 96f, 29f, 115f, 29f)
                cubicTo(134f, 29f, 130f, 53f, 149f, 53f)
                cubicTo(165f, 53f, 166f, 41f, 182f, 41f)
            }
            val wire = Brush.horizontalGradient(listOf(traceColors[0], edge, traceColors[1]), 76f, 182f)
            drawPath(cable, wire, alpha = .12f, style = Stroke(6f))
            drawPath(cable, wire, style = Stroke(1.8f))
            rect(55f, 38.5f, 9f, 5f, 1.5f, edge)
            rect(63f, 36f, 14f, 10f, 2f, shell, edge)
            rect(181f, 36f, 14f, 10f, 2f, shell, edge)
            rect(195f, 38f, 8f, 6f, 1f, edge)

            if (phone) {
                rect(211f, 10f, 32f, 62f, 6f, glass, edge)
                rect(222f, 14f, 10f, 2f, 1f, trim)
                rect(220f, 66f, 14f, 1.5f, 1f, edge)
            } else {
                rect(207f, 18f, 62f, 43f, 4f, shell, edge)
                rect(210f, 21f, 56f, 37f, 2f, glass)
                rect(201f, 61f, 74f, 4f, 2f, edge)
                rect(230f, 61f, 16f, 2f, 1f, trim)
            }
            val x = if (phone) 227f else 238f
            drawPath(Path().apply {
                moveTo(x, 49f); lineTo(x, 32f)
                moveTo(x - 2f, 34f); lineTo(x, 31f); lineTo(x + 2f, 34f)
                moveTo(x, 45f); lineTo(x - 5f, 41f); lineTo(x - 5f, 38f)
                moveTo(x, 42f); lineTo(x + 5f, 38f); lineTo(x + 5f, 36f)
            }, traceColors[1], style = outline)
            drawCircle(traceColors[1], 2f, Offset(x, 49f))
            drawCircle(traceColors[1], 1.5f, Offset(x - 5f, 38f))
            rect(x + 3.5f, 34f, 3f, 3f, .3f, traceColors[1])
        }
    }
}

@Composable
private fun CableIcon(color: Color) {
    Canvas(Modifier.size(20.dp)) {
        scale(size.width / 24f, pivot = Offset.Zero) {
            val line = Stroke(1.9f, cap = StrokeCap.Round, join = StrokeJoin.Round)
            drawPath(Path().apply {
                moveTo(9f, 8f); lineTo(9f, 2f); lineTo(15f, 2f); lineTo(15f, 8f)
                moveTo(6f, 8f); lineTo(18f, 8f); lineTo(18f, 13f)
                quadraticBezierTo(18f, 17f, 14f, 17f); lineTo(10f, 17f)
                quadraticBezierTo(6f, 17f, 6f, 13f); close()
                moveTo(12f, 17f); lineTo(12f, 22f)
            }, color, style = line)
        }
    }
}

@Composable
private fun PreparationSheet(phone: Boolean, close: () -> Unit) {
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
        .padding(start = 24.dp, end = 16.dp, bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Box(Modifier.align(Alignment.CenterHorizontally).padding(top = 20.dp).size(34.dp, 4.dp)
            .background(muted, RoundedCornerShape(2.dp)))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("USB 连接指南", Modifier.weight(1f).semantics { heading() }, fontSize = 22.sp,
                color = ink, fontWeight = FontWeight.SemiBold)
            DeviceIcon("关闭连接帮助", close)
        }
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { CableDiagram(phone) }
        val steps = listOf("打开 HDS272S 电源，等仪器启动完成",
            if (phone) "用支持数据传输的 USB 线连接手机。需要转接时使用 OTG 转接头，并开启手机的 OTG 功能"
            else "用支持数据传输的 USB 线将仪器直连电脑",
            if (phone) "检测到设备后，点「允许 USB 访问」，在系统弹窗中允许本应用访问仪器"
            else "关闭占用仪器的其他程序，再点连接按钮")
        steps.forEachIndexed { i, step ->
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("0${i + 1}", color = signalGreen, fontSize = 15.sp, lineHeight = 23.sp, fontWeight = FontWeight.Bold)
                Text(step, color = ink, fontSize = 15.sp, lineHeight = 23.sp)
            }
        }
        Text(if (phone) "仍无法连接？重新插拔数据线，再检测设备。若拒绝过 USB 访问，点「重新授权」。"
            else "仍无法连接？检查 WinUSB 驱动，换一根数据线或换一个 USB 接口后重试。",
            color = muted, fontSize = 15.sp, lineHeight = 23.sp)
    }
}

@Composable
private fun LinkAction(label: String?, action: () -> Unit, modifier: Modifier,
                       content: @Composable (Color) -> Unit) {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val hovered by source.collectIsHoveredAsState()
    val focused by source.collectIsFocusedAsState()
    Box(modifier.heightIn(min = 48.dp).semantics { if (label != null) contentDescription = label }
        .clickable(source, null, role = Role.Button, onClick = action), contentAlignment = Alignment.Center) {
        content(when {
            pressed || focused || hovered -> signalGreen
            else -> muted
        })
    }
}

@Composable
private fun ConnectButton(phase: UsbPhase, action: () -> Unit, detecting: Boolean = false) {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val hovered by source.collectIsHoveredAsState()
    val focused by source.collectIsFocusedAsState()
    val busy = phase.busy
    val tint = if (busy) signalGreen else MaterialTheme.colors.onPrimary
    val fill = when {
        busy -> Color(0xff233119)
        pressed -> Color(0xff94c651)
        hovered || focused -> Color(0xffccff86)
        else -> signalGreen
    }
    Row(Modifier.fillMaxWidth().heightIn(min = 54.dp).clip(panelShape).background(fill)
        .semantics { stateDescription = phase.title }
        .clickable(source, null, !busy && !detecting, role = Role.Button, onClick = action)
        .padding(horizontal = 16.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically) {
        if (phase == UsbPhase.Idle && !detecting) CableIcon(tint)
        Text(phase.action, color = tint, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
    }
}

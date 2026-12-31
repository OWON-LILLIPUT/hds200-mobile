package local.openhds.mobile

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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import kotlin.math.roundToInt

internal val probeSteps = listOf("1000X", "100X", "10X", "1X")

internal class ProbePosition(private val above: Int, private val row: Int) : PopupPositionProvider {
    override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize,
        layoutDirection: LayoutDirection, popupContentSize: IntSize): IntOffset {
        val x = anchorBounds.center.x - popupContentSize.width / 2
        val y = anchorBounds.center.y - above - row / 2
        return IntOffset(x.coerceIn(0, (windowSize.width - popupContentSize.width).coerceAtLeast(0)),
            y.coerceIn(0, (windowSize.height - popupContentSize.height).coerceAtLeast(0)))
    }
}

@Composable
internal fun ProbePicker(probe: String, tint: Color, compact: Boolean, change: (String) -> Unit) {
    val value = probe.uppercase().replace('×', 'X')
    var expanded by remember(value) { mutableStateOf(false) }
    val density = LocalDensity.current
    val row = maxOf(48.dp, (30 * density.fontScale).dp)
    val width = ((if (compact) 68 else 107) * density.fontScale + 16).dp
    var space by remember { mutableStateOf(IntSize.Zero) }
    Box(Modifier.width(width).onGloballyPositioned {
        val top = it.positionInRoot().y.roundToInt()
        space = IntSize(top.coerceAtLeast(0), (it.findRootCoordinates().size.height - top - it.size.height).coerceAtLeast(0))
    }) {
        ProbeRow(value, tint, compact, row, current = true, open = false) { expanded = true }
        if (expanded) {
            val index = probeSteps.indexOf(value).takeIf { it >= 0 } ?: probeSteps.size
            val pixels = with(density) { row.roundToPx() }
            val margin = with(density) { 6.dp.roundToPx() }
            val above = minOf(index * pixels, (space.width - margin).coerceAtLeast(pixels))
            val below = minOf((probeSteps.size - index - 1).coerceAtLeast(0) * pixels,
                (space.height - margin).coerceAtLeast(pixels))
            Popup(popupPositionProvider = remember(above, pixels) { ProbePosition(above, pixels) },
                onDismissRequest = { expanded = false }, properties = PopupProperties(focusable = true)) {
                var visible by remember { mutableStateOf(false) }
                LaunchedEffect(Unit) { visible = true }
                val progress by animateFloatAsState(if (visible) 1f else 0f, tween(155), label = "探头倍率展开")
                val shape = RoundedCornerShape(17.dp)
                val rim = Brush.verticalGradient(listOf(Color(0xff575d65), Color(0xff30343b), Color(0xff40444c)))
                Column(Modifier.width(width).graphicsLayer {
                    transformOrigin = TransformOrigin(.5f, (above + pixels * .5f) / (above + pixels + below))
                    scaleY = .78f + .22f * progress
                    alpha = progress
                }.clip(shape).background(Brush.verticalGradient(listOf(Color(0xff292d33), Color(0xff181b20))))
                    .border(1.dp, rim, shape)) {
                    @Composable fun Options(items: List<String>, height: Int, upper: Boolean) {
                        if (items.isEmpty()) return
                        // Keep the active row stationary. In very short windows each side
                        // scrolls independently, starting with the nearest multiplier.
                        val itemHeight = with(density) {
                            val fit = (height / items.size).toDp()
                            if (fit >= maxOf(36.dp, (28 * fontScale).dp)) fit else row
                        }
                        Column(Modifier.height(with(density) { height.toDp() })
                            .verticalScroll(rememberScrollState(), reverseScrolling = upper)) {
                            items.forEach { option ->
                                ProbeRow(option, tint, compact, itemHeight, current = false, open = true) {
                                    expanded = false
                                    change(option)
                                }
                            }
                        }
                    }
                    Options(probeSteps.take(index), above, true)
                    ProbeRow(value, tint, compact, row, current = true, open = true) { expanded = false }
                    Options(probeSteps.drop(index + 1), below, false)
                }
            }
        }
    }
}

@Composable
private fun ProbeRow(value: String, tint: Color, compact: Boolean, height: Dp,
                     current: Boolean, open: Boolean, click: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val hover by interaction.collectIsHoveredAsState()
    val pressed by interaction.collectIsPressedAsState()
    val focused by interaction.collectIsFocusedAsState()
    val color = if (current || hover || pressed || focused) tint else ink
    val shape = RoundedCornerShape(12.dp)
    val text = value.replace('X', '×')
    Box(Modifier.fillMaxWidth().height(height)
        .semantics { contentDescription = "探头倍率 $text"; selected = current && open }
        .clickable(interaction, indication = null, role = Role.Button, onClick = click)
        .padding(horizontal = 4.dp, vertical = 5.dp), contentAlignment = Alignment.Center) {
        if (current || focused) {
            Box(Modifier.matchParentSize()
                .background(if (current) tint.copy(alpha = if (open) .16f else .09f) else Color.Transparent, shape)
                .border(1.dp, tint.copy(alpha = if (focused) 1f else if (open) .44f else .19f), shape))
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
            if (current && !compact) Text("探头 ", fontSize = 14.sp, color = if (open) color else ink)
            Text(text, style = scopeReadingStyle, fontSize = 15.sp, color = color,
                fontWeight = if (current) FontWeight.Bold else FontWeight.Medium, maxLines = 1)
            if (current) CompositionLocalProvider(LocalContentColor provides color) { ChoiceIndicator() }
        }
    }
}

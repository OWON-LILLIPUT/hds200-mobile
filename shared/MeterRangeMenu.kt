package local.openhds.mobile

import androidx.compose.animation.*
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties

@Composable
internal fun MeterRangeMenu(current: String, ranges: List<Action>, enabled: Boolean, select: (Action) -> Unit) {
    var open by remember(enabled) { mutableStateOf(false) }
    val visible = remember { MutableTransitionState(false) }
    visible.targetState = open
    val density = LocalDensity.current
    val tint = if (MaterialTheme.colors.isLight) Color(0xff386607) else signalGreen
    Box {
        val interaction = remember { MutableInteractionSource() }
        val hovered by interaction.collectIsHoveredAsState()
        val pressed by interaction.collectIsPressedAsState()
        val focused by interaction.collectIsFocusedAsState()
        val color = when {
            !enabled -> muted
            open || hovered || pressed || focused -> tint
            else -> accent
        }
        Row(Modifier.sizeIn(minWidth = 64.dp, minHeight = 48.dp)
            .semantics { contentDescription = "手动量程 $current" }
            .clickable(interaction, indication = null, enabled = enabled, role = Role.Button) { open = true }
            .padding(8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.End) {
            Text(current, style = scopeReadingStyle, color = color, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            CompositionLocalProvider(LocalContentColor provides color) { ChoiceIndicator() }
        }
        if (visible.currentState || visible.targetState || !visible.isIdle) {
            val offset = with(density) { IntOffset(12.dp.roundToPx(), 36.dp.roundToPx()) }
            Popup(alignment = Alignment.TopEnd, offset = offset, onDismissRequest = { open = false },
                properties = PopupProperties(focusable = true)) {
                val origin = TransformOrigin(.85f, 0f)
                AnimatedVisibility(visibleState = visible,
                    enter = fadeIn(tween(130)) + scaleIn(tween(180), .9f, origin),
                    exit = fadeOut(tween(100)) + scaleOut(tween(120), .94f, origin)) {
                    val width = (64 + 64 * density.fontScale).dp.coerceAtLeast(124.dp)
                    InstrumentMenuPane(Modifier.padding(12.dp).width(width), opacity = 1f, rimWidth = .8.dp) {
                        for (action in ranges) {
                            val selected = action.targetRange == current
                            MeterRangeRow(action.title, selected, tint) {
                                if (open && enabled) {
                                    open = false
                                    if (!selected) select(action)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MeterRangeRow(label: String, active: Boolean, tint: Color, choose: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val pressed by interaction.collectIsPressedAsState()
    val focused by interaction.collectIsFocusedAsState()
    val highlight = active || hovered || pressed || focused
    val color = if (highlight) tint else ink
    val shape = RoundedCornerShape(11.dp)
    val number = label.takeWhile { it.isDigit() || it == '.' }
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
        .selectable(active, interactionSource = interaction, indication = null, role = Role.RadioButton, onClick = choose)
        .padding(vertical = 2.dp).clip(shape)
        .background(if (active) tint.copy(alpha = .12f) else Color.Transparent)
        .then(if (focused) Modifier.border(1.dp, tint, shape) else Modifier)
        .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Text(buildAnnotatedString {
            append(number)
            withStyle(SpanStyle(color = if (highlight) tint else muted, fontSize = 14.sp)) {
                append("\u00a0" + label.drop(number.length))
            }
        }, Modifier.weight(1f), color = color, style = scopeReadingStyle,
            fontSize = 17.sp, fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium)
        if (active) Canvas(Modifier.size(16.dp)) {
            val a = Offset(size.width * .12f, size.height * .52f)
            val b = Offset(size.width * .39f, size.height * .78f)
            val c = Offset(size.width * .9f, size.height * .23f)
            drawLine(tint, a, b, 2.dp.toPx(), StrokeCap.Round)
            drawLine(tint, b, c, 2.dp.toPx(), StrokeCap.Round)
        }
    }
}

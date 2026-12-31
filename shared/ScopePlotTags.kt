package local.openhds.mobile

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.drawText
import androidx.compose.ui.unit.dp

// All three marker types use the same rounded body. Only the tip tracks the
// exact coordinate when a label needs to move away from an edge or its neighbor.
private fun DrawScope.tag(center: Offset, color: Color, tip: Offset, text: TextLayoutResult? = null,
                          top: Boolean = false) {
    val half = 7.dp.toPx()
    val radius = CornerRadius(4.dp.toPx())
    val box = Size(2 * half, 2 * half)
    val start = center - Offset(half, half)
    val inset = 5.dp.toPx()
    val halfBase = 4.5.dp.toPx()
    val root = if (top) Offset(tip.x, center.y + inset)
        else center + Offset(if (tip.x > center.x) inset else -inset, 0f)
    val base = if (top) Offset(halfBase, 0f) else Offset(0f, halfBase)
    val pointer = Path().apply {
        moveTo(root.x - base.x, root.y - base.y)
        lineTo(tip.x, tip.y)
        lineTo(root.x + base.x, root.y + base.y)
        close()
    }
    val outline = Stroke(2.dp.toPx(), join = StrokeJoin.Round)
    drawRoundRect(plotBackground, start, box, radius, style = outline)
    drawPath(pointer, plotBackground, style = outline)
    drawRoundRect(color, start, box, radius)
    drawPath(pointer, color)
    if (text != null) drawText(text, topLeft = center - Offset(text.size.width / 2f, text.size.height / 2f))
}

internal fun DrawScope.drawChannelTag(raw: Float, other: Float?, index: Int, text: TextLayoutResult) {
    val margin = minOf(9.dp.toPx(), size.height / 2)
    val spacing = minOf(16.dp.toPx(), size.height - 2 * margin)
    fun anchor(y: Float) = y.coerceIn(margin, size.height - margin)
    var y = anchor(raw)
    if (other != null && kotlin.math.abs(y - anchor(other)) < spacing) {
        val mid = ((y + anchor(other)) / 2).coerceIn(margin + spacing / 2, size.height - margin - spacing / 2)
        y = if (raw < other || (raw == other && index == 0)) mid - spacing / 2 else mid + spacing / 2
    }
    tag(Offset(9.dp.toPx(), y), traceColors[index],
        Offset(21.dp.toPx(), raw.coerceIn(0f, size.height)), text)
}

internal fun DrawScope.drawTimeTag(raw: Float, text: TextLayoutResult) {
    val y = 9.dp.toPx()
    // Outside the viewport, point along the time axis instead of stretching the tip diagonally.
    if (raw <= 0f || raw >= size.width) {
        val left = raw <= 0f
        val edge = if (left) 0f else size.width
        val direction = if (left) 1f else -1f
        val center = Offset(edge + direction * 13.dp.toPx(), y)
        val tip = Offset(edge + direction * 1.dp.toPx(), y)
        tag(center, triggerColor, tip, text)
        return
    }
    val margin = minOf(7.dp.toPx(), size.width / 2)
    val x = raw.coerceIn(margin, size.width - margin)
    // Clip a symmetric tip at the edge, keeping its apex on the exact time coordinate.
    clipRect { tag(Offset(x, y), triggerColor, Offset(raw, 21.dp.toPx()), text, top = true) }
}

internal fun DrawScope.drawTriggerTag(raw: Float, edge: String) {
    val margin = minOf(9.dp.toPx(), size.height / 2)
    val center = Offset(size.width - 9.dp.toPx(), raw.coerceIn(margin, size.height - margin))
    tag(center, triggerColor, Offset(size.width - 21.dp.toPx(), raw.coerceIn(0f, size.height)))
    val dy = if (edge.equals("RISe", true)) 3.dp.toPx() else -3.dp.toPx()
    val dx = 3.5.dp.toPx()
    drawPath(Path().apply {
        moveTo(center.x - dx, center.y + dy)
        lineTo(center.x, center.y + dy)
        lineTo(center.x, center.y - dy)
        lineTo(center.x + dx, center.y - dy)
    }, plotBackground, style = Stroke(1.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
}

package local.openhds.mobile

import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.first
import kotlin.math.abs

private val coreEase = CubicBezierEasing(.42f, 0f, .58f, 1f)

internal class UsbOverlay(val background: UsbPresentation) {
    val opacity = Animatable(0f)
}

// Run alongside USB I/O. A new attempt or a return home cancels only the old presentation.
@Composable
internal fun rememberUsbOverlay(link: UsbLink): UsbOverlay? {
    val attempt = link.revision
    var overlay by remember(link, attempt) {
        mutableStateOf(if (link.phase.detecting) UsbOverlay(link.display) else null)
    }
    LaunchedEffect(link, attempt) {
        val active = overlay ?: return@LaunchedEffect
        active.opacity.animateTo(1f, tween(150, easing = LinearOutSlowInEasing))
        // Measure from the first fully visible frame. Slow checks need no extra hold.
        val started = withFrameNanos { it }
        while (withFrameNanos { it } - started < 500_000_000L) { /* keep drawing */ }
        snapshotFlow { link.phase.detecting }.first { !it }
        active.opacity.animateTo(0f, tween(150, easing = FastOutLinearInEasing))
        overlay = null
    }
    return overlay
}

@Composable
internal fun OrbitDots(status: String) {
    val orbit = rememberInfiniteTransition(label = "USB detection")
    val inner by orbit.animateFloat(0f, 360f, infiniteRepeatable(tween(1400, easing = LinearEasing)), label = "inner")
    val middle by orbit.animateFloat(0f, -360f, infiniteRepeatable(tween(2400, easing = LinearEasing)), label = "middle")
    val outer by orbit.animateFloat(0f, 360f, infiniteRepeatable(tween(3600, easing = LinearEasing)), label = "outer")
    Canvas(Modifier.size(100.dp).semantics {
        liveRegion = LiveRegionMode.Polite
        contentDescription = status
        progressBarRangeInfo = ProgressBarRangeInfo.Indeterminate
    }) {
        scale(size.minDimension / 100f, pivot = Offset.Zero) {
            val origin = Offset(50f, 50f)
            val track = Color(0xff2c2c2c)
            val line = Stroke(1f)
            drawCircle(track, 16f, origin, style = line)
            drawCircle(track, 30f, origin, style = line)
            drawCircle(track, 44f, origin, style = line)
            val pulse = coreEase.transform(1f - abs(inner / 180f - 1f))
            drawCircle(Color(0xfff2f2f2), 6f * (1f + .3f * pulse), origin)
            rotate(inner, origin) { drawCircle(Color.White, 3.5f, Offset(50f, 34f)) }
            rotate(middle, origin) { drawCircle(Color(0xffcfcfcf), 4.5f, Offset(50f, 20f)) }
            rotate(outer, origin) { drawCircle(Color(0xff9a9a9a), 3f, Offset(50f, 6f)) }
        }
    }
}

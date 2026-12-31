@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
package local.openhds.mobile

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.unit.Density
import org.junit.Assert.assertEquals
import org.junit.Test
import javax.swing.SwingUtilities

class ScopeResumeTest {
    @Test fun pausedBadgeResumesOnceWithoutSwitchingTabs() = SwingUtilities.invokeAndWait {
        val section = mutableStateOf(ScopeSection.CHANNELS)
        val settings = mutableStateOf(PreviewSettings(running = false))
        val commands = mutableListOf<Setting>()
        val scene = ImageComposeScene(404, 806, Density(1f)) {
            InstrumentTheme {
                PreviewPanel(previewScreen(.2, settings.value), Modifier, {}, { action ->
                    commands.add(action)
                    settings.value = settings.value.apply(action)
                }, section = section) {}
            }
        }
        try {
            scene.render(0L).close()
            repeat(2) { index ->
                for (type in listOf(PointerEventType.Press, PointerEventType.Release)) {
                    scene.sendPointerEvent(type, Offset(309f, 28f))
                }
                scene.render((index + 1) * 100000000L).close()
                assertEquals(listOf(Setting(":RUNNing", "RUN")), commands)
                assertEquals(ScopeSection.CHANNELS, section.value)
            }
        } finally {
            scene.close()
        }
    }
}

package local.openhds.mobile

import androidx.compose.runtime.*
import kotlinx.coroutines.sync.Mutex

internal enum class UsbPhase(val title: String, val action: String, val busy: Boolean = false) {
    Idle("未连接", "连接设备"),
    Checking("正在检测 USB", "正在检测", true),
    Missing("未检测到设备", "重新检测"),
    Ready("已检测到 USB 设备", "允许 USB 访问"),
    Permission("等待系统授权", "等待 USB 授权", true),
    Denied("USB 访问被拒绝", "重新授权"),
    Opening("正在连接仪器", "正在连接", true),
    Connected("已连接", "断开设备"),
    Failed("连接失败", "重试连接"),
    Disconnected("设备已断开", "重新连接"),
    Lost("连接已中断", "重新连接");

    val detecting get() = this == Checking || this == Opening
}

internal data class UsbPresentation(val phase: UsbPhase, val reason: String? = null)

internal class UsbNotFound : Exception()

// Main-thread state. Only a new attempt or a disconnection replaces the USB owner.
internal class UsbLink(val phone: Boolean = false, initial: UsbPhase = UsbPhase.Idle) {
    // An in-flight bulk read can outlive cancellation. Wait for close before reopening.
    val owner = Mutex()
    var phase by mutableStateOf(initial)
        private set
    // Keep the last result underneath the loader while a new USB attempt is in flight.
    var display by mutableStateOf(UsbPresentation(if (initial.detecting) UsbPhase.Idle else initial))
        private set
    var reason by mutableStateOf<String?>(null)
        private set
    var revision by mutableIntStateOf(0)
        private set
    private var explicit = false
    private var pending: String? = null

    fun home() {
        // Invalidate in-flight I/O and any outstanding permission callback.
        change(UsbPhase.Idle)
        revision++
    }

    fun deviceChanged(attached: Boolean) {
        if (phase == UsbPhase.Idle) return
        if (attached) detect() else disconnect()
    }

    fun retry() {
        if (!phase.busy && phase != UsbPhase.Idle && phase != UsbPhase.Connected) detect(userInitiated = true)
    }

    fun detect(userInitiated: Boolean = false) {
        explicit = userInitiated
        change(UsbPhase.Checking)
        revision++
    }

    fun disconnect() {
        change(UsbPhase.Disconnected)
        revision++
    }

    fun change(next: UsbPhase, message: String? = null) {
        if (!next.detecting) display = UsbPresentation(next, message)
        else if (display.phase == UsbPhase.Permission || display.phase == UsbPhase.Connected) {
            display = UsbPresentation(UsbPhase.Idle)
        }
        pending = null
        reason = message
        phase = next
    }

    // Plugging in a device can start detection, but only a user action opens a permission prompt.
    fun inspect(device: String?, allowed: Boolean, request: (String) -> Unit): Boolean {
        if (phase != UsbPhase.Checking) return false
        when {
            device == null -> change(UsbPhase.Missing)
            allowed -> return true
            !explicit -> change(UsbPhase.Ready)
            else -> {
                change(UsbPhase.Permission)
                pending = device
                request(device)
            }
        }
        return false
    }

    fun permissionResult(attempt: Int, device: String?, granted: Boolean) {
        if (revision != attempt || phase != UsbPhase.Permission) return
        when {
            device != pending -> disconnect()
            granted -> detect()
            else -> change(UsbPhase.Denied)
        }
    }

    fun fail(error: Exception) {
        if (error is UsbNotFound) return change(UsbPhase.Missing)
        val message = error.message?.takeIf { it.any { c -> c in '一'..'龥' } }
        change(if (phase == UsbPhase.Connected) UsbPhase.Lost else UsbPhase.Failed,
            message ?: "仪器未响应，请检查数据线和设备占用情况")
    }
}

package local.openhds.mobile

import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.material.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first

private sealed interface Content {
    data class Loading(val page: Page) : Content
    data class MeterData(val sample: MeterSample, val tick: Int) : Content
    class Waveform(initial: Screen) : Content {
        val settings = ScopeSettingQueue()
        var screen by mutableStateOf(initial)
            private set
        var controls by mutableStateOf(initial)
            private set

        fun update(frame: Screen) {
            if (controls.running != frame.running || !controls.sameSetup(frame)) controls = frame
            screen = frame
            settings.confirmFrame()
        }
    }
    data class Signal(val generator: Generator) : Content
}

@Composable
internal fun MeterPanel(
    onRead: (String) -> Unit = {},
    contentModifier: Modifier = Modifier,
    scopeControlModifier: Modifier = Modifier,
    scopeWindow: @Composable (() -> Unit) -> Unit = {},
    returnToPreview: (() -> Unit)? = null,
    startScopeDetail: Boolean = false,
    link: UsbLink,
    prepare: suspend () -> (() -> Wire)?
) {
    var expanded by remember { mutableStateOf(false) }
    var expandOnScope by remember { mutableStateOf(startScopeDetail) }
    var scopeRefreshing by remember { mutableStateOf(false) }
    var recoveringScope by remember { mutableStateOf(false) }
    val adjustments = remember { ScopeAdjustments() }
    val measurements = remember { ScopeMeasurements(initiallyCollapsed = true) }
    val scopeSection = remember { mutableStateOf(ScopeSection.CAPTURE) }
    var page by remember { mutableStateOf(if (startScopeDetail) Page.OSC else Page.DMM) }
    var content by remember { mutableStateOf<Content>(Content.Loading(page)) }
    var requested by remember { mutableStateOf<Page?>(null) }
    val generator = remember { GeneratorQueue() }
    val usbOverlay = rememberUsbOverlay(link)
    val connected = link.phase == UsbPhase.Connected && usbOverlay == null
    var pending by remember { mutableStateOf<Pair<Reading, Action>?>(null) }
    var tick by remember { mutableStateOf(0) }
    var rawMode by remember { mutableStateOf(false) }
    var filter by remember { mutableStateOf(ReadingFilter()) }
    var capture by remember { mutableStateOf<MeterCapture?>(MeterCapture()) }
    var result by remember { mutableStateOf<CaptureResult?>(null) }
    fun setCapture(enabled: Boolean) {
        capture = if (enabled) MeterCapture() else null
        result = null
    }
    fun receive(reading: Reading): MeterSample {
        val sample = filter.accept(reading)
        result = capture?.accept(sample)
        if ((content as? Content.MeterData)?.sample !== sample) content = Content.MeterData(sample, ++tick)
        return sample
    }
    var issue by remember { mutableStateOf<String?>(null) }
    val accessibility = LocalAccessibilityManager.current
    LaunchedEffect(issue, accessibility) {
        val shown = issue ?: return@LaunchedEffect
        delay(accessibility?.calculateRecommendedTimeoutMillis(2200L, containsText = true) ?: 2200L)
        if (issue == shown) issue = null
    }
    fun select(target: Page, keepStop: Boolean = false) {
        generator.clear(keepStop)
        (content as? Content.Waveform)?.settings?.clear()
        expanded = false
        measurements.open = false
        measurements.clearReadings()
        scopeRefreshing = false
        adjustments.clear()
        setCapture(capture != null)
        filter = ReadingFilter()
        issue = null
        page = target
        content = Content.Loading(target)
    }

    fun publishScope(frame: Screen) {
        val waveform = content as? Content.Waveform
        if (waveform == null) content = Content.Waveform(frame) else waveform.update(frame)
        adjustments.complete(frame)
        scopeRefreshing = false
    }

    fun sendScope(waveform: Content.Waveform, action: Setting) {
        if (content !== waveform) return
        // A queued drag belongs to the previous trigger source and range.
        if (action.path == triggerLevelPath || action.path == ":TRIGger:SOURce" ||
            action.path == scopeAutoSet.path || action.path.startsWith(":CH")) {
            adjustments.discardPendingTrigger()
        }
        issue = null
        waveform.settings.enqueue(action)
        if (action.path == ScopeDeviceAxis.TIME.scalePath) measurements.clearReplies()
        else measurements.clearReadings()
    }

    val attempt = link.revision
    val device = remember(attempt) { DeviceSession() }
    LaunchedEffect(link.phase, usbOverlay) {
        when (link.phase) {
            UsbPhase.Idle -> onRead("首页")
            UsbPhase.Connected -> Unit
            else -> onRead("USB · ${(usbOverlay?.background ?: link.display).phase.title}")
        }
    }
    LaunchedEffect(attempt) {
        select(page)
        requested = null
        pending = null
        if (link.phase != UsbPhase.Checking) return@LaunchedEffect
        measurements.reconnect()
        var opened: Wire? = null
        link.owner.lock()
        try {
            if (attempt != link.revision) return@LaunchedEffect
            val connect = prepare() ?: return@LaunchedEffect
            link.change(UsbPhase.Opening)
            val wire = withContext(Dispatchers.IO) { connect().also { opened = it } }
            val meter = Meter(wire)
            device.identity = withContext(Dispatchers.IO) { meter.identity() }
            val initialPage = withContext(Dispatchers.IO) { Page.valueOf(wire.exchange(":MODe?")) }
            if (attempt != link.revision) return@LaunchedEffect
            select(initialPage)
            link.change(UsbPhase.Connected)
            onRead("USB 已连接")
            var lastModeCheck = System.nanoTime()
            val settlingChannels = mutableSetOf<Int>()
            var lastVerticalWrite = 0L
            var slowHeader: ScopeHeader? = null
            var nextWaveAt = 0L
            var missedCaptures = 0

            suspend fun <T> poll(selected: Page, transfer: suspend () -> T): T? {
                try {
                    return withContext(Dispatchers.IO) { transfer() }
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (failure: Exception) {
                    if (selected != Page.OSC) throw failure
                }
                // Preserve the current display, but discard gestures based on the old ranges.
                recoveringScope = true
                measurements.clearReadings()
                slowHeader = null
                scopeRefreshing = true
                adjustments.clear()
                settlingChannels.clear()
                try {
                    delay(250)
                    val frame = withContext(Dispatchers.IO) { wire.awaitScopeFrame() }
                    if (requested == null && frame != null) {
                        publishScope(frame)
                        lastModeCheck = System.nanoTime()
                        onRead(frame.timebase)
                    } else {
                        lastModeCheck = System.nanoTime() - 5_000_000_000L
                    }
                } finally {
                    recoveringScope = false
                    scopeRefreshing = false
                }
                return null
            }

            while (isActive) {
                // Keep diagnostic queries on the same USB owner as acquisition.
                device.pending?.let { query ->
                    val response = withContext(Dispatchers.IO) { wire.exchange(query.command) }
                    device.complete(query, response)
                    if (query == DeviceQuery.REFRESH) {
                        lastModeCheck = System.nanoTime() - 5_000_000_000L
                        slowHeader = null
                    }
                }
                val target = requested
                if (target != null && !generator.queued && pending == null) {
                    val actual = withContext(Dispatchers.IO) { wire.switchPage(target) }
                    if (requested != target) continue
                    requested = null
                    if (actual != target) {
                        select(actual)
                        issue = "切换未完成，当前为${actual.label}"
                    }
                }
                val selected = page
                val settings = (content as? Content.Waveform)?.settings
                val signalChange = generator.begin()
                val change = signalChange ?: settings?.next
                if (target != null || change != null || selected != Page.OSC) slowHeader = null
                val request = pending
                if (change != null) {
                    val problem = withContext(Dispatchers.IO) {
                        wire.applySetting(change) {
                            isActive && (signalChange == null || generator.isActive(signalChange))
                        }
                    }
                    if (signalChange != null && (requested != null || !generator.isActive(signalChange))) {
                        generator.complete(signalChange)
                        if (problem != null) issue = problem
                        continue
                    }
                    if (requested != null) continue
                    if (problem != null) issue = problem
                    if (change == scopeAutoSet && problem == null) {
                        settlingChannels.clear()
                        adjustments.clear()
                        delay(1500)
                        val frame = withContext(Dispatchers.IO) { wire.awaitScopeFrame() }
                        settings?.complete(change, rejected = false)
                        if (frame != null && requested == null) {
                            publishScope(frame)
                            lastModeCheck = System.nanoTime()
                            onRead(frame.timebase)
                            continue
                        }
                    } else {
                        settings?.complete(change, rejected = problem != null)
                    }
                    // Keep the USB owner serial, without waiting for a full waveform
                    // between setting writes. Each write still gets its own readback.
                    if (settings != null && requested == null) scopeRefreshing = true
                    if (settings?.queued == true && problem == null) continue
                }
                if (request != null) {
                    val (before, action) = request
                    val after = withContext(Dispatchers.IO) { meter.execute(before, action) }
                    if (requested == null && !action.matches(after)) issue = "仪表未确认操作，请重试"
                    if (requested == null && after.function != null) receive(after)
                    pending = null
                }
                if (requested != null) continue
                val liveFrame = (content as? Content.Waveform)?.screen
                val adjustment = if (selected == Page.OSC && liveFrame != null) adjustments.begin() else null
                // An idle OSC preview can discover a front-panel mode switch on the next slow poll.
                // Every adjustment still gets a fresh mode check immediately before its write.
                if (selected != Page.OSC || liveFrame == null || adjustment != null || change != null ||
                    System.nanoTime() - lastModeCheck >= 5_000_000_000L) {
                    val actual = poll(selected) { Page.valueOf(wire.exchange(":MODe?")) } ?: continue
                    lastModeCheck = System.nanoTime()
                    if (requested != null) continue
                    if (actual != selected) {
                        select(actual)
                        continue
                    }
                }
                val summary = when (selected) {
                    Page.DMM -> {
                        val next = withContext(Dispatchers.IO) { meter.read() }
                        if (requested != null || next.function == null) continue
                        // A poll already in flight when HOLD was tapped must not replace the visible reading.
                        if (pending?.second?.command == ":DMM:HOLD ON") continue
                        val sample = receive(next)
                        val shown = if (rawMode) sample.raw else sample.display
                        val prefix = when {
                            shown.hold -> "保持 · "
                            !rawMode && sample.nearZero -> "近零 · "
                            else -> ""
                        }
                        "$prefix${shown.value} ${shown.unit}"
                    }
                    Page.OSC -> {
                        val before = adjustments.confirmed ?: liveFrame
                        val command = if (adjustment != null && before != null) adjustment.setting(before) else null
                        val movedHorizontally = adjustment is ScopeAdjustment.Move &&
                            adjustment.axis == ScopeDeviceAxis.TIME && command != null
                        val (header, blocked) = poll(selected) {
                            val channel = if (command != null) adjustment?.axis?.takeIf { it.channel != null } else null
                            val channelOff = if (adjustment is ScopeAdjustment.Trigger && command != null) {
                                val fresh = wire.scopeHeader()
                                val index = requireNotNull(adjustment.axis.channel)
                                val expected = requireNotNull(before).channels[index]
                                val current = fresh.settings.channels[index]
                                if (fresh.settings.source != adjustment.axis.name ||
                                    current.scale != expected.scale || current.probe != expected.probe ||
                                    current.offset != expected.offset) {
                                    return@poll fresh to false
                                }
                                !fresh.enabled[index]
                            } else channel != null && !wire.exchange("${channel.prefix}:DISPlay?").equals("ON", true)
                            if (command != null && !channelOff) {
                                wire.writeSetting(command)
                            }
                            var head = wire.scopeHeader()
                            if (adjustment != null && command != null && !channelOff) {
                                var deadline = System.nanoTime() + 350_000_000L
                                var retry = movedHorizontally
                                while (requested == null && !adjustment.matches(head.settings, command)) {
                                    if (System.nanoTime() >= deadline) {
                                        if (!retry || head.settings.horizontalOffset != before?.horizontalOffset ||
                                            wire.exchange(":MODe?") != "OSC" || requested != null) break
                                        retry = false
                                        wire.writeSetting(command)
                                        deadline = System.nanoTime() + 350_000_000L
                                    }
                                    delay(25)
                                    head = wire.scopeHeader()
                                }
                            }
                            head to channelOff
                        } ?: continue
                        if (requested != null) continue
                        if (adjustment is ScopeAdjustment.Move && command != null && !blocked) {
                            adjustment.axis.channel?.let {
                                settlingChannels.add(it)
                                lastVerticalWrite = System.nanoTime()
                            }
                        }
                        if (adjustment != null) adjustments.complete(header.settings)
                        if (adjustment != null && command != null && !adjustments.awaiting(adjustment.axis)) {
                            if (blocked) issue = "通道已关闭"
                            else if (adjustment is ScopeAdjustment.Move && before != null &&
                                adjustment.horizontalLimit(before, header.settings)) {
                                issue = "水平移动已到极限"
                            } else if (!adjustment.matches(header.settings, command)) {
                                issue = "已按仪器回读更新"
                            }
                        }
                        // A horizontal move needs its waveform read before the next offset command.
                        // Let a verified trigger frame reach the screen even during a continuous drag.
                        val triggerFrame = adjustment is ScopeAdjustment.Trigger && header.postTriggerMillis() < 1000
                        val interrupted = { requested != null || settings?.queued == true ||
                            (!movedHorizontally && adjustments.interruptsCapture(triggerFrame)) }
                        // Poll settings during a long acquisition so panel changes and
                        // gestures can interrupt the wait without requesting partial data.
                        val previous = slowHeader
                        val remaining = (nextWaveAt - System.nanoTime()) / 1_000_000L
                        if (previous != null && adjustment == null && remaining > 0 &&
                            previous.enabled == header.enabled && previous.slowMove == header.slowMove &&
                            previous.settings.runStatus == header.settings.runStatus &&
                            previous.settings.sameSetup(header.settings)) {
                            withTimeoutOrNull(minOf(remaining, 200L)) { snapshotFlow(interrupted).first { it } }
                            continue
                        }
                        slowHeader = null
                        // Allow the analog front end to settle. A new drag can preempt the wait.
                        val waitMillis = 250L - (System.nanoTime() - lastVerticalWrite) / 1_000_000L
                        val waitForSamples = settlingChannels.isNotEmpty() && waitMillis > 0 && !movedHorizontally
                        if (waitForSamples) {
                            withTimeoutOrNull(waitMillis) { snapshotFlow(interrupted).first { it } }
                        }
                        if (interrupted()) continue
                        val captureHeader = if (waitForSamples) {
                            poll(selected) { wire.scopeHeader() } ?: continue
                        } else header
                        val acquisition = captureHeader.postTriggerMillis()
                        val requestedMetrics = if (adjustment == null) measurements.requests(captureHeader) else emptyList()
                        val budget = when {
                            acquisition >= 1000 -> requestedMetrics.size
                            measurements.open -> 2
                            else -> 1
                        }
                        var readings: Map<ScopePin, String>? = emptyMap()
                        val frame = poll(selected) {
                            wire.readWaveform(captureHeader, {
                                if (requestedMetrics.isNotEmpty()) {
                                    readings = wire.readScopeMetrics(requestedMetrics.take(budget), interrupted)
                                }
                            }, interrupted)
                        }
                        if (frame == null) {
                            if (acquisition >= 1000 && !interrupted() && ++missedCaptures >= 4) {
                                // Shift phase only after back-to-back reads miss a completion.
                                missedCaptures = 0
                                withTimeoutOrNull(350) { snapshotFlow(interrupted).first { it } }
                            }
                            continue
                        }
                        missedCaptures = 0
                        if (requested != null || settings?.queued == true || adjustments.interruptsCapture(triggerFrame)) continue
                        // A real signal change can prevent a match. Bound the hold on the previous frame.
                        if (liveFrame != null && settlingChannels.isNotEmpty() &&
                            System.nanoTime() - lastVerticalWrite < 500_000_000L &&
                            (movedHorizontally && waitMillis > 0 ||
                                settlingChannels.any { !frame.channels[it].followsOffset(liveFrame.channels[it]) })) {
                            withTimeoutOrNull(25) { snapshotFlow(interrupted).first { it } }
                            continue
                        }
                        settlingChannels.clear()
                        measurements.accept(frame, liveFrame, requestedMetrics, readings)
                        publishScope(frame)
                        if (frame.running && acquisition >= 1000 && frame.channels.any { it.data.size == 600 }) {
                            // Start the blocking read about half a second before the right edge.
                            slowHeader = captureHeader
                            nextWaveAt = System.nanoTime() + (acquisition - 500) * 1_000_000L
                        }
                        if (expandOnScope) {
                            expanded = true
                            expandOnScope = false
                        }
                        frame.timebase
                    }
                    Page.AG -> {
                        val gen = withContext(Dispatchers.IO) { wire.generator() }
                        if (requested != null) continue
                        if (signalChange != null) generator.complete(signalChange)
                        generator.reconcile(gen, signalChange)?.let { issue = it }
                        content = Content.Signal(gen)
                        gen.description
                    }
                }
                onRead(summary)
                if (selected == Page.AG && !generator.queued) {
                    withTimeoutOrNull(260) {
                        snapshotFlow { generator.queued || requested != null || device.pending != null }.first { it }
                    }
                } else if (selected == Page.DMM && pending == null) delay(260)
            }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (error: Exception) {
            ensureActive()
            if (attempt != link.revision) return@LaunchedEffect
            select(page)
            requested = null
            pending = null
            link.fail(error)
        } finally {
            try {
                withContext(NonCancellable + Dispatchers.IO) { opened?.close() }
            } finally {
                link.owner.unlock()
            }
        }
    }
    InstrumentTheme {
        val scope = content as? Content.Waveform
        val waveform = scope?.takeIf { expanded && connected }
        val view = rememberScopeView(measurements, scope.takeUnless { expanded })
        val message = when {
            recoveringScope -> "正在恢复波形同步…"
            scope?.settings?.next == scopeAutoSet -> "AUTO 正在调整量程和触发…"
            else -> issue
        }
        Box(
            Modifier.fillMaxSize().background(MaterialTheme.colors.background)
                .then(if (waveform == null) contentModifier else Modifier),
            contentAlignment = Alignment.TopCenter
        ) {
            if (!connected) {
                ConnectionScreen(link, returnToPreview, usbOverlay)
            } else if (waveform != null) {
                scopeWindow {
                    if (measurements.open) measurements.open = false else expanded = false
                }
                ScopeDetail(waveform.screen, waveform.settings.queued || scopeRefreshing, { expanded = false },
                    adjustments, scopeControlModifier, measurements, waveform.settings.targets) { sendScope(waveform, it) }
                if (message != null) OperationToast(message, Modifier.align(Alignment.BottomCenter))
            } else InstrumentFrame(page, connected, select = { tab ->
                select(tab, keepStop = true)
                requested = tab
            }, device = device, disconnect = link::home,
                notice = message, running = scope?.screen?.running,
                syncing = (page == Page.OSC && !scope?.settings?.targets.isNullOrEmpty()) ||
                    (page == Page.AG && generator.queued),
                onResumeScope = if (scope != null && !recoveringScope && !scopeRefreshing) ({
                    if (!scope.screen.running && scope.settings.targets.isEmpty()) {
                        view.setAcquisition(true) { sendScope(scope, it) }
                    }
                }) else null) {
                AnimatedContent(
                    targetState = content,
                    modifier = Modifier.fillMaxSize(),
                    contentKey = { if (it is Content.Loading) it.page else it::class },
                    transitionSpec = {
                        (fadeIn(tween(220)) togetherWith fadeOut(tween(150))).using(null)
                    },
                    label = "Instrument fade"
                ) { visible ->
                    when (visible) {
                        is Content.Loading -> InstrumentSkeleton(visible.page)
                        is Content.Waveform -> ScopeView(visible.controls, { sendScope(visible, it) }, view,
                            targets = visible.settings.targets, measurements = measurements, section = scopeSection,
                            liveFrame = { visible.screen }, adjustments = adjustments) {
                            expanded = content is Content.Waveform
                        }
                        is Content.Signal -> GeneratorView(generator.target(visible.generator),
                            actual = visible.generator, stopping = generator.stopping) {
                            if (content is Content.Signal && requested == null) {
                                issue = null
                                generator.enqueue(it)
                            }
                        }
                        is Content.MeterData -> MeterView(visible.sample, visible.tick, pending != null,
                            rawMode, { rawMode = it }, capture != null, result, ::setCapture) { action ->
                            if (content is Content.MeterData && pending == null) {
                                issue = null
                                pending = visible.sample.raw to action
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun OperationToast(message: String, modifier: Modifier = Modifier) {
    val shape = MaterialTheme.shapes.small
    Text(message, modifier.padding(horizontal = 16.dp, vertical = 14.dp).widthIn(max = 380.dp)
        .shadow(4.dp, shape).background(MaterialTheme.colors.onSurface, shape)
        .padding(horizontal = 16.dp, vertical = 10.dp)
        .semantics { liveRegion = LiveRegionMode.Polite },
        color = MaterialTheme.colors.surface, style = MaterialTheme.typography.body2, textAlign = TextAlign.Center)
}

@Composable
fun MeterView(sample: MeterSample, tick: Int, busy: Boolean, rawMode: Boolean,
              selectRaw: (Boolean) -> Unit, captureEnabled: Boolean, result: CaptureResult?,
              setCapture: (Boolean) -> Unit, send: (Action) -> Unit) {
    val state = if (rawMode) sample.raw else sample.display
    val fn = state.function ?: return
    val actions = state.actions()
    val ranges = actions.filter { it.targetRange != null }
    var menuOpen by remember(fn, state.hold, busy) { mutableStateOf(false) }
    InstrumentLayout(display = {
        InstrumentDisplay {
            BoxWithConstraints(Modifier.fillMaxWidth().heightIn(min = 48.dp), contentAlignment = Alignment.CenterStart) {
                val menuWidth = maxWidth
                val functionMenu = @Composable {
                    MeasurementMenu(fn, menuWidth, !busy && !state.hold, menuOpen, { menuOpen = it }) { target ->
                        actions.find { it.title == target.title }?.let(send)
                    }
                }
                val rangeLabel = @Composable {
                    if (ranges.isNotEmpty()) {
                        key(fn, state.input) {
                            MeterRangeMenu(state.range, ranges, enabled = !busy) { action ->
                                if (!action.matches(state)) send(action)
                            }
                        }
                    } else {
                        val label = if (state.adjustable && state.auto) "自动  ${state.range}" else state.range
                        Text(label, color = muted, fontSize = 14.sp)
                    }
                }
                if (maxWidth.value < 200 * LocalDensity.current.fontScale) {
                    Column {
                        functionMenu()
                        Box(Modifier.fillMaxWidth().heightIn(min = 48.dp), contentAlignment = Alignment.CenterEnd) { rangeLabel() }
                    }
                } else {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.weight(1f)) { functionMenu() }
                        rangeLabel()
                    }
                }
            }
            val status = when {
                busy -> "切换中"
                state.hold -> "保持"
                rawMode -> "实时"
                sample.nearZero -> "近零"
                sample.stable -> "稳定"
                else -> "实时"
            }
            Column(if (menuOpen) Modifier.blur(20.dp, BlurredEdgeTreatment.Unbounded) else Modifier) {
                BoxWithConstraints(Modifier.fillMaxWidth()) {
                    val value = state.value
                    val scale = LocalDensity.current.fontScale
                    val unitSize = minOf(26f * scale, maxWidth.value * .1f)
                    val available = maxWidth.value - unitSize * (state.unit.length + .5f)
                    val size = minOf(84f * scale, available / (maxOf(6, value.removePrefix("-").length) * .65f + .46f))
                    val readoutHeight = minOf(84f * scale, maxWidth.value / 4.36f) * 1.24f
                    Row(Modifier.fillMaxWidth().height(readoutHeight.dp).clearAndSetSemantics { contentDescription = "$value ${state.unit}" },
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically) {
                        val font = (size / scale).sp
                        if (value.toDoubleOrNull() == null) {
                            Text(value, fontSize = font, fontWeight = FontWeight.SemiBold, maxLines = 1)
                            return@Row
                        }
                        val digits = value.removePrefix("-")
                        val sign = if (value.startsWith("-")) "-" else ""
                        key(fn, state.unit, state.range, state.rel) {
                            Box(Modifier.width((size * .42f).dp), contentAlignment = Alignment.Center) {
                                Text(sign, fontSize = font)
                            }
                            for (digit in digits) {
                                val width = if (digit == '.') .28f else .63f
                                Crossfade(digit, Modifier.width((size * width).dp), tween(130), label = "Digit") {
                                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                                        Text(it.toString(), fontSize = font, fontWeight = FontWeight.SemiBold, maxLines = 1)
                                    }
                                }
                            }
                            Text(" " + state.unit, color = accent, fontWeight = FontWeight.Medium, fontSize = (unitSize / scale).sp)
                        }
                    }
                }
                key(rawMode, fn, state.input, state.rel) {
                    MeterTrend(state, tick, sample.nearZero && !rawMode)
                }
                MeterFooter(status + if (state.rel) " · REL" else "", rawMode, selectRaw)
            }
        }
    }) {
        MeterTools(actions, state, busy, send)
        CapturePanel(captureEnabled, result, setCapture)
    }
}

@Composable
internal fun CapturePanel(enabled: Boolean, result: CaptureResult?, setCapture: (Boolean) -> Unit) {
    Group {
        KeyValue("自动捕获") {
            Crossfade(result?.unit, animationSpec = tween(150), label = "捕获单位") { unit ->
                if (unit != null) Text(unit, color = muted, fontSize = 14.sp)
            }
            InstrumentSwitch("自动捕获", enabled, change = setCapture)
        }
        AnimatedVisibility(
            visible = enabled,
            enter = expandVertically(tween(260), expandFrom = Alignment.Top) + fadeIn(tween(190)),
            exit = shrinkVertically(tween(220), shrinkTowards = Alignment.Top) + fadeOut(tween(160))
        ) {
            // Stopping capture clears the live result immediately. Keep the last frame only for the exit.
            var last by remember { mutableStateOf(result) }
            if (enabled) SideEffect { last = result }
            CaptureDetails(if (enabled) result else last, enabled, setCapture)
        }
    }
}

@Composable
private fun CaptureDetails(result: CaptureResult?, enabled: Boolean, setCapture: (Boolean) -> Unit) {
    Column(Modifier.fillMaxWidth()) {
        Hairline()
        BoxWithConstraints(Modifier.fillMaxWidth().padding(vertical = 14.dp)) {
            val columns = if (maxWidth.value >= 296 * LocalDensity.current.fontScale) 4 else 2
            val stats = listOf("最小" to result?.min, "平均" to result?.average,
                "最大" to result?.max, "波动" to result?.spread)
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                for (row in stats.chunked(columns)) {
                    Row {
                        for ((label, value) in row) {
                            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(label, color = muted, fontSize = 13.sp)
                                Text(value ?: "—", Modifier.padding(top = 4.dp),
                                    fontSize = 15.sp, fontWeight = FontWeight.Medium, color = if (value == null) muted else ink)
                            }
                        }
                    }
                }
            }
        }
        Button(onClick = { setCapture(true) }, enabled = enabled,
            shape = androidx.compose.foundation.shape.RoundedCornerShape(50),
            modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp).heightIn(min = 50.dp),
            elevation = null, colors = ButtonDefaults.buttonColors(
                backgroundColor = accent, contentColor = MaterialTheme.colors.onPrimary,
                disabledBackgroundColor = accent, disabledContentColor = MaterialTheme.colors.onPrimary)) {
            Text("重置", fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun MeterTools(actions: List<Action>, state: Reading, busy: Boolean, send: (Action) -> Unit) {
    Surface(shape = panelShape, color = MaterialTheme.colors.surface, border = BorderStroke(1.dp, panelLine)) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val scale = LocalDensity.current.fontScale
            val perRow = when {
                maxWidth.value >= 280 * scale + 24 -> 4
                maxWidth.value >= 130 * scale + 16 -> 2
                else -> 1
            }
            Column(Modifier.padding(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                for (row in MeterTool.entries.chunked(perRow)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        for (tool in row) {
                            val action = actions.find { it.targetRange == null && tool.matches(it.command) }
                            val label = when (action?.title) {
                                null -> when {
                                    tool == MeterTool.INPUT -> state.inputAction()?.title ?: tool.label
                                    tool == MeterTool.RANGE && state.auto && state.adjustable -> "手动换挡"
                                    else -> tool.label
                                }
                                "保持 HOLD", "相对 REL" -> tool.label
                                else -> action.title
                            }
                            val enabled = action != null && !busy
                            val color = if (enabled) accent else muted.copy(alpha = .65f)
                            Column(Modifier.weight(1f).background(color.copy(alpha = if (enabled) .065f else .02f),
                                MaterialTheme.shapes.small).clickable(enabled = enabled, role = Role.Button,
                                onClickLabel = action?.title) { action?.let(send) }
                                .height(maxOf(76f, 50f + 22f * scale).dp).padding(vertical = 8.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterVertically)) {
                                MeterToolIcon(tool, action?.command == ":DMM:HOLD OFF", color)
                                Text(label, color = color, fontSize = 14.sp, textAlign = TextAlign.Center)
                            }
                        }
                    }
                }
            }
        }
    }
}

private enum class MeterTool(val label: String, val matches: (String) -> Boolean) {
    HOLD("保持", { it.startsWith(":DMM:HOLD") }),
    REL("相对", { it.startsWith(":DMM:REL") }),
    RANGE("自动换挡", { it == ":DMM:AUTo ON" || it == ":DMM:RANGe ON" }),
    INPUT("切换单位", { it.startsWith(":DMM:RANGe ") && it != ":DMM:RANGe ON" })
}

@Composable
private fun MeterToolIcon(tool: MeterTool, resume: Boolean, color: Color) {
    Canvas(Modifier.size(24.dp)) {
        val unit = size.width / 24f
        fun line(x: Int, y: Int, endX: Int, endY: Int, width: Float = 1.8f) {
            drawLine(color, Offset(x * unit, y * unit), Offset(endX * unit, endY * unit),
                width * unit, StrokeCap.Round)
        }
        when (tool) {
            MeterTool.HOLD -> {
                drawCircle(color, 10 * unit, style = Stroke(1.7f * unit))
                if (!resume) {
                    line(10, 8, 10, 16, 2.4f)
                    line(14, 8, 14, 16, 2.4f)
                } else {
                    line(10, 8, 16, 12)
                    line(16, 12, 10, 16)
                    line(10, 16, 10, 8)
                }
            }
            MeterTool.REL -> {
                line(12, 3, 2, 20)
                line(2, 20, 22, 20)
                line(22, 20, 12, 3)
            }
            MeterTool.RANGE -> {
                for (y in listOf(5, 12, 19)) {
                    val knob = if (y == 12) 16 else 8
                    line(2, y, knob - 3, y)
                    line(knob + 3, y, 22, y)
                    drawCircle(color, 2.6f * unit, Offset(knob * unit, y * unit), style = Stroke(1.7f * unit))
                }
            }
            MeterTool.INPUT -> {
                line(3, 8, 21, 8)
                line(17, 4, 21, 8)
                line(3, 16, 21, 16)
                line(3, 16, 7, 20)
            }
        }
    }
}

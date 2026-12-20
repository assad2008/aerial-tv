package app.orchard.tv.ui.device

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import app.orchard.tv.BuildConfig
import app.orchard.tv.R
import app.orchard.tv.settings.AerialSettings
import app.orchard.tv.settings.Effects
import app.orchard.tv.system.CapacityFormat
import app.orchard.tv.system.CodecCapabilities
import app.orchard.tv.system.CodecCombo
import app.orchard.tv.system.CodecEntry
import app.orchard.tv.system.CodecReport
import app.orchard.tv.system.CodecState
import app.orchard.tv.system.DecoderKind
import app.orchard.tv.system.DeviceInfoRepository
import app.orchard.tv.system.DisplayReading
import app.orchard.tv.system.HardwareInfo
import app.orchard.tv.system.HomeStatus
import app.orchard.tv.system.LanInfo
import app.orchard.tv.system.LanState
import app.orchard.tv.system.NetKind
import app.orchard.tv.system.NetworkStatus
import app.orchard.tv.system.OutputDevice
import app.orchard.tv.system.Receivers
import app.orchard.tv.system.SizeUnit
import app.orchard.tv.system.Sounds
import app.orchard.tv.ui.components.PanelCard
import app.orchard.tv.ui.components.PanelCardDivider
import app.orchard.tv.ui.components.PanelItem
import app.orchard.tv.ui.components.PanelKeyTarget
import app.orchard.tv.ui.components.SplitPanel
import app.orchard.tv.ui.components.SplitPanelState
import app.orchard.tv.ui.components.smoothBorder
import app.orchard.tv.ui.theme.Glyph
import app.orchard.tv.ui.theme.GlyphIcon
import app.orchard.tv.ui.theme.LocalReducedMotion
import app.orchard.tv.ui.theme.Motion
import app.orchard.tv.ui.theme.Palette
import app.orchard.tv.ui.theme.Type
import app.orchard.tv.wallpaper.AerialStream
import app.orchard.tv.wallpaper.ScreensaverMode
import app.orchard.tv.weather.WeatherKind
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import java.util.Locale
import kotlin.math.roundToInt

private val DeviceCategories = listOf(
    DeviceInfoCategory.Overview to Triple("overview", Glyph.Grid, R.string.device_tab_overview),
    DeviceInfoCategory.Hardware to Triple("hardware", Glyph.Chip, R.string.device_tab_hardware),
    DeviceInfoCategory.Network to Triple("network", Glyph.Wifi, R.string.device_tab_network),
    DeviceInfoCategory.Display to Triple("display", Glyph.Display, R.string.device_tab_display),
    DeviceInfoCategory.Diagnostics to Triple("diagnostics", Glyph.Pulse, R.string.device_tab_diagnostics),
)

private data class InfoRow(val label: String, val value: String, val small: Boolean = false)
private data class InfoPage(
    val summaryLabel: String,
    val summaryValue: String,
    val summaryTrailing: String? = null,
    val rows: List<InfoRow>,
)

/**
 * Home → Control Center → Device Information: a read-only split panel with five categories. The
 * overview is short and keeps focus in the left column; the other categories show a summary and up
 * to six rows, with further details on pages reached by Right and flipped with Up/Down.
 */
@Composable
fun DeviceInfoPanel(
    visible: Boolean,
    category: DeviceInfoCategory = DeviceInfoCategory.Overview,
    network: NetworkStatus = NetworkStatus(),
    active: Boolean,
    onDismiss: () -> Unit,
    onSettled: (Boolean) -> Unit = {},
) {
    val context = LocalContext.current
    val state = remember { DeviceInfoState(context.applicationContext) }
    val panelState = remember { SplitPanelState() }
    var cat by remember { mutableStateOf(category) }
    var detailPage by remember { mutableIntStateOf(0) }
    var panelSettled by remember { mutableStateOf(false) }
    val rightFocus = remember { FocusRequester() }
    var focusRightPending by remember { mutableStateOf(false) }
    val resources = context.resources

    val categories = DeviceCategories.map { (c, meta) ->
        PanelItem(id = c.id, label = resources.getString(meta.third), glyph = meta.second)
    }

    // Reset to the requested category whenever the panel opens; switching category shows page 1.
    LaunchedEffect(visible, category) {
        cat = category
        detailPage = 0
        focusRightPending = false
    }
    LaunchedEffect(cat) { detailPage = 0 }
    // On first settling (opening the panel) focus the selected category in the left column.
    LaunchedEffect(visible, panelSettled) {
        if (visible && panelSettled) {
            withFrameNanos { }
            if (detailPage == 0) panelState.focusLeft(cat.id)
        }
    }

    // Static hardware/memory/storage once on open; other categories load their own details when
    // first shown (display, decoders, diagnostics).
    LaunchedEffect(visible) {
        if (!visible) return@LaunchedEffect
        state.loadStatic()
        state.refreshLan()
    }
    LaunchedEffect(visible, network) {
        if (visible) state.refreshLan()
    }

    // Timers only while this page is visible, foregrounded and showing the fields.
    LaunchedEffect(visible, active, cat) {
        if (!visible || !active) return@LaunchedEffect
        when (cat) {
            DeviceInfoCategory.Overview -> {
                while (isActive) {
                    delay(DeviceInfoState.MEMORY_INTERVAL_MS)
                    state.refreshMemory()
                }
            }
            DeviceInfoCategory.Diagnostics -> {
                while (isActive) {
                    delay(DeviceInfoState.DIAGNOSTICS_INTERVAL_MS)
                    state.refreshMemory()
                    state.refreshDiagnostics()
                }
            }
            else -> Unit
        }
    }
    LaunchedEffect(visible, active, cat) {
        if (!visible || !active) return@LaunchedEffect
        when (cat) {
            DeviceInfoCategory.Overview -> {
                while (isActive) {
                    delay(DeviceInfoState.STORAGE_INTERVAL_MS)
                    state.refreshStorage()
                }
            }
            DeviceInfoCategory.Hardware -> {
                while (isActive) {
                    delay(DeviceInfoState.UPTIME_INTERVAL_MS)
                    state.refreshUptime()
                }
            }
            else -> Unit
        }
    }
    // Network: traffic is sampled only in this category and only while visible and active; leaving
    // stops the loop and clears the baseline.
    LaunchedEffect(visible, active, cat) {
        if (!visible || !active || cat != DeviceInfoCategory.Network) {
            if (cat != DeviceInfoCategory.Network) state.resetTraffic()
            return@LaunchedEffect
        }
        state.resetTraffic()
        state.refreshLan()
        try {
            while (isActive) {
                if (state.lan?.state == LanState.Connected) state.sampleTraffic() else state.resetTraffic()
                delay(DeviceInfoState.TRAFFIC_INTERVAL_MS)
            }
        } finally {
            state.resetTraffic()
        }
    }
    // Wi-Fi signal and network name are re-read every 5 s while the network category is visible.
    LaunchedEffect(visible, active, cat) {
        if (!visible || !active || cat != DeviceInfoCategory.Network) return@LaunchedEffect
        while (isActive) {
            delay(DeviceInfoState.SIGNAL_INTERVAL_MS)
            if (state.lan?.state == LanState.Connected) state.refreshLan()
        }
    }
    LaunchedEffect(visible, active, cat) {
        if (!visible || !active) return@LaunchedEffect
        when (cat) {
            DeviceInfoCategory.Overview -> {
                state.refreshMemory()
                state.refreshStorage()
            }
            DeviceInfoCategory.Hardware -> {
                state.refreshUptime()
                state.refreshExternalVolumes()
                state.loadGpu()
            }
            DeviceInfoCategory.Network -> state.refreshLan()
            DeviceInfoCategory.Display -> {
                state.refreshDisplay()
                if (state.codecs.state == CodecState.Loading) state.loadCodecs()
            }
            DeviceInfoCategory.Diagnostics -> {
                state.refreshMemory()
                state.refreshDiagnostics()
            }
        }
    }
    // Mount changes refresh storage (and external volumes on Hardware) while the panel is visible.
    var mountTick by remember { mutableIntStateOf(0) }
    DisposableEffect(visible, active, cat) {
        if (!visible || !active || (cat != DeviceInfoCategory.Overview && cat != DeviceInfoCategory.Hardware)) {
            return@DisposableEffect onDispose { }
        }
        val receiver = object : android.content.BroadcastReceiver() {
            override fun onReceive(context: android.content.Context, intent: android.content.Intent) { mountTick++ }
        }
        val filter = android.content.IntentFilter().apply {
            addAction(android.content.Intent.ACTION_MEDIA_MOUNTED)
            addAction(android.content.Intent.ACTION_MEDIA_UNMOUNTED)
            addAction(android.content.Intent.ACTION_MEDIA_EJECT)
            addAction(android.content.Intent.ACTION_MEDIA_REMOVED)
            addDataScheme("file")
        }
        val ok = runCatching {
            Receivers.register(context.applicationContext, receiver, filter, ContextCompat.RECEIVER_EXPORTED)
        }.isSuccess
        onDispose { if (ok) runCatching { context.applicationContext.unregisterReceiver(receiver) } }
    }
    LaunchedEffect(mountTick) {
        if (mountTick > 0) {
            state.refreshStorage()
            state.refreshExternalVolumes()
        }
    }

    // Display changes (mode, HDR) refresh the display reading; debounced to merge bursts.
    var displayTick by remember { mutableIntStateOf(0) }
    DisposableEffect(visible) {
        if (!visible) return@DisposableEffect onDispose { }
        val receiver = object : android.content.BroadcastReceiver() {
            override fun onReceive(context: android.content.Context, intent: android.content.Intent) { displayTick++ }
        }
        val filter = android.content.IntentFilter().apply {
            addAction(android.content.Intent.ACTION_CONFIGURATION_CHANGED)
            addAction("android.hardware.display.action.DISPLAY_CHANGED")
        }
        val ok = runCatching {
            Receivers.register(context.applicationContext, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        }.isSuccess
        onDispose { if (ok) runCatching { context.applicationContext.unregisterReceiver(receiver) } }
    }
    LaunchedEffect(displayTick) {
        if (displayTick > 0) {
            delay(300)
            if (visible) state.refreshDisplay()
        }
    }

    val pages = when (cat) {
        DeviceInfoCategory.Overview -> emptyList()
        DeviceInfoCategory.Hardware -> hardwarePages(state)
        DeviceInfoCategory.Network -> networkPages(state)
        DeviceInfoCategory.Display -> displayPages(state)
        DeviceInfoCategory.Diagnostics -> diagnosticsPages(state)
    }

    // If a refresh removes the detail pages while focus is on them, return to the left column.
    LaunchedEffect(pages.size) {
        if (detailPage > 0) {
            if (pages.size <= 1) {
                detailPage = 0
                panelState.focusLeft(cat.id)
            } else if (detailPage > pages.lastIndex) {
                detailPage = pages.lastIndex
            }
        }
    }

    // Move focus into the detail pages only when the category has some; a read-only short page
    // leaves focus in the left column.
    LaunchedEffect(panelState.enterRightRequest) {
        if (panelState.enterRightRequest == 0 || !visible) return@LaunchedEffect
        if (pages.size <= 1) {
            Sounds.limit()
            return@LaunchedEffect
        }
        detailPage = 1.coerceAtMost(pages.lastIndex)
        focusRightPending = true
    }
    LaunchedEffect(detailPage, focusRightPending, pages.size) {
        if (focusRightPending && detailPage > 0) {
            withFrameNanos { }
            runCatching { rightFocus.requestFocus() }
            focusRightPending = false
        }
    }

    fun exitDetail() {
        detailPage = 0
        panelState.focusLeft(cat.id)
    }

    BackHandler(enabled = visible) {
        when {
            detailPage > 0 -> exitDetail()
            !panelState.leftFocused -> panelState.focusLeft(cat.id)
            else -> onDismiss()
        }
    }

    SplitPanel(
        visible = visible,
        state = panelState,
        title = stringResource(R.string.device_title),
        categories = categories,
        selected = cat.id,
        onSelect = { id ->
            val next = DeviceInfoCategory.entries.firstOrNull { it.id == id } ?: cat
            if (next != cat) {
                cat = next
                detailPage = 0
            }
        },
        onSettled = { settled ->
            panelSettled = settled
            onSettled(settled)
        },
        footerText = {
            BasicText(
                stringResource(R.string.device_version_footer, BuildConfig.VERSION_NAME.substringBefore('-')),
                style = Type.RowText.copy(color = Palette.OnPanelSecondary, fontSize = 16.sp, fontWeight = FontWeight.W500),
                modifier = Modifier.padding(start = 4.dp),
            )
        },
        onDismissOutside = onDismiss,
    ) { _, settled ->
        val reduced = LocalReducedMotion.current || AerialSettings.lite
        AnimatedContent(
            targetState = cat,
            transitionSpec = {
                if (reduced) {
                    (fadeIn(tween(80)) togetherWith fadeOut(tween(80))).using(SizeTransform { _, _ -> tween(0) })
                } else {
                    (fadeIn(tween(130, easing = Motion.EaseOut)) togetherWith fadeOut(tween(110, easing = Motion.EaseOut)))
                        .using(SizeTransform { _, _ -> tween(0) })
                }
            },
            label = "device-category",
        ) { shown ->
            if (shown == DeviceInfoCategory.Overview) {
                OverviewPage(state)
            } else {
                val shownPages = if (shown == cat) pages else emptyList()
                val pageIndex = detailPage.coerceIn(0, (shownPages.size - 1).coerceAtLeast(0))
                val page = shownPages.getOrNull(pageIndex)
                if (page != null) {
                    DetailPage(
                        title = stringResource(DeviceCategoryTitle(shown)),
                        pages = shownPages,
                        pageIndex = pageIndex,
                        rightFocus = rightFocus,
                        rightFocused = !panelState.leftFocused && detailPage > 0,
                        onKey = { code, action ->
                            if (action != android.view.KeyEvent.ACTION_DOWN) return@DetailPage false
                            when (code) {
                                android.view.KeyEvent.KEYCODE_DPAD_UP -> {
                                    if (detailPage > 1) detailPage-- else Sounds.limit()
                                    true
                                }
                                android.view.KeyEvent.KEYCODE_DPAD_DOWN -> {
                                    if (detailPage in 1 until shownPages.lastIndex) detailPage++ else Sounds.limit()
                                    true
                                }
                                android.view.KeyEvent.KEYCODE_DPAD_LEFT -> { exitDetail(); true }
                                android.view.KeyEvent.KEYCODE_DPAD_RIGHT -> {
                                    if (detailPage in 1 until shownPages.lastIndex) detailPage++ else Sounds.limit()
                                    true
                                }
                                else -> false
                            }
                        },
                    )
                }
            }
        }
    }
}

private fun DeviceCategoryTitle(c: DeviceInfoCategory): Int = when (c) {
    DeviceInfoCategory.Overview -> R.string.device_tab_overview
    DeviceInfoCategory.Hardware -> R.string.device_tab_hardware
    DeviceInfoCategory.Network -> R.string.device_tab_network
    DeviceInfoCategory.Display -> R.string.device_tab_display
    DeviceInfoCategory.Diagnostics -> R.string.device_tab_diagnostics
}

@Composable
private fun OverviewPage(state: DeviceInfoState) {
    val lan = state.lan
    val hardware = state.hardware
    val memory = state.memory
    val storage = state.storage
    val deviceName = state.deviceName ?: stringResource(R.string.device_default_name)
    val nameText = if (hardware == null && state.deviceName == null) stringResource(R.string.device_default_name) else deviceName
    val (statusText, statusColor) = statusOf(lan)
    Column(Modifier.fillMaxSize().padding(top = 4.dp)) {
        Row(Modifier.fillMaxWidth().height(36.dp), verticalAlignment = Alignment.CenterVertically) {
            BasicText(
                nameText,
                style = Type.ColumnTitle.copy(fontSize = 26.sp, fontWeight = FontWeight.W600),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Box(Modifier.size(10.dp).clip(androidx.compose.foundation.shape.CircleShape).background(statusColor))
            Spacer(Modifier.width(8.dp))
            BasicText(statusText, style = Type.RowText.copy(fontSize = 16.sp, fontWeight = FontWeight.W500, color = Palette.OnPanel), maxLines = 1)
        }
        Spacer(Modifier.height(12.dp))
        AddressCard(lan, hardware)
        Spacer(Modifier.height(12.dp))
        SummaryCard(hardware)
        Spacer(Modifier.height(12.dp))
        Row(Modifier.fillMaxWidth().height(112.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            CapacityCard(
                title = stringResource(R.string.device_memory),
                valid = memory?.valid == true,
                usedBytes = memory?.usedBytes ?: 0L,
                totalBytes = memory?.totalBytes ?: 0L,
                tint = Palette.MeterMemory,
                lowLabel = if (memory?.lowMemory == true) stringResource(R.string.device_memory_low) else null,
                modifier = Modifier.weight(1f),
            )
            CapacityCard(
                title = stringResource(R.string.device_storage),
                valid = storage?.valid == true,
                usedBytes = storage?.usedBytes ?: 0L,
                totalBytes = storage?.totalBytes ?: 0L,
                tint = Palette.StatusOk,
                tight = storage?.tight == true,
                remaining = storage?.takeIf { it.valid && it.tight }?.let {
                    CapacityFormat.amount(it.availBytes)?.let { (number, unit) ->
                        stringResource(R.string.device_storage_low, number, unitText(unit))
                    }
                },
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun statusOf(lan: LanInfo?): Pair<String, Color> = when {
    lan == null -> stringResource(R.string.device_reading) to Palette.OnPanelSecondary
    lan.state == LanState.Connected -> {
        val text = when (lan.transport) {
            NetKind.Wifi -> stringResource(R.string.device_status_wifi)
            NetKind.Ethernet -> stringResource(R.string.device_status_ethernet)
            else -> stringResource(R.string.device_status_connected)
        }
        text to Palette.StatusOk
    }
    lan.state == LanState.Ipv6Only -> stringResource(R.string.device_status_ipv6) to Palette.Orange
    lan.state == LanState.Connecting -> stringResource(R.string.device_status_connecting) to Palette.Orange
    else -> stringResource(R.string.device_lan_offline) to Palette.OnPanelSecondary
}

@Composable
private fun AddressCard(lan: LanInfo?, hardware: HardwareInfo?) {
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer()
    val style40 = TextStyle(
        fontFamily = app.orchard.tv.ui.theme.InterDisplay,
        fontWeight = FontWeight.W600, fontSize = 40.sp, letterSpacing = (-0.01).em,
        color = Palette.OnPanel, fontFeatureSettings = "tnum",
    )
    val style32 = style40.copy(fontSize = 32.sp)
    val innerWidth = with(density) { 620.dp.toPx() - 40.dp.toPx() }
    val gapPx = with(density) { 12.dp.toPx() }
    val w40 = remember(measurer) { measurer.measure(androidx.compose.ui.text.AnnotatedString("255.255.255.255"), style40).size.width.toFloat() }
    val w32 = remember(measurer) { measurer.measure(androidx.compose.ui.text.AnnotatedString("255.255.255.255"), style32).size.width.toFloat() }
    var illustrationWidth by remember(innerWidth) { mutableStateOf(156.dp) }
    var ipSize by remember(innerWidth) { mutableStateOf(40) }
    LaunchedEffect(innerWidth) {
        var illus = 156
        var font = 40
        val need40 = w40
        val need32 = w32
        fun fits(w: Float, insets: Float) = w <= innerWidth - gapPx - with(density) { insets.dp.toPx() }
        if (!fits(need40, illus.toFloat())) {
            if (fits(need40, 104f)) {
                illus = 104
            } else if (fits(need32, 104f)) {
                illus = 104; font = 32
            } else {
                illus = 0; font = 32
            }
        }
        illustrationWidth = illus.dp
        ipSize = font
    }
    val ipStyle = if (ipSize == 32) style32 else style40
    PanelCard(Modifier.height(112.dp)) {
        Row(Modifier.fillMaxSize().padding(start = 20.dp, end = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                BasicText(
                    stringResource(R.string.device_lan_ip),
                    style = Type.Note.copy(fontSize = 17.sp, color = Palette.OnPanelSecondary, fontWeight = FontWeight.W500),
                )
                Spacer(Modifier.height(4.dp))
                when {
                    lan == null -> BasicText(stringResource(R.string.device_reading), style = Type.RowText.copy(fontSize = 24.sp, color = Palette.OnPanelSecondary))
                    lan.state == LanState.Connected && lan.ipv4 != null -> BasicText(
                        lan.ipv4,
                        style = ipStyle,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    lan.state == LanState.Ipv6Only -> BasicText(stringResource(R.string.device_ipv6_only), style = Type.RowText.copy(fontSize = 20.sp, color = Palette.OnPanel))
                    lan.state == LanState.Connecting -> BasicText(stringResource(R.string.device_lan_connecting), style = Type.RowText.copy(fontSize = 22.sp, color = Palette.OnPanel))
                    else -> BasicText(stringResource(R.string.device_lan_offline), style = Type.RowText.copy(fontSize = 22.sp, color = Palette.OnPanel))
                }
            }
            if (illustrationWidth > 0.dp) {
                Spacer(Modifier.width(12.dp))
                DeviceIllustration(
                    playback = remember { OutputDevice.isPlaybackDevice() },
                    lite = AerialSettings.lite,
                    modifier = Modifier.size(illustrationWidth, 92.dp),
                )
            }
        }
    }
}

@Composable
private fun DeviceIllustration(playback: Boolean, lite: Boolean, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        if (lite) {
            // Static vector-like flat shapes, no gradients or glow in Lite mode.
            if (playback) {
                val r = CornerRadius(h * 0.18f, h * 0.18f)
                drawRoundRect(Color(0xFF223B62), Offset(w * 0.12f, h * 0.22f), Size(w * 0.76f, h * 0.52f), r)
                drawRoundRect(Color(0xFF4A7DB8), Offset(w * 0.12f, h * 0.22f), Size(w * 0.76f, h * 0.52f), r, style = Stroke(1.5.dp.toPx()))
                drawCircle(Color(0xFF7CC8FF), radius = 3.dp.toPx(), center = Offset(w * 0.3f, h * 0.56f))
            } else {
                drawRoundRect(Color(0xFF223B62), Offset(w * 0.1f, h * 0.14f), Size(w * 0.8f, h * 0.54f), CornerRadius(6.dp.toPx()))
                drawRoundRect(Color(0xFF4A7DB8), Offset(w * 0.1f, h * 0.14f), Size(w * 0.8f, h * 0.54f), CornerRadius(6.dp.toPx()), style = Stroke(1.5.dp.toPx()))
                drawRoundRect(Color(0xFF4A7DB8), Offset(w * 0.42f, h * 0.74f), Size(w * 0.16f, h * 0.1f), CornerRadius(2.dp.toPx()))
                drawRoundRect(Color(0xFF4A7DB8), Offset(w * 0.28f, h * 0.84f), Size(w * 0.44f, h * 0.05f), CornerRadius(2.dp.toPx()))
            }
            return@Canvas
        }
        // A little glowing surface behind the device, then the device itself: a set-top box with a
        // blue status light, or a TV on its foot. Drawn from flat shapes only.
        drawOval(Color(0x332383FF), Offset(w * 0.08f, h * 0.72f), Size(w * 0.84f, h * 0.22f))
        if (playback) {
            val top = Offset(w * 0.16f, h * 0.26f)
            val bodySize = Size(w * 0.68f, h * 0.48f)
            val corner = CornerRadius(h * 0.14f, h * 0.14f)
            drawRoundRect(Color(0xFF142743), Offset(top.x, top.y + h * 0.13f), bodySize, corner)
            drawRoundRect(Color(0xFF1D365C), top, bodySize, corner)
            drawRoundRect(Color(0xFF3D6FA8), top, bodySize, corner, style = Stroke(1.5.dp.toPx()))
            drawRoundRect(Color(0xFF2A4A76), Offset(w * 0.24f, h * 0.28f), Size(w * 0.52f, h * 0.12f), CornerRadius(h * 0.06f))
            drawCircle(Color(0xFF66C8FF), radius = 3.dp.toPx(), center = Offset(w * 0.3f, h * 0.58f))
            drawCircle(Color(0x5566C8FF), radius = 6.dp.toPx(), center = Offset(w * 0.3f, h * 0.58f))
        } else {
            val screen = Offset(w * 0.1f, h * 0.12f)
            val screenSize = Size(w * 0.8f, h * 0.56f)
            drawRoundRect(Color(0xFF182C4B), Offset(screen.x, screen.y + h * 0.05f), screenSize, CornerRadius(8.dp.toPx()))
            drawRoundRect(Color(0xFF1F3A64), screen, screenSize, CornerRadius(8.dp.toPx()))
            drawRoundRect(Color(0xFF3D6FA8), screen, screenSize, CornerRadius(8.dp.toPx()), style = Stroke(1.5.dp.toPx()))
            drawRoundRect(Color(0xFF4A7DB8), Offset(w * 0.44f, h * 0.74f), Size(w * 0.12f, h * 0.12f), CornerRadius(2.dp.toPx()))
            drawRoundRect(Color(0xFF4A7DB8), Offset(w * 0.28f, h * 0.86f), Size(w * 0.44f, h * 0.04f), CornerRadius(2.dp.toPx()))
        }
    }
}

@Composable
private fun SummaryCard(hardware: HardwareInfo?) {
    val unavailable = stringResource(R.string.device_unavailable)
    val model = hardware?.let { DeviceInfoRepository.brandModel(it.manufacturer, it.brand, it.model) } ?: unavailable
    val processor = hardware?.let { h ->
        val label = processorLabel(h.processor)
        val cores = stringResource(R.string.device_cores, h.cores)
        when {
            label == null -> unavailable
            h.processor.platformOnly -> "${stringResource(R.string.device_platform)} $label · $cores"
            else -> "$label · $cores"
        }
    } ?: unavailable
    val android = hardware?.let { h ->
        stringResource(R.string.device_android_value, h.androidRelease.ifBlank { unavailable }, h.sdkInt)
    } ?: unavailable
    PanelCard(Modifier.height(132.dp)) {
        SummaryRow(stringResource(R.string.device_model), model, Modifier.weight(1f))
        PanelCardDivider()
        SummaryRow(stringResource(R.string.device_processor), processor, Modifier.weight(1f))
        PanelCardDivider()
        SummaryRow(stringResource(R.string.device_android), android, Modifier.weight(1f))
    }
}

@Composable
private fun SummaryRow(label: String, value: String, modifier: Modifier = Modifier) {
    Row(
        modifier.fillMaxWidth().padding(horizontal = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BasicText(label, style = Type.RowText, maxLines = 1)
        Spacer(Modifier.width(12.dp))
        BasicText(
            value,
            style = Type.RowText.copy(fontWeight = FontWeight.W500, textAlign = TextAlign.End),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun CapacityCard(
    title: String,
    valid: Boolean,
    usedBytes: Long,
    totalBytes: Long,
    tint: Color,
    modifier: Modifier = Modifier,
    lowLabel: String? = null,
    tight: Boolean = false,
    remaining: String? = null,
) {
    val capacity = if (valid) CapacityFormat.capacity(usedBytes, totalBytes) else null
    val line = when {
        !valid || capacity == null -> stringResource(R.string.device_unavailable)
        tight && remaining != null -> remaining
        else -> stringResource(R.string.device_used_of, capacity.used, capacity.total, unitText(capacity.unit))
    }
    val barColor = if (tight) Palette.Orange else tint
    PanelCard(modifier.height(112.dp)) {
        Column(Modifier.fillMaxSize().padding(horizontal = 18.dp, vertical = 13.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                BasicText(title, style = Type.RowText.copy(fontSize = 19.sp, fontWeight = FontWeight.W600), maxLines = 1)
                if (lowLabel != null) {
                    Spacer(Modifier.width(8.dp))
                    BasicText(lowLabel, style = Type.Note.copy(color = Palette.Orange, fontSize = 13.sp, lineHeight = 16.sp), maxLines = 1)
                }
            }
            Spacer(Modifier.height(3.dp))
            BasicText(
                line,
                style = Type.Note.copy(fontSize = 17.sp, lineHeight = 22.sp, color = if (tight) Palette.Orange else Palette.OnPanelSecondary),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(11.dp))
            if (capacity != null) {
                Canvas(Modifier.fillMaxWidth().height(10.dp)) {
                    val r = CornerRadius(size.height / 2f, size.height / 2f)
                    drawRoundRect(Color(0xFF2B446C), cornerRadius = r)
                    if (capacity.fraction > 0f) {
                        drawRoundRect(
                            barColor,
                            size = Size(size.width * capacity.fraction.coerceIn(0f, 1f), size.height),
                            cornerRadius = r,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DetailPage(
    title: String,
    pages: List<InfoPage>,
    pageIndex: Int,
    rightFocus: FocusRequester,
    rightFocused: Boolean,
    onKey: (Int, Int) -> Boolean,
) {
    val page = pages.getOrNull(pageIndex) ?: return
    val total = pages.size
    val bodyHeight = (page.rows.size.coerceAtMost(6) * 44).dp
    val hint = when {
        pageIndex == 0 && total > 1 -> stringResource(R.string.device_more_hint)
        pageIndex > 0 && total > 2 -> stringResource(R.string.device_detail_hint_pages)
        pageIndex > 0 -> stringResource(R.string.device_detail_hint_back)
        else -> ""
    }
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxWidth().height(36.dp), verticalAlignment = Alignment.CenterVertically) {
            BasicText(title, style = Type.ColumnTitle, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            BasicText(
                "${pageIndex + 1} / $total",
                style = Type.Note.copy(fontSize = 16.sp, color = Palette.OnPanelSecondary),
            )
        }
        Spacer(Modifier.height(12.dp))
        PanelCard(Modifier.height(64.dp).then(if (rightFocused) Modifier.smoothBorder(2.dp, Palette.PanelFocus, 14.dp) else Modifier)) {
            Row(Modifier.fillMaxSize().padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    BasicText(page.summaryLabel, style = Type.Note.copy(fontSize = 14.sp, lineHeight = 18.sp, color = Palette.OnPanelSecondary), maxLines = 1)
                    BasicText(
                        page.summaryValue,
                        style = Type.RowText.copy(fontWeight = FontWeight.W600),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                page.summaryTrailing?.let {
                    Spacer(Modifier.width(12.dp))
                    BasicText(it, style = Type.Note.copy(fontSize = 15.sp, color = Palette.OnPanelSecondary), maxLines = 1)
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        PanelCard(Modifier.height(bodyHeight)) {
            page.rows.take(6).forEachIndexed { i, row ->
                if (i > 0) PanelCardDivider()
                Row(
                    Modifier.fillMaxWidth().weight(1f).padding(horizontal = 18.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    BasicText(row.label, style = Type.RowText.copy(fontSize = if (row.small) 15.sp else 17.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.width(12.dp))
                    BasicText(
                        row.value,
                        style = Type.RowText.copy(
                            fontSize = if (row.small) 15.sp else 17.sp,
                            lineHeight = if (row.small) 18.sp else 22.sp,
                            fontWeight = FontWeight.W500,
                            textAlign = TextAlign.End,
                        ),
                        maxLines = if (row.small) 2 else 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        Row(Modifier.fillMaxWidth().height(42.dp), verticalAlignment = Alignment.CenterVertically) {
            BasicText(hint, style = Type.Note, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
        // When the detail pages hold focus, key events are handled on the outlined page itself.
        if (pageIndex > 0) {
            PanelKeyTarget(
                focusRequester = rightFocus,
                modifier = Modifier.fillMaxSize(),
                onKey = { ev -> onKey(ev.keyCode, ev.action) },
            ) { }
        }
    }
}

@Composable
private fun unitText(unit: SizeUnit): String = stringResource(if (unit == SizeUnit.GB) R.string.unit_gb else R.string.unit_mb)

@Composable
private fun hardwarePages(state: DeviceInfoState): List<InfoPage> {
    val h = state.hardware ?: return listOf(
        InfoPage(stringResource(R.string.device_processor), stringResource(R.string.device_reading), rows = emptyList()),
    )
    val unavailable = stringResource(R.string.device_unavailable)
    val model = DeviceInfoRepository.brandModel(h.manufacturer, h.brand, h.model) ?: unavailable
    val processor = processorLabel(h.processor)?.let { label ->
        if (h.processor.platformOnly) "${stringResource(R.string.device_platform)} $label" else label
    } ?: unavailable
    val coresText = stringResource(R.string.device_cores, h.cores)
    val uptime = formatUptime(state.uptimeMs)
    val main = buildList {
        add(InfoRow(stringResource(R.string.device_brand_model), model))
        add(InfoRow(stringResource(R.string.device_cores_label), coresText))
        add(InfoRow(stringResource(R.string.device_abis), h.abis.joinToString(", ").ifBlank { unavailable }, small = true))
        state.gpuName?.let { add(InfoRow(stringResource(R.string.device_gpu), it, small = true)) }
        add(InfoRow(stringResource(R.string.device_android), stringResource(R.string.device_android_value, h.androidRelease.ifBlank { unavailable }, h.sdkInt)))
        add(InfoRow(stringResource(R.string.device_uptime), uptime))
    }.take(6)
    val details = buildList {
        h.board?.let { add(InfoRow(stringResource(R.string.device_board), it, small = true)) }
        val build = listOfNotNull(h.buildDisplay, h.buildId).distinct().joinToString(" · ")
        if (build.isNotBlank()) add(InfoRow(stringResource(R.string.device_build), build, small = true))
        h.securityPatch?.let { add(InfoRow(stringResource(R.string.device_security_patch), it)) }
        h.glesVersion?.let { add(InfoRow(stringResource(R.string.device_opengl), "OpenGL ES $it")) }
        h.hardware?.let { add(InfoRow(stringResource(R.string.device_hardware_platform), it)) }
        h.cpuMaxFreqKhz?.let { khz ->
            val ghz = khz / 1_000_000.0
            val text = if (ghz >= 1.0) stringResource(R.string.device_ghz, CapacityFormat.number(ghz))
            else stringResource(R.string.device_mhz, CapacityFormat.number(khz / 1000.0))
            add(InfoRow(stringResource(R.string.device_cpu_freq), text))
        }
        state.externalVolumes.forEach { vol ->
            val cap = CapacityFormat.capacity(vol.usedBytes, vol.totalBytes)
            if (cap != null) add(
                InfoRow(
                    stringResource(R.string.device_external_volume, vol.name),
                    stringResource(R.string.device_used_of, cap.used, cap.total, unitText(cap.unit)),
                    small = true,
                ),
            )
        }
    }
    val pages = ArrayList<InfoPage>()
    pages += InfoPage(
        summaryLabel = stringResource(R.string.device_processor),
        summaryValue = processor,
        summaryTrailing = coresText,
        rows = main,
    )
    details.chunked(6).forEach { chunk -> pages += InfoPage(stringResource(R.string.device_details_group), "", rows = chunk) }
    return pages
}

@Composable
private fun formatUptime(ms: Long): String {
    val (d, h, m) = DeviceInfoState.uptimeParts(ms)
    val parts = buildList {
        if (d > 0) add(stringResource(R.string.device_uptime_days, d))
        if (h > 0) add(stringResource(R.string.device_uptime_hours, h))
        add(stringResource(R.string.device_uptime_minutes, m))
    }
    return parts.joinToString(" ")
}

@Composable
private fun networkPages(state: DeviceInfoState): List<InfoPage> {
    val lan = state.lan
    val unavailable = stringResource(R.string.device_unavailable)
    if (lan == null) {
        return listOf(InfoPage(stringResource(R.string.device_lan_ip), stringResource(R.string.device_reading), rows = emptyList()))
    }
    val offlineText = when (lan.state) {
        LanState.Ipv6Only -> stringResource(R.string.device_ipv6_only)
        LanState.Connecting -> stringResource(R.string.device_lan_connecting)
        LanState.Offline -> stringResource(R.string.device_lan_offline)
        LanState.Connected -> ""
    }
    val transportText = when (lan.transport) {
        NetKind.Wifi -> stringResource(R.string.net_wifi)
        NetKind.Ethernet -> stringResource(R.string.net_ethernet)
        else -> stringResource(R.string.device_transport_unknown)
    }
    val connected = lan.state == LanState.Connected && lan.ipv4 != null
    val summaryValue = if (connected) lan.ipv4 ?: unavailable else offlineText
    val summaryTrailing = if (connected) transportText else null
    val main = buildList {
        if (!connected) {
            add(InfoRow(stringResource(R.string.device_network_state), offlineText))
        } else {
            if (lan.transport == NetKind.Wifi) {
                lan.networkName?.let { add(InfoRow(stringResource(R.string.device_wifi_name), it)) }
                val band = DeviceInfoRepository.wifiBand(lan.frequencyMhz)?.let { stringResource(R.string.device_band_ghz, it) }
                val signal = lan.signalPercent?.let { p -> stringResource(R.string.device_signal_value, p) }
                    ?: lan.rssiDbm?.let { r -> stringResource(R.string.device_dbm, r) }
                if (band != null || signal != null) {
                    add(InfoRow(stringResource(R.string.device_wifi_signal), listOfNotNull(band, signal).joinToString(" · ")))
                }
                lan.linkSpeedMbps?.let { add(InfoRow(stringResource(R.string.device_link_speed), stringResource(R.string.device_mbps, it))) }
            }
            add(InfoRow(stringResource(R.string.device_gateway), lan.gateways.joinToString(" · ").ifBlank { unavailable }, small = true))
            add(InfoRow(stringResource(R.string.device_dns), lan.dns.joinToString(" · ").ifBlank { unavailable }, small = true))
            val traffic = when {
                state.trafficUnsupported -> unavailable
                state.trafficRate == null -> stringResource(R.string.device_traffic_sampling)
                else -> {
                    val r = state.trafficRate!!
                    val down = DeviceInfoState.rateText(r)
                    val up = DeviceInfoState.rateTextUp(r)
                    if (down != null && up != null) {
                        stringResource(R.string.device_traffic_value, down.first, rateUnit(down.second), up.first, rateUnit(up.second))
                    } else unavailable
                }
            }
            add(InfoRow(stringResource(R.string.device_traffic), traffic, small = true))
        }
    }.take(6)
    val details = buildList {
        lan.prefixLength?.let { add(InfoRow(stringResource(R.string.device_prefix), "/$it")) }
        lan.ipv6.forEachIndexed { i, (addr, prefix) ->
            add(InfoRow(stringResource(R.string.device_ipv6_n, i + 1), "$addr/$prefix", small = true))
        }
        add(InfoRow(stringResource(R.string.device_vpn), stringResource(if (lan.vpnActive) R.string.device_vpn_on else R.string.device_vpn_off)))
        val validation = when {
            lan.validated == null -> stringResource(R.string.device_requires_android6)
            lan.captivePortal == true -> stringResource(R.string.device_net_captive)
            lan.validated -> stringResource(R.string.device_net_validated)
            else -> stringResource(R.string.device_net_not_validated)
        }
        add(InfoRow(stringResource(R.string.device_net_validated_label), validation, small = true))
        if (lan.interfaces.size > 1) {
            lan.interfaces.forEach { iface ->
                val t = when (iface.transport) {
                    NetKind.Wifi -> stringResource(R.string.net_wifi)
                    NetKind.Ethernet -> stringResource(R.string.net_ethernet)
                    else -> stringResource(R.string.device_transport_unknown)
                }
                val value = iface.ipv4.joinToString(", ").ifBlank {
                    if (iface.ipv6Count > 0) stringResource(R.string.device_ipv6_count, iface.ipv6Count) else unavailable
                }
                add(InfoRow("${iface.name} · $t", value, small = true))
            }
        }
    }
    val pages = ArrayList<InfoPage>()
    pages += InfoPage(stringResource(R.string.device_lan_ip), summaryValue, summaryTrailing, main)
    details.chunked(6).forEach { chunk -> pages += InfoPage(stringResource(R.string.device_details_group), "", rows = chunk) }
    return pages
}

@Composable
private fun rateUnit(unit: app.orchard.tv.ui.device.RateUnit): String =
    stringResource(if (unit == app.orchard.tv.ui.device.RateUnit.MBps) R.string.unit_mb_per_s else R.string.unit_kb_per_s)

@Composable
private fun displayPages(state: DeviceInfoState): List<InfoPage> {
    val d = state.display
    val unavailable = stringResource(R.string.device_unavailable)
    if (d == null) {
        return listOf(InfoPage(stringResource(R.string.device_current_mode), stringResource(R.string.device_reading), rows = emptyList()))
    }
    val modeText = if (d.modeWidthPx != null && d.modeHeightPx != null) {
        if (d.refreshRateHz != null) {
            stringResource(R.string.device_mode_value, d.modeWidthPx, d.modeHeightPx, CapacityFormat.number(d.refreshRateHz.toDouble()))
        } else "${d.modeWidthPx} × ${d.modeHeightPx}"
    } else unavailable
    val codecs = state.codecs
    val codecLoading = stringResource(R.string.device_codec_loading)
    val codecFailed = stringResource(R.string.device_codec_failed)
    val codecNone = stringResource(R.string.device_codec_none)
    val codecHwSw = stringResource(R.string.device_codec_hw_sw)
    val codecHw = stringResource(R.string.device_codec_hw)
    val codecSw = stringResource(R.string.device_codec_sw)
    val codecUnknown = stringResource(R.string.device_codec_unknown)
    fun codecMain(mime: String): String = when (codecs.state) {
        CodecState.Loading -> codecLoading
        CodecState.Failed -> codecFailed
        CodecState.Ready -> {
            val list = codecs.byMime[mime].orEmpty()
            if (list.isEmpty()) codecNone
            else {
                val kinds = list.map { it.kind }.distinct()
                when {
                    kinds.any { it == DecoderKind.Hardware } && kinds.any { it == DecoderKind.Software } -> codecHwSw
                    kinds.any { it == DecoderKind.Hardware } -> codecHw
                    kinds.any { it == DecoderKind.Software } -> codecSw
                    else -> codecUnknown
                }
            }
        }
    }
    val hdr = when {
        d.hdrTypes == null -> stringResource(R.string.device_requires_android7)
        d.hdrTypes.isEmpty() -> stringResource(R.string.device_hdr_sdr)
        else -> d.hdrTypes.joinToString(", ")
    }
    val main = listOf(
        InfoRow(stringResource(R.string.device_window_size), stringResource(R.string.device_window_size_value, d.windowWidthPx, d.windowHeightPx)),
        InfoRow(stringResource(R.string.device_hdr), hdr, small = true),
        InfoRow("H.264", codecMain("video/avc")),
        InfoRow("HEVC", codecMain("video/hevc")),
        InfoRow("VP9", codecMain("video/vp9")),
        InfoRow("AV1", codecMain("video/av01")),
    )
    val details = buildList {
        d.supportedModes.forEachIndexed { i, mode ->
            add(InfoRow(
                stringResource(R.string.device_mode_n, i + 1),
                stringResource(R.string.device_mode_value, mode.widthPx, mode.heightPx, CapacityFormat.number(mode.refreshHz.toDouble())),
                small = true,
            ))
        }
        if (d.audioOutputs.isNotEmpty()) add(InfoRow(stringResource(R.string.device_audio_output), d.audioOutputs.joinToString(" · "), small = true))
        if (d.hdmiInputs.isNotEmpty()) {
            val connected = stringResource(R.string.input_connected)
            val disconnected = stringResource(R.string.device_disconnected)
            add(
                InfoRow(
                    stringResource(R.string.device_hdmi_inputs),
                    d.hdmiInputs.joinToString(" · ") { input ->
                        input.label + ": " + if (input.connected) connected else disconnected
                    },
                    small = true,
                ),
            )
        }
        if (codecs.state == CodecState.Ready) {
            for ((mime, label) in CodecCapabilities.MIMES) {
                val entries = codecs.byMime[mime].orEmpty()
                entries.forEach { entry ->
                    add(
                        InfoRow(
                            label,
                            "${entry.name} · ${decoderKindText(entry.kind)}",
                            small = true,
                        ),
                    )
                    entry.combos.forEach { combo ->
                        add(InfoRow(label, comboText(combo), small = true))
                    }
                }
            }
        }
    }
    val pages = ArrayList<InfoPage>()
    pages += InfoPage(stringResource(R.string.device_current_mode), modeText, rows = main)
    details.chunked(6).forEach { chunk -> pages += InfoPage(stringResource(R.string.device_details_group), "", rows = chunk) }
    return pages
}

@Composable
private fun decoderKindText(kind: DecoderKind): String = when (kind) {
    DecoderKind.Hardware -> stringResource(R.string.device_decoder_hw)
    DecoderKind.Software -> stringResource(R.string.device_decoder_sw)
    DecoderKind.Unknown -> stringResource(R.string.device_decoder_unknown)
}

@Composable
private fun comboText(combo: CodecCombo): String {
    val yes = stringResource(R.string.st_on)
    val no = stringResource(R.string.st_off)
    return stringResource(
        R.string.device_codec_combo,
        combo.label,
        if (combo.uhd30) yes else no,
        if (combo.uhd60) yes else no,
    )
}

@Composable
private fun diagnosticsPages(state: DeviceInfoState): List<InfoPage> {
    val diag = state.diagnostics
    val memory = state.memory
    val unavailable = stringResource(R.string.device_unavailable)
    val summaryCap = if (memory != null && memory.valid) CapacityFormat.capacity(memory.availBytes, memory.totalBytes) else null
    val summaryValue = if (summaryCap != null) {
        stringResource(R.string.device_available_of, summaryCap.used, summaryCap.total, unitText(summaryCap.unit))
    } else unavailable
    val summaryTrailing = if (memory?.lowMemory == true) stringResource(R.string.device_memory_low) else null
    if (diag == null) {
        return listOf(
            InfoPage(
                stringResource(R.string.device_available_memory),
                summaryValue,
                summaryTrailing,
                rows = listOf(InfoRow(stringResource(R.string.device_diagnostics_state), stringResource(R.string.device_reading))),
            ),
        )
    }
    val homeText = when (diag.homeStatus) {
        HomeStatus.Default -> stringResource(R.string.family_home_default)
        HomeStatus.Guarded -> stringResource(R.string.family_home_guarded)
        HomeStatus.NotDefault -> stringResource(R.string.family_home_not_set)
    }
    val effectsActual = if (diag.lite) stringResource(R.string.st_effects_lite) else stringResource(R.string.st_effects_full)
    val frameP90 = when {
        diag.framesNeedAndroid7 -> stringResource(R.string.device_requires_android7)
        diag.frames == null -> stringResource(R.string.device_frames_waiting)
        else -> stringResource(R.string.device_frame_p90_value, formatMs(diag.frames.p90Ms), diag.frames.n)
    }
    val cacheText = if (diag.cacheUsed != null && diag.cacheLimit != null) {
        val cap = CapacityFormat.capacity(diag.cacheUsed, diag.cacheLimit)
        if (cap != null) stringResource(R.string.device_used_of, cap.used, cap.total, unitText(cap.unit)) else unavailable
    } else unavailable
    val service = stringResource(if (diag.phoneListening) R.string.device_service_running else R.string.device_service_stopped)
    val main = listOf(
        InfoRow(stringResource(R.string.device_home_screen), homeText),
        InfoRow(stringResource(R.string.device_guard), stringResource(if (diag.guardRunning) R.string.st_on else R.string.st_off)),
        InfoRow(stringResource(R.string.device_effects_actual), effectsActual),
        InfoRow(stringResource(R.string.device_frame_p90), frameP90, small = true),
        InfoRow(stringResource(R.string.device_aerial_cache), cacheText, small = true),
        InfoRow(stringResource(R.string.device_phone_service), service),
    )
    val details = buildList {
        add(InfoRow(stringResource(R.string.device_effects_setting), effectsSettingText(diag.effects)))
        diag.frames?.let { f ->
            add(InfoRow(stringResource(R.string.device_frame_samples), stringResource(R.string.device_frame_samples_value, f.n), small = true))
            add(
                InfoRow(
                    stringResource(R.string.device_slow_frames),
                    stringResource(R.string.device_slow_frames_value, f.recentOver, f.n, f.over),
                    small = true,
                ),
            )
            val gpuText = if (f.gpuP90Ms != null) {
                stringResource(R.string.device_gpu_p90_value, formatMs(f.gpuP90Ms))
            } else if (diag.framesNeedAndroid7) stringResource(R.string.device_requires_android7)
            else stringResource(R.string.device_requires_android12)
            add(InfoRow(stringResource(R.string.device_gpu_frames), gpuText, small = true))
        }
        val pss = diag.processPssBytes
        add(
            InfoRow(
                stringResource(R.string.device_process_memory),
                if (pss != null) stringResource(R.string.device_process_memory_value, CapacityFormat.number(pss / 1_000_000.0)) else unavailable,
                small = true,
            ),
        )
        val weather = if (diag.weatherNow == null) stringResource(R.string.device_weather_none) else {
            val condition = stringResource(
                when (diag.weatherNow.kind) {
                    WeatherKind.Clear -> R.string.wx_clear
                    WeatherKind.PartlyCloudy -> R.string.wx_partly_cloudy
                    WeatherKind.Cloudy -> R.string.wx_cloudy
                    WeatherKind.Fog -> R.string.wx_fog
                    WeatherKind.Rain -> R.string.wx_rain
                    WeatherKind.Snow -> R.string.wx_snow
                    WeatherKind.Thunder -> R.string.wx_thunder
                },
            )
            val age = when {
                diag.weatherAgeMs == null -> ""
                diag.weatherAgeMs >= 3 * 3600_000L -> diag.weatherNow.readAt.let { readAt ->
                    val hours = ((System.currentTimeMillis() - readAt) / 3600_000L).toInt()
                    " · " + stringResource(R.string.weather_hours_ago, hours)
                }
                else -> ""
            }
            listOfNotNull(
                diag.weatherPlace,
                stringResource(R.string.weather_temperature, diag.weatherNow.celsius) + " " + condition,
            ).joinToString(" · ") + age
        }
        add(InfoRow(stringResource(R.string.device_weather_state), weather, small = true))
    }
    val pages = ArrayList<InfoPage>()
    pages += InfoPage(stringResource(R.string.device_available_memory), summaryValue, summaryTrailing, main)
    details.chunked(6).forEach { chunk -> pages += InfoPage(stringResource(R.string.device_details_group), "", rows = chunk) }
    return pages
}

@Composable
private fun effectsSettingText(e: Effects): String = when (e) {
    Effects.Auto -> stringResource(R.string.st_effects_auto)
    Effects.Full -> stringResource(R.string.st_effects_full)
    Effects.Lite -> stringResource(R.string.st_effects_lite)
}

private fun formatMs(ms: Double): String = String.format(Locale.US, "%.1f", ms)

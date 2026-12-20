package app.orchard.tv.ui.control

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.orchard.tv.R
import app.orchard.tv.system.NetKind
import app.orchard.tv.system.NetworkStatus
import app.orchard.tv.ui.components.Pressable
import app.orchard.tv.ui.components.SplitPanelHeight
import app.orchard.tv.ui.components.SplitPanelWidth
import app.orchard.tv.ui.components.SplitPanelX
import app.orchard.tv.ui.components.SplitPanelY
import app.orchard.tv.ui.components.consumeTaps
import app.orchard.tv.ui.components.dismissOnTap
import app.orchard.tv.ui.components.smoothBackground
import app.orchard.tv.ui.components.smoothBorder
import app.orchard.tv.ui.theme.Glyph
import app.orchard.tv.ui.theme.GlyphIcon
import app.orchard.tv.ui.theme.LocalReducedMotion
import app.orchard.tv.ui.theme.Motion
import app.orchard.tv.ui.theme.Palette
import app.orchard.tv.ui.theme.Type
import app.orchard.tv.wallpaper.PhoneServer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

private enum class PhonePageStatus { Loading, Offline, Unavailable, Ready }

/**
 * The one phone management page, reached from Control Center and from Personalize's footer. The
 * QR code and management address are built only while this page is visible; leaving drops the
 * bitmap. Offline and "server unavailable" are distinct states with their own explanation.
 */
@Composable
fun PhoneManagementPanel(
    visible: Boolean,
    network: NetworkStatus,
    active: Boolean,
    onOpenNetworkSettings: () -> Unit,
    onBack: () -> Unit,
    onSettled: (Boolean) -> Unit = {},
) {
    val context = LocalContext.current
    val qrDesc = stringResource(R.string.phone_page_qr_a11y)
    val reduced = LocalReducedMotion.current
    val density = LocalDensity.current
    val boxPx = with(density) { 184.dp.roundToPx() }
    var status by remember { mutableStateOf(PhonePageStatus.Loading) }
    var url by remember { mutableStateOf<String?>(null) }
    var qr by remember { mutableStateOf<ImageBitmap?>(null) }
    var loadKey by remember { mutableIntStateOf(0) }

    val shown = remember { MutableTransitionState(false) }
    shown.targetState = visible
    val settled = visible && shown.isIdle && shown.currentState
    LaunchedEffect(settled, visible) { onSettled(settled) }
    BackHandler(enabled = visible, onBack = onBack)

    // Reset and drop the page bitmap when hidden.
    LaunchedEffect(visible) {
        if (!visible) {
            url = null
            qr = null
            status = PhonePageStatus.Loading
        }
    }

    // Visible only: start (or reuse) the management service and draw its QR code. A new attempt
    // clears the old code first so a stale address never stays beside a new state.
    LaunchedEffect(visible, network.kind, network.name, loadKey) {
        if (!visible) return@LaunchedEffect
        url = null
        qr = null
        status = PhonePageStatus.Loading
        val ip = withContext(Dispatchers.IO) { PhoneServer.lanAddress(context) }
        if (ip == null) {
            // Without a LAN IPv4 there is no local address the phone could reach, even when Wi-Fi
            // is nominally connected (for example IPv6-only): that is the service being unavailable.
            status = if (network.kind == NetKind.Offline) PhonePageStatus.Offline else PhonePageStatus.Unavailable
            return@LaunchedEffect
        }
        val started = withContext(Dispatchers.IO) { PhoneServer.start(context) }
        if (started == null) {
            status = PhonePageStatus.Unavailable
            return@LaunchedEffect
        }
        val bitmap = withContext(Dispatchers.Default) { PhoneServer.qrSized(started, boxPx) }
        url = started
        qr = bitmap.asImageBitmap()
        status = PhonePageStatus.Ready
    }

    // Watch for an address change while the page is open (DHCP renewal, or a network becoming
    // available again): clear and rebuild the code. Leaving or going to the background stops it.
    LaunchedEffect(visible, active) {
        if (!visible || !active) return@LaunchedEffect
        fun ipOf(u: String?): String? = u?.removePrefix("http://")?.substringBefore(':')?.takeIf { it.isNotBlank() }
        var last: String? = ipOf(url) ?: withContext(Dispatchers.IO) { PhoneServer.lanAddress(context) }
        while (isActive) {
            delay(5_000)
            val now = withContext(Dispatchers.IO) { PhoneServer.lanAddress(context) }
            if (now != last) {
                last = now
                loadKey++
            }
        }
    }

    val networkFocus = remember { FocusRequester() }
    val retryFocus = remember { FocusRequester() }
    val backFocus = remember { FocusRequester() }
    LaunchedEffect(visible, settled, status) {
        if (!visible || !settled) return@LaunchedEffect
        withFrameNanos { }
        val target = when (status) {
            PhonePageStatus.Offline -> networkFocus
            PhonePageStatus.Unavailable -> retryFocus
            else -> backFocus
        }
        runCatching { target.requestFocus() }
    }

    Box(Modifier.fillMaxSize()) {
        AnimatedVisibility(
            visibleState = shown,
            enter = if (reduced) fadeIn(tween(0)) else fadeIn(tween(200, easing = Motion.Drawer)) +
                scaleIn(tween(220, easing = Motion.Drawer), initialScale = 0.97f),
            exit = if (reduced) fadeOut(tween(0)) else fadeOut(tween(160, easing = Motion.EaseOut)) +
                scaleOut(tween(160, easing = Motion.EaseOut), targetScale = 0.98f),
        ) {
            Box(Modifier.fillMaxSize().dismissOnTap(onBack).background(Color.Black.copy(alpha = 0.45f))) {
                BoxWithConstraints(Modifier.fillMaxSize()) {
                    val panelW = minOf(SplitPanelWidth, (maxWidth - SplitPanelX * 2).coerceAtLeast(480.dp))
                    val panelH = minOf(SplitPanelHeight, (maxHeight - SplitPanelY * 2).coerceAtLeast(300.dp))
                    Box(
                        Modifier
                            .offset(SplitPanelX, SplitPanelY)
                            .size(panelW, panelH)
                            .consumeTaps()
                            .smoothBackground(Palette.PanelBase, 24.dp)
                            .smoothBorder(1.dp, Palette.PanelDivider.copy(alpha = 0.7f), 24.dp),
                    ) {
                        Row(Modifier.fillMaxSize().padding(start = 40.dp, end = 40.dp, top = 36.dp, bottom = 30.dp)) {
                            Column(Modifier.weight(1f).padding(end = 36.dp)) {
                                BasicText(stringResource(R.string.phone_page_title), style = Type.ColumnTitle, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Spacer(Modifier.height(8.dp))
                                BasicText(stringResource(R.string.phone_page_same_network), style = Type.Note)
                                Spacer(Modifier.height(14.dp))
                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    listOf(
                                        R.string.phone_feature_wallpaper,
                                        R.string.phone_feature_media,
                                        R.string.phone_feature_icons,
                                        R.string.phone_feature_weather,
                                        R.string.phone_feature_kids,
                                    ).forEach { line ->
                                        BasicText("· " + stringResource(line), style = Type.Note.copy(color = Palette.OnPanel), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                }
                                Spacer(Modifier.height(14.dp))
                                when (status) {
                                    PhonePageStatus.Loading -> BasicText(stringResource(R.string.device_reading), style = Type.Note)
                                    PhonePageStatus.Offline -> {
                                        BasicText(stringResource(R.string.phone_page_offline), style = Type.RowText.copy(color = Palette.Orange), maxLines = 2)
                                    }
                                    PhonePageStatus.Unavailable -> {
                                        BasicText(stringResource(R.string.phone_page_unavailable), style = Type.RowText.copy(color = Palette.Orange), maxLines = 2)
                                    }
                                    PhonePageStatus.Ready -> {
                                        BasicText(stringResource(R.string.phone_page_address), style = Type.Note.copy(fontSize = 15.sp, color = Palette.OnPanelSecondary))
                                        Spacer(Modifier.height(4.dp))
                                        BasicText(
                                            softWrapUrl(url.orEmpty()),
                                            style = Type.RowText.copy(fontSize = 17.sp, fontWeight = FontWeight.W500),
                                            maxLines = 6,
                                            overflow = TextOverflow.Clip,
                                            modifier = Modifier.fillMaxWidth(),
                                        )
                                    }
                                }
                                Spacer(Modifier.weight(1f))
                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                                    when (status) {
                                        PhonePageStatus.Offline -> {
                                            PageButton(stringResource(R.string.phone_page_network_settings), networkFocus, primary = true) {
                                                onOpenNetworkSettings()
                                            }
                                            PageButton(stringResource(R.string.phone_page_retry), retryFocus) { loadKey++ }
                                        }
                                        PhonePageStatus.Unavailable -> {
                                            PageButton(stringResource(R.string.phone_page_retry), retryFocus, primary = true) { loadKey++ }
                                        }
                                        PhonePageStatus.Loading -> Unit
                                        PhonePageStatus.Ready -> Unit
                                    }
                                    PageButton(stringResource(R.string.cc_back), backFocus, primary = status == PhonePageStatus.Ready) { onBack() }
                                }
                            }
                            Column(
                                Modifier.width(220.dp).fillMaxSize(),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center,
                            ) {
                                Box(
                                    Modifier
                                        .size(184.dp)
                                        .smoothBackground(Color.White, 18.dp)
                                        .semantics { contentDescription = qrDesc },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    val image = qr
                                    when {
                                        status == PhonePageStatus.Ready && image != null -> Canvas(Modifier.fillMaxSize()) {
                                            // Integer module size: drawn at its native pixel size, centered, never scaled or clipped.
                                            val x = ((size.width - image.width) / 2f).roundToInt()
                                            val y = ((size.height - image.height) / 2f).roundToInt()
                                            drawImage(image, dstOffset = IntOffset(x.coerceAtLeast(0), y.coerceAtLeast(0)), dstSize = IntSize(image.width, image.height), filterQuality = FilterQuality.None)
                                        }
                                        status == PhonePageStatus.Loading -> GlyphIcon(Glyph.Phone, Color.Black.copy(alpha = 0.25f), 48.dp)
                                        else -> GlyphIcon(Glyph.Offline, Color.Black.copy(alpha = 0.35f), 48.dp)
                                    }
                                }
                                Spacer(Modifier.height(12.dp))
                                BasicText(
                                    stringResource(if (status == PhonePageStatus.Ready) R.string.phone_page_scan else R.string.phone_page_qr_wait),
                                    style = Type.Note.copy(textAlign = TextAlign.Center, color = Palette.OnPanelSecondary),
                                    maxLines = 2,
                                    modifier = Modifier.width(200.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PageButton(label: String, focusRequester: FocusRequester, primary: Boolean = false, onClick: () -> Unit) {
    Pressable(onClick = onClick, focusRequester = focusRequester, focusedScale = 1.04f) { state ->
        val bg by animateColorAsState(
            when {
                state.focused -> Palette.PanelFocus
                primary -> Palette.CategorySelected
                else -> Palette.PanelCard
            },
            tween(130, easing = Motion.EaseOut),
            label = "phone-btn",
        )
        val fg = if (state.focused) Palette.PanelOnFocus else Palette.OnPanel
        Box(
            Modifier.smoothBackground({ bg }, 12.dp).height(44.dp).padding(horizontal = 20.dp),
            contentAlignment = Alignment.Center,
        ) {
            BasicText(label, style = Type.RowText.copy(fontSize = 16.sp, color = fg), maxLines = 1)
        }
    }
}

/** Breaks a long URL at its own separators so no token is ever omitted for ellipsis. */
private fun softWrapUrl(url: String): String = buildString(url.length + 12) {
    for (ch in url) {
        append(ch)
        if (ch == '/' || ch == ':' || ch == '.' || ch == '?' || ch == '&' || ch == '=') append('\u200B')
    }
}

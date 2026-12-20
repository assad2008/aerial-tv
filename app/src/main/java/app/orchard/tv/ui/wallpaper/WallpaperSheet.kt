package app.orchard.tv.ui.wallpaper

import android.view.KeyEvent as NativeKeyEvent
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.relocation.BringIntoViewResponder
import androidx.compose.foundation.relocation.bringIntoViewResponder
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.orchard.tv.BuildConfig
import app.orchard.tv.R
import app.orchard.tv.WallpaperCategory
import app.orchard.tv.WallpaperFocus
import app.orchard.tv.guard.HomeGuardService
import app.orchard.tv.settings.AerialSettings
import app.orchard.tv.settings.ClockHours
import app.orchard.tv.settings.Effects
import app.orchard.tv.settings.FocusStyle
import app.orchard.tv.settings.Restricted
import app.orchard.tv.settings.RestrictedKind
import app.orchard.tv.settings.UiSounds
import app.orchard.tv.system.HomeStatus
import app.orchard.tv.system.Sounds
import app.orchard.tv.system.SystemScreensaver
import app.orchard.tv.ui.components.PanelCard
import app.orchard.tv.ui.components.PanelCardDivider
import app.orchard.tv.ui.components.PanelItem
import app.orchard.tv.ui.components.Pressable
import app.orchard.tv.ui.components.SplitPanel
import app.orchard.tv.ui.components.SplitPanelState
import app.orchard.tv.ui.components.smoothBackground
import app.orchard.tv.ui.components.smoothBorder
import app.orchard.tv.ui.components.smoothCut
import app.orchard.tv.ui.theme.Glyph
import app.orchard.tv.ui.theme.GlyphIcon
import app.orchard.tv.ui.theme.LocalReducedMotion
import app.orchard.tv.ui.theme.Motion
import app.orchard.tv.ui.theme.Palette
import app.orchard.tv.ui.theme.Type
import app.orchard.tv.wallpaper.AerialFormats
import app.orchard.tv.wallpaper.AerialQuality
import app.orchard.tv.wallpaper.AerialSet
import app.orchard.tv.wallpaper.AerialStream
import app.orchard.tv.wallpaper.ScreensaverMode
import app.orchard.tv.wallpaper.Wallpaper
import app.orchard.tv.wallpaper.WallpaperKind
import app.orchard.tv.wallpaper.Wallpapers
import app.orchard.tv.weather.Weather
import app.orchard.tv.weather.WeatherKind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

private class PanelFocus(
    private val requesters: HashMap<String, FocusRequester>,
    private val onActive: (String) -> Unit,
) {
    fun req(id: String): FocusRequester = requesters.getOrPut(id) { FocusRequester() }
    fun active(id: String) = onActive(id)
}

private fun categoryId(c: WallpaperCategory): String = when (c) {
    WallpaperCategory.Wallpaper -> "wallpaper"
    WallpaperCategory.Home -> "home"
    WallpaperCategory.Screensaver -> "screensaver"
    WallpaperCategory.Weather -> "weather"
    WallpaperCategory.Family -> "family"
}

private fun categoryFromId(id: String): WallpaperCategory? = WallpaperCategory.entries.firstOrNull { categoryId(it) == id }

/**
 * Personalize: a split panel with categories on the left and the chosen category on the right.
 * Every existing setting stays reachable: wallpaper (paged 2×2 grid with a per-wallpaper playback
 * settings subpage), Home layout/clock/effects, screensaver, weather, family & system, and the
 * phone management page shared with Control Center.
 */
@Composable
fun WallpaperSheet(
    visible: Boolean,
    category: WallpaperCategory = WallpaperCategory.Wallpaper,
    focusTarget: WallpaperFocus = WallpaperFocus.Default,
    focusId: String? = null,
    confirmPinOff: Boolean = false,
    onDismiss: () -> Unit,
    hiddenCount: Int,
    onHiddenApps: (WallpaperCategory, String) -> Unit,
    onHomeLock: (on: Boolean, category: WallpaperCategory, itemId: String) -> Unit,
    onStartScreensaver: () -> Unit,
    onPin: (on: Boolean, category: WallpaperCategory, itemId: String) -> Unit,
    onConfirmPinOff: () -> Unit,
    onDismissConfirmPinOff: () -> Unit,
    onKids: (category: WallpaperCategory, itemId: String) -> Unit,
    homeStatus: HomeStatus,
    onPhone: (WallpaperCategory) -> Unit,
    onOpenNetworkSettings: () -> Unit = {},
    onSettled: (Boolean) -> Unit = {},
    warm: Boolean = false,
) {
    val resources = LocalContext.current.resources
    val panelState = remember { SplitPanelState() }
    val requesters = remember { HashMap<String, FocusRequester>() }
    var lastFocused by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var cat by remember { mutableStateOf(category) }
    var playbackFor by remember { mutableStateOf<String?>(null) }
    var pendingWallpaperCard by remember { mutableStateOf<String?>(null) }
    var wallpaperPage by remember { mutableStateOf<Int?>(null) }
    var settledNow by remember { mutableStateOf(false) }
    val homeScroll = rememberScrollState()
    val ssScroll = rememberScrollState()
    val weatherScroll = rememberScrollState()
    val reducedMotion = LocalReducedMotion.current || AerialSettings.lite

    val focus = remember(requesters) {
        PanelFocus(requesters) { id ->
            val key = categoryId(cat)
            if (lastFocused[key] != id) lastFocused = lastFocused + (key to id)
        }
    }

    // Opening: adopt the requested category and reset transient navigation state.
    LaunchedEffect(visible, category, focusTarget) {
        if (visible) {
            cat = if (focusTarget == WallpaperFocus.HiddenApps) WallpaperCategory.Home else category
            playbackFor = null
            pendingWallpaperCard = null
            wallpaperPage = null
            // A fresh opening starts from the selected wallpaper page; returning from a nested
            // overlay is directed by focusId instead.
            if (focusId == null) lastFocused = emptyMap()
        }
    }
    LaunchedEffect(visible) { if (!visible) playbackFor = null }
    LaunchedEffect(cat) { playbackFor = null }

    BackHandler(enabled = visible) {
        when {
            confirmPinOff -> onDismissConfirmPinOff()
            playbackFor != null -> {
                val closing = playbackFor
                playbackFor = null
                pendingWallpaperCard = closing
            }
            !panelState.leftFocused -> panelState.focusLeft(categoryId(cat))
            else -> onDismiss()
        }
    }

    // Return focus after the panel settles: to a named item (returning from Hidden Apps, PIN or
    // Phone Management), or to the selected left category.
    val cancelConfirmFocus = remember { FocusRequester() }
    LaunchedEffect(visible, settledNow, focusTarget, focusId, confirmPinOff) {
        if (!visible || !settledNow) return@LaunchedEffect
        withFrameNanos { }
        if (confirmPinOff) {
            runCatching { cancelConfirmFocus.requestFocus() }
            return@LaunchedEffect
        }
        val target = when {
            focusTarget == WallpaperFocus.HiddenApps -> "hidden"
            focusId == "phone" -> null
            else -> focusId
        }
        if (focusId == "phone" && focusId != null) {
            panelState.focusLeft("phone")
        } else if (target != null && requesters[target] != null) {
            runCatching { requesters[target]!!.requestFocus() }
        } else {
            panelState.focusLeft(categoryId(cat))
        }
    }

    val categories = WallpaperCategory.entries.map { c ->
        PanelItem(
            id = categoryId(c),
            label = resources.getString(
                when (c) {
                    WallpaperCategory.Wallpaper -> R.string.wp_wallpaper
                    WallpaperCategory.Home -> R.string.st_home_layout
                    WallpaperCategory.Screensaver -> R.string.wp_screensaver
                    WallpaperCategory.Weather -> R.string.wp_weather
                    WallpaperCategory.Family -> R.string.family_system
                },
            ),
            glyph = when (c) {
                WallpaperCategory.Wallpaper -> Glyph.Photo
                WallpaperCategory.Home -> Glyph.Grid
                WallpaperCategory.Screensaver -> Glyph.Display
                WallpaperCategory.Weather -> Glyph.Sun
                WallpaperCategory.Family -> Glyph.Kids
            },
        )
    }
    val phoneItem = PanelItem(id = "phone", label = resources.getString(R.string.phone_manage), glyph = Glyph.Phone, chevron = true)

    SplitPanel(
        visible = visible,
        state = panelState,
        title = resources.getString(R.string.wp_title),
        categories = categories,
        selected = categoryId(cat),
        onSelect = { id ->
            categoryFromId(id)?.let { next ->
                if (next != cat) {
                    cat = next
                    playbackFor = null
                    pendingWallpaperCard = null
                }
            }
        },
        onFooter = { onPhone(cat) },
        footerItem = phoneItem,
        onSettled = { settled ->
            settledNow = settled
            onSettled(settled)
        },
        warm = warm,
        onDismissOutside = onDismiss,
    ) { _, settled ->
        AnimatedContent(
            targetState = cat,
            transitionSpec = {
                if (reducedMotion) {
                    (fadeIn(tween(80)) togetherWith fadeOut(tween(80))).using(SizeTransform { _, _ -> tween(0) })
                } else {
                    (fadeIn(tween(130, easing = Motion.EaseOut)) togetherWith fadeOut(tween(110, easing = Motion.EaseOut)))
                        .using(SizeTransform { _, _ -> tween(0) })
                }
            },
            label = "wp-category",
        ) { shown ->
            if (shown != cat) return@AnimatedContent
            when (shown) {
                WallpaperCategory.Wallpaper -> {
                    val opening = playbackFor
                    if (opening != null) {
                        PlaybackSettings(
                            wpId = opening,
                            visible = visible,
                            settled = settled,
                            panelState = panelState,
                            focus = focus,
                            onBack = {
                                playbackFor = null
                                pendingWallpaperCard = opening
                            },
                        )
                    } else {
                        WallpaperGrid(
                            visible = visible,
                            settled = settled,
                            panelState = panelState,
                            focus = focus,
                            lastFocused = lastFocused[categoryId(WallpaperCategory.Wallpaper)],
                            page = wallpaperPage,
                            onPage = { wallpaperPage = it },
                            pendingCard = pendingWallpaperCard,
                            onPendingConsumed = { pendingWallpaperCard = null },
                            onOpenPlayback = { id -> playbackFor = id },
                        )
                    }
                }
                WallpaperCategory.Home -> HomeContent(
                    visible = visible,
                    settled = settled,
                    panelState = panelState,
                    focus = focus,
                    lastFocused = lastFocused[categoryId(WallpaperCategory.Home)],
                    hiddenCount = hiddenCount,
                    onHiddenApps = { onHiddenApps(WallpaperCategory.Home, "hidden") },
                    onHomeLock = { on -> onHomeLock(on, WallpaperCategory.Home, "home_lock") },
                    scroll = homeScroll,
                )
                WallpaperCategory.Screensaver -> ScreensaverContent(
                    visible = visible,
                    settled = settled,
                    panelState = panelState,
                    focus = focus,
                    lastFocused = lastFocused[categoryId(WallpaperCategory.Screensaver)],
                    onStartScreensaver = onStartScreensaver,
                    scroll = ssScroll,
                )
                WallpaperCategory.Weather -> WeatherContent(
                    visible = visible,
                    settled = settled,
                    panelState = panelState,
                    focus = focus,
                    lastFocused = lastFocused[categoryId(WallpaperCategory.Weather)],
                    onPhone = { onPhone(WallpaperCategory.Weather) },
                    scroll = weatherScroll,
                )
                WallpaperCategory.Family -> when {
                    confirmPinOff -> ConfirmPinOffContent(
                        cancelFocus = cancelConfirmFocus,
                        visible = visible,
                        settled = settled,
                        onCancel = onDismissConfirmPinOff,
                        onConfirm = onConfirmPinOff,
                    )
                    else -> FamilyContent(
                        visible = visible,
                        settled = settled,
                        panelState = panelState,
                        focus = focus,
                        lastFocused = lastFocused[categoryId(WallpaperCategory.Family)],
                        homeStatus = homeStatus,
                        onPin = { on -> onPin(on, WallpaperCategory.Family, "family_pin") },
                        onKids = { onKids(WallpaperCategory.Family, "family_kids") },
                    )
                }
            }
        }
    }
}

/** A group of rows in a card with a note under it that follows the focused row and never jumps. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun GroupBlock(
    title: String? = null,
    note: String? = null,
    rows: @Composable ColumnScope.(setNote: (String?) -> Unit) -> Unit,
) {
    var focusedNote by remember { mutableStateOf<String?>(null) }
    var inside by remember { mutableStateOf(false) }
    var height by remember { mutableStateOf(0f) }
    val withNote = remember {
        object : BringIntoViewResponder {
            override fun calculateRectForParent(localRect: Rect) =
                Rect(localRect.left, localRect.top, localRect.right, maxOf(localRect.bottom, height))
            override suspend fun bringChildIntoView(localRect: () -> Rect?) {}
        }
    }
    Column(Modifier.fillMaxWidth()) {
        if (title != null) {
            BasicText(title, style = Type.GroupTitle, modifier = Modifier.padding(start = 2.dp, bottom = 8.dp))
        }
        Column(Modifier.fillMaxWidth().onSizeChanged { height = it.height.toFloat() }.bringIntoViewResponder(withNote)) {
            PanelCard {
                Column(
                    Modifier.fillMaxWidth().onFocusChanged { inside = it.hasFocus },
                ) { rows { focusedNote = it } }
            }
            Box(Modifier.height(40.dp).padding(start = 18.dp, end = 18.dp, top = 7.dp)) {
                (if (inside) focusedNote ?: note else note)?.let {
                    BasicText(it, style = Type.Note, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@Composable
private fun OptionChip(
    label: String,
    selected: Boolean,
    focusRequester: FocusRequester?,
    rowStart: Boolean,
    rowEnd: Boolean,
    focus: PanelFocus,
    rowId: String,
    hint: String? = null,
    onFocused: (() -> Unit)? = null,
    onLeftEdge: (() -> Unit)? = null,
    onClick: () -> Unit,
) {
    Pressable(
        onClick = onClick,
        focusRequester = focusRequester,
        focusedScale = 1.05f,
        modifier = Modifier
            .onFocusChanged {
                if (it.isFocused) {
                    focus.active(rowId)
                    onFocused?.invoke()
                }
            }
            .focusProperties {
                if (rowStart) left = FocusRequester.Cancel
                if (rowEnd) right = FocusRequester.Cancel
            },
        onKey = { e ->
            if (onLeftEdge != null && e.type == KeyEventType.KeyDown && e.nativeKeyEvent.keyCode == NativeKeyEvent.KEYCODE_DPAD_LEFT) {
                onLeftEdge(); true
            } else false
        },
    ) { state ->
        val bg by animateColorAsState(
            when {
                state.focused -> Palette.PanelFocus
                selected -> Palette.CategorySelected
                else -> Color(0xFF243F68)
            },
            tween(130, easing = Motion.EaseOut),
            label = "chip-bg",
        )
        val fg = if (state.focused) Palette.PanelOnFocus else Palette.OnPanel
        Row(
            Modifier
                .smoothBackground({ bg }, 12.dp)
                .height(40.dp)
                .padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (selected) GlyphIcon(Glyph.Check, fg, 14.dp)
            BasicText(label, style = Type.Body.copy(color = fg, fontSize = 15.sp, fontWeight = FontWeight.W600), maxLines = 1)
        }
    }
}

@Composable
private fun <T> ChoiceRow(
    rowId: String,
    label: Int,
    hint: String?,
    note: (String?) -> Unit,
    options: List<Pair<T, Any>>,
    current: T,
    choose: (T) -> Unit,
    focus: PanelFocus,
    first: Boolean = false,
    stacked: Boolean = options.size > 3,
    hintOf: (@Composable (T) -> String?)? = null,
    onLeftEdge: () -> Unit,
) {
    if (!first) PanelCardDivider()
    val useStack = stacked || options.size > 3
    val rowNote: (String, String?) -> Unit = { _, h -> note(h) }
    if (useStack) {
        Column(Modifier.fillMaxWidth().padding(start = 18.dp, end = 18.dp, top = 10.dp, bottom = 10.dp)) {
            BasicText(stringResource(label), style = Type.RowText, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                options.forEachIndexed { index, (value, text) ->
                    val optionHint = if (hintOf != null) hintOf(value) else hint
                    val optionLabel = if (text is Int) stringResource(text) else text.toString()
                    OptionChip(
                        label = optionLabel,
                        selected = current == value,
                        focusRequester = if (current == value) focus.req(rowId) else null,
                        rowStart = index == 0,
                        rowEnd = index == options.lastIndex,
                        focus = focus,
                        rowId = rowId,
                        hint = optionHint,
                        onFocused = { rowNote(rowId, optionHint) },
                        onLeftEdge = if (index == 0) onLeftEdge else null,
                    ) {
                        choose(value)
                        note(optionHint)
                    }
                }
            }
        }
    } else {
        Row(
            Modifier.fillMaxWidth().height(52.dp).padding(horizontal = 18.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            BasicText(stringResource(label), style = Type.RowText, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            options.forEachIndexed { index, (value, text) ->
                val optionHint = if (hintOf != null) hintOf(value) else hint
                val optionLabel = if (text is Int) stringResource(text) else text.toString()
                OptionChip(
                    label = optionLabel,
                    selected = current == value,
                    focusRequester = if (current == value) focus.req(rowId) else null,
                    rowStart = index == 0,
                    rowEnd = index == options.lastIndex,
                    focus = focus,
                    rowId = rowId,
                    hint = optionHint,
                    onFocused = { rowNote(rowId, optionHint) },
                    onLeftEdge = if (index == 0) onLeftEdge else null,
                ) {
                    choose(value)
                    note(optionHint)
                }
            }
        }
    }
}

@Composable
private fun ActionRow(
    rowId: String,
    label: Int,
    hint: String?,
    note: (String?) -> Unit,
    focus: PanelFocus,
    first: Boolean = false,
    trailing: String? = null,
    glyph: Glyph? = null,
    onLeftEdge: () -> Unit,
    onClick: () -> Unit,
) {
    if (!first) PanelCardDivider()
    val requester = focus.req(rowId)
    Pressable(
        onClick = onClick,
        focusRequester = requester,
        focusedScale = 1f,
        modifier = Modifier
            .fillMaxWidth()
            .onFocusChanged {
                if (it.isFocused) {
                    focus.active(rowId)
                    note(hint)
                }
            }
            .focusProperties { left = FocusRequester.Cancel; right = FocusRequester.Cancel }
            .onKeyEvent { e ->
                if (e.type == KeyEventType.KeyDown && e.nativeKeyEvent.keyCode == NativeKeyEvent.KEYCODE_DPAD_LEFT) {
                    onLeftEdge(); true
                } else false
            },
    ) { state ->
        val bg by animateColorAsState(if (state.focused) Palette.PanelFocus else Color.Transparent, tween(120, easing = Motion.EaseOut), label = "action-bg")
        val fg = if (state.focused) Palette.PanelOnFocus else Palette.OnPanel
        Row(
            Modifier.fillMaxWidth().smoothBackground({ bg }, 12.dp).height(52.dp).padding(horizontal = 18.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (glyph != null) GlyphIcon(glyph, fg, 22.dp)
            BasicText(stringResource(label), style = Type.RowText.copy(color = fg), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            if (trailing != null) {
                BasicText(trailing, style = Type.RowText.copy(color = if (state.focused) Palette.PanelOnFocus.copy(alpha = 0.7f) else Palette.OnPanelSecondary, fontSize = 16.sp), maxLines = 1)
            }
            GlyphIcon(Glyph.ChevronRight, if (state.focused) fg else Palette.OnPanelSecondary, 18.dp)
        }
    }
}

@Composable
private fun ReadOnlyRow(
    label: String,
    value: String,
    first: Boolean = false,
    small: Boolean = false,
    modifier: Modifier = Modifier,
    trailingIcon: (@Composable () -> Unit)? = null,
) {
    if (!first) PanelCardDivider()
    Row(
        modifier.fillMaxWidth().height(52.dp).padding(horizontal = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BasicText(label, style = Type.RowText.copy(fontSize = 17.sp), maxLines = 1, modifier = Modifier.weight(1f))
        if (trailingIcon != null) {
            trailingIcon()
            Spacer(Modifier.width(8.dp))
        }
        BasicText(
            value,
            style = Type.RowText.copy(
                fontSize = if (small) 15.sp else 17.sp,
                lineHeight = if (small) 18.sp else 22.sp,
                fontWeight = FontWeight.W500,
                textAlign = androidx.compose.ui.text.style.TextAlign.End,
            ),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1.4f),
        )
    }
}

@Composable
private fun ContentTitle(title: String) {
    BasicText(title, style = Type.ColumnTitle, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.height(36.dp))
}

@Composable
private fun HomeContent(
    visible: Boolean,
    settled: Boolean,
    panelState: SplitPanelState,
    focus: PanelFocus,
    lastFocused: String?,
    hiddenCount: Int,
    onHiddenApps: () -> Unit,
    onHomeLock: (Boolean) -> Unit,
    scroll: androidx.compose.foundation.ScrollState,
) {
    val onLeft = { panelState.focusLeft(categoryId(WallpaperCategory.Home)) }
    var note by remember { mutableStateOf<String?>(null) }
    val enterTarget = lastFocused ?: "layout"
    var seenEnter by remember { mutableIntStateOf(panelState.enterRightRequest) }
    LaunchedEffect(panelState.enterRightRequest) {
        if (panelState.enterRightRequest == seenEnter) return@LaunchedEffect
        seenEnter = panelState.enterRightRequest
        if (visible && settled) {
            withFrameNanos { }
            runCatching { focus.req(enterTarget).requestFocus() }
        }
    }
    Column(Modifier.fillMaxSize()) {
        ContentTitle(stringResource(R.string.st_home_layout))
        Spacer(Modifier.height(14.dp))
        Column(Modifier.weight(1f).verticalScroll(scroll)) {
            GroupBlock(title = stringResource(R.string.home_group_layout), note = stringResource(R.string.st_home_layout_hint)) { setNote ->
                ChoiceRow(
                    rowId = "layout", label = R.string.st_layout, hint = stringResource(R.string.st_home_layout_hint),
                    note = setNote, focus = focus, first = true, onLeftEdge = onLeft,
                    options = listOf(true to R.string.st_home_one_row, false to R.string.st_home_standard),
                    current = AerialSettings.oneRowHome, choose = AerialSettings::chooseOneRowHome,
                )
                if (AerialSettings.oneRowHome) {
                    ChoiceRow(
                        rowId = "peek", label = R.string.next_row_hint, hint = stringResource(R.string.next_row_hint_desc),
                        note = setNote, focus = focus, onLeftEdge = onLeft,
                        options = listOf(true to R.string.next_row_show, false to R.string.next_row_hide),
                        current = AerialSettings.peekNextRow, choose = AerialSettings::choosePeekNextRow,
                    )
                }
                ChoiceRow(
                    rowId = "columns", label = R.string.st_columns, hint = stringResource(R.string.st_columns_hint),
                    note = setNote, focus = focus, onLeftEdge = onLeft,
                    options = AerialSettings.HOME_COLUMNS.map { it to it.toString() },
                    current = AerialSettings.homeColumns, choose = AerialSettings::chooseHomeColumns,
                )
                ChoiceRow(
                    rowId = "plate", label = R.string.st_plate, hint = stringResource(R.string.st_plate_hint),
                    note = setNote, focus = focus, onLeftEdge = onLeft,
                    options = listOf(true to R.string.st_plate_glass, false to R.string.st_plate_none),
                    current = AerialSettings.homePlate, choose = AerialSettings::chooseHomePlate,
                )
                ChoiceRow(
                    rowId = "names", label = R.string.st_names, hint = stringResource(R.string.st_names_hint),
                    note = setNote, focus = focus, onLeftEdge = onLeft,
                    options = listOf(false to R.string.st_names_focused, true to R.string.st_names_all),
                    current = AerialSettings.showAllNames, choose = AerialSettings::chooseShowAllNames,
                )
                ActionRow(
                    rowId = "hidden", label = R.string.st_hidden_apps, hint = stringResource(R.string.st_hidden_apps_hint),
                    note = setNote, focus = focus, onLeftEdge = onLeft, onClick = onHiddenApps,
                    trailing = if (hiddenCount == 0) stringResource(R.string.st_hidden_none) else stringResource(R.string.st_hidden_count, hiddenCount),
                )
                ChoiceRow(
                    rowId = "home_lock", label = R.string.st_home_lock, hint = stringResource(R.string.st_home_lock_hint),
                    note = setNote, focus = focus, onLeftEdge = onLeft,
                    options = listOf(false to R.string.st_off, true to R.string.st_on),
                    current = AerialSettings.homeLocked,
                    choose = { on ->
                        if (on != AerialSettings.homeLocked) onHomeLock(on)
                    },
                )
            }
            Spacer(Modifier.height(12.dp))
            GroupBlock(title = stringResource(R.string.home_group_clock)) { setNote ->
                ChoiceRow(
                    rowId = "clock_pos", label = R.string.st_clock, hint = stringResource(R.string.st_clock_hint),
                    note = setNote, focus = focus, first = true, onLeftEdge = onLeft,
                    options = listOf(false to R.string.st_clock_left, true to R.string.st_clock_right),
                    current = AerialSettings.clockRight, choose = AerialSettings::chooseClockRight,
                )
                ChoiceRow(
                    rowId = "clock_size", label = R.string.st_clock_size, hint = stringResource(R.string.st_clock_size_hint),
                    note = setNote, focus = focus, onLeftEdge = onLeft,
                    options = listOf(false to R.string.st_clock_small, true to R.string.st_clock_large),
                    current = AerialSettings.largeClock, choose = AerialSettings::chooseLargeClock,
                )
                ChoiceRow(
                    rowId = "clock_hours", label = R.string.st_clock_hours, hint = stringResource(R.string.st_clock_hours_hint),
                    note = setNote, focus = focus, onLeftEdge = onLeft,
                    options = listOf(
                        ClockHours.System to R.string.st_clock_hours_system,
                        ClockHours.H24 to R.string.st_clock_hours_24,
                        ClockHours.H12 to R.string.st_clock_hours_12,
                    ),
                    current = AerialSettings.clockHours, choose = AerialSettings::chooseClockHours,
                )
                ChoiceRow(
                    rowId = "weather_show", label = R.string.wp_weather, hint = null,
                    note = setNote, focus = focus, onLeftEdge = onLeft,
                    options = listOf(true to R.string.st_on, false to R.string.st_off),
                    current = AerialSettings.showWeather, choose = AerialSettings::chooseShowWeather,
                )
            }
            Spacer(Modifier.height(12.dp))
            GroupBlock(title = stringResource(R.string.home_group_effects)) { setNote ->
                ChoiceRow(
                    rowId = "focus_style", label = R.string.st_focus_style, hint = null,
                    note = setNote, focus = focus, first = true, onLeftEdge = onLeft,
                    options = listOf(FocusStyle.HighContrast to R.string.st_focus_high, FocusStyle.Standard to R.string.st_focus_standard),
                    current = AerialSettings.focusStyle, choose = AerialSettings::chooseFocusStyle,
                    hintOf = { stringResource(if (it == FocusStyle.HighContrast) R.string.st_focus_high_hint else R.string.st_focus_standard_hint) },
                )
                ChoiceRow(
                    rowId = "sounds", label = R.string.st_sounds, hint = null,
                    note = setNote, focus = focus, onLeftEdge = onLeft,
                    options = listOf(UiSounds.Tv to R.string.st_sounds_tv, UiSounds.Aerial to R.string.st_sounds_aerial, UiSounds.Off to R.string.st_off),
                    current = AerialSettings.uiSounds,
                    choose = { AerialSettings.chooseUiSounds(it); Sounds.prepare() },
                    hintOf = {
                        when (it) {
                            UiSounds.Tv -> stringResource(R.string.st_sounds_tv_hint)
                            UiSounds.Aerial -> stringResource(R.string.st_sounds_hint)
                            UiSounds.Off -> null
                        }
                    },
                )
                ChoiceRow(
                    rowId = "effects", label = R.string.st_effects, hint = null,
                    note = setNote, focus = focus, onLeftEdge = onLeft,
                    options = listOf(Effects.Auto to R.string.st_effects_auto, Effects.Full to R.string.st_effects_full, Effects.Lite to R.string.st_effects_lite),
                    current = AerialSettings.effects, choose = AerialSettings::chooseEffects,
                    hintOf = {
                        stringResource(if (it == Effects.Auto && AerialSettings.lowEnd) R.string.st_effects_auto_lite_hint else R.string.st_effects_hint)
                    },
                )
            }
            Spacer(Modifier.height(12.dp))
        }
    }
}

@Composable
private fun ScreensaverContent(
    visible: Boolean,
    settled: Boolean,
    panelState: SplitPanelState,
    focus: PanelFocus,
    lastFocused: String?,
    onStartScreensaver: () -> Unit,
    scroll: androidx.compose.foundation.ScrollState,
) {
    val context = LocalContext.current
    val onLeft = { panelState.focusLeft(categoryId(WallpaperCategory.Screensaver)) }
    val target = lastFocused ?: "ss_kind"
    var seenEnter by remember { mutableIntStateOf(panelState.enterRightRequest) }
    LaunchedEffect(panelState.enterRightRequest) {
        if (panelState.enterRightRequest == seenEnter) return@LaunchedEffect
        seenEnter = panelState.enterRightRequest
        if (visible && settled) {
            withFrameNanos { }
            runCatching { focus.req(target).requestFocus() }
        }
    }
    val sleep = remember { HomeGuardService.canSleep } || Wallpapers.screensaver == ScreensaverMode.Sleep
    val modes = remember(sleep) {
        listOf(
            ScreensaverMode.Aerial to R.string.ss_aerial,
            ScreensaverMode.Photos to R.string.ss_photos,
            ScreensaverMode.Clock to R.string.ss_clock,
            ScreensaverMode.Videos to R.string.ss_videos,
            ScreensaverMode.System to R.string.ss_system,
        ).let { if (sleep) it + (ScreensaverMode.Sleep to R.string.ss_sleep) else it }
    }
    val hasStart = Wallpapers.screensaver != ScreensaverMode.Sleep
    Column(Modifier.fillMaxSize()) {
        ContentTitle(stringResource(R.string.wp_screensaver))
        Spacer(Modifier.height(14.dp))
        Column(Modifier.weight(1f).verticalScroll(scroll)) {
            GroupBlock { setNote ->
                fun modeHint(mode: ScreensaverMode?): String? = when {
                    mode == ScreensaverMode.Videos -> context.getString(R.string.ss_videos_hint)
                    mode == ScreensaverMode.System -> context.getString(R.string.ss_system_hint)
                    mode == ScreensaverMode.Sleep -> context.getString(R.string.ss_sleep_hint)
                    mode == Wallpapers.screensaver && Wallpapers.screensaverFollows -> context.getString(R.string.ss_follow_hint)
                    mode == null && AerialSettings.backStartsScreensaver -> context.getString(R.string.ss_back_hint)
                    else -> null
                }
                Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        BasicText(stringResource(R.string.ss_kind), style = Type.RowText, modifier = Modifier.weight(1f))
                        if (hasStart) {
                            val startLabel = stringResource(R.string.ss_start)
                            Pressable(
                                onClick = onStartScreensaver,
                                focusedScale = 1.05f,
                                label = startLabel,
                                onKey = { e ->
                                    if (e.type == KeyEventType.KeyDown && e.nativeKeyEvent.keyCode == NativeKeyEvent.KEYCODE_DPAD_LEFT) {
                                        onLeft(); true
                                    } else false
                                },
                                modifier = Modifier.onFocusChanged {
                                    if (it.isFocused) {
                                        focus.active("ss_start")
                                        setNote(context.getString(R.string.ss_back_hint))
                                    }
                                },
                            ) { st ->
                                val bg by animateColorAsState(if (st.focused) Palette.PanelFocus else Color(0xFF243F68), tween(130, easing = Motion.EaseOut), label = "ss-start")
                                val fg = if (st.focused) Palette.PanelOnFocus else Palette.OnPanel
                                Row(
                                    Modifier.smoothBackground({ bg }, 12.dp).height(40.dp).padding(horizontal = 14.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    GlyphIcon(Glyph.Play, fg, 14.dp)
                                    BasicText(startLabel, style = Type.Body.copy(color = fg, fontSize = 15.sp, fontWeight = FontWeight.W600), maxLines = 1)
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        modes.chunked(3).forEachIndexed { chunkIndex, rowModes ->
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                rowModes.forEachIndexed { indexInRow, (mode, labelRes) ->
                                    val index = chunkIndex * 3 + indexInRow
                                    val label = stringResource(labelRes)
                                    val requester = if (Wallpapers.screensaver == mode) focus.req("ss_kind") else null
                                    OptionChip(
                                        label = label,
                                        selected = Wallpapers.screensaver == mode,
                                        focusRequester = requester,
                                        rowStart = indexInRow == 0,
                                        rowEnd = indexInRow == rowModes.lastIndex && !hasStart,
                                        focus = focus,
                                        rowId = "ss_kind",
                                        hint = modeHint(mode),
                                        onFocused = { setNote(modeHint(mode)) },
                                        onLeftEdge = if (indexInRow == 0) onLeft else null,
                                    ) {
                                        Wallpapers.chooseScreensaver(mode)
                                        setNote(modeHint(mode))
                                    }
                                }
                            }
                        }
                    }
                }
                val qualities = remember { AerialFormats.supported(context) }
                if (qualities.size > 1) {
                    val keeps = stringResource(
                        R.string.ss_aerial_keeps,
                        remember { android.text.format.Formatter.formatShortFileSize(context, AerialStream.keepLimit(context)) },
                        AerialSet.MAX,
                    )
                    ChoiceRow(
                        rowId = "ss_quality", label = R.string.ss_quality, hint = keeps, note = setNote, focus = focus, onLeftEdge = onLeft,
                        options = listOf(AerialQuality.Auto to R.string.ss_quality_auto, AerialQuality.Hd to R.string.ss_quality_hd) +
                            listOf(AerialQuality.Uhd to R.string.ss_quality_uhd, AerialQuality.DolbyVision to R.string.ss_quality_dv)
                                .filter { it.first in qualities },
                        current = AerialSettings.aerialQuality, choose = AerialSettings::chooseAerialQuality,
                    )
                }
                if (Wallpapers.screensaver == ScreensaverMode.Aerial || Wallpapers.screensaver == ScreensaverMode.Photos) {
                    ChoiceRow(
                        rowId = "ss_time", label = R.string.ss_show_time, hint = stringResource(R.string.ss_show_time_hint), note = setNote,
                        focus = focus, onLeftEdge = onLeft,
                        options = listOf(true to R.string.st_on, false to R.string.st_off),
                        current = AerialSettings.screensaverClock, choose = AerialSettings::chooseScreensaverClock,
                    )
                    ChoiceRow(
                        rowId = "ss_caption", label = R.string.ss_show_caption, hint = stringResource(R.string.ss_show_caption_hint), note = setNote,
                        focus = focus, onLeftEdge = onLeft,
                        options = listOf(true to R.string.st_on, false to R.string.st_off),
                        current = AerialSettings.screensaverCaption, choose = AerialSettings::chooseScreensaverCaption,
                    )
                }
                if (Wallpapers.screensaver == ScreensaverMode.System) {
                    PanelCardDivider()
                    val delay = remember { SystemScreensaver.firmwareDelayMs(context) }
                    val text = when {
                        delay == null -> stringResource(R.string.ss_delay_system)
                        delay == 0L -> stringResource(R.string.ss_delay_system_off)
                        else -> stringResource(R.string.ss_delay_system_minutes, ((delay + 30_000) / 60_000).coerceAtLeast(1).toInt())
                    }
                    ReadOnlyRow(label = stringResource(R.string.ss_delay), value = text)
                } else {
                    ChoiceRow(
                        rowId = "ss_delay", label = R.string.ss_delay, hint = null, note = setNote, focus = focus, onLeftEdge = onLeft,
                        options = AerialSettings.screensaverChoices.map {
                            it to if (it == AerialSettings.NEVER) context.getString(R.string.ss_never) else context.getString(R.string.ss_minutes, it)
                        },
                        current = AerialSettings.screensaverMinutes, choose = AerialSettings::chooseScreensaverMinutes,
                    )
                }
                ChoiceRow(
                    rowId = "ss_back", label = R.string.ss_back, hint = stringResource(R.string.ss_back_choice_hint), note = setNote,
                    focus = focus, onLeftEdge = onLeft,
                    options = listOf(true to R.string.ss_back_on, false to R.string.ss_back_off),
                    current = AerialSettings.backStartsScreensaver, choose = AerialSettings::chooseBackStartsScreensaver,
                )
            }
            Spacer(Modifier.height(12.dp))
        }
    }
}

@Composable
private fun WeatherContent(
    visible: Boolean,
    settled: Boolean,
    panelState: SplitPanelState,
    focus: PanelFocus,
    lastFocused: String?,
    onPhone: () -> Unit,
    scroll: androidx.compose.foundation.ScrollState,
) {
    val onLeft = { panelState.focusLeft(categoryId(WallpaperCategory.Weather)) }
    val target = lastFocused ?: "weather_phone"
    var seenEnter by remember { mutableIntStateOf(panelState.enterRightRequest) }
    LaunchedEffect(panelState.enterRightRequest) {
        if (panelState.enterRightRequest == seenEnter) return@LaunchedEffect
        seenEnter = panelState.enterRightRequest
        if (visible && settled) {
            withFrameNanos { }
            runCatching { focus.req(target).requestFocus() }
        }
    }
    val place = Weather.place
    val w = Weather.now
    val kind = w?.let {
        stringResource(
            when (it.kind) {
                WeatherKind.Clear -> R.string.wx_clear
                WeatherKind.PartlyCloudy -> R.string.wx_partly_cloudy
                WeatherKind.Cloudy -> R.string.wx_cloudy
                WeatherKind.Fog -> R.string.wx_fog
                WeatherKind.Rain -> R.string.wx_rain
                WeatherKind.Snow -> R.string.wx_snow
                WeatherKind.Thunder -> R.string.wx_thunder
            },
        )
    }
    val status = if (w != null) listOfNotNull(place, stringResource(R.string.weather_temperature, w.celsius) + " $kind").joinToString(" · ") else stringResource(R.string.wp_weather_none)
    val defaultNote = when {
        Weather.chosen -> stringResource(R.string.wp_weather_chosen)
        place != null -> stringResource(R.string.wp_weather_guessed)
        else -> stringResource(R.string.wp_weather_none)
    }
    Column(Modifier.fillMaxSize()) {
        ContentTitle(stringResource(R.string.wp_weather))
        Spacer(Modifier.height(14.dp))
        Column(Modifier.weight(1f).verticalScroll(scroll)) {
            GroupBlock(note = defaultNote) { setNote ->
                ReadOnlyRow(stringResource(R.string.wp_weather_city), place ?: stringResource(R.string.wp_weather_none), first = true, small = true)
                PanelCardDivider()
                ReadOnlyRow(
                    stringResource(R.string.weather_source),
                    when {
                        Weather.chosen -> stringResource(R.string.weather_source_phone)
                        place != null -> stringResource(R.string.weather_source_network)
                        else -> stringResource(R.string.weather_source_none)
                    },
                )
                PanelCardDivider()
                ReadOnlyRow(stringResource(R.string.weather_state), status, small = true)
                ActionRow(
                    rowId = "weather_phone", label = R.string.phone_manage, hint = defaultNote, note = setNote,
                    focus = focus, onLeftEdge = onLeft, trailing = stringResource(R.string.weather_set_city), glyph = Glyph.Phone,
                    onClick = onPhone,
                )
            }
            Spacer(Modifier.height(12.dp))
        }
    }
}

@Composable
private fun ToggleSwitch(on: Boolean, focusedRow: Boolean) {
    Canvas(Modifier.size(44.dp, 24.dp)) {
        val r = size.height / 2f
        val track = when {
            on -> Palette.Applied
            focusedRow -> Color(0xFFB7C6DE)
            else -> Color(0xFF304B76)
        }
        drawRoundRect(track, cornerRadius = androidx.compose.ui.geometry.CornerRadius(r, r))
        val knobR = size.height / 2f - 3.dp.toPx()
        val cx = if (on) size.width - size.height / 2f else size.height / 2f
        drawCircle(Color.White, radius = knobR, center = androidx.compose.ui.geometry.Offset(cx, size.height / 2f))
    }
}

@Composable
private fun FamilyRow(
    rowId: String,
    glyph: Glyph,
    label: Int,
    focus: PanelFocus,
    onLeftEdge: () -> Unit,
    hint: String,
    onFocused: () -> Unit,
    first: Boolean = false,
    modifier: Modifier = Modifier,
    trailing: @Composable (focused: Boolean) -> Unit,
    onClick: () -> Unit,
) {
    if (!first) PanelCardDivider()
    val requester = focus.req(rowId)
    Pressable(
        onClick = onClick,
        focusRequester = requester,
        focusedScale = 1f,
        modifier = modifier
            .fillMaxWidth()
            .onFocusChanged {
                if (it.isFocused) {
                    focus.active(rowId)
                    onFocused()
                }
            }
            .focusProperties { left = FocusRequester.Cancel; right = FocusRequester.Cancel }
            .onKeyEvent { e ->
                if (e.type == KeyEventType.KeyDown && e.nativeKeyEvent.keyCode == NativeKeyEvent.KEYCODE_DPAD_LEFT) {
                    onLeftEdge(); true
                } else false
            },
    ) { state ->
        val bg by animateColorAsState(if (state.focused) Palette.PanelFocus else Color.Transparent, tween(120, easing = Motion.EaseOut), label = "family-row-bg")
        val fg = if (state.focused) Palette.PanelOnFocus else Palette.OnPanel
        Row(
            Modifier.fillMaxWidth().fillMaxHeight().smoothBackground({ bg }, 12.dp).padding(horizontal = 18.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            GlyphIcon(glyph, fg, 22.dp)
            BasicText(stringResource(label), style = Type.RowText.copy(color = fg), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            trailing(state.focused)
        }
    }
}

@Composable
private fun FamilyContent(
    visible: Boolean,
    settled: Boolean,
    panelState: SplitPanelState,
    focus: PanelFocus,
    lastFocused: String?,
    homeStatus: HomeStatus,
    onPin: (Boolean) -> Unit,
    onKids: () -> Unit,
) {
    val onLeft = { panelState.focusLeft(categoryId(WallpaperCategory.Family)) }
    val target = lastFocused ?: "family_pin"
    var seenEnter by remember { mutableIntStateOf(panelState.enterRightRequest) }
    LaunchedEffect(panelState.enterRightRequest) {
        if (panelState.enterRightRequest == seenEnter) return@LaunchedEffect
        seenEnter = panelState.enterRightRequest
        if (visible && settled) {
            withFrameNanos { }
            runCatching { focus.req(target).requestFocus() }
        }
    }
    val pinHint = stringResource(R.string.st_pin_hint)
    val pinOffHint = stringResource(R.string.family_pin_off_hint)
    val kidsHint = stringResource(R.string.st_kids_hint)
    var hint by remember { mutableStateOf<String?>(null) }
    val shownHint = hint ?: kidsHint
    val kidsValue = when {
        !Restricted.enabled -> stringResource(R.string.st_off)
        Restricted.kind == RestrictedKind.Kids -> stringResource(R.string.kids_kind_kids)
        else -> stringResource(R.string.kids_kind_elders)
    }
    Column(Modifier.fillMaxSize()) {
        ContentTitle(stringResource(R.string.family_system))
        Spacer(Modifier.height(20.dp))
        PanelCard(Modifier.height(112.dp)) {
            FamilyRow(
                rowId = "family_pin", glyph = Glyph.Shield, label = R.string.st_pin, focus = focus, onLeftEdge = onLeft,
                hint = if (AerialSettings.pinSet) pinOffHint else pinHint,
                onFocused = { hint = if (AerialSettings.pinSet) pinOffHint else pinHint },
                first = true,
                modifier = Modifier.weight(1f),
                trailing = { focused ->
                    val fg = if (focused) Palette.PanelOnFocus else Palette.OnPanel
                    BasicText(stringResource(if (AerialSettings.pinSet) R.string.st_pin_on else R.string.st_pin_off), style = Type.RowText.copy(color = fg, fontSize = 17.sp), maxLines = 1)
                    ToggleSwitch(AerialSettings.pinSet, focused)
                },
            ) {
                onPin(!AerialSettings.pinSet)
            }
            FamilyRow(
                rowId = "family_kids", glyph = Glyph.Kids, label = R.string.st_kids, focus = focus, onLeftEdge = onLeft,
                hint = kidsHint,
                onFocused = { hint = kidsHint },
                modifier = Modifier.weight(1f),
                trailing = { focused ->
                    val fg = if (focused) Palette.PanelOnFocus else Palette.OnPanel
                    BasicText(kidsValue, style = Type.RowText.copy(color = fg, fontSize = 17.sp), maxLines = 1)
                    GlyphIcon(Glyph.ChevronRight, fg, 18.dp)
                },
            ) { onKids() }
        }
        Spacer(Modifier.height(10.dp))
        Box(Modifier.height(44.dp).padding(horizontal = 18.dp)) {
            BasicText(shownHint, style = Type.Note, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.height(22.dp))
        BasicText(stringResource(R.string.cc_about), style = Type.GroupTitle, maxLines = 1)
        Spacer(Modifier.height(10.dp))
        PanelCard(Modifier.height(104.dp)) {
            ReadOnlyRow(
                stringResource(R.string.family_home_screen),
                when (homeStatus) {
                    HomeStatus.Default -> stringResource(R.string.family_home_default)
                    HomeStatus.Guarded -> stringResource(R.string.family_home_guarded)
                    HomeStatus.NotDefault -> stringResource(R.string.family_home_not_set)
                },
                first = true,
                modifier = Modifier.weight(1f),
                trailingIcon = {
                    GlyphIcon(
                        if (homeStatus == HomeStatus.NotDefault) Glyph.Info else Glyph.CheckCircle,
                        if (homeStatus == HomeStatus.NotDefault) Palette.Orange else Palette.StatusOk,
                        20.dp,
                    )
                },
            )
            PanelCardDivider()
            ReadOnlyRow(
                stringResource(R.string.family_version),
                BuildConfig.VERSION_NAME.substringBefore('-') + " · " + BuildConfig.FLAVOR,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun ConfirmPinOffContent(
    cancelFocus: FocusRequester,
    visible: Boolean,
    settled: Boolean,
    onCancel: () -> Unit,
    onConfirm: () -> Unit,
) {
    val cancelRequester = cancelFocus
    val confirmRequester = remember { FocusRequester() }
    LaunchedEffect(visible, settled) {
        if (visible && settled) {
            withFrameNanos { }
            runCatching { cancelRequester.requestFocus() }
        }
    }
    Column(Modifier.fillMaxSize()) {
        ContentTitle(stringResource(R.string.family_pin_off_title))
        Spacer(Modifier.height(14.dp))
        PanelCard {
            Column(Modifier.fillMaxWidth().padding(20.dp)) {
                BasicText(stringResource(R.string.family_pin_off_confirm), style = Type.Note.copy(fontSize = 16.sp, lineHeight = 24.sp, color = Palette.OnPanel), maxLines = 4)
                Spacer(Modifier.height(20.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    ConfirmButton(stringResource(R.string.family_cancel), cancelRequester, primary = true) { onCancel() }
                    ConfirmButton(stringResource(R.string.family_pin_off_action), confirmRequester, destructive = true) { onConfirm() }
                }
            }
        }
    }
}

@Composable
private fun ConfirmButton(label: String, requester: FocusRequester, primary: Boolean = false, destructive: Boolean = false, onClick: () -> Unit) {
    Pressable(onClick = onClick, focusRequester = requester, focusedScale = 1.04f) { state ->
        val bg by animateColorAsState(
            when {
                state.focused -> Palette.PanelFocus
                primary -> Palette.CategorySelected
                destructive -> Color(0xFF5A2A36)
                else -> Palette.PanelCard
            },
            tween(130, easing = Motion.EaseOut),
            label = "family-btn",
        )
        val fg = if (state.focused) {
            if (destructive) Color(0xFFB3261E) else Palette.PanelOnFocus
        } else if (destructive) Color(0xFFFFB4AB) else Palette.OnPanel
        Box(Modifier.smoothBackground({ bg }, 12.dp).height(44.dp).padding(horizontal = 22.dp), contentAlignment = Alignment.Center) {
            BasicText(label, style = Type.RowText.copy(fontSize = 16.sp, color = fg), maxLines = 1)
        }
    }
}

private fun wallpaperList(items: List<Wallpaper>, selected: String, dailyTitle: String, rotateTitle: String, videosTitle: String): List<Wallpaper> = buildList {
    addAll(items.filter { it.kind == WallpaperKind.Live })
    val videos = items.filter { it.kind == WallpaperKind.Video && it.id != Wallpapers.VIDEOS }
    if (videos.size > 1 || selected == Wallpapers.VIDEOS) add(Wallpaper(Wallpapers.VIDEOS, WallpaperKind.Video, videosTitle))
    addAll(videos)
    if (items.any { it.kind == WallpaperKind.Daily }) add(Wallpaper(Wallpapers.LATEST_DAILY, WallpaperKind.Daily, dailyTitle))
    addAll(items.filter { it.kind == WallpaperKind.Daily && it.id == selected })
    val photos = items.filter { it.kind == WallpaperKind.Photo }
    if (photos.size > 1) add(Wallpaper(Wallpapers.ROTATE_PHOTOS, WallpaperKind.Photo, rotateTitle))
    addAll(photos)
    addAll(items.filter { it.kind == WallpaperKind.Builtin && (it.id in Wallpapers.FEATURED_BUILTINS || it.id == selected) })
    addAll(items.filter { it.kind == WallpaperKind.Auto })
    addAll(items.filter { it.kind == WallpaperKind.Source })
}

private fun hasPlaybackSettings(id: String): Boolean = id == Wallpapers.ROTATE_PHOTOS || Wallpapers.isVideo(id)
private fun hasSubpage(wp: Wallpaper): Boolean = hasPlaybackSettings(wp.id) || wp.id == Wallpapers.LIVE || wp.kind == WallpaperKind.Source

@Composable
private fun wallpaperNote(wp: Wallpaper): String? = when {
    wp.kind == WallpaperKind.Live -> stringResource(R.string.wp_live)
    wp.id == Wallpapers.VIDEOS -> stringResource(R.string.wp_videos_note)
    wp.kind == WallpaperKind.Video -> stringResource(R.string.wp_video_note)
    wp.kind == WallpaperKind.Source -> stringResource(R.string.wp_source_note)
    wp.id == Wallpapers.LATEST_DAILY -> stringResource(R.string.wp_daily_note)
    wp.id == Wallpapers.ROTATE_PHOTOS -> stringResource(R.string.wp_photos_rotate_note)
    wp.kind == WallpaperKind.Photo -> stringResource(R.string.wp_photo_note)
    wp.kind == WallpaperKind.Auto -> stringResource(R.string.wp_auto_note)
    wp.kind == WallpaperKind.Daily -> wp.caption
    else -> null
}

@Composable
private fun WallpaperGrid(
    visible: Boolean,
    settled: Boolean,
    panelState: SplitPanelState,
    focus: PanelFocus,
    lastFocused: String?,
    page: Int?,
    onPage: (Int) -> Unit,
    pendingCard: String?,
    onPendingConsumed: () -> Unit,
    onOpenPlayback: (String) -> Unit,
) {
    val context = LocalContext.current
    val items = Wallpapers.items
    val selected = Wallpapers.selectedId
    val dailyTitle = stringResource(R.string.wp_daily_latest)
    val rotateTitle = stringResource(R.string.wp_photos_rotate)
    val videosTitle = stringResource(R.string.wp_videos_rotate)
    val list = remember(items, selected, dailyTitle, rotateTitle, videosTitle) {
        wallpaperList(items, selected, dailyTitle, rotateTitle, videosTitle)
    }
    val pages = ((list.size + 3) / 4).coerceAtLeast(1)
    fun pageOfCard(id: String?): Int {
        val idx = list.indexOfFirst { it.id == id }
        return if (idx >= 0) idx / 4 else (list.indexOfFirst { it.id == Wallpapers.selectedId }.takeIf { it >= 0 } ?: 0) / 4
    }
    val currentPage = (page ?: pageOfCard(lastFocused)).coerceIn(0, pages - 1)
    var error by remember { mutableStateOf<String?>(null) }
    val pageItems = list.drop(currentPage * 4).take(4)
    val ids = remember(list) { list.map { it.id } }
    val onLeft = { panelState.focusLeft(categoryId(WallpaperCategory.Wallpaper)) }
    val settingsLabel = stringResource(R.string.playback_settings)

    var localPending by remember { mutableStateOf<String?>(null) }
    fun focusCard(id: String) {
        val idx = list.indexOfFirst { it.id == id }
        if (idx < 0) return
        val p = idx / 4
        if (p != currentPage) onPage(p)
        localPending = id
    }

    var seenEnter by remember { mutableIntStateOf(panelState.enterRightRequest) }
    LaunchedEffect(panelState.enterRightRequest) {
        if (panelState.enterRightRequest == seenEnter) return@LaunchedEffect
        seenEnter = panelState.enterRightRequest
        if (!visible || !settled) return@LaunchedEffect
        val targetId = lastFocused?.takeIf { id -> list.any { it.id == id } }
            ?: selected.takeIf { id -> list.any { it.id == id } }
            ?: list.firstOrNull()?.id
            ?: return@LaunchedEffect
        val idx = list.indexOfFirst { it.id == targetId }
        onPage(idx / 4)
        localPending = targetId
    }
    // Restore by stable id when the list changes while the grid has focus.
    LaunchedEffect(ids) {
        if (panelState.leftFocused || ids.isEmpty()) return@LaunchedEffect
        val anchor = localPending ?: lastFocused
        val idx = ids.indexOf(anchor)
        if (idx >= 0) {
            if (idx / 4 != currentPage) onPage(idx / 4)
            if (!panelState.leftFocused) localPending = anchor
        } else {
            val nearest = ids.getOrNull((currentPage * 4).coerceAtMost(ids.lastIndex)) ?: ids.last()
            onPage(ids.indexOf(nearest) / 4)
            localPending = nearest
        }
    }
    LaunchedEffect(visible, settled, pendingCard) {
        if (!visible || !settled) return@LaunchedEffect
        if (pendingCard != null) {
            val idx = list.indexOfFirst { it.id == pendingCard }
            if (idx >= 0) {
                if (idx / 4 != currentPage) onPage(idx / 4)
                localPending = pendingCard
            }
            onPendingConsumed()
        }
    }
    LaunchedEffect(localPending, currentPage, settled, visible) {
        val id = localPending ?: return@LaunchedEffect
        if (!visible || !settled) return@LaunchedEffect
        val idx = list.indexOfFirst { it.id == id }
        if (idx < 0) { localPending = null; return@LaunchedEffect }
        if (idx / 4 != currentPage) { onPage(idx / 4); return@LaunchedEffect }
        withFrameNanos { }
        val ok = runCatching { focus.req("wp:$id").requestFocus() }.isSuccess
        if (ok) localPending = null
    }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().height(36.dp), verticalAlignment = Alignment.CenterVertically) {
            BasicText(stringResource(R.string.wp_wallpaper), style = Type.ColumnTitle, maxLines = 1, modifier = Modifier.height(36.dp))
            Spacer(Modifier.weight(1f))
            error?.let {
                BasicText(it, style = Type.Note.copy(color = Palette.Orange), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(end = 12.dp))
            }
            BasicText(
                stringResource(R.string.wp_page_indicator, currentPage + 1, pages),
                style = Type.Note.copy(fontSize = 17.sp, color = Palette.OnPanelSecondary),
                maxLines = 1,
                modifier = Modifier.padding(end = 20.dp),
            )
        }
        Spacer(Modifier.height(14.dp))
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
            for (row in 0..1) {
                Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                    for (col in 0..1) {
                        val pos = row * 2 + col
                        val wp = pageItems.getOrNull(pos)
                        if (wp != null) {
                            val cardFocus = focus.req("wp:${wp.id}")
                            val onKey: (androidx.compose.ui.input.key.KeyEvent) -> Boolean = { e ->
                                if (e.type != KeyEventType.KeyDown) false
                                else {
                                    fun move(target: Wallpaper?): Boolean = if (target == null) {
                                        Sounds.limit(); true
                                    } else {
                                        focusCard(target.id); true
                                    }
                                    when (e.nativeKeyEvent.keyCode) {
                                        NativeKeyEvent.KEYCODE_DPAD_LEFT -> if (col == 0) { onLeft(); true } else move(pageItems.getOrNull(pos - 1))
                                        NativeKeyEvent.KEYCODE_DPAD_RIGHT -> if (col == 0) move(pageItems.getOrNull(pos + 1)) else { Sounds.limit(); true }
                                        NativeKeyEvent.KEYCODE_DPAD_UP -> when {
                                            row == 1 -> move(pageItems.getOrNull(pos - 2))
                                            currentPage > 0 -> {
                                                val prevStart = (currentPage - 1) * 4
                                                val target = list.getOrNull(prevStart + pos) ?: list.getOrNull(prevStart)
                                                if (target != null) { focusCard(target.id); true } else { Sounds.limit(); true }
                                            }
                                            else -> { Sounds.limit(); true }
                                        }
                                        NativeKeyEvent.KEYCODE_DPAD_DOWN -> when {
                                            row == 0 -> {
                                                val wanted = pos + 2
                                                val target = pageItems.getOrNull(wanted)
                                                    ?: if (pageItems.size > 2) pageItems.getOrNull(2) else null
                                                move(target)
                                            }
                                            else -> {
                                                if (currentPage + 1 < pages) {
                                                    val nextStart = (currentPage + 1) * 4
                                                    val nextCount = (list.size - nextStart).coerceIn(0, 4)
                                                    val wanted = col
                                                    val target = list.getOrNull(nextStart + if (wanted < nextCount) wanted else nextCount - 1)
                                                    if (target != null) { focusCard(target.id); true } else { Sounds.limit(); true }
                                                } else { Sounds.limit(); true }
                                            }
                                        }
                                        else -> false
                                    }
                                }
                            }
                            WallpaperCard(
                                wp = wp,
                                selected = selected == wp.id,
                                focusRequester = cardFocus,
                                settingsLabel = settingsLabel,
                                onFocused = { focus.active("wp:${wp.id}") },
                                onKey = onKey,
                                onClick = {
                                    error = null
                                    if (selected == wp.id) {
                                        // Confirming the selected card again opens its playback
                                        // settings (or its description when it has nothing to set).
                                        onOpenPlayback(wp.id)
                                    } else {
                                        val before = Wallpapers.selectedId
                                        val result = runCatching { Wallpapers.select(wp.id) }
                                        if (result.isFailure) {
                                            runCatching { Wallpapers.select(before) }
                                            error = context.getString(R.string.wallpaper_failed)
                                        }
                                    }
                                },
                                modifier = Modifier.weight(1f),
                            )
                        } else {
                            Spacer(Modifier.width(280.dp))
                        }
                    }
                }
                if (row == 0) Spacer(Modifier.height(12.5.dp))
            }
        }
    }
}

@Composable
private fun WallpaperCard(
    wp: Wallpaper,
    selected: Boolean,
    focusRequester: FocusRequester,
    settingsLabel: String,
    onFocused: () -> Unit,
    onKey: (androidx.compose.ui.input.key.KeyEvent) -> Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val reduced = LocalReducedMotion.current
    val picture = if (wp.kind == WallpaperKind.Live || wp.kind == WallpaperKind.Video) Wallpapers.pictureVersion else 0
    val cardW = with(density) { 280.dp.roundToPx() }
    val cardH = with(density) { 157.5.dp.roundToPx() }
    val corner = with(density) { 12.dp.toPx() }
    val thumb by produceState<ImageBitmap?>(null, wp.id, Wallpapers.items, picture, cardW, cardH) {
        value = withContext(Dispatchers.Default) {
            runCatching { Wallpapers.thumbnail(wp.id, cardW, cardH)?.let { smoothCut(it, cardW, cardH, corner).asImageBitmap() } }.getOrNull()
        }
    }
    val settings = hasPlaybackSettings(wp.id)
    Pressable(
        onClick = onClick,
        focusRequester = focusRequester,
        focusedScale = 1f,
        onKey = onKey,
        modifier = modifier.onFocusChanged { if (it.isFocused) onFocused() },
    ) { state ->
        val scale by animateFloatAsState(
            if (state.focused && !reduced) 1.03f else 1f,
            spring(dampingRatio = 1f, stiffness = 520f),
            label = "wp-card-scale",
        )
        Column(Modifier.width(280.dp)) {
            Box(
                Modifier
                    .size(280.dp, 157.5.dp)
                    .graphicsLayer { scaleX = scale; scaleY = scale },
            ) {
                Box(Modifier.fillMaxSize().smoothBackground(Palette.PanelBase, 12.dp)) {
                    val edge = if (state.focused) 4.dp else 0.dp
                    val image = thumb
                    if (image != null) {
                        Canvas(Modifier.fillMaxSize().padding(edge)) {
                            drawImage(image, dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()), filterQuality = FilterQuality.Medium)
                        }
                    } else {
                        Box(Modifier.fillMaxSize().padding(edge).smoothBackground(Palette.PanelCard, 10.dp), contentAlignment = Alignment.Center) {
                            GlyphIcon(Glyph.Photo, Palette.OnPanelSecondary, 36.dp)
                        }
                    }
                    Box(Modifier.fillMaxSize().padding(edge)) {
                        if (selected) {
                            Box(
                                Modifier.align(Alignment.TopEnd).padding(8.dp).size(22.dp).clip(CircleShape).smoothBackground(Palette.Applied, 11.dp),
                                contentAlignment = Alignment.Center,
                            ) { GlyphIcon(Glyph.Check, Color.White, 13.dp) }
                        }
                        if (wp.kind == WallpaperKind.Live || wp.kind == WallpaperKind.Video) {
                            GlyphIcon(Glyph.Play, Color.White, 22.dp, Modifier.align(Alignment.BottomStart).padding(8.dp))
                        }
                        if (wp.kind == WallpaperKind.Source) {
                            GlyphIcon(Glyph.Hdmi, Color.White, 34.dp, Modifier.align(Alignment.Center))
                        }
                    }
                    if (state.focused) {
                        Box(Modifier.fillMaxSize().smoothBorder(2.dp, Palette.PanelFocus, 12.dp))
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
            Row(Modifier.height(24.dp).padding(end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                BasicText(
                    wp.title,
                    style = Type.AppName.copy(color = if (state.focused) Palette.OnPanel else Palette.OnPanelSecondary, fontWeight = FontWeight.W600),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (settings) {
                    Spacer(Modifier.width(6.dp))
                    GlyphIcon(
                        Glyph.Gear,
                        if (state.focused) Palette.OnPanel else Palette.OnPanelSecondary,
                        15.dp,
                        Modifier.semantics { contentDescription = settingsLabel },
                    )
                }
            }
        }
    }
}

@Composable
private fun PlaybackSettings(
    wpId: String,
    visible: Boolean,
    settled: Boolean,
    panelState: SplitPanelState,
    focus: PanelFocus,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val scroll = rememberScrollState()
    val dailyTitle = stringResource(R.string.wp_daily_latest)
    val rotateTitle = stringResource(R.string.wp_photos_rotate)
    val videosTitle = stringResource(R.string.wp_videos_rotate)
    val selectedId = Wallpapers.selectedId
    val wp = remember(wpId, Wallpapers.items, selectedId, dailyTitle, rotateTitle, videosTitle) {
        wallpaperList(Wallpapers.items, selectedId, dailyTitle, rotateTitle, videosTitle).firstOrNull { it.id == wpId }
            ?: Wallpapers.resolve(wpId)
    }
    val hasSettings = hasPlaybackSettings(wpId)
    val backFocus = remember { FocusRequester() }
    var seenOpen by remember { mutableStateOf(false) }
    LaunchedEffect(visible, settled) {
        if (visible && settled && !seenOpen) {
            seenOpen = true
            withFrameNanos { }
            val first = if (hasSettings) {
                when {
                    wpId == Wallpapers.ROTATE_PHOTOS -> focus.req("photo_every")
                    else -> focus.req("play_setting")
                }
            } else backFocus
            runCatching { first.requestFocus() }
        }
    }
    val onLeft = {
        panelState.focusLeft(categoryId(WallpaperCategory.Wallpaper))
    }
    Column(Modifier.fillMaxSize()) {
        ContentTitle(stringResource(R.string.playback_settings))
        Spacer(Modifier.height(14.dp))
        Column(Modifier.weight(1f).verticalScroll(scroll)) {
            wp?.let { item ->
                BasicText(item.title, style = Type.GroupTitle, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(4.dp))
                wallpaperNote(item)?.let {
                    BasicText(it, style = Type.Note, maxLines = 4, overflow = TextOverflow.Ellipsis)
                }
                Spacer(Modifier.height(12.dp))
            }
            if (hasSettings) {
                GroupBlock { setNote ->
                    if (wpId == Wallpapers.ROTATE_PHOTOS) {
                        ChoiceRow(
                            rowId = "photo_every", label = R.string.st_photo_every, hint = context.getString(R.string.st_photo_every_hint),
                            note = setNote, focus = focus, first = true, stacked = true, onLeftEdge = onLeft,
                            options = AerialSettings.PHOTO_MINUTES.map { m ->
                                m to when {
                                    m >= AerialSettings.DAY_MINUTES -> context.getString(R.string.st_photo_every_day)
                                    m >= 60 -> context.getString(R.string.kids_h, m / 60)
                                    else -> context.getString(R.string.kids_m, m)
                                }
                            },
                            current = AerialSettings.photoMinutes,
                            choose = { AerialSettings.choosePhotoMinutes(it); Wallpapers.rotateIfDue() },
                        )
                    } else {
                        ChoiceRow(
                            rowId = "play_setting", label = R.string.st_play, hint = context.getString(R.string.st_play_hint),
                            note = setNote, focus = focus, first = true, onLeftEdge = onLeft,
                            options = listOf(false to R.string.st_play_still, true to R.string.st_play_always),
                            current = AerialSettings.wallpaperAlwaysMoves,
                            choose = AerialSettings::chooseWallpaperAlwaysMoves,
                        )
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            Pressable(
                onClick = onBack,
                focusRequester = backFocus,
                focusedScale = 1f,
                modifier = Modifier.fillMaxWidth().focusProperties { left = FocusRequester.Cancel; right = FocusRequester.Cancel },
            ) { state ->
                val bg by animateColorAsState(if (state.focused) Palette.PanelFocus else Palette.PanelCard, tween(120, easing = Motion.EaseOut), label = "pb-back")
                val fg = if (state.focused) Palette.PanelOnFocus else Palette.OnPanel
                Row(
                    Modifier.fillMaxWidth().smoothBackground({ bg }, 12.dp).height(48.dp).padding(horizontal = 18.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    GlyphIcon(Glyph.ChevronLeft, fg, 18.dp)
                    BasicText(stringResource(R.string.wallpaper_back), style = Type.RowText.copy(color = fg), maxLines = 1)
                }
            }
            Spacer(Modifier.height(12.dp))
        }
    }
}

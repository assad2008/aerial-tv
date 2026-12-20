package app.orchard.tv.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.orchard.tv.ui.theme.Glyph
import app.orchard.tv.ui.theme.GlyphIcon
import app.orchard.tv.ui.theme.LocalReducedMotion
import app.orchard.tv.ui.theme.Motion
import app.orchard.tv.ui.theme.Palette
import app.orchard.tv.ui.theme.Type

/** Left-column width of the split panels; the content starts at x = 284 on the 960 dp canvas. */
val SplitPanelX = 32.dp
val SplitPanelY = 28.dp
val SplitPanelWidth = 896.dp
val SplitPanelHeight = 484.dp
val SplitLeftWidth = 228.dp
val SplitContentOffsetX = 252.dp
val SplitContentOffsetY = 20.dp
val SplitContentWidth = 620.dp
val SplitContentHeight = 444.dp

/** One entry in a split panel's left column. */
data class PanelItem(
    val id: String,
    val label: String,
    val glyph: Glyph,
    /** A chevron after the label (the phone management row below the divider). */
    val chevron: Boolean = false,
)

/**
 * State shared between a split panel and its right-hand content: the left column's focus
 * requesters, whether focus is on the left, and one-shot requests to move focus across.
 */
@Stable
class SplitPanelState {
    internal val leftRequesters = HashMap<String, FocusRequester>()
    internal fun leftRequester(id: String): FocusRequester = leftRequesters.getOrPut(id) { FocusRequester() }

    var leftFocused by mutableStateOf(true)

    /** Bumped when content asks to return focus to the left column ([focusLeft]). */
    var leftFocusRequest by mutableIntStateOf(0)
        private set
    var leftFocusId by mutableStateOf<String?>(null)
        private set
    internal var leftFocusPending by mutableStateOf(false)
        private set

    /** Bumped when the left column asks to enter the right content (Right or OK on a category). */
    var enterRightRequest by mutableIntStateOf(0)
        private set

    fun focusLeft(id: String? = null) {
        leftFocusId = id
        leftFocusPending = true
        leftFocusRequest++
    }

    internal fun enterRight() {
        enterRightRequest++
    }

    internal fun consumeLeftFocus() {
        leftFocusPending = false
    }

    internal fun cancelLeftFocus() {
        leftFocusPending = false
    }
}

/**
 * The shared split panel behind Personalize, Device Information and Phone Management: x=32, y=28,
 * 896×484, corner 24; a 228 dp left column with 48 dp category rows and a 620 dp right content
 * area starting 24 dp to the right of the divider. Entering fades and scales with [Motion.Drawer].
 */
@Composable
fun SplitPanel(
    visible: Boolean,
    state: SplitPanelState,
    title: String,
    categories: List<PanelItem>,
    selected: String,
    onSelect: (String) -> Unit,
    onSettled: (Boolean) -> Unit = {},
    /** A row below the divider (Personalize's Phone Management); focus does not change [selected]. */
    footerItem: PanelItem? = null,
    onFooter: (() -> Unit)? = null,
    /** Plain text below the divider where there is no footer row (Device Information's version). */
    footerText: @Composable (() -> Unit)? = null,
    warm: Boolean = false,
    onDismissOutside: (() -> Unit)? = null,
    content: @Composable (SplitPanelState, Boolean) -> Unit,
) {
    val reduced = LocalReducedMotion.current
    val shown = remember { MutableTransitionState(false) }
    shown.targetState = visible
    val settled = visible && shown.isIdle && shown.currentState
    LaunchedEffect(settled, visible) { onSettled(settled) }
    LaunchedEffect(visible) { if (!visible) state.cancelLeftFocus() }

    val frame: @Composable () -> Unit = {
        SplitPanelFrame(
            state = state,
            title = title,
            categories = categories,
            selected = selected,
            onSelect = onSelect,
            footerItem = footerItem,
            onFooter = onFooter,
            footerText = footerText,
            settled = visible && settled,
            content = content,
        )
    }

    Box(Modifier.fillMaxSize()) {
        if (warm && !visible) {
            Box(Modifier.graphicsLayer { alpha = 0.01f }.fillMaxSize()) { frame() }
        }
        if (state.leftFocusPending && state.leftFocusRequest > 0) {
            LaunchedEffect(state.leftFocusRequest) {
                val id = state.leftFocusId ?: selected
                withFrameNanos { }
                val requester = state.leftRequesters[id] ?: state.leftRequesters[selected]
                if (requester != null) runCatching { requester.requestFocus() }
                state.consumeLeftFocus()
            }
        }
        AnimatedVisibility(
            visibleState = shown,
            enter = if (reduced) fadeIn(tween(0)) else
                fadeIn(tween(200, easing = Motion.Drawer)) +
                    scaleIn(tween(220, easing = Motion.Drawer), initialScale = 0.97f),
            exit = if (reduced) fadeOut(tween(0)) else
                fadeOut(tween(160, easing = Motion.EaseOut)) +
                    scaleOut(tween(160, easing = Motion.EaseOut), targetScale = 0.98f),
        ) {
            Box(
                Modifier
                    .fillMaxSize()
                    .then(if (onDismissOutside != null) Modifier.dismissOnTap(onDismissOutside) else Modifier)
                    .background(Color.Black.copy(alpha = 0.45f)),
            ) {
                frame()
            }
        }
    }
}

@Composable
private fun SplitPanelFrame(
    state: SplitPanelState,
    title: String,
    categories: List<PanelItem>,
    selected: String,
    onSelect: (String) -> Unit,
    footerItem: PanelItem?,
    onFooter: (() -> Unit)?,
    footerText: @Composable (() -> Unit)?,
    settled: Boolean,
    content: @Composable (SplitPanelState, Boolean) -> Unit,
) {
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
            // Left column: categories and the action below the divider.
            Column(
                Modifier
                    .width(SplitLeftWidth)
                    .fillMaxHeight()
                    .onFocusChanged { state.leftFocused = it.hasFocus }
                    .padding(start = 14.dp, end = 14.dp, top = 20.dp, bottom = 24.dp),
            ) {
                BasicText(
                    title,
                    style = if (title.length > 11) Type.ColumnTitle.copy(fontSize = 24.sp, lineHeight = 30.sp) else Type.ColumnTitle,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(start = 4.dp),
                )
                Spacer(Modifier.height(16.dp))
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    categories.forEach { item ->
                        LeftRow(
                            item = item,
                            selected = item.id == selected,
                            state = state,
                            onFocus = { if (selected != item.id) onSelect(item.id) },
                            onClick = {
                                if (selected != item.id) onSelect(item.id)
                                state.enterRight()
                            },
                        )
                    }
                }
                Spacer(Modifier.weight(1f))
                if (footerItem != null || footerText != null) {
                    Box(Modifier.padding(horizontal = 14.dp).fillMaxWidth().height(1.dp).background(Palette.PanelDivider))
                    Spacer(Modifier.height(12.dp))
                }
                if (footerItem != null) {
                    LeftRow(
                        item = footerItem,
                        selected = false,
                        state = state,
                        onFocus = {},
                        onClick = { onFooter?.invoke() },
                        // Right on the footer row opens the page as well, like its chevron suggests.
                        onRight = { onFooter?.invoke() },
                    )
                } else if (footerText != null) {
                    Box(Modifier.padding(horizontal = 4.dp)) { footerText() }
                }
            }

            // Divider at x = 260 on the canvas (228 inside the panel), and the right content area.
            Box(
                Modifier
                    .offset(SplitLeftWidth, 0.dp)
                    .width(1.dp)
                    .fillMaxHeight()
                    .background(Palette.PanelDivider.copy(alpha = 0.55f)),
            )
            Box(
                Modifier
                    .offset(SplitContentOffsetX, SplitContentOffsetY)
                    .size(
                        width = (panelW - SplitContentOffsetX - 24.dp).coerceIn(240.dp, SplitContentWidth),
                        height = (panelH - SplitContentOffsetY - 20.dp).coerceAtLeast(200.dp),
                    ),
            ) {
                content(state, settled)
            }
        }
    }
}

@Composable
private fun LeftRow(
    item: PanelItem,
    selected: Boolean,
    state: SplitPanelState,
    onFocus: () -> Unit,
    onClick: () -> Unit,
    onRight: (() -> Unit)? = null,
) {
    val focusManager = LocalFocusManager.current
    // Walking focus with the manager keeps the rows a single column without a parallel list here.
    Pressable(
        onClick = onClick,
        focusRequester = state.leftRequester(item.id),
        focusedScale = 1f,
        modifier = Modifier
            .fillMaxWidth()
            .focusProperties { left = FocusRequester.Cancel; right = FocusRequester.Cancel }
            .onFocusChanged { if (it.isFocused) onFocus() }
            .onKeyEvent { e ->
                if (e.type != KeyEventType.KeyDown) return@onKeyEvent false
                when (e.nativeKeyEvent.keyCode) {
                    android.view.KeyEvent.KEYCODE_DPAD_UP -> {
                        focusManager.moveFocus(FocusDirection.Up)
                        true
                    }
                    android.view.KeyEvent.KEYCODE_DPAD_DOWN -> {
                        focusManager.moveFocus(FocusDirection.Down)
                        true
                    }
                    android.view.KeyEvent.KEYCODE_DPAD_RIGHT -> {
                        if (onRight != null) onRight() else state.enterRight()
                        true
                    }
                    else -> false
                }
            },
    ) { st ->
        val bg by animateColorAsState(
            when {
                st.focused -> Palette.PanelFocus
                selected -> Palette.CategorySelected
                else -> Color.Transparent
            },
            tween(120, easing = Motion.EaseOut),
            label = "left-row-bg",
        )
        val fg = if (st.focused) Palette.PanelOnFocus else Palette.OnPanel
        Row(
            Modifier
                .fillMaxWidth()
                .smoothBackground({ bg }, 12.dp)
                .height(48.dp)
                .padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            GlyphIcon(item.glyph, fg, if (item.label.length > 14) 20.dp else 24.dp)
            BasicText(
                item.label,
                style = Type.RowText.copy(color = fg, fontSize = 17.sp, lineHeight = 20.sp),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (item.chevron) GlyphIcon(Glyph.ChevronRight, if (st.focused) fg else Palette.OnPanelSecondary, 18.dp)
        }
    }
}

/** A card in a split panel's right content: one shared surface, 14 dp corners, content inset 18 dp. */
@Composable
fun PanelCard(
    modifier: Modifier = Modifier,
    contentPadding: Dp = 0.dp,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier
            .fillMaxWidth()
            .smoothBackground(Palette.PanelCard, 14.dp)
            .padding(contentPadding),
        content = content,
    )
}

/** Hairline between rows in a panel card, inset 18 dp at both ends. */
@Composable
fun PanelCardDivider() {
    Box(Modifier.padding(horizontal = 18.dp).fillMaxWidth().height(1.dp).background(Palette.PanelDivider.copy(alpha = 0.8f)))
}

/** A blank focusable box used by read-only detail pages so the remote's keys land on the page. */
@Composable
fun PanelKeyTarget(
    focusRequester: FocusRequester,
    modifier: Modifier = Modifier,
    onKey: (android.view.KeyEvent) -> Boolean,
    content: @Composable () -> Unit,
) {
    Box(
        modifier
            .focusRequester(focusRequester)
            .onKeyEvent { e -> onKey(e.nativeKeyEvent) }
            .focusable(),
    ) { content() }
}

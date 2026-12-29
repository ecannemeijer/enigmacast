package com.enigmacast.ui.components

import com.enigmacast.ui.theme.skinSurface
import com.enigmacast.ui.theme.skinShape
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.layout.layout
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.enigmacast.ui.animation.LocalMotionSpec
import com.enigmacast.ui.animation.travelTween
import com.enigmacast.ui.theme.EnigmaColors
import kotlin.math.roundToInt

/**
 * Width of the left rail. [Collapsed] fits the icons; [Expanded] is 15 % narrower than the
 * original 200 dp, still wide enough for the longest label in EN/NL/DE/IT/FR/TR/PL at 13 sp
 * (Polish "Moje przedmioty") and the IPTV flyout at 12 sp with a lock (Polish "Telewizja na żywo")
 * in every bundled skin font, plus the EnigmaCast wordmark.
 */
object DrawerWidth {
    val Collapsed = 72.dp
    val Expanded = 170.dp
}

private val CursorShape get() = skinShape(8.dp)

private fun drawerShape(endRadius: androidx.compose.ui.unit.Dp) =
    RoundedCornerShape(topEnd = endRadius, bottomEnd = endRadius)

/**
 * One sliding highlight for the side menu. A focused row writes its place;
 * the drawer animates the pill there.
 */
class NavCursorState {
    var originY by mutableFloatStateOf(0f)
    var topPx by mutableFloatStateOf(0f)
    var heightPx by mutableFloatStateOf(0f)
    var visible by mutableStateOf(false)
    var seen by mutableStateOf(false)
    var owner: Any? = null
}

val LocalNavCursor = staticCompositionLocalOf<NavCursorState?> { null }

/**
 * Collapses to icons and expands when [expanded] is true. The content is laid out
 * at the expanded width and clipped, so labels can fade without relaying the rows.
 */
@Composable
fun EnigmaNavigationDrawer(
    expanded: Boolean,
    modifier: Modifier = Modifier,
    leftEntry: MenuLeftEntry? = null,
    /** The overlay over live TV scrolls when all rows (with an open submenu) do not fit. */
    scrollable: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    val spec = LocalMotionSpec.current
    val cursor = remember { NavCursorState() }
    // Animated values are read in layout/placement only: the menu sliding open or the highlight
    // gliding no longer recomposes the menu (and its items) on every frame.
    val width = animateDpAsState(
        targetValue = if (expanded) DrawerWidth.Expanded else DrawerWidth.Collapsed,
        animationSpec = if (spec.animate) tween(spec.sidebarMs) else snap(),
        label = "drawerWidth",
    )
    val travel = if (cursor.seen) spec.travelTween() else snap()
    val top = animateFloatAsState(cursor.topPx, travel, label = "navCursorTop")
    val pillHeight = animateFloatAsState(cursor.heightPx, travel, label = "navCursorHeight")
    val chrome = com.enigmacast.ui.theme.SkinNav.of()
    val railShape = drawerShape(chrome.endRadius)
    val skin = com.enigmacast.ui.theme.ActiveSkin.current
    Box(
        modifier
            .layout { measurable, constraints ->
                val w = width.value.roundToPx().coerceIn(constraints.minWidth, constraints.maxWidth)
                val placeable = measurable.measure(constraints.copy(minWidth = w, maxWidth = w))
                layout(w, placeable.height) { placeable.place(0, 0) }
            }
            .fillMaxHeight()
            .clip(railShape)
            // Flat skins: a gradient from the skin palette. Glass skins: frosted glass over the photo.
            .then(
                if (skin.glass == null) Modifier
                    .background(Brush.verticalGradient(chrome.gradient))
                    .border(chrome.edgeWidth, chrome.edge, railShape)
                else Modifier.skinSurface(com.enigmacast.ui.theme.EnigmaColors.Card, railShape)
                    .border(chrome.edgeWidth, chrome.edge, railShape),
            )
            .onGloballyPositioned { cursor.originY = it.positionInRoot().y },
    ) {
        if (cursor.visible && cursor.heightPx > 0f) {
            val cursorBrush = if (chrome.cursorFill.size > 1)
                Modifier.background(Brush.verticalGradient(chrome.cursorFill), CursorShape)
            else
                Modifier.background(chrome.cursorFill.first(), CursorShape)
            Box(
                Modifier
                    .offset { IntOffset(0, top.value.roundToInt()) }
                    .padding(horizontal = chrome.horizontalPadding)
                    .fillMaxWidth()
                    .layout { measurable, constraints ->
                        val h = pillHeight.value.roundToInt().coerceAtLeast(0)
                        val placeable = measurable.measure(constraints.copy(minHeight = h, maxHeight = h))
                        layout(placeable.width, h) { placeable.place(0, 0) }
                    }
                    .then(cursorBrush)
                    .then(
                        if (chrome.cursorEdge != null && chrome.cursorEdgeWidth > 0.dp)
                            Modifier.border(chrome.cursorEdgeWidth, chrome.cursorEdge, CursorShape)
                        else Modifier
                    ),
            )
        }
        CompositionLocalProvider(LocalNavCursor provides cursor) {
            Column(
                Modifier
                    .fillMaxHeight()
                    .drawerEdges(leftEntry)
                    .then(if (scrollable) Modifier.verticalScroll(rememberScrollState()) else Modifier)
                    .padding(horizontal = chrome.horizontalPadding, vertical = chrome.verticalPadding),
                verticalArrangement = Arrangement.spacedBy(chrome.itemSpacing),
                content = content,
            )
        }
        SideEffect {
            if (cursor.visible) cursor.seen = true
        }
    }
}

/**
 * D-pad Left from a page into the menu. The dashboard keeps one per screen: [held] is set from
 * every Left key-down before the page sees it, [target] names the menu item of the open section.
 */
class MenuLeftEntry {
    /** The Left being handled is an auto-repeat of a held key. */
    var held: Boolean = false

    /** Focus came into the menu with Left; cleared when the menu loses focus. */
    var viaLeft: Boolean = false

    /** The menu item of the section that is open (the one chosen last). */
    var target: () -> FocusRequester? = { null }
}

/**
 * Up on the first menu item and Down on the last one stay in the menu. Without this, focus
 * search runs over the whole screen: with nothing above or below inside the column it picked
 * the nearest focusable of the page on the right. Done on the group, so it holds whichever
 * items are shown (Torrent, IPTV, the open flyout) without knowing which one is first or last.
 *
 * Left at a page's left edge (geometric search or an explicit `left = menu`) enters the menu
 * on the item of the open section, not on whichever item happens to be nearest. A held Left
 * never enters: holding Left in a long row stops on its first item; a new press opens the menu.
 */
internal fun Modifier.drawerEdges(leftEntry: MenuLeftEntry? = null): Modifier = this
    .focusProperties {
        onExit = {
            if (NavEdges.blocks(requestedFocusDirection)) cancelFocusChange()
        }
        onEnter = {
            when (NavEdges.enter(requestedFocusDirection, held = leftEntry?.held == true)) {
                NavEdges.Enter.PASS -> Unit
                NavEdges.Enter.CANCEL -> cancelFocusChange()
                NavEdges.Enter.SELECTED -> {
                    leftEntry?.viaLeft = true
                    // Requesting another item from onEnter redirects the move (as focusRestorer does);
                    // without a target (or if it is not attached) the nearest item takes it.
                    leftEntry?.target?.invoke()?.let { runCatching { it.requestFocus() } }
                }
            }
        }
    }
    .focusGroup()

internal object NavEdges {
    /** Only vertical moves are kept inside; Right still enters the page, Left has nothing to reach. */
    fun blocks(direction: FocusDirection): Boolean = direction == FocusDirection.Up || direction == FocusDirection.Down

    enum class Enter { PASS, CANCEL, SELECTED }

    /**
     * How focus coming into the menu is treated. Left from the page: onto the open section's
     * item ([Enter.SELECTED]), refused while the key is held ([Enter.CANCEL]). Anything else
     * (Back's requestFocus, a page's own request) passes unchanged.
     */
    fun enter(direction: FocusDirection, held: Boolean): Enter = when {
        direction != FocusDirection.Left -> Enter.PASS
        held -> Enter.CANCEL
        else -> Enter.SELECTED
    }
}

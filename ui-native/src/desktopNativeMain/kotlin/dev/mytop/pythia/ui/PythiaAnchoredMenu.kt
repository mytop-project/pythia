package dev.mytop.pythia.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import dev.droidtop.shell.gamepad.AnchorRect
import dev.droidtop.shell.gamepad.GamingAnchoredMenuSize
import dev.droidtop.shell.gamepad.Corners
import dev.droidtop.shell.gamepad.GamingLeftMenuCursor
import dev.droidtop.shell.gamepad.GamingLeftMenuList
import dev.droidtop.shell.gamepad.GamingLeftMenuRow
import dev.droidtop.shell.gamepad.LocalShellWindow
import dev.droidtop.shell.gamepad.MenuTokens
import dev.droidtop.shell.gamepad.Space
import dev.droidtop.shell.gamepad.TypeRole
import dev.droidtop.shell.gamepad.anchoredMenuPosition
import dev.droidtop.shell.gamepad.input.GamepadAction
import dev.droidtop.shell.gamepad.input.PadModality
import dev.droidtop.shell.gamepad.input.onPad

@Composable
internal fun PythiaAnchoredMenu(
    title: String,
    onDismiss: () -> Unit,
    actions: List<Pair<String, () -> Unit>>,
    dismissOnSelect: Boolean = true,
    currentAction: Int? = null,
    summary: @Composable () -> Unit = {},
) {
    val window = LocalShellWindow.current
    val labels = actions.map { it.first }
    val keys = remember(labels) {
        val occurrences = mutableMapOf<String, Int>()
        labels.map { label ->
            val occurrence = occurrences.getOrPut(label) { 0 }
            occurrences[label] = occurrence + 1
            "$occurrence:$label"
        }
    }
    val cursor = remember { GamingLeftMenuCursor(currentAction ?: 0) }
    val previousKeys = remember { mutableListOf<String>() }
    LaunchedEffect(keys) {
        val selectedKey = previousKeys.getOrNull(cursor.index)
        val updatedIndex = selectedKey?.let(keys::indexOf)?.takeIf { it >= 0 }
        cursor.index = updatedIndex ?: cursor.index.coerceIn(0, actions.lastIndex.coerceAtLeast(0))
        previousKeys.clear()
        previousKeys.addAll(keys)
    }
    fun activate(index: Int) {
        val action = actions.getOrNull(index)?.second ?: return
        if (dismissOnSelect) onDismiss()
        action()
    }
    PythiaMenuPopup(onDismiss = onDismiss) {
        Surface(
            modifier = Modifier.width(window.panelWidth(GamingAnchoredMenuSize.width))
                .heightIn(max = GamingAnchoredMenuSize.maxHeight(window.pressTarget, MenuTokens.RowSpacing)),
            shape = Corners.Panel,
            color = MenuTokens.OverlaySurface,
        ) {
            Column {
                Text(title, color = MenuTokens.OnSurface, style = TypeRole.rowTitle, modifier = Modifier.padding(Space.Md))
                summary()
                GamingLeftMenuList(
                    cursor = cursor,
                    rowCount = actions.size,
                    wrapRows = true,
                    rowKey = { keys[it] },
                    bindInput = { modifier ->
                        modifier.onPad(preview = true) { press ->
                            val action = if (press.action == GamepadAction.BACK) GamepadAction.B else press.action
                            PadModality.padDriving()
                            cursor.handle(action, press.repeat, actions.size, false, ::activate, onDismiss, null) { _, _ -> }
                        }
                    },
                ) { index ->
                    GamingLeftMenuRow(
                        label = actions[index].first,
                        isCurrent = index == currentAction,
                        selected = cursor.index == index,
                        onClick = { activate(index) },
                        onHover = { cursor.index = index },
                    )
                }
            }
        }
    }
}

/** Hosts shared menu content in a focusable popup in the desktop window. */
@Composable
internal fun PythiaMenuPopup(
    onDismiss: () -> Unit,
    anchor: AnchorRect? = null,
    content: @Composable () -> Unit,
) {
    val window = LocalShellWindow.current
    val margin = with(LocalDensity.current) { window.edgePadding.roundToPx() }
    val gap = with(LocalDensity.current) { GamingAnchoredMenuSize.gap.roundToPx() }
    val placement = remember(margin, gap, anchor) {
        object : PopupPositionProvider {
            override fun calculatePosition(
                anchorBounds: IntRect,
                windowSize: IntSize,
                layoutDirection: LayoutDirection,
                popupContentSize: IntSize,
            ): IntOffset = anchoredMenuPosition(
                anchor ?: AnchorRect(anchorBounds.left, anchorBounds.top, anchorBounds.right, anchorBounds.bottom),
                popupContentSize.width,
                popupContentSize.height,
                windowSize.width,
                windowSize.height,
                margin,
                gap,
                rtl = layoutDirection == LayoutDirection.Rtl,
            )
        }
    }
    Popup(placement, onDismissRequest = onDismiss, properties = PopupProperties(focusable = true)) {
        content()
    }
}

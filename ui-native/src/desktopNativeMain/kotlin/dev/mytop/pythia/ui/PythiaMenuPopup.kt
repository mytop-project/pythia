package dev.mytop.pythia.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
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
import dev.droidtop.shell.gamepad.LocalShellWindow
import dev.droidtop.shell.gamepad.anchoredMenuPosition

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
    val keys = pythiaOverlayKeyModifier()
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
        Box(keys) { content() }
    }
}

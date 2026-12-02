package dev.mytop.pythia.ui

import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.unit.dp
import dev.droidtop.shell.gamepad.GamingHintBar
import dev.droidtop.shell.gamepad.LocalGamingHintLabels
import dev.droidtop.shell.gamepad.GamingQuickMenuFrame
import dev.droidtop.shell.gamepad.GamingQuickSectionState
import dev.droidtop.shell.gamepad.GamingQuickSections
import dev.droidtop.shell.gamepad.LocalShellWindow
import dev.droidtop.shell.gamepad.QuickSection
import dev.droidtop.shell.gamepad.handleGamingQuickShortcut
import dev.droidtop.shell.gamepad.input.GamepadAction
import dev.droidtop.shell.gamepad.input.PadModality
import dev.droidtop.shell.gamepad.input.onPad
import dev.droidtop.shell.gamepad.requestFocusWhenAttached

private val desktopQuickSections = listOf(QuickSection.SYSTEM, QuickSection.DOWNLOADS, QuickSection.PLUGINS)

@Composable
internal fun PythiaQuickMenu(
    onDismiss: () -> Unit,
    openLeftMenu: () -> Unit,
    content: @Composable (QuickSection, () -> Unit) -> Unit,
) {
    val window = LocalShellWindow.current
    val selection = remember { GamingQuickSectionState(QuickSection.SYSTEM) }
    val section = selection.selected
    val sections = desktopQuickSections
    val sectionsState = rememberSaveableStateHolder()
    val focus = remember { FocusRequester() }
    GamingQuickMenuFrame(
        window = window,
        onDismiss = onDismiss,
        footer = { close ->
            GamingHintBar(
                hints = listOf(GamepadAction.START to "Menu", GamepadAction.B to "Close"),
                press = { if (it == GamepadAction.START) openLeftMenu() else close() },
            )
        },
        dialog = { _, panel -> panel() },
    ) { panelWidth, close ->
        // A section switch removes the old content's focus targets.
        LaunchedEffect(section) { requestFocusWhenAttached(focus, "Quick Menu") }
        val input = Modifier.onPad(preview = true, mapAction = { it.gamingAction() }) { press ->
            val handled = handleGamingQuickShortcut(
                action = press.action,
                onClose = close,
                onOpenMainMenu = openLeftMenu,
                onStepSection = { selection.step(sections, it) },
                onBack = close,
            )
            if (handled) PadModality.padDriving()
            handled
        }.focusRequester(focus).focusable()
        val labels: (GamepadAction) -> String = LocalGamingHintLabels.current ?: { it.name }
        GamingQuickSections(
            window = window,
            panelWidth = panelWidth,
            sections = sections,
            selected = section,
            preview = selection.preview,
            states = sectionsState,
            onPreview = selection::preview,
            onSelect = selection::select,
            input = input,
            previousLabel = labels(GamepadAction.L),
            nextLabel = labels(GamepadAction.R),
        ) {
            Box(Modifier.weight(1f).padding(horizontal = 16.dp)) { content(section, close) }
        }
    }
}

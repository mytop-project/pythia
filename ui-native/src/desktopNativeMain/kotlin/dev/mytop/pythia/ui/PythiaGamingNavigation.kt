package dev.mytop.pythia.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import dev.droidtop.shell.gamepad.GamingHintBar
import dev.droidtop.shell.gamepad.rememberGamingLeftMenuCursor
import dev.droidtop.shell.gamepad.GamingMainMenuList
import dev.droidtop.shell.gamepad.handleMainMenu
import dev.droidtop.shell.gamepad.GamingLeftMenuFrame
import dev.droidtop.shell.gamepad.LocalShellWindow
import dev.droidtop.shell.gamepad.MenuTokens
import dev.droidtop.shell.gamepad.ShellChip
import dev.droidtop.shell.gamepad.Space
import dev.droidtop.shell.gamepad.TypeRole
import dev.droidtop.shell.gamepad.input.GamepadAction
import dev.droidtop.shell.gamepad.input.PadModality
import dev.droidtop.shell.gamepad.input.onPad
import dev.droidtop.shell.gamepad.gamingMainMenuHints

private val destinations = listOf(
    "Home", "Library", "Activity", "Devices", "Folders", "Downloads",
    "Accounts", "Plugins", "Save backups", "Settings", "Diagnostics",
)

@Composable
internal fun PythiaGamingNavigationButton(
    page: String,
    open: () -> Unit,
    menuButtonModifier: Modifier = Modifier,
    status: @Composable () -> Unit,
) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.Md), verticalAlignment = Alignment.CenterVertically) {
        ShellChip("Menu", modifier = menuButtonModifier, onClick = open)
        Text(page, style = TypeRole.rowTitle, color = MenuTokens.OnSurface)
        Spacer(Modifier.weight(1f))
        status()
    }
}

@Composable
internal fun PythiaGamingNavigation(
    page: String,
    dismiss: () -> Unit,
    openQuickMenu: (() -> Unit)?,
    runningTitle: String?,
    openRunningGame: () -> Unit,
    navigate: (String) -> Unit,
) {
    val window = LocalShellWindow.current
    val offset = if (runningTitle == null) 0 else 1
    val cursor = rememberGamingLeftMenuCursor(destinations.indexOf(page).coerceAtLeast(0), offset)
    fun dispatch(action: GamepadAction, close: () -> Unit, repeat: Boolean = false): Boolean =
        cursor.handleMainMenu(
            action, repeat, destinations, running = runningTitle != null, allowResumeShortcut = false,
            onRunningGame = openRunningGame, onDestination = navigate, close = close,
            quickMenu = openQuickMenu, closeOnActivation = true,
        )
    GamingLeftMenuFrame(
        window = window,
        onDismiss = dismiss,
        footer = { close ->
            GamingHintBar(
                hints = gamingMainMenuHints(hasResume = false, hasQuickMenu = openQuickMenu != null),
                press = { dispatch(it, close) },
                background = Color.Transparent,
                modifier = Modifier.fillMaxWidth(),
            )
        },
        dialog = { _, panel -> panel() },
    ) { _, close ->
        GamingMainMenuList(
            cursor = cursor,
            destinations = destinations,
            runningTitle = runningTitle,
            runningLabel = "Running",
            destinationKey = { it },
            destinationLabel = { it },
            isCurrent = { it == page },
            bindInput = { modifier ->
                modifier.onPad(preview = true, mapAction = { it.gamingAction() }) { press ->
                    PadModality.padDriving()
                    dispatch(press.action, close, repeat = press.repeat)
                }
            },
            press = { dispatch(it, close) },
        )
    }
}

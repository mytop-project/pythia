package dev.mytop.pythia.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import dev.droidtop.library.settings.GamingQuitPrompt
import dev.droidtop.shell.gamepad.GamingConfirmation
import dev.droidtop.shell.gamepad.GamingMenuPanel
import dev.droidtop.shell.gamepad.LocalShellWindow
import dev.droidtop.shell.gamepad.ShellSwitch
import kotlinx.coroutines.flow.first

/** ShellSwitch draws the shared visual; the interactive parent owns its role, state and single press action. */
@Composable
internal fun ToggleRow(label: String, on: Boolean, enabled: Boolean = true, change: () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
        .toggleable(value = on, enabled = enabled, role = Role.Switch, onValueChange = { change() })
        .padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f))
        ShellSwitch(on)
    }
}

@Composable
internal fun WineSetupDialog(onDismiss: () -> Unit, enabled: Boolean, onConfirm: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Set up Windows games?") },
        text = {
            Text("Pythia checks Kron4ek’s Wine-Builds for the latest Wine Staging and installs it in its own runners folder. Each Windows game runs in its own Wine prefix.")
        },
        confirmButton = { TextButton(enabled = enabled, onClick = onConfirm) { Text("Set up Wine") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** Native window adapter for the same Gaming Mode confirmation used on Android. */
@Composable
internal fun PythiaConfirmationDialog(
    question: String,
    action: String,
    detail: String,
    busy: Boolean,
    onCancel: () -> Unit,
    feedback: @Composable () -> Unit = {},
    onConfirm: () -> Unit,
) {
    val window = LocalShellWindow.current
    val cancel: () -> Unit = { if (!busy) onCancel() }
    GamingConfirmation(
        question = question,
        action = action,
        detail = detail,
        busy = busy,
        onCancel = cancel,
        onConfirm = onConfirm,
        feedback = feedback,
    ) { onPad, content ->
        Dialog(onDismissRequest = cancel) {
            GamingMenuPanel(
                modifier = Modifier.width(window.panelWidth(400.dp)),
                focusLabel = "Confirm",
                onPad = onPad,
            ) { content() }
        }
    }
}

@Composable
internal fun PythiaQuitGameDialog(
    title: String?,
    onCancel: () -> Unit,
    onConfirm: () -> Unit,
    onReady: (() -> Unit)? = null,
) {
    PythiaConfirmationDialog(
        question = GamingQuitPrompt.question(title),
        action = GamingQuitPrompt.ACTION,
        detail = GamingQuitPrompt.WARNING,
        busy = false,
        onCancel = onCancel,
        onConfirm = onConfirm,
        feedback = {
            if (onReady != null) {
                val window = LocalWindowInfo.current
                LaunchedEffect(window) {
                    snapshotFlow { window.isWindowFocused }.first { it }
                    withFrameNanos {}
                    onReady()
                }
            }
        },
    )
}

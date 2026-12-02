package dev.mytop.pythia.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import dev.droidtop.lib.ui.contract.Answer
import dev.droidtop.shell.gamepad.theme.GamingThemeSelection
import kotlinx.coroutines.launch

@Composable
internal fun PythiaThemeChooser(
    connection: PythiaConnection,
    path: String?,
    selectedThemeLabel: String?,
    bundledThemes: Map<String, String>,
    selectTheme: suspend (String?) -> Answer,
) {
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<Answer?>(null) }
    fun changeTheme(change: suspend () -> Answer?) {
        if (busy) return
        busy = true
        error = null
        scope.launch {
            try {
                error = change()?.takeUnless { it is Answer.Ok }
            } finally {
                busy = false
            }
        }
    }

    GamingThemeSelection(
        selectedTheme = path,
        selectedThemeLabel = selectedThemeLabel,
        bundledThemes = bundledThemes,
        busy = busy,
        onSelectTheme = { candidate -> changeTheme { selectTheme(candidate) } },
        onPickTheme = {
            changeTheme {
                val result = connection.call { pickFile("Choose an ES-DE theme.xml", timeoutMs = 120_000) }
                if (result is Answer.Ok) {
                    result.fields["value"]?.text()?.takeIf(String::isNotBlank)?.let { selectTheme(it) }
                } else result
            }
        },
        onUseDefault = { changeTheme { selectTheme(null) } },
    ) {
        if (busy) LoadingStatus("Choosing a theme…")
        error?.let { AnswerMessage(it) }
    }
}

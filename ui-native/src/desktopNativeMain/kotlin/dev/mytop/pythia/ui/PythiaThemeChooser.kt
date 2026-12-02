package dev.mytop.pythia.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.dp
import dev.droidtop.lib.ui.contract.Answer
import kotlinx.coroutines.launch

@Composable
internal fun PythiaThemeChooser(
    connection: PythiaConnection,
    path: String?,
    selectTheme: suspend (String?) -> Boolean,
) {
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var invalidTheme by remember { mutableStateOf(false) }
    var pickerError by remember { mutableStateOf<Answer?>(null) }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("Gaming Mode theme", style = MaterialTheme.typography.titleMedium)
        Text(path ?: "Default appearance", style = MaterialTheme.typography.bodySmall)
        TextButton(enabled = !busy, onClick = {
            busy = true
            invalidTheme = false
            pickerError = null
            scope.launch {
                try {
                    val result = connection.call { pickFile("Choose an ES-DE theme.xml", timeoutMs = 120_000) }
                    if (result is Answer.Ok) {
                        val candidate = result.fields["value"]?.text()?.takeIf(String::isNotBlank)
                        if (candidate != null) invalidTheme = !selectTheme(candidate)
                    } else pickerError = result
                } finally {
                    busy = false
                }
            }
        }) { Text("Choose theme file…") }
        if (path != null) {
            TextButton(enabled = !busy, onClick = {
                invalidTheme = false
                pickerError = null
                scope.launch { selectTheme(null) }
            }) { Text("Use default appearance") }
        }
        if (busy) LoadingStatus("Choosing a theme…")
        if (invalidTheme) {
            Text("Couldn't read an ES-DE theme from that file.", color = MaterialTheme.colorScheme.error)
        }
        pickerError?.let { AnswerMessage(it) }
    }
}

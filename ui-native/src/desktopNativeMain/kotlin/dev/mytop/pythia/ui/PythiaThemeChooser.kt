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
    selectTheme: suspend (String?) -> Answer,
) {
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<Answer?>(null) }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("Gaming Mode theme", style = MaterialTheme.typography.titleMedium)
        Text(path ?: "Default appearance", style = MaterialTheme.typography.bodySmall)
        TextButton(enabled = !busy, onClick = {
            busy = true
            error = null
            scope.launch {
                try {
                    val result = connection.call { pickFile("Choose an ES-DE theme.xml", timeoutMs = 120_000) }
                    if (result is Answer.Ok) {
                        val candidate = result.fields["value"]?.text()?.takeIf(String::isNotBlank)
                        if (candidate != null) error = selectTheme(candidate).takeUnless { it is Answer.Ok }
                    } else error = result
                } finally {
                    busy = false
                }
            }
        }) { Text("Choose theme file…") }
        if (path != null) {
            TextButton(enabled = !busy, onClick = {
                busy = true
                error = null
                scope.launch {
                    try {
                        error = selectTheme(null).takeUnless { it is Answer.Ok }
                    } finally {
                        busy = false
                    }
                }
            }) { Text("Use default appearance") }
        }
        if (busy) LoadingStatus("Choosing a theme…")
        error?.let { AnswerMessage(it) }
    }
}

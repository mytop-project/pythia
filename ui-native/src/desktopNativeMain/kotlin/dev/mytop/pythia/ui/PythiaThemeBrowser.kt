package dev.mytop.pythia.ui

import androidx.compose.foundation.Image
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import dev.droidtop.lib.ui.contract.Answer
import dev.droidtop.shell.gamepad.GamingHintBar
import dev.droidtop.shell.gamepad.gamingThemeGround
import dev.droidtop.shell.gamepad.input.GamepadAction
import dev.droidtop.shell.gamepad.theme.GamingThemeBrowser
import dev.droidtop.shell.gamepad.theme.GamingThemeRow
import dev.mytop.pythia.ui.backend.GamingThemeCatalogEntry
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Connect the shared theme browser to Pythia's catalog, file cache, and theme selection. */
@Composable
internal fun PythiaThemeBrowser(
    connection: PythiaConnection,
    selectTheme: suspend (String) -> Answer,
    onClose: () -> Unit,
) {
    var entries by remember(connection) { mutableStateOf<List<GamingThemeCatalogEntry>>(emptyList()) }
    var loading by remember(connection) { mutableStateOf(true) }
    var error by remember(connection) { mutableStateOf<String?>(null) }
    var refresh by remember(connection) { mutableIntStateOf(0) }
    var busy by remember(connection) { mutableStateOf(false) }
    var applying by remember(connection) { mutableStateOf(false) }
    var installedPaths by remember(connection) { mutableStateOf<Map<String, String>>(emptyMap()) }
    var statuses by remember(connection) { mutableStateOf<Map<String, String>>(emptyMap()) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(connection, refresh) {
        loading = true
        error = null
        when (val response = connection.gamingThemeCatalog()) {
            is TypedAnswer.Ok -> entries = response.value.themes
            is TypedAnswer.Other -> error = response.answer.themeError()
        }
        loading = false
    }

    val close = {
        if (!applying) {
            // The backend may finish the download in its own job. Closing ends this screen's selection request.
            scope.coroutineContext.cancelChildren()
            onClose()
        }
    }
    PythiaGamingDialog(onDismissRequest = close) {
        GamingThemeBrowser(
            title = "Browse themes",
            loadingLabel = "Loading…",
            entries = entries,
            entryKey = GamingThemeCatalogEntry::id,
            loading = loading,
            fetchStatus = error ?: "No desktop themes are listed.".takeIf { !loading && entries.isEmpty() },
            fetching = loading,
            onDismiss = close,
            onRetry = if (error == null) null else ({ refresh++ }),
            modifier = Modifier.gamingThemeGround(),
            footer = { modifier ->
                GamingHintBar(
                    hints = listOf(GamepadAction.B to "Back"),
                    modifier = modifier,
                    press = { if (it == GamepadAction.B) close() },
                )
            },
        ) { entry, modifier ->
            val image by produceState<ImageBitmap?>(null, connection, entry.id, entry.previewUrl) {
                value = null
                if (entry.previewUrl.isBlank()) return@produceState
                val preview = connection.gamingThemePreview(entry.id) as? TypedAnswer.Ok ?: return@produceState
                value = withContext(blockingDispatcher) { loadThemedHomeImage(preview.value.path) }
            }
            val preview = image
            val installedPath = installedPaths[entry.id] ?: entry.installedPath
            GamingThemeRow(
                name = entry.name,
                status = statuses[entry.id] ?: if (installedPath == null) "Select to download" else "Select to use",
                modifier = modifier,
                byline = entry.author.takeIf(String::isNotBlank)?.let { "by $it" },
                warning = "Deprecated".takeIf { entry.deprecated },
                enabled = !busy,
                retainFocusWhenDisabled = true,
                image = if (preview == null) null else { imageModifier ->
                    Image(preview, contentDescription = null, modifier = imageModifier, contentScale = ContentScale.Crop)
                },
                onChoose = choose@{
                    if (busy) return@choose
                    busy = true
                    scope.launch {
                        try {
                            var path = installedPath
                            if (path == null) {
                                statuses = statuses + (entry.id to "Downloading…")
                                when (val installed = connection.installCatalogTheme(entry.id)) {
                                    is TypedAnswer.Ok -> {
                                        path = installed.value.path
                                        installedPaths = installedPaths + (entry.id to installed.value.path)
                                    }
                                    is TypedAnswer.Other -> {
                                        statuses = statuses + (entry.id to installed.answer.themeError())
                                        return@launch
                                    }
                                }
                            }
                            applying = true
                            statuses = statuses + (entry.id to "Applying theme…")
                            when (val selected = selectTheme(requireNotNull(path))) {
                                is Answer.Ok -> onClose()
                                else -> statuses = statuses + (entry.id to selected.themeError())
                            }
                        } finally {
                            applying = false
                            busy = false
                        }
                    }
                },
            )
        }
    }
}

private fun Answer.themeError(): String = when (this) {
    is Answer.Error -> message
    is Answer.Unavailable -> message
    else -> "Pythia could not complete the request. Try again."
}

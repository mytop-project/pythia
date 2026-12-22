package dev.mytop.pythia.ui

import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.droidtop.lib.ui.contract.Answer
import dev.droidtop.library.theme.GamingRecommendedTheme
import dev.droidtop.shell.gamepad.GamingMenuPanel
import dev.droidtop.shell.gamepad.LocalShellWindow
import dev.droidtop.shell.gamepad.theme.GamingThemeReadyOffer
import dev.droidtop.shell.gamepad.theme.GamingThemeReadyOfferText
import kotlinx.coroutines.launch

/**
 * First start with no theme chosen (docs/SPEC.md 7f, as OniiDroid does it): downloads the recommended theme, Art Book
 * Next, through the backend's `install_gaming_theme` in the background, and once it is there asks "Your theme is
 * ready: Art Book Next" with Use it / Later. The look never changes under the person: until they answer, the bundled
 * theme stays. [useTheme] makes the downloaded theme the chosen one; [keepCurrent] saves the bundled theme as the
 * chosen one, so the question is asked once. [enabled] is false as soon as any theme has been chosen, and the offer
 * then never shows. A download that fails is only logged: the bundled theme is a complete look, and the theme can
 * still be fetched from Browse themes.
 */
@Composable
internal fun PythiaRecommendedThemeOffer(
    connection: PythiaConnection,
    enabled: Boolean,
    useTheme: suspend (String) -> Answer,
    keepCurrent: suspend () -> Answer,
) {
    var readyPath by remember(connection) { mutableStateOf<String?>(null) }
    var answering by remember(connection) { mutableStateOf(false) }
    // Remembered before the offer may leave composition, so saving an answer is never cancelled half-way.
    val scope = rememberCoroutineScope()
    LaunchedEffect(connection, enabled) {
        if (!enabled || readyPath != null) return@LaunchedEffect
        uiLog("theme: downloading ${GamingRecommendedTheme.NAME} for first start")
        when (val installed = connection.installCatalogTheme(GamingRecommendedTheme.ID)) {
            is TypedAnswer.Ok -> readyPath = installed.value.path
            is TypedAnswer.Other -> uiLog("theme: ${GamingRecommendedTheme.NAME} did not download; keeping the bundled theme")
        }
    }
    val path = readyPath
    if (!enabled || path == null) return
    fun answer(use: Boolean) {
        if (answering) return
        answering = true
        scope.launch {
            val result = if (use) useTheme(path) else keepCurrent()
            if (result !is Answer.Ok) uiLog("theme: the answer to the ${GamingRecommendedTheme.NAME} offer was not saved")
            readyPath = null
            answering = false
        }
    }
    val window = LocalShellWindow.current
    GamingThemeReadyOffer(
        name = GamingRecommendedTheme.NAME,
        onUse = { answer(use = true) },
        onLater = { answer(use = false) },
    ) { onPad, content ->
        PythiaGamingDialog(onDismissRequest = { answer(use = false) }) {
            GamingMenuPanel(
                modifier = Modifier.width(window.panelWidth(400.dp)),
                focusLabel = GamingThemeReadyOfferText.FOCUS_LABEL,
                onPad = onPad,
            ) { content() }
        }
    }
}

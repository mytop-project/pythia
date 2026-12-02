package dev.mytop.pythia.ui

import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import dev.droidtop.shell.gamepad.GamingLibraryChoiceRow
import dev.droidtop.shell.gamepad.GamingMenuPanel
import dev.droidtop.shell.gamepad.LocalShellWindow
import dev.droidtop.shell.gamepad.handleGamingLibraryFilterPress

internal data class PythiaLibraryFacet(
    val title: String,
    val options: List<String>,
    val current: String?,
    val label: (String) -> String = { it },
    val choose: (String?) -> Unit,
)

@Composable
internal fun PythiaLibraryFilters(
    facets: List<PythiaLibraryFacet>,
    toggles: List<Triple<String, Boolean, () -> Unit>>,
    onClear: () -> Unit,
    onDismiss: () -> Unit,
) {
    var openFacet by remember { mutableStateOf<String?>(null) }
    var index by remember { mutableIntStateOf(0) }
    var parentIndex by remember { mutableIntStateOf(0) }
    val facet = facets.firstOrNull { it.title == openFacet }
    val rows = if (facet != null) {
        (listOf(null) + facet.options).map { option ->
            FilterRow(
                option?.let(facet.label) ?: "Any ${facet.title.lowercase()}",
                "✓".takeIf { option == facet.current },
            ) { facet.choose(option) }
        }
    } else {
        facets.filter { it.options.isNotEmpty() || it.current != null }.map { choice ->
            FilterRow(choice.title, choice.current?.let(choice.label) ?: "›") {
                parentIndex = index
                openFacet = choice.title
                index = 0
            }
        } + toggles.map { (label, enabled, toggle) ->
            FilterRow(label, if (enabled) "On" else "Off", toggle)
        } + FilterRow("Clear filters", null, onClear)
    }
    val current = index.coerceIn(0, rows.lastIndex.coerceAtLeast(0))
    fun goBack() {
        if (openFacet == null) onDismiss()
        else {
            openFacet = null
            index = parentIndex
        }
    }
    Dialog(onDismissRequest = ::goBack) {
        GamingMenuPanel(
            modifier = Modifier.width(LocalShellWindow.current.panelWidth(560.dp)),
            focusLabel = "Library filters",
            title = facet?.title ?: "Filter library",
            onPad = { press ->
                handleGamingLibraryFilterPress(
                    press, current, rows.size,
                    onMove = { index = it },
                    onActivate = { rows[it].action() },
                    onBack = ::goBack,
                    onClear = onClear,
                    onClose = onDismiss,
                )
            },
        ) {
            rows.forEachIndexed { position, row ->
                GamingLibraryChoiceRow(row.title, row.value, current == position) {
                    index = position
                    row.action()
                }
            }
        }
    }
}

private data class FilterRow(val title: String, val value: String?, val action: () -> Unit)

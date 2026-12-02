package dev.mytop.pythia.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import dev.droidtop.library.settings.JobLook
import dev.droidtop.lib.ui.contract.Answer
import dev.droidtop.shell.gamepad.GamingActivitySpot
import dev.droidtop.shell.gamepad.GamingStatusPill
import dev.droidtop.shell.gamepad.MenuTokens
import dev.droidtop.shell.gamepad.QuickGlyph
import dev.droidtop.shell.gamepad.QuickGlyphIcon
import kotlinx.serialization.json.JsonObject

@Composable
internal fun PythiaGamingActivity(connection: PythiaConnection, openActivity: () -> Unit) {
    PythiaGamingActivity(rememberPythiaActiveJobs(connection), openActivity)
}

@Composable
internal fun PythiaGamingActivity(active: List<JsonObject>, openActivity: () -> Unit) {
    val job = active.firstOrNull() ?: return
    val title = job.pythiaJobTitle()
    val description = if (active.size > 1) "$title, ${active.size} running jobs" else title
    val fraction = job.pythiaJobFraction()
    val look = JobLook.of(fraction) ?: return
    val glyph = when (job["kind"]?.text()) {
        "intake", "download" -> QuickGlyph.DOWNLOAD
        "updates" -> QuickGlyph.UPDATE
        else -> QuickGlyph.GENERIC
    }
    GamingStatusPill(
        activity = {
            GamingActivitySpot(description, fraction, look, active.size, openActivity) { modifier ->
                QuickGlyphIcon(glyph, MenuTokens.OnSurface, modifier)
            }
        },
        readout = {},
    )
}

@Composable
internal fun rememberPythiaActiveJobs(connection: PythiaConnection): List<JsonObject> {
    val revisions by connection.viewRevisions.collectAsState()
    val active by produceState(emptyList<JsonObject>(), connection, revisions["jobsChanged"]) {
        val snapshot = connection.call { getJobs() }
        if (snapshot is Answer.Ok) value = snapshot.rows("jobs").filter { it["state"]?.text() == "running" }
    }
    return active
}

internal fun JsonObject.pythiaJobTitle(): String =
    get("title")?.text()?.takeIf(String::isNotBlank)
        ?: get("label")?.text()?.takeIf(String::isNotBlank)
        ?: "Job"

internal fun JsonObject.pythiaJobFraction(): Float =
    get("progress_percent")?.text()?.toIntOrNull()?.takeIf { it in 0..100 }?.div(100f) ?: -1f

package dev.mytop.pythia.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import dev.droidtop.library.settings.HeldJobProgress
import dev.droidtop.library.settings.JobLook
import dev.droidtop.library.settings.selectActivityJob
import dev.droidtop.lib.ui.contract.Answer
import dev.droidtop.shell.gamepad.GamingActivitySpot
import dev.droidtop.shell.gamepad.GamingQuickStatusHeader
import dev.droidtop.shell.gamepad.GamingStatusPill
import dev.droidtop.shell.gamepad.GamingStatusReadout
import kotlinx.coroutines.delay
import kotlin.time.Clock
import dev.droidtop.shell.gamepad.MenuTokens
import dev.droidtop.shell.gamepad.QuickGlyph
import dev.droidtop.shell.gamepad.QuickGlyphIcon
import kotlinx.serialization.json.JsonObject

@Composable
internal fun PythiaGamingStatus(
    active: List<JsonObject>,
    openQuickMenu: () -> Unit,
    openDownloads: () -> Unit,
    plate: Color = MenuTokens.FloatingPlate,
) {
    val device = rememberPythiaDeviceStatus()
    val clock = rememberPythiaClock()
    val progress = remember { HeldJobProgress() }
    val activity = remember(active) {
        val selected = selectActivityJob(
            active,
            keep = progress.jobId,
            priority = { if (it["kind"]?.text() in downloadJobKinds) 0 else 1 },
            id = JsonObject::activityJobId,
        )
        val fraction = progress.update(
            selected?.activityJobId(),
            selected?.pythiaJobFraction() ?: -1f,
        )
        selected?.let { it to fraction }
    }
    GamingStatusPill(
        plate = plate,
        activity = {
            activity?.let { (job, fraction) ->
                val title = job.pythiaJobTitle()
                val description = if (active.size > 1) "$title, ${active.size} running jobs" else title
                val glyph = when (job["kind"]?.text()) {
                    in downloadJobKinds -> QuickGlyph.DOWNLOAD
                    "updates" -> QuickGlyph.UPDATE
                    else -> QuickGlyph.GENERIC
                }
                GamingActivitySpot(description, fraction, JobLook.of(fraction)!!, active.size, openDownloads) { modifier ->
                    QuickGlyphIcon(glyph, MenuTokens.OnSurface, modifier)
                }
            }
        },
        readout = {
            GamingStatusReadout(
                clock, device.status, showBatteryPercent = true, onClick = openQuickMenu,
                showNetworkStatus = device.networkAvailable,
            )
        },
    )
}

@Composable
internal fun PythiaQuickStatusHeader() {
    val device = rememberPythiaDeviceStatus()
    val controller = "Controller connected".takeIf { LocalPythiaControllerLabels.current != null }
    GamingQuickStatusHeader(rememberPythiaClock(), device.status, controller, showNetwork = device.networkAvailable)
}

@Composable
private fun rememberPythiaClock(): String {
    val clock by produceState("") {
        while (true) {
            val now = Clock.System.now()
            value = formatPythiaEsDeDate(now.epochSeconds, "%H:%M")
            delay(60_000L - (now.toEpochMilliseconds() % 60_000L) + 50L)
        }
    }
    return clock
}

@Composable
internal fun rememberPythiaJobs(connection: PythiaConnection, retry: Int = 0): Answer? {
    val revisions by connection.viewRevisions.collectAsState()
    val jobs by produceState<Answer?>(null, connection, revisions["jobsChanged"], retry) {
        value = connection.call { getJobs() }
    }
    return jobs
}

internal fun Answer?.pythiaActiveJobs(): List<JsonObject> =
    rows("jobs").filter { it["state"]?.text() == "running" }

@Composable
internal fun rememberPythiaActiveJobs(connection: PythiaConnection): List<JsonObject> =
    rememberPythiaJobs(connection).pythiaActiveJobs()

internal fun JsonObject.pythiaJobTitle(): String =
    get("title")?.text()?.takeIf(String::isNotBlank)
        ?: get("label")?.text()?.takeIf(String::isNotBlank)
        ?: "Job"

internal fun JsonObject.pythiaJobFraction(): Float =
    get("progress_percent")?.text()?.toIntOrNull()?.takeIf { it in 0..100 }?.div(100f) ?: -1f

private val downloadJobKinds = setOf("intake", "download")

private fun JsonObject.activityJobId(): String? = get("id")?.text()?.takeIf(String::isNotBlank)

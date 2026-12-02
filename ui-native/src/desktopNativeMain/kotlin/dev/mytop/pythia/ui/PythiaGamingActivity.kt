package dev.mytop.pythia.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import dev.droidtop.library.settings.JobLook
import dev.droidtop.lib.ui.contract.Answer
import dev.droidtop.shell.gamepad.GamingActivitySpot
import dev.droidtop.shell.gamepad.GamingNetwork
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
internal fun PythiaGamingStatus(active: List<JsonObject>, openQuickMenu: () -> Unit, openDownloads: () -> Unit) {
    val device = rememberPythiaDeviceStatus()
    val clock = rememberPythiaClock()
    GamingStatusPill(
        activity = {
            active.firstOrNull()?.let { job ->
                val title = job.pythiaJobTitle()
                val description = if (active.size > 1) "$title, ${active.size} running jobs" else title
                val fraction = job.pythiaJobFraction()
                val glyph = when (job["kind"]?.text()) {
                    "intake", "download" -> QuickGlyph.DOWNLOAD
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
    val status = device.status
    val battery = status?.batteryPercent?.let { "$it%" + if (status?.charging == true) " charging" else "" } ?: "Battery unknown"
    val network = if (device.networkAvailable) when (status?.network) {
        GamingNetwork.WIFI -> "Wi-Fi" + (status?.wifiLevel?.let { " $it/4" } ?: "")
        GamingNetwork.ETHERNET -> "Ethernet"
        GamingNetwork.CELLULAR -> "Mobile data"
        GamingNetwork.NONE -> "Offline"
        null -> null
    } else null
    val controller = "Controller connected".takeIf { LocalPythiaControllerLabels.current != null }
    GamingQuickStatusHeader(rememberPythiaClock(), listOfNotNull(battery, network).joinToString("   "), controller)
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

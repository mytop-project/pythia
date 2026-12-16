package dev.mytop.pythia.ui

import dev.droidtop.shell.gamepad.host.GamingSettingItem
import dev.droidtop.shell.gamepad.host.GamingSettingNote
import dev.droidtop.shell.gamepad.host.GamingSettingAction
import dev.droidtop.shell.gamepad.host.GamingSettings
import dev.droidtop.shell.gamepad.host.GamingSettingsPage

/** Pythia's jobs as the shared Downloads list: what is running, with how far it has got, then what finished. */
internal class PythiaGamingDownloads(
    private val connection: PythiaConnection,
    private val moreDownloads: () -> Unit,
) : GamingSettings {
    override suspend fun root(): GamingSettingsPage {
        val jobs = connection.call { getJobs() }.rows("jobs")
        val items = mutableListOf<GamingSettingItem>()
        val running = jobs.filter { it["state"]?.text() == "running" }
        val done = jobs.filter { it["state"]?.text() != "running" }
        if (running.isEmpty()) items += GamingSettingNote("idle", "Nothing is downloading.")
        running.forEachIndexed { index, job ->
            val fraction = job.pythiaJobFraction()
            val value = if (fraction >= 0f) "${(fraction * 100).toInt()}%" else "Working…"
            items += GamingSettingAction("job-${job["id"]?.text() ?: index}", job.pythiaJobTitle(), { null }, value = value)
        }
        done.take(10).forEachIndexed { index, job ->
            val state = job["state"]?.text().orEmpty().replaceFirstChar { it.uppercase() }
            items += GamingSettingAction("done-${job["id"]?.text() ?: index}", job.pythiaJobTitle(), { null }, value = state)
        }
        items += GamingSettingAction("more", "Manage downloads and watched folders", { moreDownloads().let { null } })
        return GamingSettingsPage("Downloads", items)
    }
}

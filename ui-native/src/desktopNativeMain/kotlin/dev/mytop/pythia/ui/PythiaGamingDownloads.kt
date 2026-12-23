package dev.mytop.pythia.ui

import dev.droidtop.lib.ui.contract.Answer
import dev.droidtop.shell.gamepad.host.GamingSettingAction
import dev.droidtop.shell.gamepad.host.GamingSettingItem
import dev.droidtop.shell.gamepad.host.GamingSettingNote
import dev.droidtop.shell.gamepad.host.GamingSettingPageLink
import dev.droidtop.shell.gamepad.host.GamingSettings
import dev.droidtop.shell.gamepad.host.GamingSettingsPage
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Pythia's jobs as the shared Downloads list: what is running, with how far it has got, then what finished. Each job
 * opens a page of what can be done to it now (tracker #1002, step 6e): pause, resume or stop it while it runs, where
 * Pythia can, or start it again or clear it once it ended; "Clear finished" ends the list.
 */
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
            val value = when {
                job["stopping"]?.text() == "true" -> "Stopping…"
                job["paused"]?.text() == "true" -> "Paused"
                fraction >= 0f -> "${(fraction * 100).toInt()}%"
                else -> "Working…"
            }
            items += jobLink("job-${job.jobId() ?: index}", job, value)
        }
        done.take(10).forEachIndexed { index, job ->
            items += jobLink("done-${job.jobId() ?: index}", job, job.endedAs())
        }
        if (done.isNotEmpty()) {
            items += GamingSettingAction(
                "clear-finished", "Clear finished",
                { said(connection.call { clearFinishedJobs() }, "Cleared.") },
            )
        }
        items += GamingSettingAction("more", "Manage downloads and watched folders", { moreDownloads().let { null } })
        return GamingSettingsPage("Downloads", items)
    }

    private fun jobLink(id: String, job: JsonObject, value: String) =
        GamingSettingPageLink(id, job.pythiaJobTitle(), { jobPage(job.jobId()) }, value = value)

    /** One job as it is now, read again so the page shows what is true after each press. */
    private suspend fun jobPage(jobId: String?): GamingSettingsPage {
        val job = connection.call { getJobs() }.rows("jobs").firstOrNull { it.jobId() == jobId }
            ?: return GamingSettingsPage("Job", listOf(GamingSettingNote("gone", "This job is no longer listed.")))
        val rows = mutableListOf<GamingSettingItem>()
        val id = job.jobId().orEmpty()
        job["detail"]?.text()?.takeIf(String::isNotBlank)?.let { rows += GamingSettingNote("detail", it) }
        if (job["state"]?.text() == "running") {
            val fraction = job.pythiaJobFraction()
            val paused = job["paused"]?.text() == "true"
            rows += fact(
                "progress", "Progress",
                when {
                    paused -> "Paused"
                    fraction >= 0f -> "${(fraction * 100).toInt()}%"
                    else -> "Working…"
                },
            )
            val stopping = job["stopping"]?.text() == "true"
            if (!stopping && job["cancellable"]?.text() == "true" && job["pausable"]?.text() == "true") {
                rows += if (paused) {
                    GamingSettingAction("resume", "Resume", { said(connection.call { resumeJob(id) }, "Resumed.") })
                } else {
                    GamingSettingAction(
                        "pause", "Pause",
                        { said(connection.call { pauseJob(id) }, "Pausing after this step.") },
                    )
                }
            }
            when {
                stopping -> rows += GamingSettingNote("stopping", "Stopping after this step.")
                job["cancellable"]?.text() == "true" -> rows += GamingSettingAction(
                    "cancel", "Stop",
                    { said(connection.call { cancelJob(id).asAnswer() }, "Stopping.") },
                    confirm = "Stop this job? What it has done so far stays.",
                )
                else -> rows += GamingSettingNote("no-cancel", "This job cannot be stopped; it ends by itself.")
            }
        } else {
            rows += fact("state", "Result", job.endedAs())
            job["summary"]?.text()?.takeIf(String::isNotBlank)?.let { rows += GamingSettingNote("summary", it) }
            val again = job["state"]?.text() == "failed" || job["cancelled"]?.text() == "true"
            if (again && job["retryable"]?.text() == "true") {
                rows += GamingSettingAction(
                    "retry", "Try again",
                    { said(connection.call { retryJob(id) }, "Started again. It shows in Downloads.") },
                )
            }
            rows += GamingSettingAction(
                "clear", "Clear from the list",
                { said(connection.call { clearSelectedFinishedJobs(JsonArray(listOf(JsonPrimitive(id)))) }, "Done.") },
            )
        }
        return GamingSettingsPage(job.pythiaJobTitle(), rows)
    }

    private fun fact(id: String, title: String, value: String) = GamingSettingAction(id, title, { null }, value = value)

    private fun said(answer: Answer, ok: String): String = when (answer) {
        is Answer.Ok -> ok
        is Answer.Unavailable -> answer.message
        is Answer.Error -> answer.message
        is Answer.Pending -> "Working…"
    }
}

private fun JsonObject.jobId(): String? = get("id")?.text()?.takeIf(String::isNotBlank)

private fun JsonObject.endedAs(): String = when {
    get("cancelled")?.text() == "true" -> "Stopped"
    get("state")?.text() == "failed" -> "Failed"
    get("state")?.text() == "done" -> "Done"
    else -> get("state")?.text().orEmpty().replaceFirstChar { it.uppercase() }
}

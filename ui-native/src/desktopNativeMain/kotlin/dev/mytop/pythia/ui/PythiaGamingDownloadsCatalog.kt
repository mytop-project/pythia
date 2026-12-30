package dev.mytop.pythia.ui

import dev.droidtop.lib.ui.contract.Answer
import dev.droidtop.lib.ui.format.ValueFormat
import dev.droidtop.library.settings.*
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.longOrNull

/** The host's existing jobs, through the same dashboard and navigator as Android. */
internal class PythiaGamingDownloadsCatalog(
    private val connection: PythiaConnection,
    private val moreDownloads: () -> Unit,
    private val activity: () -> Unit,
) {
    // Jobs and the library snapshot (including refresh/error/reconnect) each re-render the page.
    private val live = combine(
        connection.viewRevisions.map { it["jobsChanged"] },
        connection.state.map { it.steamUpdateEvidence() },
    ) { jobs, evidence -> jobs to evidence }.distinctUntilChanged()
    private fun DownloadJob.phase() = when (phase) {
        DownloadJobPhase.ACTIVE -> DownloadPhase.ACTIVE
        DownloadJobPhase.WAITING -> DownloadPhase.WAITING
        DownloadJobPhase.PAUSE_REQUESTED -> DownloadPhase.PAUSED
        DownloadJobPhase.ATTENTION -> DownloadPhase.NEEDS_ATTENTION
        DownloadJobPhase.FINISHED -> DownloadPhase.FINISHED
    }
    private fun label(phase: DownloadPhase) = when (phase) {
        DownloadPhase.ACTIVE -> "Active"
        DownloadPhase.WAITING -> "Waiting"
        DownloadPhase.PAUSED -> "Pause requested"
        DownloadPhase.NEEDS_ATTENTION -> "Needs attention"
        DownloadPhase.FINISHED -> "History"
    }
    private fun DownloadJob.bytes() = DownloadTransferBytes.knownOrNull(bytesDone, bytesTotal)
    private fun DownloadTransferBytes.label() = "${ValueFormat.size(done)} / ${ValueFormat.size(total)}"
    private fun DownloadJob.rate() = bytesPerSecond?.takeIf { bytes() != null }?.let { "${ValueFormat.size(it)}/s" }
    private fun DownloadJob.status() = when {
        record["stopping"].flag() == true -> "Stopping…"
        record["paused"].flag() == true -> "Pause requested"
        needsImportRecovery && phase == DownloadJobPhase.ATTENTION -> "Import needs attention"
        durableDownload && phase == DownloadJobPhase.ATTENTION -> record["summary"]?.text()?.takeIf(String::isNotBlank) ?: "Needs attention"
        durableDownload && phase == DownloadJobPhase.FINISHED && record["cancelled"].flag() == true -> "Discarded"
        durableDownload && phase == DownloadJobPhase.FINISHED -> "Verified"
        phase == DownloadJobPhase.FINISHED && record["cancelled"].flag() == true -> "Stopped"
        phase == DownloadJobPhase.FINISHED -> "Done"
        phase == DownloadJobPhase.ATTENTION -> "Needs attention"
        phase == DownloadJobPhase.WAITING -> "Waiting for files"
        transferActive -> rate()?.let { "Transferring · $it" } ?: "Transferring"
        else -> "Working…"
    }
    private fun row(job: DownloadJob) = NestedScreenItem(
        "job-${job.id}", job.record.pythiaJobTitle(), job.status(), inline = detail(job.id),
        progress = job.bytes()?.fraction ?: (-1f).takeIf { job.transferActive },
        progressLook = if (job.transferActive) { if (job.bytes() != null) JobLook.ACTIVE else JobLook.CHECKING } else null,
        progressIcon = if (job.transferActive) JobIcon.DOWNLOAD else null,
        progressValue = job.bytes()?.let { "${(it.fraction * 100).toInt()}%" },
        summaryShown = true,
    )
    private fun controls() = CatalogGroup("manage", "Manage", listOf(
        ActionItem("intake", "Watched folders and pending imports", run = { moreDownloads() }),
        ActionItem("activity", "All activity", run = { activity() }),
    ))
    private fun failure(answer: Answer) = listOf(CatalogGroup("unavailable", null, listOf(
        reasonRow("error", answer),
        ActionItem("activity", "All activity", run = { activity() }),
    )))
    private fun steamUpdates(): List<CatalogGroup> {
        val evidence = connection.state.value.steamUpdateEvidence() ?: return emptyList()
        val updates = steamUpdateCandidates(evidence)
        if (updates.isEmpty()) return emptyList()
        // Plain actions: a hand-off to Steam is not a Pythia download, so no job, progress or history is created.
        return listOf(CatalogGroup("steam-updates", "Steam updates", updates.map { update ->
            val target = update.version?.let { "update to $it" } ?: "update pending, version unknown"
            AsyncActionItem("steam-update-${update.gameId}", "Open ${update.title} in Steam", target, run = { _, _ -> reviewSteamUpdate(update) })
        }))
    }
    private suspend fun reviewSteamUpdate(update: SteamUpdate): String {
        // Do not act on a row the library no longer supports.
        val current = connection.state.value.steamUpdateEvidence()?.let(::steamUpdateCandidates).orEmpty()
        if (update !in current) return "Pythia's library changed. Check for updates again."
        return connection.call { applyUpdate(update.gameId, update.version.orEmpty(), "steam", update.appid) }
            .line("Steam was asked to show this game. Pythia has not started or verified an update.")
    }
    fun root() = CatalogScreen("pythia.downloads", "Downloads", live = live,
        layout = CatalogLayout.DOWNLOADS_DASHBOARD, groups = groups@{ _ ->
            val answer = connection.call { getJobs() }
            if (answer !is Answer.Ok) return@groups steamUpdates() + failure(answer)
            val records = answer.rows("jobs")
            val jobs = downloadJobs(records)
            // A missing/duplicated identity is not a safe row or aggregate. Keep Activity reachable.
            val ids = records.map { (it["id"] as? JsonPrimitive)?.takeIf { id -> id.isString }?.content }
            val ambiguous = ids.any { it.isNullOrBlank() } || ids.distinct().size != ids.size
            val dashboard = DownloadsDashboard(jobs.map {
                DownloadDashboardEntry(it.id, it.phase(), it, it.transferActive, it.bytes())
            })
            val sections = dashboard.groups(null, { phase, _ -> label(phase) }, ::row,
                history = NestedScreenItem("history", "History", inline = history()))
            val notes = when {
                ambiguous -> listOf(CatalogGroup("unknown", null, listOf(TextBlockItem("unknown", "Some job records could not be identified. Open All activity for details."))))
                else -> emptyList()
            }
            val aggregate = dashboard.activeTransferBytes.takeUnless { ambiguous }
            CatalogPage(
                header = PageHeader("Downloads", downloads = DownloadsHeader(aggregate,
                    transferLabel = aggregate?.label(),
                    counts = DownloadPhase.entries.filter { it != DownloadPhase.FINISHED }.map {
                        DownloadSummaryCount(it, label(it), dashboard.inPhase(it).size)
                    })),
                groups = notes + steamUpdates() + sections + controls(),
            ).asGroups()
        })
    private fun history() = CatalogScreen("pythia.downloads.history", "History", live = live, groups = groups@{ _ ->
        val answer = connection.call { getJobs() }
        if (answer !is Answer.Ok) return@groups failure(answer)
        val finished = downloadJobs(answer.rows("jobs")).filter { it.phase == DownloadJobPhase.FINISHED }
        listOf(CatalogGroup("finished", null, finished.map<DownloadJob, CatalogItem>(::row).ifEmpty { listOf(TextBlockItem("empty", "No completed or stopped downloads.")) }))
    })
    private fun detail(id: String) = CatalogScreen("pythia.downloads.job.$id", "Download details", live = live, groups = groups@{ _ ->
        val answer = connection.call { getJobs() }
        if (answer !is Answer.Ok) return@groups failure(answer)
        val job = downloadJobs(answer.rows("jobs")).singleOrNull { it.id == id }
            ?: return@groups listOf(CatalogGroup("missing", null, listOf(TextBlockItem("gone", "This job is no longer available."))))
        val status = when {
            job.durableDownload && job.phase == DownloadJobPhase.ATTENTION && job.record["cancelled"].flag() == true && job.canDiscardPartial -> "Stopped"
            job.durableDownload && job.phase == DownloadJobPhase.ATTENTION -> "Needs attention"
            else -> job.status()
        }
        val rows = mutableListOf<CatalogItem>(ActionItem("status", "Status", value = status))
        job.record["detail"]?.text()?.takeIf(String::isNotBlank)?.let { rows += TextBlockItem("detail", it) }
        job.record["summary"]?.text()?.takeIf { it.isNotBlank() && it != status && !(job.durableDownload && job.phase == DownloadJobPhase.FINISHED) }?.let { rows += TextBlockItem("summary", it) }
        job.bytes()?.let { rows += ActionItem("bytes", "Transferred", value = it.label()) }
        job.rate()?.let { rows += ActionItem("rate", "Rate", value = it) }
        if (job.canPause) rows += AsyncActionItem("pause", "Pause after this step", run = { _, _ -> connection.call { pauseJob(id) }.line("Pause requested.") })
        if (job.canResume) rows += AsyncActionItem("resume", "Continue", run = { _, _ -> connection.call { resumeJob(id) }.line("Continue requested.") })
        if (job.canStop) rows += AsyncActionItem("stop", "Stop", confirmTitle = "Stop this job? Existing work stays.", run = { _, _ -> connection.call { cancelJob(id).asAnswer() }.line("Stop requested.") })
        if (job.canRetry) rows += AsyncActionItem("retry", "Try again", run = { _, _ -> connection.call { retryJob(id) }.line("Restart requested.") })
        if (job.canDiscardPartial) rows += AsyncActionItem(
            "discard", "Discard incomplete download", confirmTitle = "Discard the retained download data? This cannot be undone.",
            run = { _, _ -> connection.call { discardJob(id) }.line("Incomplete download discarded.") },
        )
        if (job.canClear) rows += AsyncActionItem("clear", "Remove from list", confirmTitle = "Remove this job from the list?", run = { _, _ ->
            val answer = connection.call { clearSelectedFinishedJobs(JsonArray(listOf(JsonPrimitive(id)))) }
            if (answer is Answer.Ok) {
                val count = (answer.fields["cleared"] as? JsonPrimitive)?.takeUnless { it.isString }?.longOrNull
                if (count == 1L) "Removed from the list." else "This job remains in the list."
            } else answer.line("This job remains in the list.")
        })
        if (job.needsImportRecovery) rows += ActionItem("recovery", "Open Activity to recover the copy", run = { activity() })
        CatalogPage(header = PageHeader(job.record.pythiaJobTitle()), groups = listOf(CatalogGroup("job", null, rows))).asGroups()
    })
}

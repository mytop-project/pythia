package dev.mytop.pythia.ui

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.longOrNull

/** The existing jobs feed, projected without mistaking general Activity or operation progress for a transfer. */
enum class DownloadJobPhase { ACTIVE, WAITING, PAUSE_REQUESTED, ATTENTION, FINISHED }

data class DownloadJob(
    val id: String,
    val record: JsonObject,
    val phase: DownloadJobPhase,
    val transferActive: Boolean,
    val bytesDone: Long?,
    val bytesTotal: Long?,
    /** Actual native bytes/second; only with known active bytes. Zero is a valid measurement. */
    val bytesPerSecond: Long?,
    val canPause: Boolean,
    val canResume: Boolean,
    val canStop: Boolean,
    val canRetry: Boolean,
    val canClear: Boolean,
    val needsImportRecovery: Boolean,
    val durableDownload: Boolean,
    val canDiscardPartial: Boolean,
)

private fun JsonObject.string(name: String): String? =
    (get(name) as? JsonPrimitive)?.takeIf { it.isString }?.content
private fun JsonObject.boolean(name: String): Boolean? =
    (get(name) as? JsonPrimitive)?.takeUnless { it.isString }?.booleanOrNull
private fun JsonObject.flag(name: String): Boolean = boolean(name) == true
private fun JsonObject.number(name: String): Long? =
    (get(name) as? JsonPrimitive)?.takeUnless { it.isString }?.longOrNull

fun downloadJobs(records: List<JsonObject>): List<DownloadJob> {
    val duplicateIds = records.mapNotNull { it.string("id") }.groupingBy { it }.eachCount()
    return records.mapNotNull { job ->
        val id = job.string("id")?.takeIf(String::isNotBlank) ?: return@mapNotNull null
        if (duplicateIds[id] != 1) return@mapNotNull null
        val kind = job.string("kind")
        val durable = kind == "download" && job.flag("durable_aniki")
        if (!durable && kind !in setOf("watch", "accept", "wine", "app-update")) return@mapNotNull null
        val state = job.string("state")
        val running = state == "running"
        val terminal = state == "done" || state == "failed"
        val stopping = job.flag("stopping")
        val pauseRequested = job.flag("paused")
        val transfer = running && job.flag("transfer_active")
        val done = job.number("transfer_bytes_done")
        val total = job.number("transfer_bytes_total")
        val known = transfer && done != null && total != null && total > 0 && done in 0..total
        val recovery = job.string("copied_folder")?.isNotBlank() == true && !job.flag("copied_imported")
        // A durable partial remains a recovery handle. Unknown authority cannot authorize clearing.
        val discardable = job.boolean("discardable")
        val unresolvedDurable = durable && !running && discardable != false
        val phase = when {
            (recovery || unresolvedDurable) && !running -> DownloadJobPhase.ATTENTION
            state == "failed" || (!running && !terminal) -> DownloadJobPhase.ATTENTION
            terminal -> DownloadJobPhase.FINISHED
            stopping || transfer -> DownloadJobPhase.ACTIVE
            pauseRequested -> DownloadJobPhase.PAUSE_REQUESTED
            kind == "watch" -> DownloadJobPhase.WAITING
            else -> DownloadJobPhase.ACTIVE
        }
        val canControl = running && !stopping && job.flag("cancellable")
        DownloadJob(
            id, job, phase, transfer,
            if (known) done else null, if (known) total else null,
            if (known) job.number("transfer_bytes_per_second")?.takeIf { it >= 0 } else null,
            canControl && !durable && job.flag("pausable") && !pauseRequested,
            canControl && !durable && job.flag("pausable") && pauseRequested,
            canControl,
            terminal && (state == "failed" || job.flag("cancelled")) && job.flag("retryable") && !recovery,
            terminal && !recovery && (!durable || discardable == false),
            recovery,
            durable,
            durable && terminal && discardable == true,
        )
    }
}

package dev.mytop.pythia.ui

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DownloadJobsTest {
    private fun record(body: String) = Json.parseToJsonElement(body) as JsonObject
    @Test fun onlyRealTransferKindsAndBytes() {
        val jobs = downloadJobs(listOf(
            record("""{"id":"a","kind":"accept","state":"running","transfer_active":true,"transfer_bytes_done":3,"transfer_bytes_total":10}"""),
            record("""{"id":"b","kind":"watch","state":"running","progress_percent":90}"""),
            record("""{"id":"c","kind":"scan","state":"running","transfer_active":true}"""),
            record("""{"id":"d","kind":"wine","state":"running","transfer_active":true,"transfer_bytes_done":11,"transfer_bytes_total":10}"""),
        ))
        assertEquals(listOf("a", "b", "d"), jobs.map { it.id })
        assertEquals(3L, jobs[0].bytesDone)
        assertEquals(DownloadJobPhase.WAITING, jobs[1].phase)
        assertFalse(jobs[1].transferActive)
        assertNull(jobs[2].bytesDone)
    }
    @Test fun pauseRequestDoesNotClaimTransferStopped() {
        val job = downloadJobs(listOf(record("""{"id":"a","kind":"accept","state":"running","paused":true,"transfer_active":true,"cancellable":true,"pausable":true}"""))).single()
        assertEquals(DownloadJobPhase.ACTIVE, job.phase)
        assertTrue(job.transferActive)
        assertTrue(job.canResume)
        assertFalse(job.canPause)
    }
    @Test fun recoveryAndIdentityAmbiguityNeverOfferClear() {
        val jobs = downloadJobs(listOf(
            record("""{"id":"a","kind":"accept","state":"failed","retryable":true,"copied_folder":"synthetic","copied_imported":false}"""),
            record("""{"id":"dupe","kind":"wine","state":"done"}"""),
            record("""{"id":"dupe","kind":"scan","state":"done"}"""),
            record("""{"id":"b","kind":"app-update","state":"unexpected","retryable":true,"cancellable":true}"""),
        ))
        assertEquals(listOf("a", "b"), jobs.map { it.id })
        assertTrue(jobs[0].needsImportRecovery)
        assertEquals(DownloadJobPhase.ATTENTION, jobs[0].phase)
        jobs.forEach { assertFalse(it.canClear); assertFalse(it.canRetry); assertFalse(it.canStop) }
    }
    @Test fun stringsCannotClaimCapabilitiesOrMeasuredBytes() {
        val job = downloadJobs(listOf(record("""{"id":"a","kind":"wine","state":"running","transfer_active":"true","cancellable":"true","transfer_bytes_done":"1","transfer_bytes_total":"2"}"""))).single()
        assertFalse(job.transferActive)
        assertFalse(job.canStop)
        assertNull(job.bytesTotal)
    }
    @Test fun durableStoppedPartialRemainsAttentionAndCannotBeCleared() {
        val stopped = downloadJobs(listOf(record("""{"id":"download-a","kind":"download","durable_aniki":true,"state":"done","cancelled":true,"retryable":true,"discardable":true,"summary":"Stopped. Partial data kept."}"""))).single()
        assertEquals(DownloadJobPhase.ATTENTION, stopped.phase)
        assertTrue(stopped.durableDownload)
        assertTrue(stopped.canRetry)
        assertTrue(stopped.canDiscardPartial)
        assertFalse(stopped.canClear)
        assertFalse(stopped.canPause)
        val discarded = downloadJobs(listOf(record("""{"id":"download-a","kind":"download","durable_aniki":true,"state":"done","cancelled":true,"retryable":false,"discardable":false}"""))).single()
        assertEquals(DownloadJobPhase.FINISHED, discarded.phase)
        assertTrue(discarded.canClear)
        assertFalse(discarded.canRetry)
        assertFalse(discarded.canDiscardPartial)
    }
    @Test fun durableUnknownPartialDoesNotAuthorizeClearOrDiscard() {
        val unknown = downloadJobs(listOf(record("""{"id":"download-b","kind":"download","durable_aniki":true,"state":"done","discardable":"false"}"""))).single()
        assertEquals(DownloadJobPhase.ATTENTION, unknown.phase)
        assertFalse(unknown.canClear)
        assertFalse(unknown.canDiscardPartial)
        assertTrue(downloadJobs(listOf(record("""{"id":"generic","kind":"download","state":"running"}"""))).isEmpty())
    }
    @Test fun anikiActiveBytesAndStopUseOnlyActualTelemetryAndCapability() {
        val active = downloadJobs(listOf(record("""{"id":"download-c","kind":"download","durable_aniki":true,"state":"running","transfer_active":true,"transfer_bytes_done":10,"transfer_bytes_total":40,"cancellable":true,"pausable":false,"discardable":false}"""))).single()
        assertEquals(10L, active.bytesDone)
        assertEquals(40L, active.bytesTotal)
        assertTrue(active.canStop)
        assertFalse(active.canPause)
        assertFalse(active.canClear)
        assertFalse(active.canDiscardPartial)
        val measuring = downloadJobs(listOf(record("""{"id":"download-c","kind":"download","durable_aniki":true,"state":"running","transfer_active":true,"progress_percent":70,"cancellable":true}"""))).single()
        assertTrue(measuring.transferActive)
        assertNull(measuring.bytesTotal)
    }
    @Test fun nativeRateIsActualNonnegativeAndOnlyWithKnownActiveBytes() {
        fun rate(fields: String, state: String = "running", active: Boolean = true) = downloadJobs(listOf(record(
            """{"id":"r","kind":"download","durable_aniki":true,"state":"$state","transfer_active":$active,$fields}"""))).single().bytesPerSecond
        val bytes = """"transfer_bytes_done":10,"transfer_bytes_total":40"""
        assertEquals(2048L, rate("$bytes,\"transfer_bytes_per_second\":2048"))
        assertEquals(0L, rate("$bytes,\"transfer_bytes_per_second\":0"))
        assertNull(rate(bytes))
        assertNull(rate("$bytes,\"transfer_bytes_per_second\":-1"))
        assertNull(rate("$bytes,\"transfer_bytes_per_second\":true"))
        assertNull(rate("$bytes,\"transfer_bytes_per_second\":\"5\""))
        assertNull(rate("$bytes,\"transfer_bytes_per_second\":9223372036854775808"))
        assertNull(rate("$bytes,\"transfer_bytes_per_second\":1.5"))
        assertNull(rate("\"transfer_bytes_per_second\":5"))
        assertNull(rate("\"transfer_bytes_done\":41,\"transfer_bytes_total\":40,\"transfer_bytes_per_second\":5"))
        assertNull(rate("$bytes,\"transfer_bytes_per_second\":5", active = false))
        assertNull(rate("$bytes,\"transfer_bytes_per_second\":5", state = "done"))
    }
}

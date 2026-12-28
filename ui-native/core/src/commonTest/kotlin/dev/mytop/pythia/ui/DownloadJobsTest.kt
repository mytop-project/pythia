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
}

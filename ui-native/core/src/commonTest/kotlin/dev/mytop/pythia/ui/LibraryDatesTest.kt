package dev.mytop.pythia.ui

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class LibraryDatesTest {
    @Test fun importedUndatedGamesDontInventAnAddedDate() {
        listOf(null, "", "bad date", "2026-01-01T00:00:00", "1970-01-01T00:00:00Z", "1969-12-31T23:59:59Z").forEach {
            assertNull(positiveDiscoveryDateMillis(it))
        }
    }

    @Test fun backendUtcOffsetAndIsoUtcDatesPreserveTheSameActualDiscoveryTime() {
        assertEquals(1767225600000L, positiveDiscoveryDateMillis("2026-01-01T00:00:00+00:00"))
        assertEquals(1767225600000L, positiveDiscoveryDateMillis("2026-01-01T00:00:00Z"))
        assertEquals(1767225600123L, positiveDiscoveryDateMillis("2026-01-01T00:00:00.123456+00:00"))
    }
}

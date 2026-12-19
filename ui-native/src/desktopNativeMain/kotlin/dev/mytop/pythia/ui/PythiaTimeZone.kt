package dev.mytop.pythia.ui

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.toKString
import kotlinx.datetime.TimeZone
import platform.posix.getenv

/**
 * The zone the clock shows. A clock must never end the window (tracker #1005): in a distrobox
 * `/etc/localtime` links to the host's under `/run/host`, and `currentSystemDefault()` throws when it
 * cannot name the zone. Then use `TZ` if it names a zone, else UTC.
 * Resolved once; the answer does not change while the window runs.
 */
internal val pythiaTimeZone: TimeZone by lazy { resolvePythiaTimeZone() }

@OptIn(ExperimentalForeignApi::class)
private fun resolvePythiaTimeZone(): TimeZone {
    try {
        return TimeZone.currentSystemDefault()
    } catch (_: Exception) {
        // fall through to TZ, then UTC
    }
    val fromEnvironment = getenv("TZ")?.toKString()?.trim()?.removePrefix(":").orEmpty()
    if (fromEnvironment.isNotEmpty()) {
        try {
            return TimeZone.of(fromEnvironment)
        } catch (_: Exception) {
            // not a zone name kotlinx-datetime knows
        }
    }
    return TimeZone.UTC
}

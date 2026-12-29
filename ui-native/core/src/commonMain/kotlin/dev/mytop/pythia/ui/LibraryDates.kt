package dev.mytop.pythia.ui

import dev.mytop.pythia.ui.backend.Card
import kotlin.time.Instant

/** Missing or invalid discovery dates have no ranking; the shared model uses zero for these. */
fun positiveDiscoveryDateMillis(date: String?): Long? =
    date?.let { runCatching { Instant.parse(it).toEpochMilliseconds() }.getOrNull() }?.takeIf { it > 0 }

fun Card.addedAtMillis(): Long? = positiveDiscoveryDateMillis(added)

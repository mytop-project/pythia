package dev.mytop.pythia.ui

import dev.mytop.gaming.GamingLibraryFeed
import dev.mytop.pythia.ui.backend.Card
import kotlin.time.Instant
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

internal class PythiaGamingLibraryFeed(
    private val connection: PythiaConnection,
    scope: CoroutineScope,
) : GamingLibraryFeed<Card> {
    override val games = connection.state.map(::cards)
        .stateIn(scope, SharingStarted.WhileSubscribed(), cards(connection.state.value))

    // Pythia's backend supplies games and has no launcher-app inventory.
    override val apps: StateFlow<List<Card>?> = MutableStateFlow(emptyList())

    override suspend fun observeGames(rescan: Boolean) {
        if (rescan) connection.reloadGames()
    }

    override suspend fun observeApps(rescan: Boolean) = Unit

    private fun cards(state: PythiaState): List<Card>? =
        ((state as? PythiaState.Ready)?.games as? TypedAnswer.Ok)?.value?.games
}

/** Card shortcuts are available before opening details; the detail page still checks Play with the backend. */
internal fun Card.canPlayFromLibrary(runningIds: Set<String>): Boolean = installed && id !in runningIds

internal fun Card.addedAtMillis(): Long? =
    added?.let { date -> runCatching { Instant.parse(date).toEpochMilliseconds() }.getOrNull() }

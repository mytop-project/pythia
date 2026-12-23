package dev.mytop.pythia.ui

import dev.droidtop.shell.gamepad.GamingSection
import dev.droidtop.shell.gamepad.host.GamingHomeCardTarget
import dev.droidtop.shell.gamepad.host.GamingHomeFeed
import dev.droidtop.shell.gamepad.pc.GamingHomeStripCard
import dev.droidtop.shell.gamepad.pc.HOME_NEWS_CAP
import dev.droidtop.shell.gamepad.pc.capHomeNews
import dev.droidtop.shell.gamepad.pc.gamingHomeAdditionCard
import dev.droidtop.shell.gamepad.pc.gamingHomeMoreCard
import dev.droidtop.shell.gamepad.pc.orderHomeNews
import dev.droidtop.shell.gamepad.pc.recentHomeAdditions
import dev.mytop.pythia.ui.backend.Card
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlin.time.Clock

/** What Home's strip shows for Pythia: games with an update or newly added, and the jobs that are running. */
internal class PythiaGamingFeed(connection: PythiaConnection, scope: CoroutineScope) : GamingHomeFeed {
    // Where each What's new card leads, rebuilt with the cards: an update or a single addition opens its game, a
    // day's additions and the "+N more" card open PC Games.
    private var newsTargets: Map<String, GamingHomeCardTarget> = emptyMap()

    override val news: StateFlow<List<GamingHomeStripCard>> = connection.state
        .map { state -> newsCards(((state as? PythiaState.Ready)?.games as? TypedAnswer.Ok)?.value?.games.orEmpty()) }
        .stateIn(scope, SharingStarted.Eagerly, emptyList())

    override val downloads: StateFlow<List<GamingHomeStripCard>> = flow {
        while (true) {
            val answer = connection.call { getJobs() }
            emit(
                answer.rows("jobs").filter { it["state"]?.text() == "running" }.mapIndexed { index, job ->
                    val fraction = job.pythiaJobFraction()
                    GamingHomeStripCard(
                        id = "job:${job["id"]?.text() ?: index}",
                        title = job.pythiaJobTitle(),
                        line = if (fraction >= 0f) "${(fraction * 100).toInt()}%" else "Working…",
                        progress = fraction.takeIf { it >= 0f },
                    )
                },
            )
            delay(3_000)
        }
    }.stateIn(scope, SharingStarted.Eagerly, emptyList())

    override fun target(tab: String, cardId: String): GamingHomeCardTarget? = when (tab) {
        "news" -> newsTargets[cardId] ?: GamingHomeCardTarget.Section(GamingSection.PC_GAMES)
        "downloads" -> GamingHomeCardTarget.Section(GamingSection.DOWNLOADS)
        else -> null
    }

    private fun newsCards(cards: List<Card>): List<GamingHomeStripCard> {
        val now = Clock.System.now().toEpochMilliseconds()
        val targets = mutableMapOf<String, GamingHomeCardTarget>()
        val updates = cards.filter { it.hasUpdate }.map { game ->
            val card = GamingHomeStripCard("update:${game.id}", game.title, "Update available")
            targets[card.id] = GamingHomeCardTarget.Game(game.id)
            (game.lastPlayed?.let { it.toLong() * 1000 } ?: game.addedAtMillis()) to card
        }
        val additions = recentHomeAdditions(
            cards, now, placeOf = { it.systems.firstOrNull(String::isNotBlank) }, addedAt = Card::addedAtMillis,
        ).map { group ->
            val single = group.entries.singleOrNull()
            val card = gamingHomeAdditionCard(
                group.place.orEmpty(), "PC Games", group.entries.size, group.newestAt, now, single?.title,
            )
            targets[card.id] = single?.let { GamingHomeCardTarget.Game(it.id) } ?: GamingHomeCardTarget.Section(GamingSection.PC_GAMES)
            group.newestAt to card
        }
        newsTargets = targets
        val ordered = orderHomeNews(updates + additions)
        return capHomeNews(ordered) { hidden -> gamingHomeMoreCard(hidden) }
    }
}

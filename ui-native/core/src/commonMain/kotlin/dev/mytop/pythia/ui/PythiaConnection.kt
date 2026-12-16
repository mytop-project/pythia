package dev.mytop.pythia.ui

import dev.droidtop.lib.ui.contract.Answer
import dev.mytop.pythia.ui.backend.GameStopped
import dev.mytop.pythia.ui.backend.GetGamesResult
import dev.mytop.pythia.ui.backend.PythiaBackend
import dev.mytop.pythia.ui.backend.RunningGame
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** What the front end knows of Pythia right now. */
sealed interface PythiaState {
    data object Connecting : PythiaState

    /** Connected: Pythia's `hello`, `get_system_info` once it has answered, and the typed `get_games` answer. */
    data class Ready(
        val hello: Answer,
        val systemInfo: Answer?,
        val games: TypedAnswer<GetGamesResult>? = null,
        val gamesRefreshError: Answer? = null,
        val refreshingGames: Boolean = false,
    ) : PythiaState

    /** Not connected; [reason] says why in words a screen can show. */
    data class Unavailable(val reason: String) : PythiaState
}

/** One line of the live event stream. */
data class LoggedEvent(
    val number: Long,
    val name: String,
    val args: String,
    val startedGame: RunningGame? = null,
    val stoppedGame: GameStopped? = null,
)

private fun eventPreview(value: JsonElement, depth: Int = 0): String = when (value) {
    is JsonPrimitive -> value.content.take(96).let { if (value.content.length > it.length) "$it…" else it }
    is JsonArray -> if (depth >= 2 || value.size > 4) "[${value.size} items]"
        else value.joinToString(prefix = "[", postfix = "]") { eventPreview(it, depth + 1) }
    is JsonObject -> if (depth >= 2) "{${value.size} fields}"
        else value.entries.take(4).joinToString(prefix = "{", postfix = if (value.size > 4) ", …}" else "}") {
            "${it.key.take(48)}=${eventPreview(it.value, depth + 1)}"
        }
}

/** An action bound to the connection which owns it; reconnecting never redirects cleanup to another backend. */
class PythiaSession internal constructor(private val backend: PythiaBackend, private val isCurrent: () -> Boolean) {
    suspend fun call(action: suspend PythiaBackend.() -> Answer): Answer {
        if (isCurrent()) {
            val answer = backend.action()
            if (isCurrent()) return answer
        }
        return Answer.Unavailable("The connection which owned this pairing offer has ended.")
    }
}

private fun eventPreview(value: JsonElement, depth: Int = 0): String = when (value) {
    is JsonPrimitive -> value.content.take(96).let { if (value.content.length > it.length) "$it…" else it }
    is JsonArray -> if (depth >= 2 || value.size > 4) "[${value.size} items]"
        else value.joinToString(prefix = "[", postfix = "]") { eventPreview(it, depth + 1) }
    is JsonObject -> if (depth >= 2) "{${value.size} fields}"
        else value.entries.take(4).joinToString(prefix = "{", postfix = if (value.size > 4) ", …}" else "}") {
            "${it.key.take(48)}=${eventPreview(it.value, depth + 1)}"
        }
}

/** An action bound to the connection which owns it; reconnecting never redirects cleanup to another backend. */
class PythiaSession internal constructor(private val backend: PythiaBackend, private val isCurrent: () -> Boolean) {
    suspend fun call(action: suspend PythiaBackend.() -> Answer): Answer {
        if (isCurrent()) {
            val answer = backend.action()
            if (isCurrent()) return answer
        }
        return Answer.Unavailable("The connection which owned this pairing offer has ended.")
    }
}

/**
 * Keeps a connection to the running Pythia: connects, asks `hello` and `get_system_info`, logs every event, and when
 * Pythia is not there (or goes away) says why and tries again every few seconds. Nothing is invented while it is down.
 */
class PythiaConnection(
    private val scope: CoroutineScope,
    private val where: Locations = hostLocations(),
    private val retryEveryMs: Long = 3_000,
) {
    private val _state = MutableStateFlow<PythiaState>(PythiaState.Connecting)
    val state: StateFlow<PythiaState> get() = _state

    private val _events = MutableStateFlow<List<LoggedEvent>>(emptyList())

    /** The newest events first, the last [MAX_EVENTS] of them. */
    val events: StateFlow<List<LoggedEvent>> get() = _events
    fun sawGameStart(gameId: String, afterEvent: Long, expectedVia: String?): Boolean =
        events.value.sawGameStart(gameId, afterEvent, expectedVia)

    fun launchStop(gameId: String, afterEvent: Long, expectedVia: String?): GameStopped? =
        events.value.launchStop(gameId, afterEvent, expectedVia)

    private val _libraryRevision = MutableStateFlow(0L)
    val libraryRevision: StateFlow<Long> get() = _libraryRevision
    private val _viewRevisions = MutableStateFlow<Map<String, Long>>(emptyMap())
    /** Latest revision per view event, retained independently of the diagnostics history. */
    val viewRevisions: StateFlow<Map<String, Long>> get() = _viewRevisions

    private val retry = Channel<Unit>(Channel.CONFLATED)
    private var counter = 0L
    private var backend: PythiaBackend? = null
    private val pairing = PairingLifecycle { backend?.let { current -> PythiaSession(current) { backend === current } } }
    private val refresh = Channel<Unit>(Channel.CONFLATED)
    private val snapshotLock = Mutex()

    /** Calls always use the current connection; a disconnected action has an honest answer. */
    suspend fun call(action: suspend PythiaBackend.() -> Answer): Answer {
        val current = backend ?: return Answer.Unavailable("Pythia is not connected. Try again when it reconnects.")
        val answer = current.action()
        return if (backend === current) answer else Answer.Unavailable("The Pythia connection changed before the result could be confirmed.")
    }

    /** Own an offer through startup, polling and withdrawal, serializing rapid page/mode changes. */
    suspend fun withPairingSession(compare: Boolean, body: suspend PythiaSession.(Answer) -> Unit): Boolean = pairing.run(
        start = { session -> session.call { if (compare) startPairOffer() else showPairingCode() } },
        stop = { session -> session.call { if (compare) stopPairOffer() else cancelPairing() }; Unit },
        body = { session, initial -> session.body(initial) },
    )

    suspend fun gameDetail(id: String) = read { getGameDetail(id) }

    suspend fun gameSystems() = read { getGameSystems() }

    suspend fun runningGames() = read { getRunningGames() }

    suspend fun playState(id: String) = read { getPlayState(id) }

    suspend fun launchChoices(id: String) = read { getLaunchChoices(id) }

    suspend fun launchGame(id: String, expectedAction: String, expectedVia: String?, expectedAppid: String?) =
        read { playGame(id, expectedAction, expectedVia, expectedAppid) }.validatedLaunch()

    suspend fun gamingThemeCatalog() = read { getGamingThemeCatalog() }

    suspend fun gamingThemePreview(id: String) = read { getGamingThemePreview(id) }

    suspend fun installCatalogTheme(id: String) = read { installGamingTheme(id, timeoutMs = 150_000) }

    private suspend fun <T> read(action: suspend PythiaBackend.() -> TypedAnswer<T>): TypedAnswer<T> {
        val current = backend ?: return TypedAnswer.Other(Answer.Unavailable("Pythia is not connected."))
        val answer = current.action()
        return if (backend === current) answer else TypedAnswer.Other(
            Answer.Unavailable("The Pythia connection changed before the result could be confirmed."),
        )
    }

    fun refreshGames() { refresh.trySend(Unit) }

    suspend fun reloadGames() {
        backend?.let { updateGames(it, reloadFromDisk = true) }
    }

    private suspend fun updateGames(current: PythiaBackend, reloadFromDisk: Boolean = false) = snapshotLock.withLock {
        if (backend !== current) return@withLock
        _state.update { s -> if (s is PythiaState.Ready) s.copy(refreshingGames = true) else s }
        try {
            val previousGames = (_state.value as? PythiaState.Ready)?.games
            val version = (previousGames as? TypedAnswer.Ok)?.value?.version.orEmpty()
            val answer = if (reloadFromDisk) current.reloadGames() else current.getGames(version)
            // An old connection must never replace a new connection's library.
            if (backend === current) _state.update { s ->
                when {
                    s !is PythiaState.Ready -> s
                    answer is TypedAnswer.Ok && answer.value.unchanged && s.games is TypedAnswer.Ok ->
                        s.copy(gamesRefreshError = null)
                    answer is TypedAnswer.Other && s.games is TypedAnswer.Ok -> s.copy(gamesRefreshError = answer.answer)
                    else -> s.copy(games = answer, gamesRefreshError = null)
                }
            }
        } finally {
            if (backend === current) _state.update { s ->
                if (s is PythiaState.Ready) s.copy(refreshingGames = false) else s
            }
        }
    }

    fun start(): Job = scope.launch { run() }

    /** Tries again now rather than at the next interval. */
    fun retryNow() {
        retry.trySend(Unit)
    }

    private suspend fun run() {
        _state.value = PythiaState.Connecting
        while (true) {
            val ended = CompletableDeferred<String>()
            when (val opened = BackendChannel.open(scope, where) { ended.complete(it) }) {
                is Opened.Down -> _state.value = PythiaState.Unavailable(opened.reason)
                is Opened.Up -> {
                    // Events describe one backend session. Keep the sequence monotonic for UI consumers.
                    _events.value = emptyList()
                    val current = PythiaBackend(opened.channel)
                    backend = current
                    val collecting = scope.launch(start = CoroutineStart.UNDISPATCHED) {
                        current.events.collect { e ->
                            val startedGame = if (e.name == "gameStarted") e.args.typedEvent(RunningGame.serializer()) else null
                            val stoppedGame = if (e.name == "gameStopped") e.args.typedEvent(GameStopped.serializer()) else null
                            val event = LoggedEvent(++counter, e.name, eventPreview(e.args), startedGame, stoppedGame)
                            _events.update { listOf(event) + it.take(MAX_EVENTS - 1) }
                            when (e.name) {
                                "collectionsChanged", "libraryFoldersChanged", "jobsChanged", "intakeChanged",
                                "platformEnableComplete", "modesChanged", "handheldsChanged", "lookChanged",
                                "accountSyncComplete", "frontendActivationRequested", "uiLog" ->
                                    _viewRevisions.update { it + (e.name to event.number) }
                            }
                            if (e.name in setOf("gamesChanged", "gameStarted", "gameStopped")) {
                                _libraryRevision.value = event.number
                                refresh.trySend(Unit)
                            }
                        }
                    }
                    var refreshing: Job? = null
                    var readingInfo: Job? = null
                    try {
                        _state.value = PythiaState.Ready(opened.hello, null)
                        refreshing = scope.launch {
                            updateGames(current)
                            for (ignored in refresh) updateGames(current)
                        }
                        readingInfo = scope.launch {
                            val info = current.getSystemInfo()
                            if (backend === current) _state.update { state ->
                                if (state is PythiaState.Ready) state.copy(systemInfo = info) else state
                            }
                        }
                        val reason = ended.await()
                        backend = null
                        _state.value = PythiaState.Unavailable(reason)
                    } finally {
                        backend = null
                        opened.channel.close()
                        collecting.cancel()
                        refreshing?.cancel()
                        readingInfo?.cancel()
                        refreshing?.cancelAndJoin()
                        readingInfo?.cancelAndJoin()
                        collecting.cancelAndJoin()
                    }
                }
            }
            // Keep the error and retry button visible during background attempts.
            if (withTimeoutOrNull(retryEveryMs) { retry.receive() } != null) {
                _state.value = PythiaState.Connecting
            }
        }
    }

    companion object {
        const val MAX_EVENTS = 500
    }
}

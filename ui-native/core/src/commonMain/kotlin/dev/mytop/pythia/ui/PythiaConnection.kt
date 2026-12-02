package dev.mytop.pythia.ui

import dev.droidtop.lib.ui.contract.Answer
import dev.mytop.pythia.ui.backend.GetGamesResult
import dev.mytop.pythia.ui.backend.PythiaBackend
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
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
import kotlinx.serialization.json.booleanOrNull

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
        val generation: Long = 0,
    ) : PythiaState

    /** Not connected; [reason] says why in words a screen can show. */
    data class Unavailable(val reason: String) : PythiaState
}

/** One line of the live event stream. */
data class LoggedEvent(val number: Long, val name: String, val args: String)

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
    private val _libraryRevision = MutableStateFlow(0L)
    val libraryRevision: StateFlow<Long> get() = _libraryRevision
    private val _viewRevisions = MutableStateFlow<Map<String, Long>>(emptyMap())
    /** Latest revision per view event, retained independently of the diagnostics history. */
    val viewRevisions: StateFlow<Map<String, Long>> get() = _viewRevisions

    private val retry = Channel<Unit>(Channel.CONFLATED)
    private var counter = 0L
    private var generation = 0L
    private class ActiveBackend(val backend: PythiaBackend, val generation: Long) {
        val refresh = Channel<Unit>(Channel.CONFLATED)
    }

    private val active = MutableStateFlow<ActiveBackend?>(null)
    private val backend: PythiaBackend? get() = active.value?.backend
    private val pairing = PairingLifecycle {
        active.value?.let { current ->
            current.generation to PythiaSession(current.backend) { active.value === current }
        }
    }
    private val snapshotLock = Mutex()

    /** Calls always use the current connection; a disconnected action has an honest answer. */
    suspend fun call(action: suspend PythiaBackend.() -> Answer): Answer {
        val current = backend ?: return Answer.Unavailable("Pythia is not connected. Try again when it reconnects.")
        return callOn(current, action)
    }

    /** Dispatch an action only to the connection that supplied its UI state. */
    suspend fun callForGeneration(expected: Long?, action: suspend PythiaBackend.() -> Answer): Answer {
        val current = active.value
        if (current == null || current.generation != expected) {
            return Answer.Unavailable("The Pythia connection changed. Refresh and try again.")
        }
        return callOn(current.backend, action)
    }

    private suspend fun callOn(current: PythiaBackend, action: suspend PythiaBackend.() -> Answer): Answer {
        if (backend !== current) return Answer.Unavailable("The Pythia connection changed. Refresh and try again.")
        val answer = current.action()
        return if (backend === current) answer else Answer.Unavailable("The Pythia connection changed before the result could be confirmed.")
    }

    /** Own an offer through startup, polling and withdrawal, serializing rapid page/mode changes. */
    suspend fun withPairingSession(
        generation: Long,
        compare: Boolean,
        body: suspend PythiaSession.(Answer) -> Unit,
    ): Boolean = pairing.run(
        eligible = { (capturedGeneration, _) -> capturedGeneration == generation },
        start = { (_, session) -> session.call { if (compare) startPairOffer() else showPairingCode() } },
        stop = { (_, session) -> session.call { if (compare) stopPairOffer() else cancelPairing() }; Unit },
        body = { (_, session), initial -> session.body(initial) },
    )

    suspend fun gameDetail(id: String, generation: Long? = null) = read(generation) { getGameDetail(id) }

    suspend fun gameSystems(generation: Long? = null) = read(generation) { getGameSystems() }

    suspend fun runningGames(generation: Long? = null) = read(generation) { getRunningGames() }

    private suspend fun <T> read(
        generation: Long? = null,
        action: suspend PythiaBackend.() -> TypedAnswer<T>,
    ): TypedAnswer<T> {
        val session = active.value ?: return TypedAnswer.Other(Answer.Unavailable("Pythia is not connected."))
        if (generation != null && session.generation != generation) {
            return TypedAnswer.Other(Answer.Unavailable("The Pythia connection changed. Refresh and try again."))
        }
        val current = session.backend
        val answer = current.action()
        return if (active.value === session) answer else TypedAnswer.Other(
            Answer.Unavailable("The Pythia connection changed before the result could be confirmed."),
        )
    }

    fun refreshGames(expected: Long?) {
        val session = active.value ?: return
        if (session.generation == expected) session.refresh.trySend(Unit)
    }

    private suspend fun updateGames(current: PythiaBackend) = snapshotLock.withLock {
        if (backend !== current) return@withLock
        _state.update { s -> if (s is PythiaState.Ready) s.copy(refreshingGames = true) else s }
        try {
            val answer = current.getGames()
            // An old connection must never replace a new connection's library.
            if (backend === current) _state.update { s ->
                when {
                    s !is PythiaState.Ready -> s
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

    private val connectionLoop = Mutex()

    fun start(): Job = scope.launch {
        if (!connectionLoop.tryLock()) return@launch
        try {
            run()
        } finally {
            connectionLoop.unlock()
        }
    }

    /** Tries again now rather than at the next interval. */
    fun retryNow() {
        if (_state.value is PythiaState.Unavailable) retry.trySend(Unit)
    }

    private suspend fun run(): Unit = coroutineScope {
        _state.value = PythiaState.Connecting
        while (true) {
            val ended = CompletableDeferred<String>()
            when (val opened = BackendChannel.open(this, where) { ended.complete(it) }) {
                is Opened.Down -> _state.value = PythiaState.Unavailable(opened.reason)
                is Opened.Up -> {
                    // Events describe one backend session. Keep the sequence monotonic for UI consumers.
                    _events.value = emptyList()
                    val current = PythiaBackend(opened.channel)
                    val session = ActiveBackend(current, ++generation)
                    active.value = session
                    val collecting = launch(start = CoroutineStart.UNDISPATCHED) {
                        current.events.collect { e ->
                            val event = LoggedEvent(++counter, e.name, eventPreview(e.args))
                            _events.update { listOf(event) + it.take(MAX_EVENTS - 1) }
                            when (e.name) {
                                "collectionsChanged", "libraryFoldersChanged", "jobsChanged", "intakeChanged",
                                "platformEnableComplete", "modesChanged", "handheldsChanged", "lookChanged",
                                "accountSyncComplete", "uiLog" ->
                                    _viewRevisions.update { it + (e.name to event.number) }
                                "showWindowRequested" -> _viewRevisions.update { previous ->
                                    val raised = previous + (e.name to event.number)
                                    if ((e.args.firstOrNull() as? JsonPrimitive)?.booleanOrNull == true) {
                                        raised + ("showDiagnosticsRequested" to event.number)
                                    } else raised
                                }
                            }
                            if (e.name in setOf("gamesChanged", "gameStarted", "gameStopped")) {
                                _libraryRevision.value = event.number
                                session.refresh.trySend(Unit)
                            }
                        }
                    }
                    var refreshing: Job? = null
                    var readingInfo: Job? = null
                    try {
                        _state.value = PythiaState.Ready(opened.hello, null, generation = session.generation)
                        // A retry clicked during an automatic attempt has already succeeded.
                        retry.tryReceive()
                        refreshing = launch {
                            updateGames(current)
                            for (ignored in session.refresh) updateGames(current)
                        }
                        readingInfo = launch {
                            val info = current.getSystemInfo()
                            if (backend === current) _state.update { state ->
                                if (state is PythiaState.Ready) state.copy(systemInfo = info) else state
                            }
                        }
                        val reason = ended.await()
                        active.value = null
                        _state.value = PythiaState.Unavailable(reason)
                    } finally {
                        if (backend === current) {
                            active.value = null
                            _state.value = PythiaState.Unavailable("The Pythia connection stopped.")
                        }
                        session.refresh.close()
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

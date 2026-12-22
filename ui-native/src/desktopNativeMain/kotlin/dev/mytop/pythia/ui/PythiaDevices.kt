package dev.mytop.pythia.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import dev.droidtop.lib.ui.contract.Answer
import dev.droidtop.shell.gamepad.*
import dev.mytop.pythia.ui.backend.PythiaBackend
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.serialization.json.*

@Composable
internal fun PythiaDevices(connection: PythiaConnection, back: () -> Unit) {
    val scope = rememberCoroutineScope()
    val exit by rememberUpdatedState(back)
    val host = remember(connection) { DesktopDevices(scope, connection) { exit() } }
    LaunchedEffect(host) { host.dispatch(host.state, DevicesAction.Refresh) }
    DevicesScreen(host.state, host)
}

private class Offline : Exception()

private fun Answer.checked(): JsonObject = when (this) {
    is Answer.Ok -> fields
    is Answer.Error -> if (code == "closed") throw Offline() else error(message)
    is Answer.Unavailable -> error(message)
    else -> error("The operation did not finish.")
}

private fun JsonObject.field(key: String) = get(key)?.jsonPrimitive?.contentOrNull
    ?.takeIf { it.isNotBlank() } ?: error("Missing device field: $key")

private fun JsonObject.peer() = DevicePeer(
    field("id"), field("name"),
    when (get("kind")?.jsonPrimitive?.contentOrNull) {
        "computer" -> DeviceKind.Computer
        null, "handheld" -> DeviceKind.Handheld
        else -> error("Unknown device type")
    },
)

internal fun pairedRows(fields: JsonObject): Map<DevicePeer, String> {
    val rows = fields.getValue("devices").jsonArray.map { it.jsonObject }
    val trusted = rows.filter { it.getValue("trusted").jsonPrimitive.boolean }
    require(trusted.map { it.field("id") }.distinct().size == trusted.size)
    return trusted.associate { it.peer() to it.field("fingerprint") }
}

private class DesktopDevices(
    val scope: CoroutineScope,
    val connection: PythiaConnection,
    val back: () -> Unit,
) : DevicesHost {
    var state by mutableStateOf<DevicesState>(DevicesState.Loading)
    private var pins = emptyMap<DevicePeer, String>()
    private var serial = 0L
    private var work: Job? = null
    private var input = Channel<Pair<DevicesAction, PairStep>>(1)

    private fun runAction(initial: DevicesState = DevicesState.Loading, block: suspend () -> Unit) {
        val prior = work
        state = initial
        work = scope.launch {
            prior?.join()
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Offline) {
                state = DevicesState.Disconnected
            } catch (e: Exception) {
                val message = e.message ?: "Device operation failed"
                state = when (val current = state) {
                    is DevicesState.Details -> current.copy(forget = ForgetState.Failed(message))
                    is DevicesState.Pairing -> {
                        input.cancel()
                        DevicesState.Ended(PairEnd.Failed, message)
                    }
                    else -> DevicesState.ReadFailed(message)
                }
            }
        }
    }

    private suspend fun refresh() {
        pins = pairedRows(connection.call { getHandhelds() }.checked())
        state = DevicesState.Paired(pins.keys.toList())
    }

    override fun disposeSession(sessionId: String) {
        if ((state as? DevicesState.Pairing)?.sessionId == sessionId) {
            work?.cancel()
            input.cancel()
            state = DevicesState.Ended(PairEnd.Cancelled)
        }
    }

    override fun dispatch(source: DevicesState, action: DevicesAction) {
        if (source !== state) return
        if (source is DevicesState.Pairing) {
            val step = source.step
            when {
                action == DevicesAction.Cancel -> disposeSession(source.sessionId)
                step is PairStep.Choose && action is DevicesAction.AddressChanged ->
                    state = source.copy(step = PairStep.Choose(step.nearby, action.value, step.code))
                step is PairStep.Choose && action is DevicesAction.CodeChanged ->
                    state = source.copy(step = PairStep.Choose(step.nearby, step.address, action.value))
                step is PairStep.Choose && (action is DevicesAction.Select || action == DevicesAction.Invite || action == DevicesAction.Join) ||
                    step is PairStep.Compare && (action == DevicesAction.Accept || action == DevicesAction.Reject) -> {
                    if (input.trySend(action to step).isSuccess) {
                        state = source.copy(step = PairStep.Progress("Waiting for device…"))
                    }
                }
            }
            return
        }
        when (action) {
            DevicesAction.Refresh -> runAction { refresh() }
            DevicesAction.Back -> when {
                source is DevicesState.Details && source.forget == ForgetState.Confirm ->
                    state = source.copy(forget = ForgetState.Idle)
                source is DevicesState.Paired || source is DevicesState.ReadFailed ||
                    source is DevicesState.Disconnected || source == DevicesState.Loading -> back()
                else -> runAction { refresh() }
            }
            is DevicesAction.Open -> if (source is DevicesState.Paired) {
                val peer = source.peers.single { it.id == action.id }
                state = DevicesState.Details(peer, pins.getValue(peer))
            }
            DevicesAction.AskForget -> if (source is DevicesState.Details)
                state = source.copy(forget = ForgetState.Confirm)
            is DevicesAction.Forget -> if (source is DevicesState.Details &&
                source.forget == ForgetState.Confirm && action.id == source.peer.id) {
                runAction(source.copy(forget = ForgetState.Busy)) {
                    connection.call { forgetHandheld(action.id) }.checked()
                    state = DevicesState.Loading
                    refresh()
                }
            }
            DevicesAction.Pair, DevicesAction.Retry, DevicesAction.Acknowledge -> runAction {
                if (action == DevicesAction.Acknowledge && source is DevicesState.Network)
                    connection.call { markPairingNetworkExplained() }.checked()
                val answer = connection.call { pairingNetworkExplained() }
                when (pairingNetworkDecision(answer)) {
                    PairingNetworkDecision.Ready -> start()
                    PairingNetworkDecision.Explain -> state = DevicesState.Network(PAIRING_NETWORK_EXPLANATION)
                    is PairingNetworkDecision.Blocked -> {
                        answer.checked()
                        error("Cannot verify network acknowledgement.")
                    }
                }
            }
            else -> Unit
        }
    }

    private suspend fun start() {
        val id = (++serial).toString()
        input = Channel(1)
        state = DevicesState.Pairing(id, PairStep.Progress("Looking for devices…"))
        val result = withTimeoutOrNull(300_000L) {
            var outcome: DevicesState? = null
            val connected = connection.withPairingSession(compare = true) { initial ->
                outcome = exchange(this, id, initial.checked())
            }
            if (!connected) throw Offline()
            checkNotNull(outcome)
        } ?: DevicesState.Ended(PairEnd.Expired)
        currentCoroutineContext().ensureActive()
        input.cancel()
        if (result is DevicesState.Success) {
            state = DevicesState.Loading
            refresh()
        } else state = result
    }

    private suspend fun exchange(session: PythiaSession, id: String, offer: JsonObject): DevicesState {
        suspend fun request(call: suspend PythiaBackend.() -> Answer) = session.call(call).checked()
        fun display(step: PairStep) { state = DevicesState.Pairing(id, step) }
        val found = request { findComputers() }.getValue("computers").jsonArray.map { it.jsonObject }
        val nearby = found.map { DevicePeer(it.field("id"), it.field("name"), DeviceKind.Computer) }
        display(PairStep.Choose(nearby))
        var selected: JsonObject? = null
        var comparison: JsonObject? = null
        while (comparison == null) {
            val event = withTimeoutOrNull(400L) { input.receive() }
            when (val action = event?.first) {
                DevicesAction.Invite -> {
                    val agent = request { getAgentStatus() }
                    val addresses = agent.getValue("places").jsonArray.map {
                        it.jsonObject.field("address").substringBeforeLast(':') + ":" + offer.field("port")
                    }
                    check(addresses.isNotEmpty()) { "No local network address available." }
                    val identity = agent.getValue("identity").jsonObject.field("id")
                    display(PairStep.Progress(
                        "Choose this computer on the other screen, or enter one address and this public ID " +
                            "in the code field. The ID is persistent.\n" + addresses.joinToString("\n") + "\n$identity",
                    ))
                }
                is DevicesAction.Select -> selected = found.single { it.field("id") == action.id }
                DevicesAction.Join -> selected = manualOffer(checkNotNull(event).second as PairStep.Choose)
                else -> Unit
            }
            if (selected != null) {
                val target = selected
                comparison = request { pickComputer(target) }
            } else {
                val status = request { pairCompareStatus() }
                when (status.field("state")) {
                    "offering" -> Unit
                    "comparing" -> comparison = status
                    else -> return DevicesState.Ended(PairEnd.Failed, "The invitation closed.")
                }
            }
        }
        // A pick may have arrived while an incoming comparison was being polled.
        // Never treat that queued action as the answer to this new screen.
        input = Channel(1)
        val name = comparison["name"]?.jsonPrimitive?.contentOrNull.orEmpty().ifBlank { "Incoming device" }
        val peer = DevicePeer(selected?.field("id") ?: id, name, DeviceKind.Computer)
        display(PairStep.Compare(peer, comparison.field("code")))
        val decision = withTimeoutOrNull(120_000L) { input.receive().first }
            ?: return DevicesState.Ended(PairEnd.Expired)
        if (decision != DevicesAction.Accept) {
            // The agent reports a negative decision as an error after closing the exchange.
            session.call { confirmPairing(false) }
            return DevicesState.Ended(PairEnd.Rejected)
        }
        request { confirmPairing(true, timeoutMs = 125_000L) }.field("paired")
        return DevicesState.Success(peer)
    }
}

internal fun manualOffer(step: PairStep.Choose): JsonObject {
    val peerId = step.code.trim().lowercase()
    require(Regex("[0-9a-f]{64}").matches(peerId)) {
        "Comparison requires the inviting computer’s full public device ID."
    }
    return buildJsonObject {
        put("id", peerId)
        put("address", step.address.trim())
        put("name", step.address.trim())
        put("program", "pythia")
    }
}

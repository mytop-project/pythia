package dev.mytop.pythia.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.withFrameNanos
import cnames.structs.SDL_Gamepad
import dev.droidtop.shell.gamepad.input.GamepadAction
import dev.droidtop.shell.gamepad.input.KeySettle
import dev.droidtop.shell.gamepad.input.PadModality
import kotlinx.cinterop.COpaquePointer
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.IntVar
import kotlinx.cinterop.StableRef
import kotlinx.cinterop.asStableRef
import kotlinx.cinterop.alloc
import kotlinx.cinterop.get
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.pointed
import kotlinx.cinterop.staticCFunction
import kotlinx.cinterop.toKString
import kotlinx.cinterop.value
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import sdl3.*
import kotlin.concurrent.atomics.AtomicInt
import kotlin.concurrent.atomics.ExperimentalAtomicApi

// Synthetic gamepad events share the SDL keyboard queue with hardware events.
private const val CONTROLLER_KEYBOARD_ID = UInt.MAX_VALUE
private const val NO_INPUT = 0
private const val KEYBOARD_INPUT = 1
private const val CONTROLLER_INPUT = 2

@OptIn(ExperimentalForeignApi::class, ExperimentalAtomicApi::class)
private val watchInput = staticCFunction { context: COpaquePointer?, event: CPointer<SDL_Event>? ->
    if (context != null && event != null && event.pointed.type == SDL_EVENT_KEY_DOWN) {
        val key = event.pointed.key
        // Held buttons and keys should not steal the hints from a newer press.
        if (key.windowID != 0u && !key.repeat) {
            val source = if (key.which == CONTROLLER_KEYBOARD_ID) CONTROLLER_INPUT else KEYBOARD_INPUT
            context.asStableRef<AtomicInt>().get().store(source)
        }
    }
    true
}

/** Delivers controller presses through the SDL window that already owns Compose keyboard input. */
@OptIn(ExperimentalForeignApi::class, ExperimentalAtomicApi::class)
@Composable
internal actual fun PythiaController(onLabelsChanged: (Map<GamepadAction, String>?) -> Unit) {
    LaunchedEffect(Unit) {
        if (!SDL_InitSubSystem(SDL_INIT_GAMEPAD)) return@LaunchedEffect
        val pads = mutableMapOf<UInt, OpenPad>()
        val bindings = mapOf(
            SDL_GAMEPAD_BUTTON_SOUTH to SDL_SCANCODE_RETURN,
            SDL_GAMEPAD_BUTTON_EAST to SDL_SCANCODE_ESCAPE,
            SDL_GAMEPAD_BUTTON_WEST to SDL_SCANCODE_F3,
            SDL_GAMEPAD_BUTTON_NORTH to SDL_SCANCODE_F4,
            SDL_GAMEPAD_BUTTON_START to SDL_SCANCODE_F1,
            SDL_GAMEPAD_BUTTON_BACK to SDL_SCANCODE_F6,
            SDL_GAMEPAD_BUTTON_LEFT_SHOULDER to SDL_SCANCODE_PAGEUP,
            SDL_GAMEPAD_BUTTON_RIGHT_SHOULDER to SDL_SCANCODE_PAGEDOWN,
        )
        // Settings > Controls' "Confirm with the right button": the bottom and right face buttons trade keys.
        val eastConfirms = bindings + mapOf(
            SDL_GAMEPAD_BUTTON_SOUTH to SDL_SCANCODE_ESCAPE,
            SDL_GAMEPAD_BUTTON_EAST to SDL_SCANCODE_RETURN,
        )
        val layerShortcuts = bindings.values.toSet() + triggerBindings.values
        val settle = KeySettle<ControllerKeyEdge>(
            deliver = deliver@{ edge ->
                val focused = SDL_GetKeyboardFocus()?.let { SDL_GetWindowID(it) }
                if (focused != edge.window || (edge.down && edge.sources.none { it.canDeliver() })) {
                    return@deliver false
                }
                val sent = pushControllerKeyEdge(edge.window, edge.scancode, edge.down, edge.repeat)
                if (sent && edge.tap) pushControllerKeyEdge(edge.window, edge.scancode, down = false)
                sent
            },
            // SDL only confirms dispatch, so give any fresh shortcut that can change the page a frame to settle.
            opens = { it.down && !it.repeat && it.scancode in layerShortcuts },
            nextFrame = { resume -> launch { withFrameNanos {}; resume() } },
        )
        fun tap(window: UInt, scancode: UInt, pad: OpenPad) {
            settle.dispatch(ControllerKeyEdge(window, scancode, down = true, tap = true, sources = listOf(pad.input)))
        }
        var discoveryTick = 0
        var previousWindow = 0u
        var activePad: OpenPad? = null
        var labelPad: OpenPad? = null
        var currentLabels: Map<GamepadAction, String>? = null
        val directionKeys = mutableMapOf<UInt, Long>()
        val inputSource = AtomicInt(NO_INPUT)
        val watchContext = StableRef.create(inputSource)
        val watching = SDL_AddEventWatch(watchInput, watchContext.asCPointer())
        var previousSource = NO_INPUT
        var labelPrefs: PythiaControllerPrefs? = null
        try {
            while (isActive) {
                val prefs = PythiaControllers.prefs.value
                val faceBindings = if (prefs.confirmEast) eastConfirms else bindings
                val discover = discoveryTick == 0
                if (discover) {
                    updatePads(pads)
                    if (pads.values.none { it === activePad }) activePad = pads.values.firstOrNull()
                    val found = pads.values.map { it.info() }
                    if (found != PythiaControllers.pads.value) PythiaControllers.pads.value = found
                }
                discoveryTick = (discoveryTick + 1) % 30
                val window = SDL_GetKeyboardFocus()?.let { SDL_GetWindowID(it) } ?: 0u
                val sameWindow = window != 0u && window == previousWindow
                if (!sameWindow && previousWindow != 0u) {
                    settle.clear()
                    directionKeys.keys.forEach { pushControllerKeyEdge(previousWindow, it, down = false) }
                    directionKeys.clear()
                }
                val now = SDL_GetTicks().toLong()
                for (pad in pads.values) {
                    if (!pad.input.canDeliver()) continue
                    val acceptsInput = pad.input.acceptsInput(sameWindow)
                    if (sampleDirections(pad, window, acceptsInput, prefs.stickPress)) activePad = pad
                    for ((button, scancode) in faceBindings) {
                        val down = SDL_GetGamepadButton(pad.handle, button)
                        val hold = pad.menuHolds[button]
                        if (hold != null) {
                            val edge = hold.sample(down, acceptsInput, now)
                            if (edge != null) {
                                activePad = pad
                                val key = if (edge == MenuButtonHold.Edge.HOLD) {
                                    if (button == SDL_GAMEPAD_BUTTON_START) SDL_SCANCODE_F5 else SDL_SCANCODE_F2
                                } else scancode
                                tap(window, key, pad)
                            }
                            continue
                        }
                        if (down) {
                            if (pad.held.add(button) && acceptsInput) {
                                activePad = pad
                                tap(window, scancode, pad)
                            }
                        } else {
                            pad.held.remove(button)
                        }
                    }
                    for ((axis, scancode) in triggerBindings) {
                        val threshold = if (axis in pad.triggers) 12_000 else 18_000
                        if (SDL_GetGamepadAxis(pad.handle, axis).toInt() >= threshold) {
                            if (pad.triggers.add(axis) && acceptsInput) {
                                activePad = pad
                                tap(window, scancode, pad)
                            }
                        } else {
                            pad.triggers.remove(axis)
                        }
                    }
                    pad.input.finishSample()
                }
                if (window != 0u) {
                    val sources = directionBindings.associate { (button, scancode) ->
                        scancode to pads.values.mapNotNull { pad ->
                            pad.input.takeIf { pad.directions[button] == window && it.canDeliver() }
                        }
                    }.filterValues { it.isNotEmpty() }
                    routeDirections(window, sources, directionKeys, now, settle::dispatch)
                }
                if (discover || activePad !== labelPad || prefs !== labelPrefs) {
                    labelPad = activePad
                    labelPrefs = prefs
                    val labels = activePad?.faceLabels(prefs)
                    if (labels != currentLabels) {
                        currentLabels = labels
                        onLabelsChanged(labels)
                    }
                }
                val source = inputSource.load()
                if (source != previousSource) {
                    when (source) {
                        KEYBOARD_INPUT -> PadModality.keyboardDriving()
                        CONTROLLER_INPUT -> PadModality.controllerDriving()
                    }
                    previousSource = source
                }
                previousWindow = window
                delay(16)
            }
        } finally {
            settle.clear()
            if (watching) SDL_RemoveEventWatch(watchInput, watchContext.asCPointer())
            watchContext.dispose()
            if (previousWindow != 0u) {
                directionKeys.keys.forEach { pushControllerKeyEdge(previousWindow, it, down = false) }
            }
            pads.values.forEach { it.close() }
            SDL_QuitSubSystem(SDL_INIT_GAMEPAD)
        }
    }
}

@OptIn(ExperimentalForeignApi::class)
private class OpenPad(val handle: CPointer<SDL_Gamepad>) {
    val input = ControllerInputSession { SDL_GamepadConnected(handle) }
    val held = mutableSetOf<Int>()
    val triggers = mutableSetOf<Int>()
    val directions = mutableMapOf<Int, UInt>()
    val menuHolds = buildMap {
        if (!SDL_GamepadHasAxis(handle, SDL_GAMEPAD_AXIS_LEFT_TRIGGER)) {
            put(SDL_GAMEPAD_BUTTON_START, MenuButtonHold())
        }
        if (!SDL_GamepadHasAxis(handle, SDL_GAMEPAD_AXIS_RIGHT_TRIGGER)) {
            put(SDL_GAMEPAD_BUTTON_BACK, MenuButtonHold())
        }
    }

    fun close() {
        input.detach()
        SDL_CloseGamepad(handle)
    }
}

@OptIn(ExperimentalForeignApi::class)
private fun OpenPad.name(): String = SDL_GetGamepadName(handle)?.toKString()?.takeIf(String::isNotBlank) ?: "Controller"

/** The glyphs printed on this pad, as SDL reports them (Xbox's where it reports none it knows). */
@OptIn(ExperimentalForeignApi::class)
private fun OpenPad.reportedLabels(): PadLabels = when (SDL_GetGamepadButtonLabel(handle, SDL_GAMEPAD_BUTTON_SOUTH)) {
    SDL_GamepadButtonLabel.SDL_GAMEPAD_BUTTON_LABEL_CROSS -> PadLabels.PLAYSTATION
    SDL_GamepadButtonLabel.SDL_GAMEPAD_BUTTON_LABEL_B -> PadLabels.NINTENDO
    else -> PadLabels.XBOX
}

/** What Settings > Controls lists for this pad. */
@OptIn(ExperimentalForeignApi::class)
private fun OpenPad.info(): PythiaPad = memScoped {
    val percent = alloc<IntVar>()
    percent.value = -1
    SDL_GetGamepadPowerInfo(handle, percent.ptr)
    PythiaPad(name(), percent.value.takeIf { it in 0..100 }, reportedLabels())
}

@OptIn(ExperimentalForeignApi::class)
private fun OpenPad.faceLabels(prefs: PythiaControllerPrefs): Map<GamepadAction, String> {
    fun label(button: Int, fallback: String): String = when (SDL_GetGamepadButtonLabel(handle, button)) {
        SDL_GamepadButtonLabel.SDL_GAMEPAD_BUTTON_LABEL_A -> "A"
        SDL_GamepadButtonLabel.SDL_GAMEPAD_BUTTON_LABEL_B -> "B"
        SDL_GamepadButtonLabel.SDL_GAMEPAD_BUTTON_LABEL_X -> "X"
        SDL_GamepadButtonLabel.SDL_GAMEPAD_BUTTON_LABEL_Y -> "Y"
        SDL_GamepadButtonLabel.SDL_GAMEPAD_BUTTON_LABEL_CROSS -> "✕"
        SDL_GamepadButtonLabel.SDL_GAMEPAD_BUTTON_LABEL_CIRCLE -> "○"
        SDL_GamepadButtonLabel.SDL_GAMEPAD_BUTTON_LABEL_SQUARE -> "□"
        SDL_GamepadButtonLabel.SDL_GAMEPAD_BUTTON_LABEL_TRIANGLE -> "△"
        else -> fallback
    }
    // Labels chosen in Settings > Controls replace what SDL reports; only the glyphs change, not the keys.
    val chosen = prefs.labels[name()]
    val south = chosen?.south ?: label(SDL_GAMEPAD_BUTTON_SOUTH, "A")
    val east = chosen?.east ?: label(SDL_GAMEPAD_BUTTON_EAST, "B")
    return mapOf(
        GamepadAction.A to (if (prefs.confirmEast) east else south),
        GamepadAction.B to (if (prefs.confirmEast) south else east),
        GamepadAction.X to (chosen?.west ?: label(SDL_GAMEPAD_BUTTON_WEST, "X")),
        GamepadAction.Y to (chosen?.north ?: label(SDL_GAMEPAD_BUTTON_NORTH, "Y")),
        GamepadAction.SELECT to "Select",
        GamepadAction.L2 to if (SDL_GAMEPAD_BUTTON_START in menuHolds) "Hold Start" else "L2",
        GamepadAction.R2 to if (SDL_GAMEPAD_BUTTON_BACK in menuHolds) "Hold Select" else "R2",
    )
}

private data class DirectionBinding(val button: Int, val scancode: UInt, val opposite: Int, val axis: Int, val sign: Int)

@OptIn(ExperimentalForeignApi::class)
private val directionBindings = listOf(
    DirectionBinding(SDL_GAMEPAD_BUTTON_DPAD_UP, SDL_SCANCODE_UP, SDL_GAMEPAD_BUTTON_DPAD_DOWN, SDL_GAMEPAD_AXIS_LEFTY, -1),
    DirectionBinding(SDL_GAMEPAD_BUTTON_DPAD_DOWN, SDL_SCANCODE_DOWN, SDL_GAMEPAD_BUTTON_DPAD_UP, SDL_GAMEPAD_AXIS_LEFTY, 1),
    DirectionBinding(SDL_GAMEPAD_BUTTON_DPAD_LEFT, SDL_SCANCODE_LEFT, SDL_GAMEPAD_BUTTON_DPAD_RIGHT, SDL_GAMEPAD_AXIS_LEFTX, -1),
    DirectionBinding(SDL_GAMEPAD_BUTTON_DPAD_RIGHT, SDL_SCANCODE_RIGHT, SDL_GAMEPAD_BUTTON_DPAD_LEFT, SDL_GAMEPAD_AXIS_LEFTX, 1),
)

@OptIn(ExperimentalForeignApi::class)
private fun sampleDirections(pad: OpenPad, window: UInt, acceptsInput: Boolean, stickPress: Int): Boolean {
    var beganDirection = false
    for ((button, _, opposite, axis, sign) in directionBindings) {
        val owner = pad.directions[button]
        val down = controllerDirectionDown(
            dpad = SDL_GetGamepadButton(pad.handle, button),
            oppositeDpad = SDL_GetGamepadButton(pad.handle, opposite),
            signedStick = sign * SDL_GetGamepadAxis(pad.handle, axis).toInt(),
            held = owner != null,
            press = stickPress,
        )
        when {
            !down -> pad.directions.remove(button)
            owner == null -> {
                pad.directions[button] = if (acceptsInput) window else 0u
                beganDirection = beganDirection || acceptsInput
            }
            !acceptsInput || owner != window -> pad.directions[button] = 0u
        }
    }
    return beganDirection
}

@OptIn(ExperimentalForeignApi::class)
private fun routeDirections(
    window: UInt,
    held: Map<UInt, List<ControllerInputSession>>,
    keys: MutableMap<UInt, Long>,
    now: Long,
    dispatch: (ControllerKeyEdge) -> Boolean,
) {
    val iterator = keys.iterator()
    while (iterator.hasNext()) {
        val (key, started) = iterator.next()
        val sources = held[key]
        if (sources == null) {
            dispatch(ControllerKeyEdge(window, key, down = false))
            iterator.remove()
        } else if (now - started >= 500) {
            // The shared focused control chooses its own cadence from real repeated down edges.
            dispatch(ControllerKeyEdge(window, key, down = true, repeat = true, sources = sources))
        }
    }
    for ((key, sources) in held) {
        if (key !in keys && dispatch(ControllerKeyEdge(window, key, down = true, sources = sources))) {
            keys[key] = now
        }
    }
}

@OptIn(ExperimentalForeignApi::class)
private val triggerBindings = mapOf(
    SDL_GAMEPAD_AXIS_LEFT_TRIGGER to SDL_SCANCODE_F5,
    SDL_GAMEPAD_AXIS_RIGHT_TRIGGER to SDL_SCANCODE_F2,
)

@OptIn(ExperimentalForeignApi::class)
private fun updatePads(pads: MutableMap<UInt, OpenPad>) = memScoped {
    val iterator = pads.iterator()
    while (iterator.hasNext()) {
        val (_, pad) = iterator.next()
        if (!SDL_GamepadConnected(pad.handle)) {
            pad.close()
            iterator.remove()
        }
    }
    val count = alloc<IntVar>()
    val ids = SDL_GetGamepads(count.ptr) ?: return@memScoped
    try {
        for (index in 0 until count.value) {
            val id = ids[index]
            if (id !in pads) SDL_OpenGamepad(id)?.let { pads[id] = OpenPad(it) }
        }
    } finally {
        SDL_free(ids)
    }
}

private data class ControllerKeyEdge(
    val window: UInt,
    val scancode: UInt,
    val down: Boolean,
    val repeat: Boolean = false,
    val tap: Boolean = false,
    val sources: List<ControllerInputSession> = emptyList(),
)

@OptIn(ExperimentalForeignApi::class)
private fun pushControllerKeyEdge(window: UInt, scancode: UInt, down: Boolean, repeat: Boolean = false): Boolean = memScoped {
    val event = alloc<SDL_Event>()
    val key = event.key
    key.reserved = 0u
    key.timestamp = 0uL
    key.windowID = window
    key.which = CONTROLLER_KEYBOARD_ID
    key.scancode = scancode
    key.key = SDL_GetKeyFromScancode(scancode, 0u.toUShort(), true)
    key.mod = 0u
    key.raw = 0u
    key.repeat = repeat
    key.type = if (down) SDL_EVENT_KEY_DOWN else SDL_EVENT_KEY_UP
    key.down = down
    SDL_PushEvent(event.ptr)
}


@OptIn(ExperimentalForeignApi::class)
internal actual fun raisePythiaWindow(title: String): Unit = memScoped {
    val count = alloc<IntVar>()
    val windows = SDL_GetWindows(count.ptr) ?: return@memScoped
    try {
        for (index in 0 until count.value) {
            val window = windows[index] ?: continue
            if (SDL_GetWindowTitle(window)?.toKString() == title) {
                SDL_RaiseWindow(window)
                break
            }
        }
    } finally {
        SDL_free(windows)
    }
}

@OptIn(ExperimentalForeignApi::class)
internal actual fun pythiaApplicationDirectory(): String? =
    SDL_GetBasePath()?.toKString()?.replace('\\', '/')?.trimEnd('/')

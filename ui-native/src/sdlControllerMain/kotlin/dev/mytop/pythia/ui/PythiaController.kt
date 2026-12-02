package dev.mytop.pythia.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import cnames.structs.SDL_Gamepad
import dev.droidtop.shell.gamepad.input.GamepadAction
import dev.droidtop.shell.gamepad.input.PadCadence
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.IntVar
import kotlinx.cinterop.alloc
import kotlinx.cinterop.get
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.value
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import sdl3.*

/** Delivers controller presses through the SDL window that already owns Compose keyboard input. */
@OptIn(ExperimentalForeignApi::class)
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
        var discoveryTick = 0
        var previousWindow = 0u
        try {
            while (isActive) {
                if (discoveryTick == 0) {
                    updatePads(pads)
                    onLabelsChanged(pads.values.firstOrNull()?.faceLabels())
                }
                discoveryTick = (discoveryTick + 1) % 30
                val window = SDL_GetKeyboardFocus()?.let { SDL_GetWindowID(it) } ?: 0u
                val sameWindow = window != 0u && window == previousWindow
                val now = SDL_GetTicks().toLong()
                for (pad in pads.values) {
                    val acceptsInput = sameWindow && pad.sampled
                    updateDirections(pad, window, acceptsInput, now)
                    for ((button, scancode) in bindings) {
                        if (SDL_GetGamepadButton(pad.handle, button)) {
                            if (pad.held.add(button) && acceptsInput) {
                                pushControllerKey(window, scancode)
                            }
                        } else {
                            pad.held.remove(button)
                        }
                    }
                    for ((axis, scancode) in triggerBindings) {
                        val threshold = if (axis in pad.triggers) 12_000 else 18_000
                        if (SDL_GetGamepadAxis(pad.handle, axis).toInt() >= threshold) {
                            if (pad.triggers.add(axis) && acceptsInput) {
                                pushControllerKey(window, scancode)
                            }
                        } else {
                            pad.triggers.remove(axis)
                        }
                    }
                    pad.sampled = true
                }
                previousWindow = window
                delay(16)
            }
        } finally {
            pads.values.forEach { SDL_CloseGamepad(it.handle) }
            SDL_QuitSubSystem(SDL_INIT_GAMEPAD)
        }
    }
}

@OptIn(ExperimentalForeignApi::class)
private class OpenPad(val handle: CPointer<SDL_Gamepad>) {
    var sampled = false
    val held = mutableSetOf<Int>()
    val triggers = mutableSetOf<Int>()
    val directions = mutableMapOf<Int, HeldDirection>()
}

@OptIn(ExperimentalForeignApi::class)
private fun OpenPad.faceLabels(): Map<GamepadAction, String> {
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
    return mapOf(
        GamepadAction.A to label(SDL_GAMEPAD_BUTTON_SOUTH, "A"),
        GamepadAction.B to label(SDL_GAMEPAD_BUTTON_EAST, "B"),
        GamepadAction.X to label(SDL_GAMEPAD_BUTTON_WEST, "X"),
        GamepadAction.Y to label(SDL_GAMEPAD_BUTTON_NORTH, "Y"),
        GamepadAction.SELECT to "Select",
    )
}

private data class HeldDirection(val started: Long, var lastStep: Long, var window: UInt)

private data class DirectionBinding(val button: Int, val scancode: UInt, val axis: Int, val sign: Int)

@OptIn(ExperimentalForeignApi::class)
private val directionBindings = listOf(
    DirectionBinding(SDL_GAMEPAD_BUTTON_DPAD_UP, SDL_SCANCODE_UP, SDL_GAMEPAD_AXIS_LEFTY, -1),
    DirectionBinding(SDL_GAMEPAD_BUTTON_DPAD_DOWN, SDL_SCANCODE_DOWN, SDL_GAMEPAD_AXIS_LEFTY, 1),
    DirectionBinding(SDL_GAMEPAD_BUTTON_DPAD_LEFT, SDL_SCANCODE_LEFT, SDL_GAMEPAD_AXIS_LEFTX, -1),
    DirectionBinding(SDL_GAMEPAD_BUTTON_DPAD_RIGHT, SDL_SCANCODE_RIGHT, SDL_GAMEPAD_AXIS_LEFTX, 1),
)

@OptIn(ExperimentalForeignApi::class)
private fun updateDirections(pad: OpenPad, window: UInt, sameWindow: Boolean, now: Long) {
    for ((button, scancode, axis, sign) in directionBindings) {
        val held = pad.directions[button]
        val threshold = if (held == null) 18_000 else 12_000
        val down = SDL_GetGamepadButton(pad.handle, button) ||
            sign * SDL_GetGamepadAxis(pad.handle, axis).toInt() >= threshold
        when {
            !down -> pad.directions.remove(button)
            held == null -> {
                pad.directions[button] = HeldDirection(now, now, if (sameWindow) window else 0u)
                if (sameWindow) pushControllerKey(window, scancode)
            }
            !sameWindow || held.window != window -> held.window = 0u
            now - held.lastStep >= PadCadence.CHROME.delayAt(now - held.started) -> {
                held.lastStep = now
                pushControllerKey(window, scancode)
            }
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
            SDL_CloseGamepad(pad.handle)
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

@OptIn(ExperimentalForeignApi::class)
private fun pushControllerKey(window: UInt, scancode: UInt) = memScoped {
    val event = alloc<SDL_Event>()
    val key = event.key
    key.reserved = 0u
    key.timestamp = 0uL
    key.windowID = window
    key.which = 0u
    key.scancode = scancode
    key.key = SDL_GetKeyFromScancode(scancode, 0u.toUShort(), true)
    key.mod = 0u
    key.raw = 0u
    key.repeat = false
    key.type = SDL_EVENT_KEY_DOWN
    key.down = true
    if (SDL_PushEvent(event.ptr)) {
        key.type = SDL_EVENT_KEY_UP
        key.down = false
        SDL_PushEvent(event.ptr)
    }
}

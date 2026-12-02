package dev.mytop.pythia.ui

import dev.droidtop.shell.gamepad.GamingNetwork
import dev.droidtop.shell.gamepad.GamingStatus
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.IntVar
import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.value
import sdl3.SDL_GetPowerInfo
import sdl3.SDL_PowerState

@OptIn(ExperimentalForeignApi::class)
internal actual fun readPythiaPowerStatus(): GamingStatus? = memScoped {
    val percent = alloc<IntVar>()
    percent.value = -1
    val state = SDL_GetPowerInfo(null, percent.ptr)
    val battery = percent.value.takeIf { it in 0..100 } ?: return@memScoped null
    GamingStatus(
        network = GamingNetwork.NONE,
        validated = false,
        wifiLevel = null,
        batteryPercent = battery,
        charging = state == SDL_PowerState.SDL_POWERSTATE_CHARGING,
    )
}

package dev.mytop.pythia.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import cnames.structs.SDL_AudioStream
import dev.droidtop.library.settings.DEFAULT_NAVIGATION_SOUND_PERCENT
import dev.droidtop.shell.gamepad.theme.CueThrottle
import dev.droidtop.shell.gamepad.theme.UiSound
import dev.droidtop.shell.gamepad.theme.UiSoundSource
import dev.droidtop.shell.gamepad.theme.uiSoundSource
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.CPointerVar
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.UByteVar
import kotlinx.cinterop.UIntVar
import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.value
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.withContext
import sdl3.*
import kotlin.time.TimeSource

private data class CueSample(val path: String, val fallback: String? = null)

/** Audio for trusted, bundled WAV samples. Failure to open audio leaves the shell usable. */
@OptIn(ExperimentalForeignApi::class)
@Composable
internal actual fun rememberPythiaThemeCue(paths: Map<String, String>, packDirectory: String?): (UiSound) -> Unit {
    val pack = remember(packDirectory) {
        if (packDirectory == null) emptyMap()
        else UiSound.entries.associate { it.packFile to "$packDirectory/${it.packFile}.wav" }
    }
    val cues = remember(paths, pack) { Channel<CueSample>(Channel.CONFLATED) }
    val throttle = remember(paths) { CueThrottle() }
    val clock = remember { TimeSource.Monotonic.markNow() }
    LaunchedEffect(cues) {
        if (paths.isEmpty() && pack.isEmpty()) return@LaunchedEffect
        // SDL's subsystem reference count belongs to the UI thread. Decode and queue samples off it.
        if (!SDL_InitSubSystem(SDL_INIT_AUDIO)) return@LaunchedEffect
        try {
            withContext(Dispatchers.Default) {
                val first = cues.receive()
                val stream = SDL_OpenAudioDeviceStream(SDL_AUDIO_DEVICE_DEFAULT_PLAYBACK, null, null, null)
                    ?: return@withContext
                try {
                    SDL_SetAudioStreamGain(stream, DEFAULT_NAVIGATION_SOUND_PERCENT / 100f)
                    if (!SDL_ResumeAudioStreamDevice(stream)) return@withContext
                    playCue(stream, first)
                    for (cue in cues) playCue(stream, cue)
                } finally {
                    SDL_DestroyAudioStream(stream)
                }
            }
        } finally {
            SDL_QuitSubSystem(SDL_INIT_AUDIO)
        }
    }
    return remember(paths, pack, cues) {
        { sound ->
            val cue = when (val source = uiSoundSource(sound, paths.keys, pack.keys)) {
                is UiSoundSource.Theme -> paths[source.name]?.let { CueSample(it, pack[sound.packFile]) }
                is UiSoundSource.Pack -> pack[source.file]?.let { CueSample(it) }
                UiSoundSource.None -> null
            }
            if (cue != null && throttle.allow(sound, clock.elapsedNow().inWholeMilliseconds)) {
                cues.trySend(cue)
            }
        }
    }
}

@OptIn(ExperimentalForeignApi::class)
private fun playCue(stream: CPointer<SDL_AudioStream>, cue: CueSample) {
    if (!playBundledWave(stream, cue.path)) {
        cue.fallback?.let { playBundledWave(stream, it) }
    }
}

@OptIn(ExperimentalForeignApi::class)
private fun playBundledWave(stream: CPointer<SDL_AudioStream>, path: String): Boolean = memScoped {
    val spec = alloc<SDL_AudioSpec>()
    val data = alloc<CPointerVar<UByteVar>>()
    val length = alloc<UIntVar>()
    if (!SDL_LoadWAV(path, spec.ptr, data.ptr, length.ptr)) return@memScoped false
    try {
        val bytes = length.value
        bytes in 1u..1_048_576u && SDL_SetAudioStreamFormat(stream, spec.ptr, null) &&
            SDL_PutAudioStreamData(stream, data.value, bytes.toInt()) && SDL_FlushAudioStream(stream)
    } finally {
        SDL_free(data.value)
    }
}

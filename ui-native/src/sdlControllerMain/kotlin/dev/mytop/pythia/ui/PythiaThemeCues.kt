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

/** Audio for trusted, bundled WAV samples. Failure to open audio leaves the shell usable. */
@OptIn(ExperimentalForeignApi::class)
@Composable
internal actual fun rememberPythiaThemeCue(paths: Map<String, String>): (UiSound) -> Unit {
    val cues = remember(paths) { Channel<String>(Channel.CONFLATED) }
    val throttle = remember(paths) { CueThrottle() }
    val clock = remember { TimeSource.Monotonic.markNow() }
    LaunchedEffect(cues) {
        if (paths.isEmpty()) return@LaunchedEffect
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
                    playBundledWave(stream, first)
                    for (path in cues) playBundledWave(stream, path)
                } finally {
                    SDL_DestroyAudioStream(stream)
                }
            }
        } finally {
            SDL_QuitSubSystem(SDL_INIT_AUDIO)
        }
    }
    return remember(paths, cues) {
        { sound ->
            val source = uiSoundSource(sound, paths.keys, emptySet()) as? UiSoundSource.Theme
            val path = source?.let { paths[it.name] }
            if (path != null && throttle.allow(sound, clock.elapsedNow().inWholeMilliseconds)) {
                cues.trySend(path)
            }
        }
    }
}

@OptIn(ExperimentalForeignApi::class)
private fun playBundledWave(stream: CPointer<SDL_AudioStream>, path: String) = memScoped {
    val spec = alloc<SDL_AudioSpec>()
    val data = alloc<CPointerVar<UByteVar>>()
    val length = alloc<UIntVar>()
    if (!SDL_LoadWAV(path, spec.ptr, data.ptr, length.ptr)) return@memScoped
    try {
        val bytes = length.value
        if (bytes in 1u..1_048_576u && SDL_SetAudioStreamFormat(stream, spec.ptr, null)) {
            SDL_PutAudioStreamData(stream, data.value, bytes.toInt())
            SDL_FlushAudioStream(stream)
        }
    } finally {
        SDL_free(data.value)
    }
}

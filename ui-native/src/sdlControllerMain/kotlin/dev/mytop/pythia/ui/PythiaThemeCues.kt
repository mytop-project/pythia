package dev.mytop.pythia.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import cnames.structs.SDL_AudioStream
import dev.droidtop.library.settings.DEFAULT_NAVIGATION_SOUND_PERCENT
import dev.droidtop.shell.gamepad.theme.CueThrottle
import dev.droidtop.shell.gamepad.theme.NAVIGATION_SOUND_MAX_DATA_BYTES
import dev.droidtop.shell.gamepad.theme.WaveEncoding
import dev.droidtop.shell.gamepad.theme.readWavePcm
import dev.droidtop.shell.gamepad.theme.UiSound
import dev.droidtop.shell.gamepad.theme.UiSoundSource
import dev.droidtop.shell.gamepad.theme.uiSoundSource
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.CPointerVar
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.UByteVar
import kotlinx.cinterop.UIntVar
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.usePinned
import kotlinx.cinterop.value
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.withContext
import sdl3.*
import kotlin.time.TimeSource

/** One cue to play: [checked] samples come from a theme someone else wrote and are read by `readWavePcm`, not SDL. */
private data class CueSample(val path: String, val fallback: String? = null, val checked: Boolean = false)

/**
 * The active theme's navigation sounds, else the bundled pack's. Pythia's bundled themes and pack are trusted files and
 * go through SDL_LoadWAV; a downloaded theme's are checked field by field by the shared `readWavePcm` and only their
 * samples reach SDL. A sound that fails either way plays the pack's. Failure to open audio leaves the shell usable.
 */
@OptIn(ExperimentalForeignApi::class)
@Composable
internal actual fun rememberPythiaThemeCue(
    paths: Map<String, String>,
    packDirectory: String?,
    trustedPaths: Boolean,
): (UiSound) -> Unit {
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
    return remember(paths, pack, cues, trustedPaths) {
        { sound ->
            val cue = when (val source = uiSoundSource(sound, paths.keys, pack.keys)) {
                is UiSoundSource.Theme -> paths[source.name]?.let { CueSample(it, pack[sound.packFile], checked = !trustedPaths) }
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
    val played = if (cue.checked) playCheckedWave(stream, cue.path) else playBundledWave(stream, cue.path)
    if (!played) {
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

/** A downloaded theme's sound: its bytes are checked by the shared reader, and SDL gets only the samples. */
@OptIn(ExperimentalForeignApi::class)
private fun playCheckedWave(stream: CPointer<SDL_AudioStream>, path: String): Boolean {
    val bytes = readFileBytes(path, NAVIGATION_SOUND_MAX_DATA_BYTES + 64 * 1024) ?: return false
    val wave = readWavePcm(bytes) ?: return false
    return memScoped {
        val spec = alloc<SDL_AudioSpec>()
        spec.format = when (wave.encoding) {
            WaveEncoding.U8 -> SDL_AUDIO_U8
            WaveEncoding.S16LE -> SDL_AUDIO_S16LE
            WaveEncoding.S32LE -> SDL_AUDIO_S32LE
            WaveEncoding.F32LE -> SDL_AUDIO_F32LE
        }
        spec.channels = wave.channels
        spec.freq = wave.sampleRate
        SDL_SetAudioStreamFormat(stream, spec.ptr, null) &&
            bytes.usePinned { SDL_PutAudioStreamData(stream, it.addressOf(wave.dataOffset), wave.dataBytes) } &&
            SDL_FlushAudioStream(stream)
    }
}

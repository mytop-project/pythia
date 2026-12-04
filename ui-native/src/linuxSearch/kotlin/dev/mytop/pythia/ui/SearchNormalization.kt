package dev.mytop.pythia.ui

import kotlinx.cinterop.*
import platform.posix.RTLD_LAZY
import platform.posix.dlclose
import platform.posix.dlopen
import platform.posix.dlsym

/** Uses GLib when available without requiring it to load the desktop UI. */
@OptIn(ExperimentalForeignApi::class)
internal actual fun normalizeSearchText(text: String): String =
    glibSearchNormalizer?.invoke(text) ?: text

@OptIn(ExperimentalForeignApi::class)
private val glibSearchNormalizer: ((String) -> String)? by lazy {
    val library = dlopen("libglib-2.0.so.0", RTLD_LAZY) ?: return@lazy null
    val normalize = dlsym(library, "g_utf8_normalize")
        ?.reinterpret<CFunction<(CPointer<ByteVar>, Long, Int) -> CPointer<ByteVar>?>>()
    val release = dlsym(library, "g_free")?.reinterpret<CFunction<(COpaquePointer) -> Unit>>()
    if (normalize == null || release == null) {
        dlclose(library)
        return@lazy null
    }
    val transform: (String) -> String = { text ->
        memScoped {
            // G_NORMALIZE_NFKD is GLib's compatibility decomposition mode.
            val normalized = normalize(text.cstr.getPointer(this), -1L, 2)
            if (normalized == null) text else try {
                normalized.toKString()
            } finally {
                release(normalized)
            }
        }
    }
    transform
}

package dev.mytop.pythia.ui

import dev.droidtop.shell.gamepad.GamingMediaLoadFailure
import dev.droidtop.shell.gamepad.GamingLoadingStatus as LoadingStatus
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import dev.droidtop.lib.ui.contract.Answer
import dev.droidtop.shell.gamepad.pc.GamingCapsuleArtwork
import dev.droidtop.shell.gamepad.pc.isWideArt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jetbrains.skia.Image as SkiaImage
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi

private const val MAX_COVER_BYTES = 4 * 1024 * 1024
private const val MAX_SCREENSHOT_BYTES = 16 * 1024 * 1024
private const val IMAGE_CHUNK_BYTES = 256L * 1024
private const val MAX_IMAGE_PIXELS = 4096L * 4096
private class ArtworkMoved : Exception()

@Composable
internal fun GameCover(
    connection: PythiaConnection,
    gameId: String,
    thumbnail: Boolean = false,
    role: String = "cover",
    imageLabel: String? = null,
    expectedUri: String? = null,
    onGalleryChanged: (() -> Unit)? = null,
    imageModifier: Modifier = Modifier.heightIn(max = if (thumbnail) 56.dp else 200.dp),
    contentScale: ContentScale = ContentScale.Fit,
    onImageUnavailable: (() -> Unit)? = null,
    alignment: Alignment = Alignment.Center,
    onImageWidth: ((Float) -> Unit)? = null,
    wholeIfWide: Boolean = false,
    alpha: Float = 1f,
    colorFilter: ColorFilter? = null,
    imageContent: (@Composable (ImageBitmap) -> Unit)? = null,
) {
    var cover by remember(connection, gameId, thumbnail, role, expectedUri) { mutableStateOf<ImageBitmap?>(null) }
    var loading by remember(connection, gameId, thumbnail, role, expectedUri) { mutableStateOf(true) }
    var retry by remember(connection, gameId, thumbnail, role, expectedUri) { mutableStateOf(0) }
    var moved by remember(connection, gameId, role, expectedUri) { mutableStateOf(false) }
    LaunchedEffect(connection, gameId, thumbnail, role, expectedUri, retry) {
        moved = false
        val encoded = try {
            if (thumbnail) readThumbnail(connection, gameId) else readGameImage(connection, gameId, role, expectedUri)
        } catch (_: ArtworkMoved) {
            moved = true
            null
        }
        cover = if (encoded == null) null else withContext(Dispatchers.Default) {
            runCatching {
                val image = SkiaImage.makeFromEncoded(encoded)
                try {
                    val maxSide = if (role.startsWith("screenshot:")) 8192 else 4096
                    if (
                        image.width in 1..maxSide && image.height in 1..maxSide &&
                        image.width.toLong() * image.height <= MAX_IMAGE_PIXELS
                    ) image.toComposeImageBitmap() else null
                } finally {
                    image.close()
                }
            }.getOrNull()
        }
        loading = false
    }
    val bitmap = cover
    LaunchedEffect(loading, bitmap) {
        if (!loading && bitmap == null) onImageUnavailable?.invoke()
        if (bitmap != null) {
            onImageWidth?.invoke(bitmap.width.toFloat())
        }
    }
    when {
        bitmap != null && imageContent != null -> imageContent(bitmap)
        bitmap != null && wholeIfWide && isWideArt(bitmap.width.toFloat(), bitmap.height.toFloat()) ->
            Box(imageModifier) {
                GamingCapsuleArtwork(
                    wide = true,
                    backgroundArt = { Image(bitmap, null, Modifier.matchParentSize(), contentScale = ContentScale.Crop) },
                ) { scale ->
                    Image(bitmap, imageLabel, Modifier.fillMaxSize(), contentScale = scale, alignment = alignment)
                }
            }
        bitmap != null -> Image(
            bitmap, contentDescription = imageLabel, modifier = imageModifier, contentScale = contentScale,
            alignment = alignment, alpha = alpha, colorFilter = colorFilter,
        )
        imageLabel != null && loading -> LoadingStatus("Loading image…")
        moved && onGalleryChanged != null -> GamingMediaLoadFailure(
            message = "The screenshot list changed.",
            actionLabel = "Refresh screenshots",
            modifier = imageModifier,
            onRetry = onGalleryChanged,
        )
        imageLabel != null -> GamingMediaLoadFailure(
            message = "Could not display this image.",
            actionLabel = "Retry image",
            modifier = imageModifier,
            onRetry = {
                loading = true
                retry++
            },
        )
    }
}

@OptIn(ExperimentalEncodingApi::class)
private suspend fun readThumbnail(connection: PythiaConnection, gameId: String): ByteArray? {
    val answer = connection.call { getGameThumbnail(gameId) } as? Answer.Ok ?: return null
    val data = answer.fields["data"]?.text()?.takeIf { it.length in 1..128 * 1024 } ?: return null
    return withContext(Dispatchers.Default) { runCatching { Base64.decode(data) }.getOrNull() }
}

@OptIn(ExperimentalEncodingApi::class)
private suspend fun readGameImage(connection: PythiaConnection, gameId: String, role: String, expectedUri: String?): ByteArray? {
    val maxBytes = if (role.startsWith("screenshot:")) MAX_SCREENSHOT_BYTES else MAX_COVER_BYTES
    var bytes: ByteArray? = null
    var offset = 0
    var revision: String? = null
    while (true) {
        val answer = connection.call { getGameArtData(gameId, role, offset.toLong(), IMAGE_CHUNK_BYTES).asAnswer() }
        if ((answer as? Answer.Error)?.code == "screenshot-missing") throw ArtworkMoved()
        val fields = (answer as? Answer.Ok)?.fields ?: return null
        val actualUri = fields["uri"]?.text()?.takeIf(String::isNotBlank)
        if (expectedUri != null && actualUri != null && expectedUri != actualUri) throw ArtworkMoved()
        val size = fields["size"]?.text()?.toIntOrNull()?.takeIf { it in 1..maxBytes } ?: return null
        if (fields["offset"]?.text()?.toIntOrNull() != offset) return null
        val chunkRevision = fields["revision"]?.text()?.takeIf(String::isNotBlank)
        if (offset == 0) revision = chunkRevision else if (revision != chunkRevision) return null
        val data = fields["data"]?.text() ?: return null
        if (data.length > IMAGE_CHUNK_BYTES * 2) return null
        val length = fields["length"]?.text()?.toIntOrNull()?.takeIf { it > 0 && it <= size - offset } ?: return null
        val target = withContext(Dispatchers.Default) {
            val chunk = runCatching { Base64.decode(data) }.getOrNull()
            if (chunk == null || chunk.size != length || bytes?.let { it.size != size } == true) return@withContext null
            (bytes ?: ByteArray(size)).also { chunk.copyInto(it, destinationOffset = offset) }
        } ?: return null
        bytes = target
        offset += length
        if (fields["eof"]?.text() == "true") return target.takeIf { offset == size }
        if (offset == size) return null
    }
}

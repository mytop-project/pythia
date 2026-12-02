package dev.mytop.pythia.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.unit.dp
import dev.droidtop.lib.ui.contract.Answer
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
    backendGeneration: Long,
    gameId: String,
    thumbnail: Boolean = false,
    role: String = "cover",
    imageLabel: String? = null,
    expectedUri: String? = null,
    onGalleryChanged: (() -> Unit)? = null,
) {
    var cover by remember(connection, backendGeneration, gameId, thumbnail, role, expectedUri) { mutableStateOf<ImageBitmap?>(null) }
    var loading by remember(connection, backendGeneration, gameId, thumbnail, role, expectedUri) { mutableStateOf(true) }
    var retry by remember(connection, backendGeneration, gameId, thumbnail, role, expectedUri) { mutableStateOf(0) }
    var moved by remember(connection, backendGeneration, gameId, role, expectedUri) { mutableStateOf(false) }
    LaunchedEffect(connection, backendGeneration, gameId, thumbnail, role, expectedUri, retry) {
        moved = false
        val encoded = try {
            if (thumbnail) readThumbnail(connection, backendGeneration, gameId) else readGameImage(connection, backendGeneration, gameId, role, expectedUri)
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
    when {
        bitmap != null -> Image(bitmap, contentDescription = imageLabel, modifier = Modifier.heightIn(max = if (thumbnail) 56.dp else 200.dp))
        imageLabel != null && loading -> LoadingStatus("Loading image…")
        moved && onGalleryChanged != null -> androidx.compose.foundation.layout.Column {
            Text("The screenshot list changed.")
            androidx.compose.material3.TextButton(onClick = onGalleryChanged) { Text("Refresh screenshots") }
        }
        imageLabel != null -> androidx.compose.foundation.layout.Column {
            Text("Could not display this image.")
            androidx.compose.material3.TextButton(onClick = {
                loading = true
                retry++
            }) { Text("Retry image") }
        }
    }
}

@OptIn(ExperimentalEncodingApi::class)
private suspend fun readThumbnail(connection: PythiaConnection, backendGeneration: Long, gameId: String): ByteArray? {
    val answer = connection.callForGeneration(backendGeneration) { getGameThumbnail(gameId) } as? Answer.Ok ?: return null
    val data = answer.fields["data"]?.text()?.takeIf { it.length in 1..128 * 1024 } ?: return null
    return withContext(Dispatchers.Default) { runCatching { Base64.decode(data) }.getOrNull() }
}

@OptIn(ExperimentalEncodingApi::class)
private suspend fun readGameImage(connection: PythiaConnection, backendGeneration: Long, gameId: String, role: String, expectedUri: String?): ByteArray? {
    val maxBytes = if (role.startsWith("screenshot:")) MAX_SCREENSHOT_BYTES else MAX_COVER_BYTES
    var bytes: ByteArray? = null
    var offset = 0
    var revision: String? = null
    while (true) {
        val answer = connection.callForGeneration(backendGeneration) { getGameArtData(gameId, role, offset.toLong(), IMAGE_CHUNK_BYTES).asAnswer() }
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

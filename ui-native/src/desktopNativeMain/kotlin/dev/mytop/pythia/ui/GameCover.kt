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

@Composable
internal fun GameCover(
    connection: PythiaConnection,
    gameId: String,
    thumbnail: Boolean = false,
    role: String = "cover",
    imageLabel: String? = null,
) {
    var cover by remember(connection, gameId, thumbnail, role) { mutableStateOf<ImageBitmap?>(null) }
    var loading by remember(connection, gameId, thumbnail, role) { mutableStateOf(true) }
    var retry by remember(connection, gameId, thumbnail, role) { mutableStateOf(0) }
    LaunchedEffect(connection, gameId, thumbnail, role, retry) {
        val encoded = if (thumbnail) readThumbnail(connection, gameId) else readGameImage(connection, gameId, role)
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
private suspend fun readThumbnail(connection: PythiaConnection, gameId: String): ByteArray? {
    val answer = connection.call { getGameThumbnail(gameId) } as? Answer.Ok ?: return null
    val data = answer.fields["data"]?.text()?.takeIf { it.length in 1..128 * 1024 } ?: return null
    return runCatching { Base64.decode(data) }.getOrNull()
}

@OptIn(ExperimentalEncodingApi::class)
private suspend fun readGameImage(connection: PythiaConnection, gameId: String, role: String): ByteArray? {
    val maxBytes = if (role.startsWith("screenshot:")) MAX_SCREENSHOT_BYTES else MAX_COVER_BYTES
    var bytes: ByteArray? = null
    var offset = 0
    var revision: String? = null
    while (true) {
        val answer = connection.call { getGameArtData(gameId, role, offset.toLong(), IMAGE_CHUNK_BYTES).asAnswer() }
        val fields = (answer as? Answer.Ok)?.fields ?: return null
        val size = fields["size"]?.text()?.toIntOrNull()?.takeIf { it in 1..maxBytes } ?: return null
        if (fields["offset"]?.text()?.toIntOrNull() != offset) return null
        val chunkRevision = fields["revision"]?.text()?.takeIf(String::isNotBlank)
        if (offset == 0) revision = chunkRevision else if (revision != chunkRevision) return null
        val data = fields["data"]?.text() ?: return null
        if (data.length > IMAGE_CHUNK_BYTES * 2) return null
        val chunk = runCatching { Base64.decode(data) }.getOrNull() ?: return null
        val target = bytes ?: ByteArray(size).also { bytes = it }
        if (target.size != size || chunk.isEmpty() || chunk.size > size - offset) return null
        chunk.copyInto(target, destinationOffset = offset)
        offset += chunk.size
        if (fields["eof"]?.text() == "true") return target.takeIf { offset == size }
        if (offset == size) return null
    }
}

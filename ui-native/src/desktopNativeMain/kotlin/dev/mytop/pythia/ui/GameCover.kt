package dev.mytop.pythia.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.heightIn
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
private const val COVER_CHUNK_BYTES = 256L * 1024

@Composable
internal fun GameCover(connection: PythiaConnection, gameId: String, thumbnail: Boolean = false) {
    var cover by remember(connection, gameId, thumbnail) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(connection, gameId, thumbnail) {
        val encoded = (if (thumbnail) readThumbnail(connection, gameId) else readCover(connection, gameId))
            ?: return@LaunchedEffect
        cover = withContext(Dispatchers.Default) {
            runCatching {
                val image = SkiaImage.makeFromEncoded(encoded)
                try {
                    if (image.width in 1..4096 && image.height in 1..4096) image.toComposeImageBitmap() else null
                } finally {
                    image.close()
                }
            }.getOrNull()
        }
    }
    cover?.let { Image(it, contentDescription = null, modifier = Modifier.heightIn(max = if (thumbnail) 56.dp else 200.dp)) }
}

@OptIn(ExperimentalEncodingApi::class)
private suspend fun readThumbnail(connection: PythiaConnection, gameId: String): ByteArray? {
    val answer = connection.call { getGameThumbnail(gameId) } as? Answer.Ok ?: return null
    val data = answer.fields["data"]?.text()?.takeIf { it.length in 1..128 * 1024 } ?: return null
    return runCatching { Base64.decode(data) }.getOrNull()
}

@OptIn(ExperimentalEncodingApi::class)
private suspend fun readCover(connection: PythiaConnection, gameId: String): ByteArray? {
    var bytes: ByteArray? = null
    var offset = 0
    while (true) {
        val answer = connection.call { getGameArtData(gameId, "cover", offset.toLong(), COVER_CHUNK_BYTES).asAnswer() }
        val fields = (answer as? Answer.Ok)?.fields ?: return null
        val size = fields["size"]?.text()?.toIntOrNull()?.takeIf { it in 1..MAX_COVER_BYTES } ?: return null
        if (fields["offset"]?.text()?.toIntOrNull() != offset) return null
        val data = fields["data"]?.text() ?: return null
        if (data.length > COVER_CHUNK_BYTES * 2) return null
        val chunk = runCatching { Base64.decode(data) }.getOrNull() ?: return null
        val target = bytes ?: ByteArray(size).also { bytes = it }
        if (target.size != size || chunk.isEmpty() || chunk.size > size - offset) return null
        chunk.copyInto(target, destinationOffset = offset)
        offset += chunk.size
        if (fields["eof"]?.text() == "true") return target.takeIf { offset == size }
        if (offset == size) return null
    }
}

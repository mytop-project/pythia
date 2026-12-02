package dev.mytop.pythia.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.platform.Typeface
import dev.droidtop.lib.ui.tokens.ThemePalette
import dev.droidtop.shell.gamepad.DroidtopTypography
import dev.droidtop.shell.gamepad.gamingTextureBrush
import dev.droidtop.shell.gamepad.isCapsOnlyFont
import dev.droidtop.shell.gamepad.withFamilies
import dev.droidtop.shell.gamepad.theme.EsDeGradientImage
import dev.droidtop.shell.gamepad.theme.esDeImageGradient
import dev.droidtop.shell.gamepad.theme.esDeStaticImagePaint
import dev.droidtop.shell.gamepad.theme.positionOf
import dev.droidtop.shell.gamepad.theme.EsDeViewLayer
import dev.droidtop.shell.gamepad.theme.EsDeViewLayers
import org.jetbrains.skia.Data
import org.jetbrains.skia.Font as SkiaFont
import org.jetbrains.skia.FontMgr
import org.jetbrains.skia.Image as SkiaImage
import dev.droidtop.library.theme.EsDeTheme
import dev.droidtop.library.theme.EsDeImageTypes
import dev.droidtop.library.theme.EsDeThemeElement
import dev.droidtop.library.theme.EsDeThemeFile
import dev.droidtop.library.theme.boolOrNull
import dev.droidtop.library.theme.esDeImageArea
import dev.droidtop.library.theme.floatOrNull
import dev.droidtop.library.theme.pairOrNull
import dev.droidtop.library.theme.pathOrNull
import dev.droidtop.library.theme.strOrNull
import dev.droidtop.library.theme.EsDeThemeReader
import dev.droidtop.library.theme.EsDeThemeValue
import dev.droidtop.library.theme.EsDeXmlCursor
import dev.droidtop.library.theme.EsDeXmlEvent
import dev.droidtop.library.theme.mapEsDeGamingPalette
import dev.mytop.pythia.ui.backend.Card
import nl.adaptivity.xmlutil.EventType
import nl.adaptivity.xmlutil.xmlStreaming

internal fun readPythiaTheme(path: String, screenAspectRatio: Float? = null): EsDeTheme {
    val locale = listOf("LC_ALL", "LC_MESSAGES", "LANG")
        .firstNotNullOfOrNull { environmentVariable(it)?.takeIf(String::isNotBlank) }
        ?.substringBefore('.')?.substringBefore('@')
        ?.replace('-', '_')?.takeUnless { it == "C" || it == "POSIX" }
        ?: "en_US"
    val reader = EsDeThemeReader(::openXml) { locale.substringBefore('_') to locale.substringAfter('_', "") }
    return reader.parseWithCapabilities(ThemeFile(path), screenAspectRatio = screenAspectRatio, deviceLocale = locale)
}

internal data class PythiaThemeAppearance(
    val palette: ThemePalette,
    val texture: Brush?,
    val typography: Typography,
    val backdrops: Map<String, List<ThemeBackdropImage>>,
)

internal fun loadPythiaThemeAppearance(path: String, aspectRatio: Float?): PythiaThemeAppearance {
    val theme = readPythiaTheme(path, aspectRatio)
    val assets = mutableMapOf<String, ByteArray?>()
    val palette = mapEsDeGamingPalette(theme, isFile = { asset ->
        assets.getOrPut(asset) { readFileBytes(asset, 4 * 1024 * 1024) }?.isNotEmpty() == true
    })
    val texture = palette.textureImagePath?.let { assets[it] }?.let { encoded ->
        runCatching {
            val image = SkiaImage.makeFromEncoded(encoded)
            try {
                if (image.width in 1..1024 && image.height in 1..1024) {
                    gamingTextureBrush(image.toComposeImageBitmap())
                } else null
            } finally {
                image.close()
            }
        }.getOrNull()
    }
    val body = palette.bodyFontPath?.let { loadThemeFont(it, assets[it], measureCaps = true) }
    val display = if (palette.displayFontPath == palette.bodyFontPath) body
    else palette.displayFontPath?.let { loadThemeFont(it, assets[it], measureCaps = false) }
    val typography = DroidtopTypography.withFamilies(body?.family, display?.family, capsOnly = body?.capsOnly == true)
    val backdropBitmaps = mutableMapOf<String, ImageBitmap?>()
    val backdrops = theme.views.filterKeys { it == "system" || it == "gamelist" }.mapValues { (_, view) ->
        EsDeViewLayers(view).elements(EsDeViewLayer.BELOW_PRIMARY)
            .filter { element ->
                element.type == "image" &&
                    (element.valueOrNull<EsDeThemeValue.UInt>("gameselectorEntry")?.value ?: 0L) == 0L &&
                    (element.boolOrNull("tile") != true || esDeImageGradient(element) != null)
            }
            .mapNotNull { element ->
                val gradient = esDeImageGradient(element)
                val mediaTypes = EsDeImageTypes.forImageElement(element.strOrNull("imageType")).takeIf { gradient == null }.orEmpty()
                val paths = when {
                    gradient != null -> listOfNotNull(element.pathOrNull("path"))
                    mediaTypes.isNotEmpty() -> listOfNotNull(element.pathOrNull("default"))
                    else -> listOfNotNull(element.pathOrNull("path"), element.pathOrNull("default"))
                }
                val bitmap = paths.firstNotNullOfOrNull { asset ->
                    backdropBitmaps.getOrPut(asset) {
                        assets.getOrPut(asset) { readFileBytes(asset, 4 * 1024 * 1024) }?.let(::decodeBackdrop)
                    }
                }
                if (gradient == null && bitmap == null && mediaTypes.isEmpty()) null else ThemeBackdropImage(element, bitmap, mediaTypes)
            }
    }
    return PythiaThemeAppearance(palette, texture, typography, backdrops)
}

internal data class ThemeBackdropImage(
    val element: EsDeThemeElement,
    val bitmap: ImageBitmap?,
    val mediaTypes: List<String>,
)

private fun decodeBackdrop(bytes: ByteArray): ImageBitmap? = runCatching {
    val image = SkiaImage.makeFromEncoded(bytes)
    try {
        if (image.width in 1..4096 && image.height in 1..4096) image.toComposeImageBitmap() else null
    } finally {
        image.close()
    }
}.getOrNull()

@Composable
internal fun PythiaThemeBackdrop(
    layers: List<ThemeBackdropImage>,
    width: Dp,
    height: Dp,
    connection: PythiaConnection,
    game: Card?,
) {
    Box(Modifier.fillMaxSize().clipToBounds()) {
        layers.forEach { (element, bitmap, mediaTypes) ->
            val gradient = esDeImageGradient(element)
            val area = esDeImageArea(
                element.pairOrNull("size"), element.pairOrNull("maxSize"), element.pairOrNull("cropSize"),
                width.value, height.value,
            )
            val opacity = (element.floatOrNull("opacity") ?: 1f).coerceIn(0f, 1f)
            if (gradient != null) {
                val (x, y) = positionOf(element, width, height, area.width.dp, area.height.dp)
                EsDeGradientImage(
                    gradient, x, y, area.width.dp, area.height.dp, opacity,
                    path = element.pathOrNull("path").takeIf { bitmap != null },
                ) { _, modifier ->
                    if (bitmap != null) Image(bitmap, contentDescription = null, modifier = modifier, contentScale = ContentScale.FillBounds)
                }
            } else {
                var failed by remember(game?.id, element.key) { mutableStateOf(emptySet<String>()) }
                val role = mediaTypes.firstNotNullOfOrNull { type ->
                    pythiaArtworkRoles(type).firstOrNull { it in game?.art.orEmpty() && it !in failed }
                }
                if (role != null && game != null) {
                    var intrinsic by remember(game.id, role) { mutableStateOf<Pair<Float, Float>?>(null) }
                    val paint = esDeStaticImagePaint(element, width, height, area, intrinsic)
                    GameCover(
                        connection, game.id, role = role, imageModifier = paint.modifier,
                        contentScale = paint.contentScale, alignment = paint.alignment,
                        alpha = opacity, colorFilter = paint.colorFilter,
                        onImageSize = { w, h -> intrinsic = w.toFloat() to h.toFloat() },
                        onImageUnavailable = { failed = failed + role },
                    )
                } else if (bitmap != null) {
                    val paint = esDeStaticImagePaint(element, width, height, area, bitmap.width.toFloat() to bitmap.height.toFloat())
                    val painter = remember(bitmap, paint.filterQuality) { BitmapPainter(bitmap, filterQuality = paint.filterQuality) }
                    Image(
                        painter,
                        contentDescription = null,
                        modifier = paint.modifier,
                        alignment = paint.alignment,
                        contentScale = paint.contentScale,
                        alpha = opacity,
                        colorFilter = paint.colorFilter,
                    )
                }
            }
        }
    }
}

private fun pythiaArtworkRoles(type: String): List<String> = when (type) {
    "cover" -> listOf("cover")
    "marquee" -> listOf("logo")
    "fanart" -> listOf("background")
    "screenshot" -> listOf("screenshot")
    "image" -> listOf("screenshot", "cover")
    else -> emptyList()
}

private data class ThemeFont(val family: FontFamily, val capsOnly: Boolean)

private fun loadThemeFont(path: String, encoded: ByteArray?, measureCaps: Boolean): ThemeFont? = encoded?.let {
    runCatching {
        val data = Data.makeFromBytes(it)
        val face = try {
            FontMgr.default.makeFromData(data)
        } finally {
            data.close()
        } ?: return null

        val capsOnly = if (measureCaps) {
            val font = SkiaFont(face, 24f)
            try {
                isCapsOnlyFont { character -> font.measureTextWidth(character.toString()) }
            } finally {
                font.close()
            }
        } else false
        ThemeFont(FontFamily(Typeface(face, alias = "$path:${it.contentHashCode()}")), capsOnly)
    }.getOrNull()
}

internal fun probeGamingTheme(path: String): Int = runCatching {
    val theme = readPythiaTheme(path)
    val visibleElements = theme.views.values.sumOf { EsDeViewLayers(it).elements(EsDeViewLayer.ALL).size }
    check(visibleElements > 0) { "No visible view elements were read." }
    println("probe-theme: read ${theme.views.size} views and $visibleElements visible elements")
    0
}.getOrElse {
    println("probe-theme: ${it.message}")
    1
}

private class ThemeFile(override val path: String) : EsDeThemeFile {
    private val contents by lazy { readFileBytes(path, 4 * 1024 * 1024)?.decodeToString() }
    override val isFile: Boolean get() = !contents.isNullOrEmpty()
    override val parent: EsDeThemeFile get() = ThemeFile(path.substringBeforeLast('/', ".").ifEmpty { "/" })
    override fun resolve(relativePath: String): EsDeThemeFile = ThemeFile(normalizeThemePath("$path/$relativePath"))
    override fun readText(): String = requireNotNull(contents) { "Could not read theme file: $path" }
}

private fun normalizeThemePath(path: String): String {
    val absolute = path.startsWith('/')
    val parts = mutableListOf<String>()
    for (part in path.split('/')) {
        when {
            part.isEmpty() || part == "." -> Unit
            part != ".." -> parts.add(part)
            parts.isNotEmpty() && parts.last() != ".." -> parts.removeAt(parts.lastIndex)
            !absolute -> parts.add(part)
        }
    }
    return (if (absolute) "/" else "") + parts.joinToString("/")
}

private fun openXml(text: String): EsDeXmlCursor {
    val reader = xmlStreaming.newReader(text, expandEntities = false)
    return object : EsDeXmlCursor {
        override var eventType = EsDeXmlEvent.OTHER
            private set
        override val name: String get() = reader.localName
        override val depth: Int get() = reader.depth
        override val text: String get() = reader.text
        override fun attribute(name: String): String? = reader.getAttributeValue(null, name)
        override fun next(): EsDeXmlEvent {
            eventType = when (reader.next()) {
                EventType.START_ELEMENT -> EsDeXmlEvent.START_TAG
                EventType.END_ELEMENT -> EsDeXmlEvent.END_TAG
                EventType.TEXT, EventType.CDSECT, EventType.IGNORABLE_WHITESPACE -> EsDeXmlEvent.TEXT
                EventType.ENTITY_REF -> if (reader.isKnownEntity) EsDeXmlEvent.TEXT else error("Unknown theme XML entity.")
                EventType.DOCDECL -> error("Document type declarations are unsupported in themes.")
                EventType.END_DOCUMENT -> EsDeXmlEvent.END_DOCUMENT
                else -> EsDeXmlEvent.OTHER
            }
            return eventType
        }
    }
}

package dev.mytop.pythia.ui

import androidx.compose.material3.Typography
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.platform.Typeface
import dev.droidtop.lib.ui.tokens.ThemePalette
import dev.droidtop.shell.gamepad.DroidtopTypography
import dev.droidtop.shell.gamepad.gamingTextureBrush
import dev.droidtop.shell.gamepad.isCapsOnlyFont
import dev.droidtop.shell.gamepad.withFamilies
import dev.droidtop.shell.gamepad.theme.EsDeViewLayer
import dev.droidtop.shell.gamepad.theme.EsDeViewLayers
import org.jetbrains.skia.Data
import org.jetbrains.skia.Font as SkiaFont
import org.jetbrains.skia.FontMgr
import org.jetbrains.skia.Image as SkiaImage
import dev.droidtop.library.theme.EsDeTheme
import dev.droidtop.library.theme.EsDeThemeFile
import dev.droidtop.library.theme.EsDeThemeReader
import dev.droidtop.library.theme.EsDeXmlCursor
import dev.droidtop.library.theme.EsDeXmlEvent
import dev.droidtop.library.theme.mapEsDeGamingPalette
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
    return PythiaThemeAppearance(palette, texture, typography)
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

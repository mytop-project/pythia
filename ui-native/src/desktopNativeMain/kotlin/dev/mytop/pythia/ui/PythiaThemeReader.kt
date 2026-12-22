package dev.mytop.pythia.ui

import dev.droidtop.library.theme.EsDeStaticImageArea
import dev.droidtop.library.theme.videoPosterArea
import dev.droidtop.library.theme.EsDeThemeView
import dev.droidtop.library.theme.EsDeCollectionKind
import dev.droidtop.library.theme.systemLogoPaths
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.platform.Typeface
import dev.droidtop.lib.ui.tokens.ThemePalette
import dev.droidtop.shell.gamepad.DroidtopTypography
import dev.droidtop.shell.gamepad.gamingTextureBrush
import dev.droidtop.shell.gamepad.isCapsOnlyFont
import dev.droidtop.shell.gamepad.withFamilies
import dev.droidtop.shell.gamepad.theme.navigationSoundPaths
import dev.droidtop.shell.gamepad.theme.EsDeTiledImage
import dev.droidtop.shell.gamepad.theme.esDeTileSize
import dev.droidtop.shell.gamepad.theme.EsDeSystemContext
import dev.droidtop.shell.gamepad.theme.EsDeThemedGamelistInfo
import dev.droidtop.shell.gamepad.theme.EsDeThemedRating
import dev.droidtop.shell.gamepad.theme.EsDeThemedBadges
import dev.droidtop.shell.gamepad.theme.EsDeThemedDateTime
import dev.droidtop.shell.gamepad.theme.EsDeGameSelections
import dev.droidtop.shell.gamepad.theme.EsDeThemeText
import dev.droidtop.shell.gamepad.theme.resolveThemeText
import dev.droidtop.shell.gamepad.theme.EsDeClockFace
import dev.droidtop.shell.gamepad.theme.formatEsDeClock
import dev.droidtop.shell.gamepad.theme.rememberEsDeClockEpochMillis
import dev.droidtop.shell.gamepad.theme.EsDeGradientImage
import dev.droidtop.shell.gamepad.theme.esDeImageGradient
import dev.droidtop.shell.gamepad.theme.esDeStaticImagePaint
import dev.droidtop.shell.gamepad.theme.playtimeLabel
import dev.droidtop.shell.gamepad.theme.positionOf
import dev.droidtop.shell.gamepad.theme.EsDeViewLayer
import dev.droidtop.shell.gamepad.theme.EsDeViewLayers
import org.jetbrains.skia.Data
import org.jetbrains.skia.Font as SkiaFont
import org.jetbrains.skia.FontMgr
import org.jetbrains.skia.Image as SkiaImage
import org.jetbrains.skia.Surface
import org.jetbrains.skia.svg.SVGDOM
import dev.droidtop.library.theme.EsDeTheme
import dev.droidtop.library.theme.EsDeImageTypes
import dev.droidtop.library.theme.EsDeThemeElement
import dev.droidtop.library.theme.EsDeThemeFile
import dev.droidtop.library.theme.boolOrNull
import dev.droidtop.library.theme.esDeScopeAllows
import dev.droidtop.library.theme.esDeImageArea
import dev.droidtop.library.theme.floatOrNull
import dev.droidtop.library.theme.pairOrNull
import dev.droidtop.library.theme.pathOrNull
import dev.droidtop.library.theme.primaryListElement
import dev.droidtop.library.theme.uintOrNull
import dev.droidtop.library.theme.strOrNull
import dev.droidtop.library.theme.EsDeThemeCapabilities
import dev.droidtop.library.theme.gamingThemeDisplayName
import dev.droidtop.library.theme.EsDeThemeReader
import dev.droidtop.library.theme.EsDeTransitionAnimation
import dev.droidtop.library.theme.EsDeViewTransition
import dev.droidtop.library.theme.resolveTransitions
import dev.droidtop.library.theme.EsDeThemeValue
import dev.droidtop.library.theme.EsDeXmlCursor
import dev.droidtop.library.theme.EsDeXmlEvent
import dev.droidtop.library.theme.esDeColorSchemeForAppearance
import dev.droidtop.library.theme.mapEsDeGamingPalette
import dev.mytop.pythia.ui.backend.Card
import nl.adaptivity.xmlutil.EventType
import nl.adaptivity.xmlutil.xmlStreaming
import kotlinx.datetime.toLocalDateTime
import kotlin.math.roundToLong
import kotlin.math.roundToInt
import kotlin.time.Instant

internal fun readPythiaTheme(
    path: String,
    screenAspectRatio: Float? = null,
    systemId: String? = null,
    systemName: String? = null,
    collectionKind: EsDeCollectionKind = EsDeCollectionKind.NONE,
    colorScheme: String? = null,
    onCapabilities: ((EsDeThemeCapabilities) -> Unit)? = null,
): EsDeTheme {
    val locale = listOf("LC_ALL", "LC_MESSAGES", "LANG")
        .firstNotNullOfOrNull { environmentVariable(it)?.takeIf(String::isNotBlank) }
        ?.substringBefore('.')?.substringBefore('@')
        ?.replace('-', '_')?.takeUnless { it == "C" || it == "POSIX" }
        ?: "en_US"
    val reader = EsDeThemeReader(::openXml) { locale.substringBefore('_') to locale.substringAfter('_', "") }
    val rootTheme = ThemeFile(path)
    val root = rootTheme.parent
    val collectionTheme = systemId?.takeIf { collectionKind != EsDeCollectionKind.NONE }
        ?.let { root.resolve("$it/theme.xml") }?.takeIf { it.isFile }
    return reader.parseWithCapabilities(
        collectionTheme ?: rootTheme,
        systemTheme = systemId,
        screenAspectRatio = screenAspectRatio,
        deviceLocale = locale,
        systemFullName = systemName,
        collectionKind = collectionKind,
        themeRootDir = root,
        colorSchemeOverride = colorScheme,
        onCapabilities = onCapabilities,
    )
}

internal data class PythiaThemeAppearance(
    val palette: ThemePalette,
    val texture: Brush?,
    val typography: Typography,
    val backdrops: Map<String, List<ThemeBackdropLayer>>,
    val views: Map<String, EsDeThemeView>,
    val transitions: Map<EsDeViewTransition, EsDeTransitionAnimation>,
    val navigationCues: Map<String, String>,
    val displayName: String,
    /** The colour scheme the theme was read with, picked for the appearance; null is the theme's first. */
    val colorScheme: String? = null,
)

/**
 * Reads the theme at [path] for the desktop's appearance ([light]): with the first colour scheme whose ground is that
 * appearance's (the rule OniiDroid uses, `esDeColorSchemeForAppearance`), else the theme's first scheme, whose palette
 * is then derived for the appearance. Pythia has no per-theme scheme choice yet, so the appearance always decides.
 */
internal fun loadPythiaThemeAppearance(path: String, aspectRatio: Float?, light: Boolean? = null): PythiaThemeAppearance {
    var capabilities: EsDeThemeCapabilities? = null
    val assets = mutableMapOf<String, ByteArray?>()
    val isFile = { asset: String ->
        assets.getOrPut(asset) { readFileBytes(asset, 4 * 1024 * 1024) }?.isNotEmpty() == true
    }
    val first = readPythiaTheme(path, aspectRatio) { capabilities = it }
    val parsed = mutableMapOf<String, EsDeTheme>()
    val schemes = capabilities?.colorSchemes.orEmpty()
    schemes.firstOrNull()?.let { parsed[it] = first }
    val colorScheme = light?.let { wanted ->
        esDeColorSchemeForAppearance(schemes, wanted) { scheme ->
            runCatching {
                parsed.getOrPut(scheme) { readPythiaTheme(path, aspectRatio, colorScheme = scheme) }
            }.getOrNull()?.let { mapEsDeGamingPalette(it, isFile = isFile) }
        }
    }
    val theme = colorScheme?.let(parsed::get) ?: first
    val palette = mapEsDeGamingPalette(theme, light = light, isFile = isFile)
    val texture = palette.textureImagePath?.let { path ->
        assets[path]?.let { decodeThemeArtwork(path, it, maxSide = 1_024) }?.let(::gamingTextureBrush)
    }
    val body = palette.bodyFontPath?.let { loadThemeFont(it, assets[it], measureCaps = true) }
    val display = if (palette.displayFontPath == palette.bodyFontPath) body
    else palette.displayFontPath?.let { loadThemeFont(it, assets[it], measureCaps = false) }
    val typography = DroidtopTypography.withFamilies(body?.family, display?.family, capsOnly = body?.capsOnly == true)
    val backdropFonts = mutableMapOf<String, FontFamily?>()
    val backdropBitmaps = mutableMapOf<String, ImageBitmap?>()
    val backdrops = theme.views.filterKeys { it == "system" || it == "gamelist" }.mapValues { (_, view) ->
        loadPythiaThemeLayers(
            view,
            bitmapForPath = { asset ->
                backdropBitmaps.getOrPut(asset) {
                    assets.getOrPut(asset) { readFileBytes(asset, 4 * 1024 * 1024) }?.let { decodeThemeArtwork(asset, it) }
                }
            },
            fontForPath = { asset ->
                backdropFonts.getOrPut(asset) {
                    loadThemeFont(asset, assets.getOrPut(asset) { readFileBytes(asset, 4 * 1024 * 1024) }, false)?.family
                }
            },
        )
    }
    val transitions = capabilities.resolveTransitions()
    val normalizedPath = path.replace('\\', '/')
    val filename = normalizedPath.substringAfterLast('/')
    val themeId = if (filename.equals("theme.xml", ignoreCase = true)) {
        normalizedPath.substringBeforeLast('/', "").substringAfterLast('/').ifBlank { filename }
    } else {
        filename.substringBeforeLast('.')
    }
    return PythiaThemeAppearance(
        palette, texture, typography, backdrops, theme.views, transitions, navigationSoundPaths(theme),
        gamingThemeDisplayName(themeId, capabilities?.themeName),
        colorScheme,
    )
}

internal fun loadPythiaThemeLayers(
    view: EsDeThemeView,
    bitmapForPath: (String) -> ImageBitmap?,
    fontForPath: (String) -> FontFamily?,
): List<ThemeBackdropLayer> {
    val layers = EsDeViewLayers(view)
    return listOf(EsDeViewLayer.BELOW_PRIMARY, EsDeViewLayer.ABOVE_PRIMARY, EsDeViewLayer.WINDOW)
        .flatMap { pass -> layers.elements(pass).map { element -> pass to element } }
        .filter { (_, element) ->
            when (element.type) {
                "image" -> true
                "clock", "systemstatus", "gamelistinfo", "rating", "badges", "video" -> true
                "datetime" -> element.strOrNull("metadata") in listOf("lastplayed", "releasedate")
                "text" -> element.strOrNull("metadata") in listOf(null, "name", "favorite", "playtime", "description", "developer", "publisher", "genre") ||
                    element.strOrNull("systemdata") != null
                else -> false
            }
        }
        .mapNotNull { (pass, element) ->
            if (element.type == "rating" || element.type == "badges") {
                val iconProperties = if (element.type == "rating") listOf("filledPath", "unfilledPath") else listOf("badge_favorite")
                val icons = iconProperties.mapNotNull(element::pathOrNull).distinct()
                    .mapNotNull { path -> bitmapForPath(path)?.let { path to it } }.toMap()
                return@mapNotNull ThemeBackdropLayer(element, pass = pass, icons = icons)
            }
            if (element.type in setOf("text", "clock", "systemstatus", "gamelistinfo", "datetime")) {
                val font = element.pathOrNull("fontPath")?.let(fontForPath)
                return@mapNotNull ThemeBackdropLayer(element, font = font, pass = pass)
            }
            if (element.type == "video") {
                val mediaTypes = EsDeImageTypes.forVideoElement(element.strOrNull("imageType"))
                val selectorEntry = element.uintOrNull("gameselectorEntry")
                val defaults = listOfNotNull(element.pathOrNull("default"), element.pathOrNull("defaultImage"))
                val bitmap = when {
                    mediaTypes.isNotEmpty() -> defaults.firstNotNullOfOrNull(bitmapForPath)
                    selectorEntry != null -> null
                    else -> (defaults + listOfNotNull(element.pathOrNull("path"))).firstNotNullOfOrNull(bitmapForPath)
                }
                val roles = if (mediaTypes.isEmpty() && selectorEntry != null) listOf("cover") else mediaTypes
                return@mapNotNull ThemeBackdropLayer(element, bitmap, roles, pass = pass)
            }
            val gradient = esDeImageGradient(element)
            val mediaTypes = EsDeImageTypes.forImageElement(element.strOrNull("imageType")).takeIf { gradient == null }.orEmpty()
            val paths = when {
                gradient != null -> listOfNotNull(element.pathOrNull("path"))
                mediaTypes.isNotEmpty() -> listOfNotNull(element.pathOrNull("default"))
                else -> listOfNotNull(element.pathOrNull("path"), element.pathOrNull("default"))
            }
            val bitmap = paths.firstNotNullOfOrNull(bitmapForPath)
            if (gradient == null && bitmap == null && mediaTypes.isEmpty()) null else ThemeBackdropLayer(element, bitmap, mediaTypes, pass = pass)
        }
}

internal data class ThemeBackdropLayer(
    val element: EsDeThemeElement,
    val bitmap: ImageBitmap? = null,
    val mediaTypes: List<String> = emptyList(),
    val font: FontFamily? = null,
    val pass: EsDeViewLayer,
    val icons: Map<String, ImageBitmap> = emptyMap(),
)

internal data class PythiaThemeSource(val path: String, val aspectRatio: Float?, val colorScheme: String? = null) {
    fun systemTheme(systemId: String?, label: String): EsDeTheme? = runCatching {
        readPythiaTheme(
            path = path,
            screenAspectRatio = aspectRatio,
            systemId = systemId ?: "auto-allgames",
            systemName = label,
            collectionKind = if (systemId == null) EsDeCollectionKind.AUTO else EsDeCollectionKind.NONE,
            colorScheme = colorScheme,
        )
    }.getOrNull()
}

internal data class PythiaGamelistAppearance(
    val view: EsDeThemeView,
    val layers: List<ThemeBackdropLayer>,
)

internal fun PythiaThemeSource.gamelistAppearance(systemId: String?, label: String): PythiaGamelistAppearance? {
    val view = systemTheme(systemId, label)?.views?.get("gamelist") ?: return null
    val images = mutableMapOf<String, ImageBitmap?>()
    val fonts = mutableMapOf<String, FontFamily?>()
    val layers = loadPythiaThemeLayers(
        view,
        bitmapForPath = { path -> images.getOrPut(path) { loadThemedHomeImage(path) } },
        fontForPath = { path -> fonts.getOrPut(path) { loadPythiaThemeFont(path) } },
    )
    return PythiaGamelistAppearance(view, layers)
}

internal fun loadThemedHomeImage(path: String): ImageBitmap? =
    readFileBytes(path, 4 * 1024 * 1024)?.let { decodeThemeArtwork(path, it) }

private fun decodeThemeArtwork(path: String, bytes: ByteArray, maxSide: Int = 4_096): ImageBitmap? = runCatching {
    if (path.endsWith(".svg", ignoreCase = true)) return@runCatching decodeThemeSvg(bytes, maxSide)
    val image = SkiaImage.makeFromEncoded(bytes)
    try {
        if (image.width in 1..maxSide && image.height in 1..maxSide) image.toComposeImageBitmap() else null
    } finally {
        image.close()
    }
}.getOrNull()

@Suppress("DEPRECATION")
private fun decodeThemeSvg(bytes: ByteArray, maxSide: Int): ImageBitmap? {
    val data = Data.makeFromBytes(bytes)
    try {
        val document = SVGDOM(data)
        try {
            val root = document.root ?: return null
            val intrinsic = document.containerSize
            val viewBox = root.viewBox
            val width = intrinsic.x.takeIf { it.isFinite() && it > 0f }
                ?: viewBox?.width?.takeIf { it.isFinite() && it > 0f } ?: 300f
            val height = intrinsic.y.takeIf { it.isFinite() && it > 0f }
                ?: viewBox?.height?.takeIf { it.isFinite() && it > 0f } ?: 150f
            val longest = maxOf(width, height)
            val target = longest.coerceIn(256f, minOf(maxSide, 2_048).toFloat())
            val scale = target / longest
            val surface = Surface.makeRasterN32Premul(
                (width * scale).roundToInt().coerceAtLeast(1),
                (height * scale).roundToInt().coerceAtLeast(1),
            )
            try {
                document.setContainerSize(width, height)
                surface.canvas.scale(scale, scale)
                document.render(surface.canvas)
                val snapshot = surface.makeImageSnapshot()
                try {
                    return snapshot.toComposeImageBitmap()
                } finally {
                    snapshot.close()
                }
            } finally {
                surface.close()
            }
        } finally {
            document.close()
        }
    } finally {
        data.close()
    }
}

internal data class ThemeGameMetadata(
    val gameId: String,
    val values: Map<String, String>,
    val rating: Float?,
    val releaseYear: Int?,
)

@Composable
internal fun PythiaThemeBackdrop(
    layers: List<ThemeBackdropLayer>,
    width: Dp,
    height: Dp,
    connection: PythiaConnection,
    games: EsDeGameSelections<Card>,
    menuOpen: Boolean,
    system: EsDeSystemContext?,
    modifier: Modifier = Modifier,
    gameMetadata: ThemeGameMetadata? = null,
) {
    Box(modifier.fillMaxSize().clipToBounds()) {
        layers.forEach { layer ->
            val (element, bitmap, mediaTypes, font) = layer
            if (element.type == "clock" || element.type == "systemstatus" || !esDeScopeAllows(element, menuOpen)) return@forEach
            if (element.type == "gamelistinfo") {
                if (system != null) {
                    EsDeThemedGamelistInfo(element, width, height, system.gameCount, system.favoriteCount, font)
                }
                return@forEach
            }
            val index = element.uintOrNull("gameselectorEntry") ?: 0L
            val selection = games.forElement(element)
            val game = index.takeIf { it in 0L until selection.size.toLong() }?.let { selection[it.toInt()] }
            if (element.type == "datetime") {
                val epochSeconds = if (element.strOrNull("metadata") == "lastplayed") {
                    game?.lastPlayed ?: 0L
                } else 0L
                EsDeThemedDateTime(
                    element, width, height, epochSeconds, font,
                    releaseYear = gameMetadata?.takeIf { it.gameId == game?.id }?.releaseYear
                        ?: game?.year?.toString()?.toIntOrNull(),
                    formatDate = ::formatPythiaEsDeDate,
                )
                return@forEach
            }
            if (element.type == "badges") {
                if (game?.favourite == true) {
                    EsDeThemedBadges(
                        element, width, height, recordedSlots = setOf("favorite"),
                        hasArtwork = layer.icons::containsKey,
                    ) { request ->
                        layer.icons[request.path]?.let { PythiaThemePrimaryImage(it, request) }
                    }
                }
                return@forEach
            }
            if (element.type == "rating") {
                val rating = gameMetadata?.takeIf { it.gameId == game?.id }?.rating ?: return@forEach
                val icons = layer.icons
                val filled = element.pathOrNull("filledPath")
                val unfilled = element.pathOrNull("unfilledPath")
                val useIcons = filled != null && unfilled != null && filled in icons && unfilled in icons
                EsDeThemedRating(element, width, height, rating, useThemeIcons = useIcons) { path, quality, modifier ->
                    icons[path]?.let { image ->
                        val painter = remember(image, quality) { BitmapPainter(image, filterQuality = quality) }
                        Image(painter, null, modifier = modifier, contentScale = ContentScale.Fit)
                    }
                }
                return@forEach
            }
            if (element.type == "text") {
                val metadata = element.strOrNull("metadata")
                val value = when (metadata) {
                    "name" -> game?.title
                    "favorite" -> game?.let { if (it.favourite) "yes" else "no" }
                    "playtime" -> game?.let {
                        val seconds = it.playtimeHours.takeIf { hours -> hours.isFinite() && hours > 0 }
                            ?.let { hours -> (hours * 3_600).roundToLong() } ?: 0L
                        playtimeLabel(seconds, it.lastPlayed?.times(1_000L), it.playcount)
                    }
                    else -> gameMetadata?.takeIf { it.gameId == game?.id }?.let { detail -> metadata?.let(detail.values::get) }
                }
                val text = element.resolveThemeText(value, system) ?: return@forEach
                EsDeThemeText(element, width, height, text, fontFamily = font, resetKey = game?.id ?: system?.name)
                return@forEach
            }
            val videoPoster = element.type == "video"
            val gradient = if (videoPoster) null else esDeImageGradient(element)
            val area = if (videoPoster) element.videoPosterArea(width.value, height.value) else {
                esDeImageArea(
                    element.pairOrNull("size"), element.pairOrNull("maxSize"), element.pairOrNull("cropSize"),
                    width.value, height.value,
                )
            }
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
                val role = game?.let { card ->
                    mediaTypes.firstNotNullOfOrNull { type ->
                        pythiaArtworkRoles(type).firstOrNull { card.canRequestThemeArtwork(it) && it !in failed }
                    }
                }
                if (role != null && game != null) {
                    GameCover(
                        connection, game.id, role = role,
                        onImageUnavailable = { failed = failed + role },
                        imageContent = { image -> PythiaThemeBitmap(element, width, height, area, opacity, image) },
                    )
                } else if (bitmap != null) {
                    PythiaThemeBitmap(element, width, height, area, opacity, bitmap)
                }
            }
        }
    }
}

@Composable
private fun PythiaThemeBitmap(
    element: EsDeThemeElement,
    width: Dp,
    height: Dp,
    area: EsDeStaticImageArea,
    opacity: Float,
    bitmap: ImageBitmap,
) {
    if (element.type == "image" && element.boolOrNull("tile") == true) {
        val declared = element.pairOrNull("tileSize")
        val tileSize = with(LocalDensity.current) {
            esDeTileSize(
                declared?.let { (width * it.x.coerceIn(0f, 1f)).toPx() },
                declared?.let { (height * it.y.coerceIn(0f, 1f)).toPx() },
                bitmap.width.toFloat(),
                bitmap.height.toFloat(),
            )
        }
        if (tileSize != null) {
            val paint = esDeStaticImagePaint(element, width, height, area, intrinsic = null)
            EsDeTiledImage(
                element, bitmap, paint.modifier, opacity, paint.colorFilter,
                tileWidthPx = tileSize.first, tileHeightPx = tileSize.second,
            )
            return
        }
    }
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

@Composable
internal fun PythiaThemeClocks(layers: List<ThemeBackdropLayer>, width: Dp, height: Dp, menuOpen: Boolean) {
    val clocks = layers.filter { it.element.type == "clock" && esDeScopeAllows(it.element, menuOpen) }
    if (clocks.isEmpty()) return
    val nowMillis by rememberEsDeClockEpochMillis()
    for ((element, _, _, font) in clocks) {
        val format = element.strOrNull("format") ?: "%H:%M"
        EsDeClockFace(element, width, height, formatPythiaEsDeDate(nowMillis / 1_000L, format), font)
    }
}

internal fun formatPythiaEsDeDate(epochSeconds: Long, format: String): String {
    val time = Instant.fromEpochSeconds(epochSeconds).toLocalDateTime(pythiaTimeZone)
    fun two(value: Int) = value.toString().padStart(2, '0')
    fun displayName(name: String) = name.lowercase().replaceFirstChar { it.uppercaseChar() }
    return formatEsDeClock(format) { token ->
        when (token) {
            'H' -> two(time.hour)
            'I' -> two((time.hour + 11) % 12 + 1)
            'M' -> two(time.minute)
            'S' -> two(time.second)
            'p' -> if (time.hour < 12) "AM" else "PM"
            'Y' -> time.year.toString()
            'y' -> two(time.year % 100)
            'm' -> two(time.month.ordinal + 1)
            'd' -> two(time.day)
            'A' -> displayName(time.dayOfWeek.name)
            'a' -> displayName(time.dayOfWeek.name).take(3)
            'B' -> displayName(time.month.name)
            'b' -> displayName(time.month.name).take(3)
            else -> null
        }
    }
}

/** The card snapshot reports cover availability. Other artwork is discovered on demand. */
internal fun Card.canRequestThemeArtwork(role: String): Boolean = role != "cover" || role in art

internal fun pythiaArtworkRoles(type: String): List<String> = when (type) {
    "cover" -> listOf("cover")
    "marquee" -> listOf("logo")
    "fanart" -> listOf("background")
    "screenshot" -> listOf("screenshot")
    "image" -> listOf("screenshot", "cover")
    else -> emptyList()
}

internal fun loadPythiaThemeFont(element: EsDeThemeElement): FontFamily? =
    element.pathOrNull("fontPath")?.let { path ->
        loadPythiaThemeFont(path)
    }

internal fun loadPythiaThemeFont(path: String): FontFamily? =
    loadThemeFont(path, readFileBytes(path, 4 * 1024 * 1024), measureCaps = false)?.family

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

internal fun probeGamingTheme(path: String, expectAssets: Boolean = false): Int = runCatching {
    var capabilities: EsDeThemeCapabilities? = null
    val theme = readPythiaTheme(path) { capabilities = it }
    val transitions = capabilities.resolveTransitions()
    val navigationCues = navigationSoundPaths(theme)
    if (navigationCues.isNotEmpty()) println("probe-theme: navigation cues=${navigationCues.keys.joinToString()}")
    transitions.forEach { (view, animation) ->
        println("probe-theme: ${view.tag}=${animation.name.lowercase()}")
    }
    val visibleElements = theme.views.values.sumOf { EsDeViewLayers(it).elements(EsDeViewLayer.ALL).size }
    check(visibleElements > 0) { "No visible view elements were read." }
    if (expectAssets) {
        val appearance = loadPythiaThemeAppearance(path, aspectRatio = 16f / 9f)
        check(appearance.palette.declared) { "The theme fixture did not produce a declared palette." }
        check(appearance.texture != null) { "The theme fixture texture could not be decoded." }
        val primary = checkNotNull(theme.views["system"]?.primaryListElement()) { "No primary browser was read." }
        check(loadPythiaThemeFont(primary) != null) { "No primary browser font was decoded." }
        val systemTheme = checkNotNull(PythiaThemeSource(path, 16f / 9f).systemTheme("fixture", "Fixture"))
        val systemLayers = loadPythiaThemeLayers(
            checkNotNull(systemTheme.views["system"]), ::loadThemedHomeImage, ::loadPythiaThemeFont,
        )
        check(systemLayers.any { it.element.strOrNull("text") == "Fixture" && it.pass == EsDeViewLayer.ABOVE_PRIMARY }) {
            "No per-system foreground label was read."
        }
        val gamelist = checkNotNull(PythiaThemeSource(path, 16f / 9f).gamelistAppearance("fixture", "Fixture"))
        check(gamelist.view.primaryListElement()?.type == "textlist") { "No per-system game browser was read." }
        check(gamelist.layers.any { it.element.strOrNull("text") == "Fixture" }) { "No per-system game list title was read." }
        check(gamelist.layers.any { it.element.type == "image" && it.bitmap != null }) { "No per-system game list artwork was decoded." }
        check(gamelist.layers.any { it.element.type == "gamelistinfo" && it.font != null }) { "No game list info layer was read." }
        check(gamelist.layers.any { it.element.type == "rating" && it.icons.size == 2 }) { "No rating icon pair was decoded." }
        check(gamelist.layers.any { it.element.type == "datetime" && it.font != null }) { "No last-played date layer was read." }
        check(gamelist.layers.any { it.element.type == "badges" && it.icons.isNotEmpty() }) { "No favorite badge icon was decoded." }
        val logo = systemTheme.systemLogoPaths().firstOrNull()?.takeIf { it.endsWith("/fixture.svg") }
        val image = checkNotNull(logo?.let(::loadThemedHomeImage)) { "No system-specific SVG logo was decoded." }
        check(image.width == image.height * 2) { "The SVG logo's aspect ratio changed." }
        val pixels = image.toPixelMap()
        check(pixels[image.width / 2, image.height / 2].red > 0.9f && pixels[0, 0].alpha == 0f) {
            "The SVG logo did not render its expected fill and transparent margin."
        }
        val layers = appearance.backdrops["system"].orEmpty()
        check(layers.any { it.element.type == "image" && it.bitmap != null }) { "No backdrop image was decoded." }
        check(layers.any { it.element.type == "text" && it.font != null }) { "No backdrop font was decoded." }
        check(layers.any { it.element.type == "clock" && it.font != null && it.pass == EsDeViewLayer.WINDOW }) {
            "No window clock font was decoded."
        }
        check(layers.any { it.element.type == "systemstatus" && it.pass == EsDeViewLayer.WINDOW }) {
            "No window system status was read."
        }
        check(layers.any { it.element.type == "text" && it.pass == EsDeViewLayer.ABOVE_PRIMARY }) {
            "No foreground text layer was read."
        }
    }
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

package dev.mytop.pythia.ui

import dev.droidtop.library.theme.EsDeTheme
import dev.droidtop.library.theme.EsDeThemeFile
import dev.droidtop.library.theme.EsDeThemeReader
import dev.droidtop.library.theme.EsDeXmlCursor
import dev.droidtop.library.theme.EsDeXmlEvent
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

internal fun probeGamingTheme(path: String): Int = runCatching {
    val theme = readPythiaTheme(path)
    check(theme.views.values.any { it.elements.isNotEmpty() }) { "No view elements were read." }
    println("probe-theme: read ${theme.views.size} views and ${theme.variables.size} variables")
    0
}.getOrElse {
    println("probe-theme: ${it.message}")
    1
}

private class ThemeFile(override val path: String) : EsDeThemeFile {
    private val contents by lazy { readTextFile(path) }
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

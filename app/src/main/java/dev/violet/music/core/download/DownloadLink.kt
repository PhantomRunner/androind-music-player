package dev.violet.music.core.download

import java.net.IDN
import java.net.URL
import java.net.URLDecoder

private const val MAX_NAME_BYTES = 200
private val LINK = Regex("""https?://[^\s<>"]+""", RegexOption.IGNORE_CASE)
private val EXTENDED_NAME = Regex("""filename\*\s*=\s*"?([\w-]+)'[^']*'([^;"]+)""", RegexOption.IGNORE_CASE)
private val PLAIN_NAME = Regex("""filename\s*=\s*(?:"([^"]*)"|([^;]+))""", RegexOption.IGNORE_CASE)

/** These name the program that sent the file, not the file. */
private val REPLACED_EXTENSIONS = setOf("php", "asp", "aspx", "html", "htm", "cgi", "bin", "tmp", "mp4")

/** The first web address in a pasted or shared text, or null. */
fun findLink(text: String): String? {
    val found = LINK.find(text)?.value ?: return null
    val closing = if ('(' in found) "" else ")"
    return secureLink(found.trimEnd { it in ".,;!?'»]$closing" })
}

/** Android does not let this app use plain HTTP, and most sites answer both ways. */
internal fun secureLink(link: String): String? = runCatching {
    val url = URL(link)
    require(url.protocol.lowercase() in setOf("http", "https") && url.host.isNotEmpty())
    val port = if (url.port == -1) "" else ":${url.port}"
    "https://" + IDN.toASCII(url.host) + port + escape(url.file)
}.getOrNull()

/** Browsers also copy addresses with letters that may not appear in a request. */
private fun escape(path: String) = buildString {
    for (byte in path.toByteArray()) {
        val code = byte.toInt() and 0xFF
        if (code in 0x21..0x7E && code.toChar() !in "\"<>\\^`{|}") append(code.toChar()) else append("%%%02X".format(code))
    }
}

/** The name from the answer of the server, or else from the address. */
internal fun announcedName(disposition: String?, url: String): String {
    val header = disposition.orEmpty()
    val name = EXTENDED_NAME.find(header)?.let { decode(it.groupValues[2].trim(), it.groupValues[1]) }
        ?: PLAIN_NAME.find(header)?.let { decode(restoreUtf8(it.groupValues[1].ifEmpty { it.groupValues[2].trim() })) }
        ?: decode(runCatching { URL(url).path }.getOrDefault("").trimEnd('/').substringAfterLast('/'))
    // Some servers send the whole path of the file.
    return name.substringAfterLast('/').substringAfterLast('\\')
}

private fun decode(text: String, charset: String = "UTF-8") =
    runCatching { URLDecoder.decode(text.replace("+", "%2B"), charset) }.getOrDefault(text)

/** Headers are read as Latin-1, although servers put UTF-8 there. */
private fun restoreUtf8(text: String): String {
    if (text.all { it.code < 0x80 } || text.any { it.code > 0xFF }) return text
    val restored = String(text.toByteArray(Charsets.ISO_8859_1), Charsets.UTF_8)
    return if ('\uFFFD' in restored) text else restored
}

/** A name for the saved file whose extension matches its content. */
internal fun fileName(name: String, kind: FileKind): String {
    val extension = name.substringAfterLast('.', "").lowercase()
    val known = extension in kind.extensions
    val base = if (known || extension in REPLACED_EXTENSIONS) name.substringBeforeLast('.') else name
    return cleanName(base).ifEmpty { "track" } + "." + if (known) extension else kind.extensions.first()
}

/** Suits every Android file system and leaves room for an extension. */
internal fun cleanName(name: String): String {
    val allowed = String(CharArray(name.length) { if (name[it].isISOControl() || name[it] in "\\/:*?\"<>|") ' ' else name[it] })
    var clean = allowed.replace(Regex("\\s+"), " ").trim(' ', '.')
    while (clean.toByteArray().size > MAX_NAME_BYTES) clean = clean.dropLast(if (clean.last().isLowSurrogate()) 2 else 1)
    return clean.trim(' ', '.')
}

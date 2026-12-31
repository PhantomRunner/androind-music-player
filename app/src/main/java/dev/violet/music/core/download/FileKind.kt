package dev.violet.music.core.download

import java.io.InputStream

/** How many first bytes are enough to recognise a file. */
internal const val HEAD_BYTES = 1024

/** What a file is. The first name extension is the one given to files without a suitable one. */
enum class FileKind(internal val mime: String?, internal vararg val extensions: String) {
    MP3("audio/mpeg", "mp3"),
    M4A("audio/mp4", "m4a", "m4b"),
    AAC("audio/aac", "aac"),
    FLAC("audio/flac", "flac"),
    OGG("audio/ogg", "ogg", "opus", "oga"),
    WAV("audio/x-wav", "wav"),
    ZIP(null, "zip"),
    WEB_PAGE(null),
    OTHER(null);

    val audio get() = mime != null
}

/** Judges by the content, because servers often name the type wrongly or send a page instead of the file. */
internal fun kindOf(head: ByteArray, name: String = "", type: String? = null): FileKind {
    fun has(text: String, at: Int = 0) = head.size >= at + text.length && text.indices.all { head[at + it].toInt() == text[it].code }
    val extension = name.substringAfterLast('.', "").lowercase()
    // Some MP3 files start with empty padding.
    val start = head.indexOfFirst { it.toInt() != 0 }.coerceAtLeast(0)
    val first = head.getOrElse(start) { 0 }.toInt() and 0xFF
    val second = head.getOrElse(start + 1) { 0 }.toInt() and 0xFF
    return when {
        has("PK\u0003\u0004") -> FileKind.ZIP
        has("fLaC") -> FileKind.FLAC
        has("OggS") -> FileKind.OGG
        has("RIFF") && has("WAVE", 8) -> FileKind.WAV
        // The same container holds video, so only a name or a type that says audio is trusted.
        has("ftyp", 4) ->
            if (has("M4A", 8) || has("M4B", 8) || extension in FileKind.M4A.extensions || type.orEmpty().startsWith("audio/")) FileKind.M4A
            else FileKind.OTHER
        has("ID3", start) -> FileKind.MP3
        first == 0xFF && second and 0xE0 == 0xE0 -> if (second and 0x06 == 0) FileKind.AAC else FileKind.MP3
        type.orEmpty().startsWith("text/html") || looksLikePage(head) -> FileKind.WEB_PAGE
        else -> FileKind.OTHER
    }
}

private fun looksLikePage(head: ByteArray): Boolean {
    val text = String(head, Charsets.UTF_8).trimStart('\uFEFF', ' ', '\t', '\r', '\n').lowercase()
    return text.startsWith("<!doctype html") || text.startsWith("<html") || (text.startsWith("<") && "<html" in text)
}

internal fun InputStream.readHead(): ByteArray {
    val head = ByteArray(HEAD_BYTES)
    var size = 0
    while (size < head.size) {
        val count = read(head, size, head.size - size)
        if (count < 0) break
        size += count
    }
    return head.copyOf(size)
}

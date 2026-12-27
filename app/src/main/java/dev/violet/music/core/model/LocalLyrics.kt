package dev.violet.music.core.model

data class TimedLyric(val positionMs: Long, val text: String)

data class LocalLyrics(
    val lines: List<TimedLyric> = emptyList(),
    val plainText: String = "",
) {
    val isEmpty get() = lines.none { it.text.isNotEmpty() } && plainText.isBlank()

    fun lineAt(positionMs: Long): Int =
        lines.binarySearchBy(positionMs, selector = TimedLyric::positionMs).let { index ->
            if (index >= 0) index else -index - 2
        }
}

data class TrackLyrics(val lyrics: LocalLyrics, val embedded: Boolean)

private val timestamp = Regex("\\[(\\d{1,3}):([0-5]?\\d)(?:[.:](\\d{1,3}))?\\]")
private val offsetTag = Regex("\\[offset:\\s*([+-]?\\d+)\\s*\\]", RegexOption.IGNORE_CASE)
private val metadataTag = Regex("\\[(?:ar|al|ti|au|by|length|re|ve|id):[^\\]]*\\]", RegexOption.IGNORE_CASE)
private val wordTag = Regex("<\\d{1,3}:[0-5]?\\d[.:]\\d{1,3}>")

fun parseLocalLyrics(input: String): LocalLyrics {
    var offsetMs = 0L
    val timed = mutableListOf<TimedLyric>()
    val plain = mutableListOf<String>()
    for (line in input.trimStart('\uFEFF').lineSequence()) {
        val text = line.trim()
        val offset = offsetTag.matchEntire(text)
        if (offset != null) {
            offsetMs = offset.groupValues[1].toIntOrNull()?.toLong() ?: offsetMs
            continue
        }
        if (metadataTag.matches(text)) continue
        var start = 0
        val positions = mutableListOf<Long>()
        while (true) {
            val time = timestamp.find(text, start)?.takeIf { it.range.first == start } ?: break
            val (minutes, seconds, fraction) = time.destructured
            positions += minutes.toLong() * 60_000 + seconds.toLong() * 1_000 +
                fraction.padEnd(3, '0').toLong()
            start = time.range.last + 1
        }
        if (positions.isEmpty()) plain += line
        else {
            val words = text.substring(start).replace(wordTag, "").trim()
            for (position in positions) timed += TimedLyric(position, words)
        }
    }
    if (timed.none { it.text.isNotEmpty() }) return LocalLyrics(plainText = plain.joinToString("\n").trim())
    val lines = timed
        .groupBy { (it.positionMs - offsetMs).coerceAtLeast(0) }
        .toSortedMap()
        .map { (position, lyric) ->
            TimedLyric(position, lyric.map(TimedLyric::text).filter(String::isNotEmpty).joinToString("\n"))
        }
    return LocalLyrics(lines)
}

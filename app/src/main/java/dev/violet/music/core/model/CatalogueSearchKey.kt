package dev.violet.music.core.model

import java.text.Normalizer
import java.util.Locale

private val marks = Regex("\\p{M}+")
private val spacing = Regex("[\\s\\p{Z}]+")

fun catalogueSearchKey(text: String): String =
    Normalizer.normalize(text.uppercase(Locale.ROOT).lowercase(Locale.ROOT), Normalizer.Form.NFKD)
        .replace('ς', 'σ')
        .replace(marks, "")
        .replace(spacing, " ")
        .trim()

internal fun catalogueNameMatch(query: String, name: String): Int {
    val normalized = catalogueSearchKey(name)
    return when {
        normalized == query -> 0
        normalized.startsWith(query) -> 1
        else -> 2
    }
}

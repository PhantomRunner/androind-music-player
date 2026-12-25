package dev.violet.music.core.transfer

import java.util.Locale
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

data class PlaylistImportFile(val name: String, val text: String)

object PlaylistImportParser {
    fun parse(files: List<PlaylistImportFile>): List<ImportedPlaylist> {
        require(files.isNotEmpty()) { "No files selected" }
        val csvs = files.filter { it.name.endsWith(".csv", ignoreCase = true) }
            .associateWith { CsvTable(readCsv(it.text)) }
        val youtubeLibrary = linkedMapOf<String, ImportedTrack>()
        for ((_, table) in csvs.filterValues { it.isYoutubeLibrary }) {
            for (row in table.rows) {
                val id = table.get(row, "video id") ?: continue
                youtubeLibrary[id] = youtubeTrack(table, row, id)
            }
        }
        val playlists = files.flatMap { file ->
            when (extension(file.name)) {
                "csv" -> {
                    val table = checkNotNull(csvs[file])
                    when {
                        table.isYoutubeLibrary || table.isYoutubePlaylistIndex -> emptyList()
                        table.has("video id") -> {
                            val tracks = table.rows.map { row ->
                                val id = table.get(row, "video id")
                                val item = youtubeTrack(table, row, id)
                                val metadata = id?.let { youtubeLibrary[it] }
                                item.copy(
                                    title = item.title ?: metadata?.title,
                                    artist = item.artist ?: metadata?.artist,
                                    album = item.album ?: metadata?.album,
                                    durationMs = item.durationMs ?: metadata?.durationMs,
                                )
                            }
                            listOf(ImportedPlaylist(stem(file.name).replace(VIDEO_SUFFIX, ""), tracks))
                        }
                        else -> parsePortableCsv(file.name, table)
                    }
                }
                "m3u", "m3u8" -> listOf(parseM3u(file))
                "json" -> parseSpotify(file.text)
                else -> error("Unsupported playlist file")
            }
        }
        return playlists.map { it.copy(name = it.name.trim().take(120)) }
            .filter { it.name.isNotEmpty() }
            .also { require(it.isNotEmpty()) { "No playlists in the selected files" } }
    }

    private fun parsePortableCsv(name: String, table: CsvTable): List<ImportedPlaylist> {
        require(table.has("title", "track", "track title", "track name", "song title")) { "Missing title column" }
        val playlists = linkedMapOf<String, MutableList<ImportedTrack>>()
        for (row in table.rows) {
            val title = table.get(row, "title", "track", "track title", "track name", "song title")
            val artist = table.get(row, "artist", "artists", "artist name")
            val reference = table.get(row, "id", "reference", "track uri")
            if (title == null && artist == null && reference == null) continue
            val playlist = table.get(row, "playlist", "playlist name") ?: stem(name)
            playlists.getOrPut(playlist) { mutableListOf() } += ImportedTrack(
                title, artist, table.get(row, "album", "album title", "album name"),
                duration(table, row), reference,
            )
        }
        return if (playlists.isEmpty()) listOf(ImportedPlaylist(stem(name), emptyList()))
        else playlists.map { (name, tracks) -> ImportedPlaylist(name, tracks) }
    }

    private fun parseM3u(file: PlaylistImportFile): ImportedPlaylist {
        val tracks = mutableListOf<ImportedTrack>()
        var metadata: ImportedTrack? = null
        for (line in file.text.removePrefix("\uFEFF").lineSequence().map(String::trim)) {
            if (line.isEmpty()) continue
            if (line.startsWith("#EXTINF:", ignoreCase = true)) {
                val info = line.substringAfter(':')
                val names = info.substringAfter(',', "").split(" - ", limit = 2)
                metadata = ImportedTrack(
                    title = names.lastOrNull()?.nonblank(),
                    artist = names.firstOrNull()?.nonblank()?.takeIf { names.size == 2 },
                    durationMs = parseSeconds(info.substringBefore(',')),
                )
            } else if (!line.startsWith('#')) {
                // Keep the last component as a hint. Paths from other devices cannot be opened here.
                val filename = line.substringBefore('?').substringBefore('#')
                    .substringAfterLast('/').substringAfterLast('\\').nonblank()
                val track = metadata ?: ImportedTrack(title = filename?.substringBeforeLast('.'))
                tracks += track.copy(reference = filename)
                metadata = null
            }
        }
        return ImportedPlaylist(stem(file.name), tracks)
    }

    private fun parseSpotify(text: String): List<ImportedPlaylist> {
        val root = Json.parseToJsonElement(text.removePrefix("\uFEFF")) as? JsonObject
            ?: error("Invalid Spotify playlist export")
        val playlists = root["playlists"] as? JsonArray ?: error("Missing Spotify playlists")
        return playlists.mapNotNull { element ->
            val playlist = element as? JsonObject ?: return@mapNotNull null
            val name = playlist.string("name") ?: return@mapNotNull null
            val items = playlist["items"] as? JsonArray ?: error("Missing Spotify playlist items")
            ImportedPlaylist(name, items.map { spotifyTrack(it) ?: ImportedTrack(null) })
        }
    }

    private fun spotifyTrack(element: JsonElement): ImportedTrack? {
        val item = element as? JsonObject ?: return null
        val metadata = (item["track"] as? JsonObject) ?: (item["localTrack"] as? JsonObject)
        val title = metadata?.string("trackName") ?: item.string("localTrack")
        val artist = metadata?.string("artistName")
        val reference = metadata?.string("trackUri")
        if (title == null && artist == null && reference == null) {
            val episode = item["episode"] as? JsonObject ?: return null
            val episodeTitle = episode.string("episodeName")
            val episodeId = episode.string("episodeUri")
            return if (episodeTitle != null || episodeId != null) {
                ImportedTrack(title = episodeTitle, reference = episodeId)
            } else null
        }
        return ImportedTrack(
            title, artist, metadata?.string("albumName"),
            metadata?.string("durationMs")?.toLongOrNull()?.takeIf { it > 0 }, reference,
        )
    }

    private fun youtubeTrack(table: CsvTable, row: List<String>, id: String?) = ImportedTrack(
        title = table.get(row, "song title", "video title", "title"),
        artist = table.get(row, "artist name", "artist"),
        album = table.get(row, "album title", "album"),
        durationMs = duration(table, row),
        reference = id,
    )

    private fun duration(table: CsvTable, row: List<String>): Long? =
        table.get(row, "duration ms", "duration (ms)", "approx duration (ms)")
            ?.toLongOrNull()?.takeIf { it > 0 }
            ?: table.get(row, "duration")?.removeSuffix("s")?.let(::parseSeconds)

    private fun parseSeconds(value: String): Long? =
        value.trim().toDoubleOrNull()?.takeIf { it.isFinite() && it in 0.001..86_400.0 }
            ?.let { (it * 1_000).toLong() }

    private fun extension(name: String) = name.substringAfterLast('.', "").lowercase(Locale.ROOT)

    private fun stem(name: String) = name.substringBeforeLast('.')

    private fun JsonObject.string(key: String) = (this[key] as? JsonPrimitive)?.contentOrNull?.nonblank()

    private val VIDEO_SUFFIX = Regex("[-_ ]videos$", RegexOption.IGNORE_CASE)
}

private class CsvTable(records: List<List<String>>) {
    private val columns = records.firstOrNull().orEmpty().map { column ->
        column.trim().lowercase(Locale.ROOT).replace('_', ' ')
    }
    val rows = records.drop(1)
    val isYoutubeLibrary = has("video id") && has("song title") && has("artist name") &&
        !has("playlist video creation timestamp", "playlist id", "playlist name")
    val isYoutubePlaylistIndex = has("playlist id") && !has("video id") &&
        has("playlist title", "playlist description", "playlist visibility")

    fun has(vararg names: String) = names.any { it in columns }

    fun get(row: List<String>, vararg names: String): String? =
        names.firstNotNullOfOrNull { name -> row.getOrNull(columns.indexOf(name))?.nonblank() }
}

private fun String.nonblank() = trim().takeIf { it.isNotEmpty() }

internal fun readCsv(text: String): List<List<String>> {
    val result = mutableListOf<List<String>>()
    val row = mutableListOf<String>()
    val field = StringBuilder()
    val data = text.removePrefix("\uFEFF")
    var quoted = false
    var closed = false
    var index = 0
    fun finishField() {
        row += field.toString()
        field.clear()
        closed = false
    }
    fun finishRow() {
        finishField()
        if (row.any(String::isNotBlank)) {
            require(result.size <= 50_000) { "Too many CSV rows" }
            result += row.toList()
        }
        row.clear()
    }
    while (index < data.length) {
        val char = data[index++]
        if (quoted) {
            if (char != '"') field.append(char)
            else if (data.getOrNull(index) == '"') {
                field.append('"')
                index++
            } else {
                quoted = false
                closed = true
            }
        } else when (char) {
            '"' -> {
                require(field.isEmpty() && !closed) { "Unexpected CSV quote" }
                quoted = true
            }
            ',' -> finishField()
            '\n', '\r' -> {
                if (char == '\r' && data.getOrNull(index) == '\n') index++
                finishRow()
            }
            else -> {
                require(!closed || char.isWhitespace()) { "Unexpected character after CSV field" }
                field.append(char)
            }
        }
    }
    require(!quoted) { "Unterminated CSV field" }
    if (field.isNotEmpty() || row.isNotEmpty() || closed) finishRow()
    return result
}

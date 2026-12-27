package dev.violet.music.core.backup

import dev.violet.music.core.data.MAX_LYRICS_BYTES
import dev.violet.music.core.database.ArtistCreditEntity
import dev.violet.music.core.database.ArtistEntity
import dev.violet.music.core.database.ArtistOverrideEntity
import dev.violet.music.core.database.FavouriteEntity
import dev.violet.music.core.database.ListeningSegmentEntity
import dev.violet.music.core.database.PlaybackEventEntity
import dev.violet.music.core.database.PlaylistEntity
import dev.violet.music.core.database.PlaylistEntryEntity
import dev.violet.music.core.database.PreferenceEntity
import dev.violet.music.core.model.HistoryPeriod
import dev.violet.music.core.model.ListeningFilter
import dev.violet.music.core.model.SmartPlaylist
import dev.violet.music.core.model.TrackSort
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long

internal data class PortableTrack(
    val id: String,
    val title: String,
    val artist: String,
    val album: String,
    val durationMs: Long,
    val dateAdded: Long,
)

internal data class CollectionArchive(
    val tracks: List<PortableTrack>,
    val playlists: List<PlaylistEntity>,
    val entries: List<PlaylistEntryEntity>,
    val favourites: List<FavouriteEntity>,
    val events: List<PlaybackEventEntity>,
    val segments: List<ListeningSegmentEntity>,
    val preferences: List<PreferenceEntity>,
    val artists: List<ArtistEntity>,
    val credits: List<ArtistCreditEntity>,
    val overrides: List<ArtistOverrideEntity>,
    val covers: Map<String, ByteArray> = emptyMap(),
    val smartLists: List<SmartPlaylist> = emptyList(),
    /** Lyrics files linked by the listener, by track. */
    val lyrics: Map<String, ByteArray> = emptyMap(),
) {
    /** Tracks the collection cannot be restored without, even as unavailable placeholders. */
    fun requiredTracks(): Set<String> =
        (entries.mapNotNull { it.trackId } + favourites.map { it.trackId } + events.map { it.trackId } +
            overrides.map { it.trackId }).toSet()
}

internal object CollectionArchiveCodec {
    private const val MANIFEST = "collection.json"
    private const val FORMAT = "violet-collection"
    private const val VERSION = 3
    private const val MANIFEST_LIMIT = 32 * 1024 * 1024
    internal const val COVER_LIMIT = 2 * 1024 * 1024
    internal const val COVERS_LIMIT = 32 * 1024 * 1024
    private const val LYRICS_LIMIT = 32 * 1024 * 1024
    internal val coverName = Regex("[a-f0-9-]{36}\\.jpg")
    private val lyricsName = Regex("[0-9]{1,6}\\.lrc")

    fun write(archive: CollectionArchive, output: OutputStream) {
        validate(archive)
        // Track IDs are not valid file names, so the manifest maps them to numbered entries.
        val lyrics = archive.lyrics.entries.withIndex().associate { (index, entry) -> "$index.lrc" to entry }
        val manifest = encode(archive, lyrics.mapValues { it.value.key }).toString().encodeToByteArray()
        require(manifest.size <= MANIFEST_LIMIT)
        require(archive.covers.values.sumOf { it.size.toLong() } <= COVERS_LIMIT)
        require(archive.lyrics.values.sumOf { it.size.toLong() } <= LYRICS_LIMIT)
        ZipOutputStream(output).use { zip ->
            zip.putNextEntry(ZipEntry(MANIFEST))
            zip.write(manifest)
            zip.closeEntry()
            for ((name, bytes) in archive.covers) {
                require(coverName.matches(name) && bytes.size <= COVER_LIMIT)
                zip.putNextEntry(ZipEntry("covers/$name"))
                zip.write(bytes)
                zip.closeEntry()
            }
            for ((name, entry) in lyrics) {
                require(entry.value.size <= MAX_LYRICS_BYTES)
                zip.putNextEntry(ZipEntry("lyrics/$name"))
                zip.write(entry.value)
                zip.closeEntry()
            }
        }
    }

    fun read(input: InputStream): CollectionArchive {
        var manifest: ByteArray? = null
        val covers = mutableMapOf<String, ByteArray>()
        var coverBytes = 0
        val lyrics = mutableMapOf<String, ByteArray>()
        var lyricsBytes = 0
        ZipInputStream(input).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                val cover = entry.name.removePrefix("covers/")
                val lyric = entry.name.removePrefix("lyrics/")
                when {
                    entry.name == MANIFEST && manifest == null -> manifest = zip.readLimited(MANIFEST_LIMIT)
                    entry.name.startsWith("covers/") && coverName.matches(cover) && cover !in covers -> {
                        val bytes = zip.readLimited(minOf(COVER_LIMIT, COVERS_LIMIT - coverBytes))
                        require(bytes.size >= 4 && bytes[0] == 0xff.toByte() && bytes[1] == 0xd8.toByte())
                        covers[cover] = bytes
                        coverBytes += bytes.size
                    }
                    entry.name.startsWith("lyrics/") && lyricsName.matches(lyric) && lyric !in lyrics -> {
                        val bytes = zip.readLimited(minOf(MAX_LYRICS_BYTES, LYRICS_LIMIT - lyricsBytes))
                        lyrics[lyric] = bytes
                        lyricsBytes += bytes.size
                    }
                    else -> error("Unexpected archive entry")
                }
                zip.closeEntry()
            }
        }
        val json = Json.parseToJsonElement(requireNotNull(manifest).decodeToString()).jsonObject
        return decode(json)
            .copy(covers = covers, lyrics = decodeLyrics(json, lyrics))
            .also(::validate)
    }

    private fun decodeLyrics(json: JsonObject, files: Map<String, ByteArray>): Map<String, ByteArray> {
        if (json.integer("version") < 3) return emptyMap()
        val rows = json.rows("lyrics") { string("track") to files.getValue(string("file")) }
        return rows.toMap().also { require(it.size == rows.size) }
    }

    private fun InputStream.readLimited(limit: Int): ByteArray {
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        while (true) {
            val count = read(buffer)
            if (count < 0) break
            require(count <= limit - output.size())
            output.write(buffer, 0, count)
        }
        return output.toByteArray()
    }

    private fun encode(data: CollectionArchive, lyrics: Map<String, String>): JsonObject = JsonObject(
        mapOf(
            "format" to JsonPrimitive(FORMAT),
            "version" to JsonPrimitive(VERSION),
            "smartLists" to JsonArray(data.smartLists.map {
                row("id" to it.id, "name" to it.name, "pinned" to it.pinned, "genre" to it.genreKey,
                    "volume" to it.volume, "folder" to it.folder, "artist" to it.artistKey,
                    "favourites" to it.favourites, "listening" to it.listening.name,
                    "period" to it.period.name, "sort" to it.sort.name)
            }),
            "lyrics" to JsonArray(lyrics.map { (file, track) -> row("track" to track, "file" to file) }),
            "tracks" to JsonArray(data.tracks.map {
                row("id" to it.id, "title" to it.title, "artist" to it.artist, "album" to it.album,
                    "duration" to it.durationMs, "added" to it.dateAdded)
            }),
            "playlists" to JsonArray(data.playlists.map {
                row("id" to it.id, "name" to it.name, "created" to it.createdAt,
                    "updated" to it.updatedAt, "revision" to it.localRevision,
                    "cover" to it.coverFileName, "importKey" to it.importKey)
            }),
            "entries" to JsonArray(data.entries.map {
                row("id" to it.id, "playlist" to it.playlistId, "track" to it.trackId,
                    "position" to it.position, "added" to it.addedAt, "title" to it.sourceTitle,
                    "artist" to it.sourceArtist, "album" to it.sourceAlbum,
                    "duration" to it.sourceDurationMs, "reference" to it.sourceReference)
            }),
            "favourites" to JsonArray(data.favourites.map {
                row("track" to it.trackId, "created" to it.createdAt)
            }),
            "events" to JsonArray(data.events.map {
                row("id" to it.id, "track" to it.trackId, "started" to it.startedAt,
                    "listened" to it.listenedMs, "qualified" to it.qualified, "completed" to it.completed,
                    "updated" to it.updatedAt)
            }),
            "segments" to JsonArray(data.segments.map {
                row("event" to it.eventId, "sequence" to it.sequence, "started" to it.startedAt,
                    "ended" to it.endedAt, "listened" to it.listenedMs)
            }),
            "preferences" to JsonArray(data.preferences.map { row("key" to it.key, "value" to it.value) }),
            "artists" to JsonArray(data.artists.map {
                row("id" to it.id, "name" to it.name, "normalized" to it.normalizedName)
            }),
            "credits" to JsonArray(data.credits.map {
                row("track" to it.trackId, "artist" to it.artistId, "role" to it.role,
                    "position" to it.position)
            }),
            "overrides" to JsonArray(data.overrides.map { row("track" to it.trackId, "role" to it.role) }),
        )
    )

    private fun row(vararg fields: Pair<String, Any?>): JsonObject = JsonObject(
        fields.associate { (key, value) ->
            key to when (value) {
                is String -> JsonPrimitive(value)
                is Number -> JsonPrimitive(value)
                is Boolean -> JsonPrimitive(value)
                else -> JsonNull
            }
        }
    )

    private fun decode(json: JsonObject): CollectionArchive {
        require(json.string("format") == FORMAT && json.integer("version") in 1..VERSION)
        return CollectionArchive(
            smartLists = if (json.integer("version") == 1) emptyList() else json.rows("smartLists") {
                SmartPlaylist(string("id"), string("name"), flag("pinned"), optional("genre")?.content,
                    optional("volume")?.content, optional("folder")?.content, optional("artist")?.content,
                    flag("favourites"), ListeningFilter.valueOf(string("listening")),
                    HistoryPeriod.valueOf(string("period")), TrackSort.valueOf(string("sort")))
            },
            tracks = json.rows("tracks") {
                PortableTrack(string("id"), string("title"), string("artist"), string("album"),
                    number("duration"), number("added"))
            },
            playlists = json.rows("playlists") {
                PlaylistEntity(id = string("id"), name = string("name"), createdAt = number("created"),
                    updatedAt = number("updated"), localRevision = number("revision"),
                    coverFileName = optional("cover")?.content, importKey = optional("importKey")?.content)
            },
            entries = json.rows("entries") {
                PlaylistEntryEntity(id = string("id"), playlistId = string("playlist"),
                    trackId = optional("track")?.content, position = integer("position"), addedAt = number("added"),
                    sourceTitle = optional("title")?.content, sourceArtist = optional("artist")?.content,
                    sourceAlbum = optional("album")?.content, sourceDurationMs = optional("duration")?.long,
                    sourceReference = optional("reference")?.content)
            },
            favourites = json.rows("favourites") { FavouriteEntity(string("track"), number("created")) },
            events = json.rows("events") {
                PlaybackEventEntity(string("id"), string("track"), number("started"), number("listened"),
                    flag("qualified"), flag("completed"), true, number("updated"))
            },
            segments = json.rows("segments") {
                ListeningSegmentEntity(string("event"), integer("sequence"), number("started"),
                    number("ended"), number("listened"))
            },
            preferences = json.rows("preferences") { PreferenceEntity(string("key"), string("value")) },
            artists = json.rows("artists") { ArtistEntity(string("id"), string("name"), string("normalized")) },
            credits = json.rows("credits") {
                ArtistCreditEntity(string("track"), string("artist"), string("role"), "MANUAL", integer("position"))
            },
            overrides = json.rows("overrides") { ArtistOverrideEntity(string("track"), string("role")) },
        )
    }

    private fun JsonObject.optional(key: String) = getValue(key).takeUnless { it is JsonNull }?.jsonPrimitive
    private fun JsonObject.string(key: String) = getValue(key).jsonPrimitive.let {
        require(it.isString)
        it.content
    }
    private fun JsonObject.number(key: String) = getValue(key).jsonPrimitive.long
    private fun JsonObject.integer(key: String) = getValue(key).jsonPrimitive.int
    private fun JsonObject.flag(key: String) = getValue(key).jsonPrimitive.boolean
    private fun <T> JsonObject.rows(key: String, read: JsonObject.() -> T) =
        getValue(key).jsonArray.map { it.jsonObject.read() }

    private fun validate(data: CollectionArchive) {
        require(data.smartLists.all(SmartPlaylist::valid))
        require(data.smartLists.distinctBy { it.id }.size == data.smartLists.size)
        val tracks = data.tracks.mapTo(mutableSetOf()) { it.id }
        val playlists = data.playlists.mapTo(mutableSetOf()) { it.id }
        val entries = data.entries.mapTo(mutableSetOf()) { it.id }
        val events = data.events.mapTo(mutableSetOf()) { it.id }
        val artists = data.artists.mapTo(mutableSetOf()) { it.id }
        require(tracks.size == data.tracks.size && playlists.size == data.playlists.size)
        require(entries.size == data.entries.size && events.size == data.events.size && artists.size == data.artists.size)
        require(data.tracks.all { it.title.isNotBlank() && it.durationMs >= 0 })
        require(data.playlists.all { it.name.isNotBlank() && it.name.length <= 120 })
        require(data.playlists.all { it.coverFileName == null || it.coverFileName in data.covers })
        require(data.entries.all { it.playlistId in playlists && (it.trackId == null || it.trackId in tracks) && it.position >= 0 })
        require(data.favourites.all { it.trackId in tracks } && data.lyrics.keys.all { it in tracks })
        require(data.events.all { it.trackId in tracks && it.listenedMs >= 0 })
        require(data.segments.all { it.eventId in events && it.sequence >= 0 && it.endedAt >= it.startedAt && it.listenedMs >= 0 })
        require(data.overrides.all { it.trackId in tracks && it.role in artistRoles })
        require(data.credits.all { it.trackId in tracks && it.artistId in artists && it.role in artistRoles && it.position >= 0 })
    }

    private val artistRoles = setOf("TRACK", "ALBUM")
}

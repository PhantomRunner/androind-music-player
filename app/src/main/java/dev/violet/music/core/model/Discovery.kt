package dev.violet.music.core.model

enum class ListeningFilter { ANY, PLAYED, UNPLAYED, FORGOTTEN }

data class Genre(val key: String, val label: String?, val count: Int)
data class Folder(val volume: String, val path: String, val count: Int)
data class ArtistOption(val key: String, val label: String)

data class SmartPlaylist(
    val id: String,
    val name: String = "",
    val pinned: Boolean = false,
    val genreKey: String? = null,
    val volume: String? = null,
    val folder: String? = null,
    val artistKey: String? = null,
    val favourites: Boolean = false,
    val listening: ListeningFilter = ListeningFilter.ANY,
    val period: HistoryPeriod = HistoryPeriod.ALL,
    val sort: TrackSort = TrackSort.TITLE_ASC,
) : java.io.Serializable {
    fun filter() = TrackFilter(
        genreKey = genreKey, folderVolume = volume, folderPath = folder,
        artistKey = artistKey, favouritesOnly = favourites, listening = listening,
        sort = sort, periodStart = period.start(), localOnly = true,
    )

    fun valid(): Boolean = id.isNotBlank() && name.isNotBlank() && name.length <= 120 &&
        (volume == null) == (folder == null) &&
        (folder == null || relativeFolder(folder) == folder) &&
        (period != HistoryPeriod.ALL || listening != ListeningFilter.FORGOTTEN)
}

// MediaStore supplies relative directory names. Do not retain absolute filesystem paths.
fun relativeFolder(value: String?): String {
    if (value.isNullOrEmpty() || value.startsWith('/')) return ""
    val parts = value.split('/').filter(String::isNotEmpty)
    if (parts.any { it == ".." || it == "." }) return ""
    return parts.joinToString("/") + if (parts.isEmpty()) "" else "/"
}

fun folderTree(leaves: List<Folder>): List<Folder> {
    val counts = mutableMapOf<Pair<String, String>, Int>()
    for ((volume, leaf, count) in leaves) {
        var path = leaf
        while (true) {
            val key = volume to path
            counts[key] = (counts[key] ?: 0) + count
            if (path.isEmpty()) break
            path = path.dropLast(1).substringBeforeLast('/', "").let { if (it.isEmpty()) "" else "$it/" }
        }
    }
    return counts.map { (key, count) -> Folder(key.first, key.second, count) }
        .sortedWith(compareBy({ it.volume }, { catalogueSearchKey(it.path) }))
}

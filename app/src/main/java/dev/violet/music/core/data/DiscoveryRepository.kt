package dev.violet.music.core.data

import dev.violet.music.core.database.MusicDatabase
import dev.violet.music.core.database.SmartPlaylistEntity
import dev.violet.music.core.model.SmartPlaylist
import dev.violet.music.core.model.folderTree
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map

class DiscoveryRepository @Inject constructor(database: MusicDatabase) {
    private val dao = database.discoveryDao()
    val genres = dao.genres()
    val artists = dao.artists()
    val folders = dao.folders().map(::folderTree).flowOn(Dispatchers.Default)
    val playlists = dao.playlists().map { rows -> rows.map { it.playlist } }
    suspend fun save(playlist: SmartPlaylist) {
        require(playlist.valid())
        dao.save(SmartPlaylistEntity(playlist.copy(name = playlist.name.trim())))
    }
    suspend fun delete(id: String) = dao.delete(id)
    suspend fun pin(id: String, pinned: Boolean) = dao.pin(id, pinned)
}

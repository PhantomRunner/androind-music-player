package dev.violet.music

import android.app.SearchManager
import android.content.Intent
import android.provider.MediaStore

/** What a launcher shortcut or an assistant asked for. Any app may send these, so none changes data. */
internal sealed interface LaunchRequest {
    data object ShuffleAll : LaunchRequest

    data class Play(val query: String) : LaunchRequest

    data class Open(val route: String) : LaunchRequest

    /** Only checks the link. The listener decides whether to download it. */
    data class CheckLink(val text: String) : LaunchRequest

    companion object {
        fun from(intent: Intent?): LaunchRequest? = when (intent?.action) {
            "dev.violet.music.action.SHUFFLE_ALL" -> ShuffleAll
            "dev.violet.music.action.FAVOURITES" -> Open("collection/favourites")
            "dev.violet.music.action.SEARCH" -> Open("search")
            "dev.violet.music.action.UPDATE" -> Open("settings")
            "dev.violet.music.action.DOWNLOADS" -> Open("downloads")
            Intent.ACTION_SEND -> CheckLink(intent.getStringExtra(Intent.EXTRA_TEXT).orEmpty().take(4_000))
            MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH ->
                intent.getStringExtra(SearchManager.QUERY)?.trim()?.take(200).orEmpty()
                    .let { if (it.isEmpty()) ShuffleAll else Play(it) }
            else -> null
        }
    }
}

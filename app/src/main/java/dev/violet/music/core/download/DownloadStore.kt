package dev.violet.music.core.download

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import org.json.JSONArray
import org.json.JSONObject

/** Remembers the list across restarts. The progress is not kept, Android knows it. */
class DownloadStore @Inject constructor(@ApplicationContext context: Context) {
    private val memory = context.getSharedPreferences("downloads", Context.MODE_PRIVATE)

    fun read(): List<Download> = runCatching {
        val rows = JSONArray(memory.getString(LIST, null) ?: return emptyList())
        List(rows.length()) { rows.getJSONObject(it).download() }
    }.getOrDefault(emptyList())

    fun write(downloads: List<Download>) =
        memory.edit().putString(LIST, JSONArray(downloads.map { it.json() }).toString()).apply()

    private fun Download.json() = JSONObject()
        .put("key", key).put("url", url).put("name", name).put("wifiOnly", wifiOnly).put("step", step.name)
        .put("systemId", systemId).put("file", file).put("attempts", attempts).put("saved", saved).put("alreadyThere", alreadyThere)
        .put("problem", problem?.name)

    private fun JSONObject.download() = Download(
        key = getString("key"),
        url = getString("url"),
        name = getString("name"),
        wifiOnly = optBoolean("wifiOnly"),
        step = DownloadStep.valueOf(getString("step")),
        systemId = optLong("systemId"),
        file = optString("file"),
        attempts = optInt("attempts"),
        saved = optInt("saved"),
        alreadyThere = optInt("alreadyThere"),
        problem = DownloadProblem.entries.firstOrNull { it.name == optString("problem") },
    )

    private companion object {
        const val LIST = "list"
    }
}

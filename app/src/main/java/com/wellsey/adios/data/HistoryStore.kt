package com.wellsey.adios.data

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class HistoryEntry(
    val videoId: String,
    val title: String,
    val channelName: String,
    val channelId: String?,
    val thumbnailUrl: String?,
    val positionMs: Long,
    val durationMs: Long,
    val watchedAt: Long,
) {
    val progress: Float
        get() = if (durationMs <= 0) 0f else (positionMs.toFloat() / durationMs).coerceIn(0f, 1f)

    /** Counted as watched once you're past 90% or within the last 30 seconds. */
    val isWatched: Boolean
        get() = durationMs > 0 && (progress >= 0.9f || durationMs - positionMs < 30_000)

    fun toVideoItem() = VideoItem(
        id = videoId,
        title = title,
        channelName = channelName,
        channelId = channelId,
        thumbnailUrl = thumbnailUrl ?: "https://i.ytimg.com/vi/$videoId/hqdefault.jpg",
        durationSeconds = (durationMs / 1000).takeIf { it > 0 },
        publishedMillis = watchedAt,
    )
}

/**
 * Watch history and resume points. Kept only on the phone, in a small JSON file.
 */
class HistoryStore(context: Context) {

    private val file = File(context.filesDir, "history.json")
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var saveJob: Job? = null

    private val _entries = MutableStateFlow(load())
    /** videoId -> entry */
    val entries: StateFlow<Map<String, HistoryEntry>> = _entries.asStateFlow()

    fun get(videoId: String): HistoryEntry? = _entries.value[videoId]

    fun record(entry: HistoryEntry) {
        val next = LinkedHashMap(_entries.value)
        next[entry.videoId] = entry
        // Keep the most recent 1,000 videos.
        val trimmed = next.values.sortedByDescending { it.watchedAt }.take(1000).associateBy { it.videoId }
        _entries.value = trimmed
        scheduleSave()
    }

    fun remove(videoId: String) {
        _entries.value = _entries.value - videoId
        scheduleSave()
    }

    fun clear() {
        _entries.value = emptyMap()
        scheduleSave()
    }

    /** Writes are batched so saving the position every few seconds stays cheap. */
    private fun scheduleSave() {
        saveJob?.cancel()
        saveJob = scope.launch {
            delay(1500)
            save(_entries.value.values)
        }
    }

    private fun load(): Map<String, HistoryEntry> = try {
        if (!file.exists()) emptyMap() else {
            val arr = JSONArray(file.readText())
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                HistoryEntry(
                    videoId = o.getString("id"),
                    title = o.optString("title"),
                    channelName = o.optString("channel"),
                    channelId = o.optString("channelId").ifBlank { null },
                    thumbnailUrl = o.optString("thumb").ifBlank { null },
                    positionMs = o.optLong("pos"),
                    durationMs = o.optLong("dur"),
                    watchedAt = o.optLong("at"),
                )
            }.associateBy { it.videoId }
        }
    } catch (e: Exception) {
        emptyMap()
    }

    private fun save(list: Collection<HistoryEntry>) {
        val arr = JSONArray()
        list.forEach {
            arr.put(
                JSONObject()
                    .put("id", it.videoId).put("title", it.title).put("channel", it.channelName)
                    .put("channelId", it.channelId ?: "").put("thumb", it.thumbnailUrl ?: "")
                    .put("pos", it.positionMs).put("dur", it.durationMs).put("at", it.watchedAt)
            )
        }
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.writeText(arr.toString())
        tmp.renameTo(file)
    }
}

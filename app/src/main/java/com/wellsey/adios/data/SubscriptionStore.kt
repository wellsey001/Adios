package com.wellsey.adios.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Subscriptions live only on the phone, in a small JSON file. Google never sees them.
 */
class SubscriptionStore(context: Context) {

    private val file = File(context.filesDir, "subscriptions.json")
    private val _channels = MutableStateFlow(load())
    val channels: StateFlow<List<Channel>> = _channels.asStateFlow()

    fun isSubscribed(channelId: String?): Boolean =
        channelId != null && _channels.value.any { it.id == channelId }

    suspend fun subscribe(channel: Channel) = update { list ->
        if (list.any { it.id == channel.id }) list else list + channel
    }

    suspend fun unsubscribe(channelId: String) = update { list -> list.filterNot { it.id == channelId } }

    /** Adds channels that aren't already subscribed. Returns how many were new. */
    suspend fun addAll(channels: List<Channel>): Int {
        var added = 0
        update { list ->
            val known = list.map { it.id }.toHashSet()
            val fresh = channels.filter { known.add(it.id) }
            added = fresh.size
            list + fresh
        }
        return added
    }

    /** NewPipe-compatible export, so you can move subscriptions between apps. */
    fun exportNewPipeJson(): String {
        val subs = JSONArray()
        _channels.value.forEach {
            subs.put(JSONObject().put("service_id", 0).put("url", it.url).put("name", it.name))
        }
        return JSONObject().put("app_version", "adios").put("subscriptions", subs).toString(2)
    }

    private suspend fun update(transform: (List<Channel>) -> List<Channel>) {
        val next = transform(_channels.value).sortedBy { it.name.lowercase() }
        _channels.value = next
        withContext(Dispatchers.IO) { save(next) }
    }

    private fun load(): List<Channel> = try {
        if (!file.exists()) emptyList() else {
            val arr = JSONArray(file.readText())
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                Channel(
                    id = o.getString("id"),
                    name = o.optString("name", "Unknown channel"),
                    avatarUrl = o.optString("avatar").ifBlank { null },
                )
            }
        }
    } catch (e: Exception) {
        emptyList()
    }

    private fun save(list: List<Channel>) {
        val arr = JSONArray()
        list.forEach {
            arr.put(JSONObject().put("id", it.id).put("name", it.name).put("avatar", it.avatarUrl ?: ""))
        }
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.writeText(arr.toString())
        tmp.renameTo(file)
    }
}

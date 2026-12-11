package com.wellsey.adios.data

import com.wellsey.adios.net.AdiosDownloader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import org.json.JSONObject

/**
 * One-way copy of your real YouTube subscriptions into Adios, using the official
 * YouTube Data API with a read-only token. Only the subscription list is read;
 * the token isn't stored and nothing is written back to your account.
 */
object YouTubeSync {

    const val SCOPE = "https://www.googleapis.com/auth/youtube.readonly"

    suspend fun fetchSubscriptions(accessToken: String): List<Channel> = withContext(Dispatchers.IO) {
        val client = AdiosDownloader.instance.client
        val out = mutableListOf<Channel>()
        var pageToken: String? = null
        var pages = 0
        do {
            val url = "https://www.googleapis.com/youtube/v3/subscriptions".toHttpUrl().newBuilder()
                .addQueryParameter("part", "snippet")
                .addQueryParameter("mine", "true")
                .addQueryParameter("maxResults", "50")
                .apply { pageToken?.let { addQueryParameter("pageToken", it) } }
                .build()
            val req = Request.Builder().url(url).header("Authorization", "Bearer $accessToken").build()
            val json = client.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    val msg = runCatching {
                        JSONObject(body).getJSONObject("error").getString("message")
                    }.getOrDefault("HTTP ${resp.code}")
                    throw IllegalStateException("YouTube said: $msg")
                }
                JSONObject(body)
            }
            val items = json.optJSONArray("items")
            if (items != null) {
                for (i in 0 until items.length()) {
                    val snippet = items.getJSONObject(i).getJSONObject("snippet")
                    val id = snippet.getJSONObject("resourceId").optString("channelId")
                    if (id.isBlank()) continue
                    val thumbs = snippet.optJSONObject("thumbnails")
                    val avatar = thumbs?.optJSONObject("medium")?.optString("url")
                        ?: thumbs?.optJSONObject("default")?.optString("url")
                    out.add(Channel(id = id, name = snippet.optString("title", id), avatarUrl = avatar))
                }
            }
            pageToken = json.optString("nextPageToken").ifBlank { null }
            pages++
        } while (pageToken != null && pages < 40) // 40 × 50 = 2,000 channels max
        out
    }
}

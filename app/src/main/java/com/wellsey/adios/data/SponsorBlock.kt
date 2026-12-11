package com.wellsey.adios.data

import com.wellsey.adios.net.AdiosDownloader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest

data class SkipSegment(val startMs: Long, val endMs: Long, val category: String)

/**
 * Skips sponsor reads and other filler baked into videos, using the community
 * SponsorBlock database. Uses the hashed-prefix lookup, so the server only sees
 * the first 4 characters of a hash and can't tell which video you're watching.
 */
object SponsorBlock {

    val CATEGORIES = linkedMapOf(
        "sponsor" to "Sponsors",
        "selfpromo" to "Self-promotion",
        "interaction" to "Like/subscribe reminders",
        "intro" to "Intros",
        "outro" to "End cards",
        "music_offtopic" to "Non-music in music videos",
    )

    suspend fun segments(videoId: String, categories: Set<String>): List<SkipSegment> =
        withContext(Dispatchers.IO) {
            if (categories.isEmpty()) return@withContext emptyList()
            val prefix = sha256(videoId).take(4)
            val url = "https://sponsor.ajay.app/api/skipSegments/$prefix".toHttpUrl().newBuilder()
                .addQueryParameter("categories", JSONArray(categories.toList()).toString())
                .build()
            val req = Request.Builder().url(url).build()
            try {
                AdiosDownloader.instance.client.newCall(req).execute().use { resp ->
                    if (resp.code == 404 || !resp.isSuccessful) return@withContext emptyList()
                    val arr = JSONArray(resp.body?.string().orEmpty())
                    for (i in 0 until arr.length()) {
                        val video: JSONObject = arr.getJSONObject(i)
                        if (video.optString("videoID") != videoId) continue
                        val segs = video.getJSONArray("segments")
                        return@withContext (0 until segs.length()).mapNotNull { j ->
                            val s = segs.getJSONObject(j)
                            if (s.optString("actionType", "skip") != "skip") return@mapNotNull null
                            val pair = s.getJSONArray("segment")
                            SkipSegment(
                                startMs = (pair.getDouble(0) * 1000).toLong(),
                                endMs = (pair.getDouble(1) * 1000).toLong(),
                                category = s.optString("category"),
                            )
                        }.sortedBy { it.startMs }
                    }
                    emptyList()
                }
            } catch (e: Exception) {
                emptyList()
            }
        }

    private fun sha256(s: String): String =
        MessageDigest.getInstance("SHA-256").digest(s.toByteArray())
            .joinToString("") { "%02x".format(it) }
}

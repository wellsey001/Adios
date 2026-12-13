package com.wellsey.adios.data

import android.util.Xml
import com.wellsey.adios.net.AdiosDownloader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.xmlpull.v1.XmlPullParser
import java.time.OffsetDateTime

/**
 * Builds the subscription feed from each channel's public RSS feed (the same
 * "fast mode" NewPipe uses). No account, no cookies, nothing tied to you.
 */
class FeedRepository {

    private val client = AdiosDownloader.instance.client

    suspend fun loadFeed(
        channels: List<Channel>,
        onProgress: (done: Int, total: Int) -> Unit = { _, _ -> },
    ): FeedResult = withContext(Dispatchers.IO) {
        val limit = Semaphore(8)
        var done = 0
        val failures = mutableListOf<String>()
        val results = coroutineScope {
            channels.map { ch ->
                async {
                    limit.withPermit {
                        val items = try {
                            fetchChannel(ch)
                        } catch (e: Exception) {
                            synchronized(failures) { failures.add(ch.name) }
                            emptyList()
                        }
                        synchronized(this@FeedRepository) {
                            done++
                            onProgress(done, channels.size)
                        }
                        items
                    }
                }
            }.awaitAll()
        }
        FeedResult(
            videos = results.flatten()
                .distinctBy { it.id }
                .sortedByDescending { it.publishedMillis ?: 0L },
            failedChannels = failures.toList(),
        )
    }

    private fun fetchChannel(channel: Channel): List<VideoItem> {
        val req = Request.Builder()
            .url("https://www.youtube.com/feeds/videos.xml?channel_id=${channel.id}")
            .header("User-Agent", AdiosDownloader.USER_AGENT)
            .build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw IllegalStateException("HTTP ${resp.code}")
            val body = resp.body?.byteStream() ?: return emptyList()
            return parseAtom(body, channel)
        }
    }

    private fun parseAtom(input: java.io.InputStream, channel: Channel): List<VideoItem> {
        val parser = Xml.newPullParser()
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
        parser.setInput(input, "UTF-8")

        val out = mutableListOf<VideoItem>()
        var inEntry = false
        var id: String? = null
        var title: String? = null
        var published: String? = null
        var thumb: String? = null
        var views: Long? = null
        var author: String? = null
        var isShort = false
        var tag: String? = null

        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> {
                    tag = parser.name
                    when (parser.name) {
                        "entry" -> {
                            inEntry = true
                            id = null; title = null; published = null
                            thumb = null; views = null; author = null
                            isShort = false
                        }
                        "link" -> if (inEntry) {
                            val href = parser.getAttributeValue(null, "href").orEmpty()
                            if (href.contains("/shorts/")) isShort = true
                        }
                        "media:thumbnail" -> if (inEntry) thumb = parser.getAttributeValue(null, "url")
                        "media:statistics" -> if (inEntry) {
                            views = parser.getAttributeValue(null, "views")?.toLongOrNull()
                        }
                    }
                }
                XmlPullParser.TEXT -> if (inEntry) {
                    val text = parser.text
                    when (tag) {
                        "yt:videoId" -> id = text.trim()
                        "title" -> if (title == null) title = text
                        "published" -> published = text.trim()
                        "name" -> if (author == null) author = text.trim()
                    }
                }
                XmlPullParser.END_TAG -> {
                    if (parser.name == "entry" && inEntry) {
                        inEntry = false
                        val vid = id
                        // Shorts show up in the feed too; they play fine, so keep them.
                        if (!vid.isNullOrBlank()) {
                            out.add(
                                VideoItem(
                                    id = vid,
                                    title = title?.trim().orEmpty(),
                                    channelName = author ?: channel.name,
                                    channelId = channel.id,
                                    thumbnailUrl = thumb ?: "https://i.ytimg.com/vi/$vid/hqdefault.jpg",
                                    publishedMillis = published?.let {
                                        runCatching { OffsetDateTime.parse(it).toInstant().toEpochMilli() }.getOrNull()
                                    },
                                    viewCount = views,
                                    isShort = isShort,
                                )
                            )
                        }
                    }
                    tag = null
                }
            }
            event = parser.next()
        }
        return out
    }
}

data class FeedResult(val videos: List<VideoItem>, val failedChannels: List<String>)

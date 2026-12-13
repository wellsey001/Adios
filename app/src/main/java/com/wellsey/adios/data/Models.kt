package com.wellsey.adios.data

data class Channel(
    val id: String,          // e.g. UCxxxxxxxxxxxxxxxxxxxxxx
    val name: String,
    val avatarUrl: String? = null,
) {
    val url: String get() = "https://www.youtube.com/channel/$id"
}

data class VideoItem(
    val id: String,
    val title: String,
    val channelName: String,
    val channelId: String?,
    val thumbnailUrl: String?,
    val publishedMillis: Long? = null,
    val durationSeconds: Long? = null,
    val viewCount: Long? = null,
    val uploadedText: String? = null,
    val isShort: Boolean = false,
) {
    val url: String get() = "https://www.youtube.com/watch?v=$id"
}

object YtIds {
    private val channelRegex = Regex("/channel/(UC[0-9A-Za-z_-]{22})")
    private val videoRegexes = listOf(
        Regex("[?&]v=([0-9A-Za-z_-]{11})"),
        Regex("youtu\\.be/([0-9A-Za-z_-]{11})"),
        Regex("/shorts/([0-9A-Za-z_-]{11})"),
        Regex("/live/([0-9A-Za-z_-]{11})"),
        Regex("/embed/([0-9A-Za-z_-]{11})"),
    )

    fun channelIdFromUrl(url: String?): String? =
        url?.let { channelRegex.find(it)?.groupValues?.get(1) }

    fun videoIdFromUrl(url: String?): String? {
        if (url == null) return null
        for (r in videoRegexes) r.find(url)?.let { return it.groupValues[1] }
        return null
    }

    /** Finds the first YouTube link inside shared text (e.g. "Check this out https://youtu.be/..."). */
    fun firstYoutubeLink(text: String?): String? {
        if (text == null) return null
        return Regex("https?://\\S*(youtube\\.com|youtu\\.be)\\S*").find(text)?.value
    }
}

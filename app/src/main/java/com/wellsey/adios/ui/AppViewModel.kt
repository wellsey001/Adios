package com.wellsey.adios.ui

import android.app.Application
import android.net.Uri
import androidx.core.text.HtmlCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.google.android.exoplayer2.C
import com.google.android.exoplayer2.ExoPlayer
import com.google.android.exoplayer2.PlaybackException
import com.google.android.exoplayer2.Player
import com.google.android.exoplayer2.audio.AudioAttributes
import com.wellsey.adios.data.Channel
import com.wellsey.adios.data.FeedRepository
import com.wellsey.adios.data.Settings
import com.wellsey.adios.data.SkipSegment
import com.wellsey.adios.data.SponsorBlock
import com.wellsey.adios.data.SubscriptionImport
import com.wellsey.adios.data.SubscriptionStore
import com.wellsey.adios.data.UpdateChecker
import com.wellsey.adios.data.VideoItem
import com.wellsey.adios.data.YouTubeSync
import com.wellsey.adios.data.YtIds
import com.wellsey.adios.player.StreamResolver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.search.SearchInfo
import org.schabi.newpipe.extractor.services.youtube.linkHandler.YoutubeSearchQueryHandlerFactory
import org.schabi.newpipe.extractor.stream.Description
import org.schabi.newpipe.extractor.stream.StreamInfo
import org.schabi.newpipe.extractor.stream.StreamInfoItem

data class FeedState(
    val videos: List<VideoItem> = emptyList(),
    val loading: Boolean = false,
    val progress: Pair<Int, Int>? = null,
    val failed: List<String> = emptyList(),
    val loadedOnce: Boolean = false,
)

data class SearchState(
    val query: String = "",
    val results: List<VideoItem> = emptyList(),
    val loading: Boolean = false,
    val error: String? = null,
)

data class NowPlaying(
    val videoId: String,
    val title: String = "",
    val channelName: String = "",
    val channelId: String? = null,
    val viewCount: Long? = null,
    val uploaded: String? = null,
    val description: String = "",
    val quality: String? = null,
    val loading: Boolean = true,
    val error: String? = null,
    val segments: List<SkipSegment> = emptyList(),
    val skippedCount: Int = 0,
)

class AppViewModel(app: Application) : AndroidViewModel(app) {

    val settings = Settings(app)
    val subscriptions = SubscriptionStore(app)
    private val feedRepo = FeedRepository()

    private val _feed = MutableStateFlow(FeedState())
    val feed: StateFlow<FeedState> = _feed.asStateFlow()

    private val _search = MutableStateFlow(SearchState())
    val search: StateFlow<SearchState> = _search.asStateFlow()

    private val _nowPlaying = MutableStateFlow<NowPlaying?>(null)
    val nowPlaying: StateFlow<NowPlaying?> = _nowPlaying.asStateFlow()

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val messages: SharedFlow<String> = _messages.asSharedFlow()

    private val _busy = MutableStateFlow<String?>(null)
    val busy: StateFlow<String?> = _busy.asStateFlow()

    val player: ExoPlayer = ExoPlayer.Builder(app).build().apply {
        setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                .build(),
            true, // pause for calls and other apps' audio
        )
        setHandleAudioBecomingNoisy(true) // pause when headphones are unplugged
        addListener(object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                _nowPlaying.update { it?.copy(error = "Playback failed: ${error.errorCodeName}") }
            }
        })
    }

    private var loadJob: Job? = null
    private var skipJob: Job? = null

    init {
        if (subscriptions.channels.value.isNotEmpty()) refreshFeed()
    }

    fun toast(msg: String) {
        _messages.tryEmit(msg)
    }

    // ---------------- Feed ----------------

    fun refreshFeed() {
        val channels = subscriptions.channels.value
        if (channels.isEmpty()) {
            _feed.value = FeedState(loadedOnce = true)
            return
        }
        if (_feed.value.loading) return
        _feed.update { it.copy(loading = true, progress = 0 to channels.size) }
        viewModelScope.launch {
            val result = feedRepo.loadFeed(channels) { done, total ->
                _feed.update { it.copy(progress = done to total) }
            }
            _feed.value = FeedState(
                videos = result.videos,
                failed = result.failedChannels,
                loadedOnce = true,
            )
        }
    }

    // ---------------- Search ----------------

    fun search(query: String) {
        val q = query.trim()
        if (q.isEmpty()) return
        // Pasted a YouTube link? Just play it.
        YtIds.videoIdFromUrl(q)?.let { play(it); return }

        _search.value = SearchState(query = q, loading = true)
        viewModelScope.launch {
            try {
                val items = withContext(Dispatchers.IO) {
                    val yt = ServiceList.YouTube
                    val handler = yt.searchQHFactory.fromQuery(
                        q, listOf(YoutubeSearchQueryHandlerFactory.VIDEOS), ""
                    )
                    SearchInfo.getInfo(yt, handler).relatedItems
                        .filterIsInstance<StreamInfoItem>()
                        .mapNotNull { it.toVideoItem() }
                }
                _search.value = SearchState(query = q, results = items)
            } catch (e: Exception) {
                _search.value = SearchState(query = q, error = e.friendly())
            }
        }
    }

    private fun StreamInfoItem.toVideoItem(): VideoItem? {
        val id = YtIds.videoIdFromUrl(url) ?: return null
        return VideoItem(
            id = id,
            title = name,
            channelName = uploaderName ?: "",
            channelId = YtIds.channelIdFromUrl(uploaderUrl),
            thumbnailUrl = thumbnails.maxByOrNull { it.height }?.url
                ?: "https://i.ytimg.com/vi/$id/hqdefault.jpg",
            durationSeconds = duration.takeIf { it > 0 },
            viewCount = viewCount.takeIf { it >= 0 },
            uploadedText = textualUploadDate,
        )
    }

    // ---------------- Playback ----------------

    fun playUrl(url: String) {
        val id = YtIds.videoIdFromUrl(url)
        if (id == null) toast("That doesn't look like a YouTube video link") else play(id)
    }

    fun play(videoId: String) {
        loadJob?.cancel()
        skipJob?.cancel()
        player.stop()
        player.clearMediaItems()
        _nowPlaying.value = NowPlaying(videoId = videoId)

        loadJob = viewModelScope.launch {
            try {
                val info = withContext(Dispatchers.IO) {
                    StreamInfo.getInfo(ServiceList.YouTube, "https://www.youtube.com/watch?v=$videoId")
                }
                val resolved = withContext(Dispatchers.IO) {
                    StreamResolver.resolve(info, settings.maxHeight)
                }
                _nowPlaying.update {
                    it?.copy(
                        title = info.name,
                        channelName = info.uploaderName ?: "",
                        channelId = YtIds.channelIdFromUrl(info.uploaderUrl),
                        viewCount = info.viewCount.takeIf { v -> v >= 0 },
                        uploaded = info.textualUploadDate,
                        description = info.description.toPlainText(),
                        quality = resolved.qualityLabel,
                        loading = false,
                    )
                }
                player.setMediaSource(resolved.source)
                player.prepare()
                player.playWhenReady = true
                startSponsorBlock(videoId)
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                _nowPlaying.update { it?.copy(loading = false, error = e.friendly()) }
            }
        }
    }

    fun closePlayer() {
        loadJob?.cancel()
        skipJob?.cancel()
        player.stop()
        player.clearMediaItems()
        _nowPlaying.value = null
    }

    private fun startSponsorBlock(videoId: String) {
        if (!settings.sponsorBlockEnabled) return
        skipJob = viewModelScope.launch {
            val segments = SponsorBlock.segments(videoId, settings.sponsorBlockCategories)
            _nowPlaying.update { it?.copy(segments = segments) }
            if (segments.isEmpty()) return@launch
            val skipped = mutableSetOf<Int>()
            while (isActive) {
                val pos = player.currentPosition
                segments.forEachIndexed { i, seg ->
                    // Skip once per segment, so you can seek back into it if you want to.
                    if (i !in skipped && pos >= seg.startMs && pos < seg.endMs - 500) {
                        skipped.add(i)
                        player.seekTo(seg.endMs)
                        _nowPlaying.update { n -> n?.let { it.copy(skippedCount = it.skippedCount + 1) } }
                        toast("Skipped ${SponsorBlock.CATEGORIES[seg.category] ?: seg.category}")
                    }
                }
                delay(400)
            }
        }
    }

    // ---------------- Subscriptions ----------------

    fun toggleSubscription(channelId: String?, name: String) {
        if (channelId == null) {
            toast("Couldn't work out this channel's ID")
            return
        }
        viewModelScope.launch {
            if (subscriptions.isSubscribed(channelId)) {
                subscriptions.unsubscribe(channelId)
                toast("Unsubscribed from $name")
            } else {
                subscriptions.subscribe(Channel(channelId, name))
                toast("Subscribed to $name")
            }
        }
    }

    fun unsubscribe(channel: Channel) {
        viewModelScope.launch { subscriptions.unsubscribe(channel.id) }
    }

    fun importFile(uri: Uri) {
        viewModelScope.launch {
            _busy.value = "Importing subscriptions…"
            try {
                val channels = withContext(Dispatchers.IO) { SubscriptionImport.read(getApplication(), uri) }
                val added = subscriptions.addAll(channels)
                toast("Imported $added new channels (${channels.size} in file)")
                _feed.update { it.copy(loading = false) }
                refreshFeed()
            } catch (e: Exception) {
                toast("Import failed: ${e.message}")
            } finally {
                _busy.value = null
            }
        }
    }

    fun exportTo(uri: Uri) {
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    getApplication<Application>().contentResolver.openOutputStream(uri)?.use {
                        it.write(subscriptions.exportNewPipeJson().toByteArray())
                    }
                }
                toast("Exported ${subscriptions.channels.value.size} channels")
            } catch (e: Exception) {
                toast("Export failed: ${e.message}")
            }
        }
    }

    fun syncWithToken(accessToken: String) {
        viewModelScope.launch {
            _busy.value = "Copying your YouTube subscriptions…"
            try {
                val channels = YouTubeSync.fetchSubscriptions(accessToken)
                val added = subscriptions.addAll(channels)
                toast("Synced: $added new of ${channels.size} channels")
                refreshFeed()
            } catch (e: Exception) {
                toast("Sync failed: ${e.message}")
            } finally {
                _busy.value = null
            }
        }
    }

    // ---------------- Updates ----------------

    private val _availableUpdate = MutableStateFlow<UpdateChecker.Update?>(null)
    val availableUpdate: StateFlow<UpdateChecker.Update?> = _availableUpdate.asStateFlow()

    fun checkForUpdates() {
        viewModelScope.launch {
            _busy.value = "Checking for updates…"
            try {
                val u = UpdateChecker.check()
                _availableUpdate.value = u
                if (u == null) toast("You're on the latest version")
            } catch (e: Exception) {
                toast("Couldn't check: ${e.message}")
            } finally {
                _busy.value = null
            }
        }
    }

    override fun onCleared() {
        player.release()
        super.onCleared()
    }
}

private fun Description?.toPlainText(): String {
    if (this == null) return ""
    val text = content()
    return if (type() == Description.Type.HTML) {
        HtmlCompat.fromHtml(text, HtmlCompat.FROM_HTML_MODE_COMPACT).toString().trim()
    } else text.trim()
}

private fun Throwable.friendly(): String {
    val name = this::class.java.simpleName
    return when {
        name.contains("ReCaptcha") -> "YouTube wants a captcha. Try again in a while."
        name.contains("AgeRestricted") -> "This video is age-restricted."
        name.contains("ContentNotAvailable") || name.contains("Unavailable") -> "This video isn't available."
        name.contains("UnknownHost") || name.contains("Connect") -> "No internet connection."
        else -> message ?: name
    }
}

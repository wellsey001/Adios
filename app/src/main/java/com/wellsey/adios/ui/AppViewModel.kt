package com.wellsey.adios.ui

import android.app.Application
import android.net.Uri
import androidx.core.text.HtmlCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.google.android.exoplayer2.ExoPlayer
import com.google.android.exoplayer2.MediaItem
import com.google.android.exoplayer2.PlaybackException
import com.google.android.exoplayer2.Player
import com.google.android.exoplayer2.source.ProgressiveMediaSource
import com.google.android.exoplayer2.upstream.DefaultDataSource
import com.wellsey.adios.data.Channel
import com.wellsey.adios.data.DownloadItem
import com.wellsey.adios.data.DownloadKind
import com.wellsey.adios.data.DownloadManager
import com.wellsey.adios.data.FeedRepository
import com.wellsey.adios.data.HistoryEntry
import com.wellsey.adios.data.HistoryStore
import com.wellsey.adios.data.Settings
import com.wellsey.adios.data.SkipSegment
import com.wellsey.adios.data.SponsorBlock
import com.wellsey.adios.data.SubscriptionImport
import com.wellsey.adios.data.SubscriptionStore
import com.wellsey.adios.data.UpdateChecker
import com.wellsey.adios.data.VideoItem
import com.wellsey.adios.data.YouTubeSync
import com.wellsey.adios.data.YtIds
import com.wellsey.adios.player.PlayerHolder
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
import org.schabi.newpipe.extractor.channel.ChannelInfo
import org.schabi.newpipe.extractor.channel.tabs.ChannelTabInfo
import org.schabi.newpipe.extractor.channel.tabs.ChannelTabs
import org.schabi.newpipe.extractor.search.SearchInfo
import org.schabi.newpipe.extractor.services.youtube.linkHandler.YoutubeSearchQueryHandlerFactory
import org.schabi.newpipe.extractor.stream.Description
import org.schabi.newpipe.extractor.stream.StreamInfo
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import org.schabi.newpipe.extractor.stream.SubtitlesStream

data class FeedState(
    val videos: List<VideoItem> = emptyList(),
    val loading: Boolean = false,
    val progress: Pair<Int, Int>? = null,
    val failed: List<String> = emptyList(),
    val loadedOnce: Boolean = false,
)

data class FeedFilters(val hideShorts: Boolean, val hideWatched: Boolean)

data class SearchState(
    val query: String = "",
    val results: List<VideoItem> = emptyList(),
    val loading: Boolean = false,
    val error: String? = null,
)

data class SubtitleOption(val key: String, val label: String)

data class NowPlaying(
    val videoId: String,
    val title: String = "",
    val channelName: String = "",
    val channelId: String? = null,
    val thumbnailUrl: String? = null,
    val viewCount: Long? = null,
    val uploaded: String? = null,
    val description: String = "",
    val quality: String? = null,
    val loading: Boolean = true,
    val error: String? = null,
    val segments: List<SkipSegment> = emptyList(),
    val skippedCount: Int = 0,
    val heights: List<Int> = emptyList(),
    val currentHeight: Int? = null,
    val subtitles: List<SubtitleOption> = emptyList(),
    val subtitleKey: String? = null,
    val speed: Float = 1f,
    val offline: Boolean = false,
)

data class ChannelState(
    val id: String,
    val name: String,
    val avatarUrl: String? = null,
    val subscribers: Long? = null,
    val videos: List<VideoItem> = emptyList(),
    val loading: Boolean = true,
    val error: String? = null,
)

class AppViewModel(app: Application) : AndroidViewModel(app) {

    val settings = Settings(app)
    val subscriptions = SubscriptionStore(app)
    val history = HistoryStore(app)
    val downloads = DownloadManager(app, settings)
    private val feedRepo = FeedRepository()

    val player: ExoPlayer = PlayerHolder.get(app)

    private val _feed = MutableStateFlow(FeedState())
    val feed: StateFlow<FeedState> = _feed.asStateFlow()

    private val _feedFilters = MutableStateFlow(FeedFilters(settings.hideShorts, settings.hideWatched))
    val feedFilters: StateFlow<FeedFilters> = _feedFilters.asStateFlow()

    private val _search = MutableStateFlow(SearchState())
    val search: StateFlow<SearchState> = _search.asStateFlow()

    private val _nowPlaying = MutableStateFlow<NowPlaying?>(null)
    val nowPlaying: StateFlow<NowPlaying?> = _nowPlaying.asStateFlow()

    private val _playerExpanded = MutableStateFlow(true)
    val playerExpanded: StateFlow<Boolean> = _playerExpanded.asStateFlow()

    private val _isPlaying = MutableStateFlow(false)
    val isPlaying: StateFlow<Boolean> = _isPlaying.asStateFlow()

    private val _channel = MutableStateFlow<ChannelState?>(null)
    val channel: StateFlow<ChannelState?> = _channel.asStateFlow()

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val messages: SharedFlow<String> = _messages.asSharedFlow()

    private val _busy = MutableStateFlow<String?>(null)
    val busy: StateFlow<String?> = _busy.asStateFlow()

    private val _availableUpdate = MutableStateFlow<UpdateChecker.Update?>(null)
    val availableUpdate: StateFlow<UpdateChecker.Update?> = _availableUpdate.asStateFlow()

    private var loadJob: Job? = null
    private var skipJob: Job? = null
    private var historyJob: Job? = null
    private var channelJob: Job? = null
    private var currentInfo: StreamInfo? = null
    private var currentSubs: List<SubtitlesStream> = emptyList()

    private val playerListener = object : Player.Listener {
        override fun onPlayerError(error: PlaybackException) {
            _nowPlaying.update { it?.copy(error = "Playback failed: ${error.errorCodeName}") }
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            _isPlaying.value = isPlaying
            if (!isPlaying) saveHistory()
        }
    }

    init {
        player.addListener(playerListener)
        if (subscriptions.channels.value.isNotEmpty()) refreshFeed()
    }

    fun toast(msg: String) {
        _messages.tryEmit(msg)
    }

    // ---------------------------------------------------------------- Feed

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

    fun setHideShorts(v: Boolean) {
        settings.hideShorts = v
        _feedFilters.update { it.copy(hideShorts = v) }
    }

    fun setHideWatched(v: Boolean) {
        settings.hideWatched = v
        _feedFilters.update { it.copy(hideWatched = v) }
    }

    // ---------------------------------------------------------------- Search

    fun search(query: String) {
        val q = query.trim()
        if (q.isEmpty()) return
        YtIds.videoIdFromUrl(q)?.let { play(it); return }
        YtIds.channelIdFromUrl(q)?.let { openChannel(it, ""); return }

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

    // ---------------------------------------------------------------- Channels

    fun openChannel(channelId: String?, nameHint: String) {
        if (channelId == null) {
            toast("Couldn't work out this channel")
            return
        }
        if (_nowPlaying.value != null) _playerExpanded.value = false
        channelJob?.cancel()
        _channel.value = ChannelState(id = channelId, name = nameHint)
        channelJob = viewModelScope.launch {
            try {
                val state = withContext(Dispatchers.IO) {
                    val yt = ServiceList.YouTube
                    val info = ChannelInfo.getInfo(yt, "https://www.youtube.com/channel/$channelId")
                    val tab = info.tabs.firstOrNull { it.contentFilters.contains(ChannelTabs.VIDEOS) }
                    val videos = if (tab != null) {
                        ChannelTabInfo.getInfo(yt, tab).relatedItems
                            .filterIsInstance<StreamInfoItem>()
                            .mapNotNull { it.toVideoItem() }
                            .map { it.copy(channelId = it.channelId ?: channelId) }
                    } else emptyList()
                    ChannelState(
                        id = channelId,
                        name = info.name,
                        avatarUrl = info.avatars.maxByOrNull { it.height }?.url,
                        subscribers = info.subscriberCount.takeIf { it >= 0 },
                        videos = videos,
                        loading = false,
                    )
                }
                _channel.value = state
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                _channel.update { it?.copy(loading = false, error = e.friendly()) }
            }
        }
    }

    fun closeChannel() {
        channelJob?.cancel()
        _channel.value = null
    }

    // ---------------------------------------------------------------- Playback

    fun playUrl(url: String) {
        val id = YtIds.videoIdFromUrl(url)
        if (id == null) toast("That doesn't look like a YouTube video link") else play(id)
    }

    fun play(videoId: String) {
        val downloaded = downloads.items.value.firstOrNull {
            it.videoId == videoId && it.kind == DownloadKind.VIDEO && it.uri != null &&
                it.status == com.wellsey.adios.data.DownloadStatus.DONE
        }
        stopCurrent()
        _playerExpanded.value = true
        _nowPlaying.value = NowPlaying(videoId = videoId)

        loadJob = viewModelScope.launch {
            try {
                val info = withContext(Dispatchers.IO) {
                    StreamInfo.getInfo(ServiceList.YouTube, "https://www.youtube.com/watch?v=$videoId")
                }
                currentInfo = info
                currentSubs = StreamResolver.availableSubtitles(info)
                val resolved = withContext(Dispatchers.IO) {
                    StreamResolver.resolve(info, settings.maxHeight)
                }
                val thumb = info.thumbnails.maxByOrNull { it.height }?.url
                    ?: "https://i.ytimg.com/vi/$videoId/hqdefault.jpg"
                _nowPlaying.update {
                    it?.copy(
                        title = info.name,
                        channelName = info.uploaderName ?: "",
                        channelId = YtIds.channelIdFromUrl(info.uploaderUrl),
                        thumbnailUrl = thumb,
                        viewCount = info.viewCount.takeIf { v -> v >= 0 },
                        uploaded = info.textualUploadDate,
                        description = info.description.toPlainText(),
                        quality = resolved.qualityLabel,
                        currentHeight = resolved.height,
                        heights = StreamResolver.availableHeights(info),
                        subtitles = currentSubs.map { s -> SubtitleOption(s.subKey(), s.subLabel()) },
                        loading = false,
                    )
                }
                player.setMediaSource(resolved.source)
                player.prepare()
                resumeIfWanted(videoId)
                player.playWhenReady = true
                PlayerHolder.startSession(getApplication(), PlayerHolder.Meta(info.name, info.uploaderName ?: "", thumb))
                startSponsorBlock(videoId)
                startHistoryTicker()
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                if (downloaded != null) {
                    playOffline(downloaded)
                    toast("Offline, so playing your download")
                } else {
                    _nowPlaying.update { it?.copy(loading = false, error = e.friendly()) }
                }
            }
        }
    }

    /** Plays a finished download straight from storage, no network needed. */
    fun playOffline(item: DownloadItem) {
        val uri = item.uri ?: return
        stopCurrent()
        _playerExpanded.value = true
        _nowPlaying.value = NowPlaying(
            videoId = item.videoId,
            title = item.title,
            channelName = item.channelName,
            thumbnailUrl = item.thumbnailUrl,
            quality = item.quality,
            loading = false,
            offline = true,
        )
        val source = ProgressiveMediaSource.Factory(DefaultDataSource.Factory(getApplication()))
            .createMediaSource(MediaItem.fromUri(Uri.parse(uri)))
        player.setMediaSource(source)
        player.prepare()
        resumeIfWanted(item.videoId)
        player.playWhenReady = true
        PlayerHolder.startSession(getApplication(), PlayerHolder.Meta(item.title, item.channelName, item.thumbnailUrl))
        startHistoryTicker()
    }

    private fun resumeIfWanted(videoId: String) {
        if (!settings.resumePlayback) return
        val entry = history.get(videoId) ?: return
        if (!entry.isWatched && entry.positionMs > 10_000) {
            player.seekTo(entry.positionMs - 2_000)
            toast("Resuming from ${formatDuration(entry.positionMs / 1000)}")
        }
    }

    /** Rebuilds the stream at a different quality or with different subtitles, keeping your place. */
    fun changeStream(height: Int? = null, subtitleKey: String? = _nowPlaying.value?.subtitleKey) {
        val info = currentInfo ?: return
        val np = _nowPlaying.value ?: return
        if (np.offline) return
        val position = player.currentPosition
        val wasPlaying = player.playWhenReady
        val subtitle = currentSubs.firstOrNull { it.subKey() == subtitleKey }
        viewModelScope.launch {
            try {
                val resolved = withContext(Dispatchers.IO) {
                    StreamResolver.resolve(info, height ?: np.currentHeight ?: settings.maxHeight, subtitle)
                }
                player.setMediaSource(resolved.source, position)
                player.prepare()
                player.playWhenReady = wasPlaying
                _nowPlaying.update {
                    it?.copy(
                        quality = resolved.qualityLabel,
                        currentHeight = resolved.height,
                        subtitleKey = subtitle?.subKey(),
                    )
                }
            } catch (e: Exception) {
                toast("Couldn't switch: ${e.friendly()}")
            }
        }
    }

    fun setSpeed(speed: Float) {
        player.setPlaybackSpeed(speed)
        _nowPlaying.update { it?.copy(speed = speed) }
    }

    fun togglePlayPause() {
        if (player.isPlaying) player.pause() else player.play()
    }

    fun expandPlayer() {
        _playerExpanded.value = true
    }

    fun collapsePlayer() {
        _playerExpanded.value = false
    }

    fun closePlayer() {
        stopCurrent()
        _nowPlaying.value = null
        PlayerHolder.stopSession(getApplication())
    }

    private fun stopCurrent() {
        saveHistory()
        loadJob?.cancel()
        skipJob?.cancel()
        historyJob?.cancel()
        currentInfo = null
        currentSubs = emptyList()
        player.stop()
        player.clearMediaItems()
        player.setPlaybackSpeed(1f)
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

    // ---------------------------------------------------------------- History

    private fun startHistoryTicker() {
        historyJob?.cancel()
        historyJob = viewModelScope.launch {
            while (isActive) {
                delay(5_000)
                if (player.isPlaying) saveHistory()
            }
        }
    }

    private fun saveHistory() {
        val np = _nowPlaying.value ?: return
        if (np.loading || np.title.isBlank()) return
        val duration = player.duration
        if (duration <= 0) return
        history.record(
            HistoryEntry(
                videoId = np.videoId,
                title = np.title,
                channelName = np.channelName,
                channelId = np.channelId,
                thumbnailUrl = np.thumbnailUrl,
                positionMs = player.currentPosition.coerceAtLeast(0),
                durationMs = duration,
                watchedAt = System.currentTimeMillis(),
            )
        )
    }

    fun clearHistory() {
        history.clear()
        toast("History cleared")
    }

    fun removeFromHistory(videoId: String) = history.remove(videoId)

    // ---------------------------------------------------------------- Downloads

    fun download(kind: DownloadKind) {
        val np = _nowPlaying.value ?: return
        if (np.title.isBlank()) return
        downloads.enqueue(np.videoId, kind, np.title, np.channelName, np.thumbnailUrl)
        toast(if (kind == DownloadKind.VIDEO) "Downloading video…" else "Downloading audio…")
    }

    fun retryDownload(item: DownloadItem) =
        downloads.enqueue(item.videoId, item.kind, item.title, item.channelName, item.thumbnailUrl)

    fun deleteDownload(item: DownloadItem) = downloads.delete(item)

    // ---------------------------------------------------------------- Subscriptions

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
                val avatar = _channel.value?.takeIf { it.id == channelId }?.avatarUrl
                subscriptions.subscribe(Channel(channelId, name, avatar))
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

    // ---------------------------------------------------------------- Updates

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
        saveHistory()
        player.removeListener(playerListener)
        super.onCleared()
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
        isShort = url.contains("/shorts/"),
    )
}

private fun SubtitlesStream.subKey() = languageTag + if (isAutoGenerated) "-auto" else ""
private fun SubtitlesStream.subLabel() =
    displayLanguageName + if (isAutoGenerated) " (auto-generated)" else ""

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

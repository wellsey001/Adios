package com.wellsey.adios.player

import android.net.Uri
import com.google.android.exoplayer2.MediaItem
import com.google.android.exoplayer2.source.MediaSource
import com.google.android.exoplayer2.source.MergingMediaSource
import com.google.android.exoplayer2.source.ProgressiveMediaSource
import com.google.android.exoplayer2.source.dash.DashMediaSource
import com.google.android.exoplayer2.source.dash.DefaultDashChunkSource
import com.google.android.exoplayer2.source.dash.manifest.DashManifest
import com.google.android.exoplayer2.source.dash.manifest.DashManifestParser
import com.google.android.exoplayer2.source.hls.HlsMediaSource
import org.schabi.newpipe.extractor.MediaFormat
import org.schabi.newpipe.extractor.services.youtube.dashmanifestcreators.YoutubeOtfDashManifestCreator
import org.schabi.newpipe.extractor.services.youtube.dashmanifestcreators.YoutubeProgressiveDashManifestCreator
import org.schabi.newpipe.extractor.stream.AudioStream
import org.schabi.newpipe.extractor.stream.AudioTrackType
import org.schabi.newpipe.extractor.stream.DeliveryMethod
import org.schabi.newpipe.extractor.stream.Stream
import org.schabi.newpipe.extractor.stream.StreamInfo
import org.schabi.newpipe.extractor.stream.StreamType
import org.schabi.newpipe.extractor.stream.VideoStream
import java.io.ByteArrayInputStream

/**
 * Turns a StreamInfo from NewPipeExtractor into an ExoPlayer MediaSource.
 * The approach follows NewPipe's PlaybackResolver: YouTube's separate video and
 * audio streams are wrapped in locally generated DASH manifests, then merged.
 * Ads are never requested, because only the video's own streams are played.
 */
object StreamResolver {

    // range + rn parameters for DASH, rn only for plain progressive, neither for HLS
    private val ytDash = YoutubeHttpDataSource.Factory()
        .setRangeParameterEnabled(true)
        .setRnParameterEnabled(true)
    private val ytProgressive = YoutubeHttpDataSource.Factory()
        .setRangeParameterEnabled(false)
        .setRnParameterEnabled(true)
    private val ytHls = YoutubeHttpDataSource.Factory()
        .setRangeParameterEnabled(false)
        .setRnParameterEnabled(false)

    data class Resolved(val source: MediaSource, val qualityLabel: String)

    fun resolve(info: StreamInfo, maxHeight: Int): Resolved {
        val type = info.streamType
        if (type == StreamType.LIVE_STREAM || type == StreamType.AUDIO_LIVE_STREAM) {
            val hls = info.hlsUrl
            require(!hls.isNullOrEmpty()) { "Live streams without HLS aren't supported yet" }
            val source = HlsMediaSource.Factory(ytHls)
                .createMediaSource(MediaItem.fromUri(Uri.parse(hls)))
            return Resolved(source, "Live")
        }

        val audio = pickAudio(info.audioStreams)
        val video = pickVideoOnly(info.videoOnlyStreams, maxHeight)

        if (video != null && audio != null) {
            val merged = MergingMediaSource(
                true,
                buildSource(video, info),
                buildSource(audio, info),
            )
            return Resolved(merged, video.getResolution().ifBlank { "${video.height}p" })
        }

        // Fall back to the old combined (video + audio) streams, usually 360p.
        val muxed = info.videoStreams
            .filter { it.deliveryMethod == DeliveryMethod.PROGRESSIVE_HTTP && it.isUrl }
            .maxByOrNull { it.height }
            ?: throw IllegalStateException("No playable streams found for this video")
        return Resolved(progressive(muxed.content), muxed.getResolution().ifBlank { "SD" })
    }

    private fun pickVideoOnly(streams: List<VideoStream>, maxHeight: Int): VideoStream? {
        val usable = streams.filter {
            it.itagItem != null &&
                (it.deliveryMethod == DeliveryMethod.PROGRESSIVE_HTTP ||
                    it.deliveryMethod == DeliveryMethod.DASH)
        }
        val capped = usable.filter { it.height in 1..maxHeight }.ifEmpty { usable }
        // Highest resolution first; at equal height prefer MP4 (hardware decoded on most phones).
        return capped.sortedWith(
            compareByDescending<VideoStream> { it.height }
                .thenByDescending { it.format == MediaFormat.MPEG_4 }
                .thenByDescending { it.fps }
        ).firstOrNull()
    }

    private fun pickAudio(streams: List<AudioStream>): AudioStream? {
        val usable = streams.filter {
            it.itagItem != null &&
                (it.deliveryMethod == DeliveryMethod.PROGRESSIVE_HTTP ||
                    it.deliveryMethod == DeliveryMethod.DASH)
        }
        // Prefer the original language track over dubbed / descriptive ones.
        val original = usable.filter {
            it.audioTrackType == null || it.audioTrackType == AudioTrackType.ORIGINAL
        }.ifEmpty { usable }
        return original.sortedWith(
            compareByDescending<AudioStream> { it.format == MediaFormat.M4A }
                .thenByDescending { it.averageBitrate }
        ).firstOrNull()
    }

    private fun buildSource(stream: Stream, info: StreamInfo): MediaSource {
        val itag = stream.itagItem!!
        return when (stream.deliveryMethod) {
            DeliveryMethod.DASH -> {
                val manifest = YoutubeOtfDashManifestCreator
                    .fromOtfStreamingUrl(stream.content, itag, info.duration)
                dash(manifest, stream)
            }
            else -> try {
                val manifest = YoutubeProgressiveDashManifestCreator
                    .fromProgressiveStreamingUrl(stream.content, itag, info.duration)
                dash(manifest, stream)
            } catch (e: Exception) {
                progressive(stream.content)
            }
        }
    }

    private fun dash(manifestXml: String, stream: Stream): MediaSource {
        val manifest: DashManifest = DashManifestParser().parse(
            Uri.parse(stream.manifestUrl ?: ""),
            ByteArrayInputStream(manifestXml.toByteArray(Charsets.UTF_8)),
        )
        return DashMediaSource.Factory(DefaultDashChunkSource.Factory(ytDash), ytDash)
            .createMediaSource(manifest, MediaItem.fromUri(Uri.parse(stream.content)))
    }

    private fun progressive(url: String): MediaSource =
        ProgressiveMediaSource.Factory(ytProgressive)
            .createMediaSource(MediaItem.fromUri(Uri.parse(url)))
}

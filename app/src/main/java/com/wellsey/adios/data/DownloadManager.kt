package com.wellsey.adios.data

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaMuxer
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.google.android.exoplayer2.C
import com.google.android.exoplayer2.upstream.DataSpec
import com.wellsey.adios.R
import com.wellsey.adios.player.StreamResolver
import com.wellsey.adios.player.YoutubeHttpDataSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject
import org.schabi.newpipe.extractor.MediaFormat
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.stream.DeliveryMethod
import org.schabi.newpipe.extractor.stream.Stream
import org.schabi.newpipe.extractor.stream.StreamInfo
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import kotlin.coroutines.coroutineContext

enum class DownloadKind { VIDEO, AUDIO }
enum class DownloadStatus { QUEUED, RUNNING, DONE, FAILED }

data class DownloadItem(
    val key: String,              // "<videoId>-video" or "<videoId>-audio"
    val videoId: String,
    val kind: DownloadKind,
    val title: String,
    val channelName: String,
    val thumbnailUrl: String?,
    val status: DownloadStatus = DownloadStatus.QUEUED,
    val progress: Float = 0f,
    val uri: String? = null,       // where the finished file lives
    val quality: String? = null,
    val sizeBytes: Long = 0,
    val error: String? = null,
)

/**
 * Downloads videos (video + audio joined into one .mp4) or just the audio (.m4a).
 * Files are saved to Movies/Ad-ios and Music/Ad-ios so other apps can see them.
 */
class DownloadManager(private val context: Context, private val settings: Settings) {

    private val file = File(context.filesDir, "downloads.json")
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val queue = Mutex()

    private val _items = MutableStateFlow(load())
    val items: StateFlow<List<DownloadItem>> = _items.asStateFlow()

    fun isDownloaded(videoId: String, kind: DownloadKind) =
        _items.value.any { it.videoId == videoId && it.kind == kind && it.status == DownloadStatus.DONE }

    fun enqueue(videoId: String, kind: DownloadKind, title: String, channel: String, thumb: String?) {
        val key = "$videoId-${kind.name.lowercase()}"
        val existing = _items.value.find { it.key == key }
        if (existing != null && existing.status != DownloadStatus.FAILED) return
        upsert(DownloadItem(key, videoId, kind, title, channel, thumb))
        scope.launch {
            queue.withLock { process(key) }
        }
    }

    fun delete(item: DownloadItem) {
        item.uri?.let { uri ->
            runCatching {
                val u = Uri.parse(uri)
                if (u.scheme == "content") context.contentResolver.delete(u, null, null)
                else File(u.path ?: "").delete()
            }
        }
        _items.update { list -> list.filterNot { it.key == item.key } }
        persist()
    }

    // ------------------------------------------------------------------ work

    private suspend fun process(key: String) {
        val item = _items.value.find { it.key == key } ?: return
        update(key) { it.copy(status = DownloadStatus.RUNNING, progress = 0f, error = null) }
        notifyProgress(item, 0f)
        val work = File(context.cacheDir, "dl-$key").apply { deleteRecursively(); mkdirs() }
        try {
            val info = StreamInfo.getInfo(ServiceList.YouTube, "https://www.youtube.com/watch?v=${item.videoId}")
            val audio = StreamResolver.pickAudio(info.audioStreams.filter { it.format == MediaFormat.M4A })
                ?: throw IllegalStateException("No downloadable audio for this video")

            val out = File(work, "out.${if (item.kind == DownloadKind.VIDEO) "mp4" else "m4a"}")
            var quality: String? = null
            if (item.kind == DownloadKind.VIDEO) {
                // MP4 (H.264) video so it can be joined with the M4A audio without re-encoding.
                val video = StreamResolver.pickVideoOnly(
                    info.videoOnlyStreams.filter { it.format == MediaFormat.MPEG_4 },
                    settings.downloadHeight,
                ) ?: throw IllegalStateException("No downloadable video for this video")
                quality = "${video.height}p"
                val vFile = File(work, "v.mp4")
                val aFile = File(work, "a.m4a")
                fetch(video, vFile) { p -> progress(item, key, p * 0.8f) }
                fetch(audio, aFile) { p -> progress(item, key, 0.8f + p * 0.15f) }
                mux(listOf(vFile, aFile), out)
            } else {
                quality = "${audio.averageBitrate.takeIf { it > 0 } ?: "?"} kbps"
                val aFile = File(work, "a.m4a")
                fetch(audio, aFile) { p -> progress(item, key, p * 0.95f) }
                mux(listOf(aFile), out)
            }
            val uri = publish(out, item)
            update(key) {
                it.copy(
                    status = DownloadStatus.DONE, progress = 1f, uri = uri.toString(),
                    quality = quality, sizeBytes = out.length(),
                )
            }
            notifyDone(item, null)
        } catch (e: Exception) {
            update(key) { it.copy(status = DownloadStatus.FAILED, error = e.message ?: e.javaClass.simpleName) }
            notifyDone(item, e.message ?: "Download failed")
        } finally {
            work.deleteRecursively()
            persist()
        }
    }

    private var lastPersist = 0L
    private fun progress(item: DownloadItem, key: String, p: Float) {
        update(key) { it.copy(progress = p) }
        val now = System.currentTimeMillis()
        if (now - lastPersist > 1000) {
            lastPersist = now
            notifyProgress(item, p)
        }
    }

    /** Reads a stream through the same YouTube data source the player uses, in chunks. */
    private suspend fun fetch(stream: Stream, dest: File, onProgress: (Float) -> Unit) {
        val total = stream.itagItem?.contentLength ?: -1L
        val source = YoutubeHttpDataSource.Factory()
            .setRangeParameterEnabled(true)
            .setRnParameterEnabled(true)
            .createDataSource()
        val buf = ByteArray(64 * 1024)
        val chunk = 4L * 1024 * 1024
        var pos = 0L
        FileOutputStream(dest).use { out ->
            while (true) {
                coroutineContext.ensureActive()
                val len = if (total > 0) minOf(chunk, total - pos) else C.LENGTH_UNSET.toLong()
                if (total > 0 && len <= 0) break
                val spec = DataSpec.Builder()
                    .setUri(Uri.parse(stream.content))
                    .setPosition(pos)
                    .setLength(len)
                    .build()
                var readThisChunk = 0L
                try {
                    source.open(spec)
                    while (true) {
                        val n = source.read(buf, 0, buf.size)
                        if (n == C.RESULT_END_OF_INPUT) break
                        out.write(buf, 0, n)
                        readThisChunk += n
                        pos += n
                        if (total > 0) onProgress(pos.toFloat() / total)
                    }
                } finally {
                    source.close()
                }
                if (total <= 0 || readThisChunk == 0L) break
            }
        }
        if (total > 0 && pos < total) throw IllegalStateException("Download stopped early")
    }

    /** Joins (or just tidies up) the downloaded tracks into a normal MP4/M4A file. */
    private fun mux(inputs: List<File>, out: File) {
        val muxer = MediaMuxer(out.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        val extractors = inputs.map { f -> MediaExtractor().apply { setDataSource(f.path) } }
        try {
            val tracks = extractors.map { ex ->
                ex.selectTrack(0)
                muxer.addTrack(ex.getTrackFormat(0))
            }
            muxer.start()
            val buffer = ByteBuffer.allocate(4 * 1024 * 1024)
            val info = MediaCodec.BufferInfo()
            extractors.forEachIndexed { i, ex ->
                while (true) {
                    val size = ex.readSampleData(buffer, 0)
                    if (size < 0) break
                    info.offset = 0
                    info.size = size
                    info.presentationTimeUs = ex.sampleTime
                    info.flags = if (ex.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0) {
                        MediaCodec.BUFFER_FLAG_KEY_FRAME
                    } else 0
                    muxer.writeSampleData(tracks[i], buffer, info)
                    ex.advance()
                }
            }
            muxer.stop()
        } finally {
            extractors.forEach { it.release() }
            runCatching { muxer.release() }
        }
    }

    /** Copies the finished file into Movies/Ad-ios or Music/Ad-ios. */
    private fun publish(file: File, item: DownloadItem): Uri {
        val isVideo = item.kind == DownloadKind.VIDEO
        val ext = if (isVideo) "mp4" else "m4a"
        val name = safeName(item.title).ifBlank { item.videoId } + " [" + item.videoId + "]." + ext
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val collection = if (isVideo) {
                MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            } else {
                MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            }
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                put(MediaStore.MediaColumns.MIME_TYPE, if (isVideo) "video/mp4" else "audio/mp4")
                put(
                    MediaStore.MediaColumns.RELATIVE_PATH,
                    (if (isVideo) Environment.DIRECTORY_MOVIES else Environment.DIRECTORY_MUSIC) + "/Ad-ios",
                )
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val resolver = context.contentResolver
            val uri = resolver.insert(collection, values)
                ?: throw IllegalStateException("Couldn't create the file")
            resolver.openOutputStream(uri)?.use { out -> file.inputStream().use { it.copyTo(out) } }
            values.clear()
            values.put(MediaStore.MediaColumns.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
            return uri
        }
        // Android 8/9: keep it in the app's own folder (no storage permission needed).
        val dir = context.getExternalFilesDir(
            if (isVideo) Environment.DIRECTORY_MOVIES else Environment.DIRECTORY_MUSIC
        ) ?: context.filesDir
        val dest = File(dir, name)
        file.copyTo(dest, overwrite = true)
        return Uri.fromFile(dest)
    }

    private fun safeName(s: String) =
        s.replace(Regex("[^\\p{L}\\p{N} ._-]"), "").replace(Regex("\\s+"), " ").trim().take(80)

    // ------------------------------------------------------------------ notifications

    private fun canNotify(): Boolean =
        Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = context.getSystemService(NotificationManager::class.java)
            if (nm.getNotificationChannel(CHANNEL) == null) {
                nm.createNotificationChannel(
                    NotificationChannel(
                        CHANNEL, context.getString(R.string.downloads_channel),
                        NotificationManager.IMPORTANCE_LOW,
                    )
                )
            }
        }
    }

    private fun notifyProgress(item: DownloadItem, p: Float) {
        if (!canNotify()) return
        ensureChannel()
        val n = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(item.title)
            .setContentText(if (item.kind == DownloadKind.VIDEO) "Downloading video" else "Downloading audio")
            .setProgress(100, (p * 100).toInt(), p <= 0f)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .build()
        try {
            NotificationManagerCompat.from(context).notify(item.key.hashCode(), n)
        } catch (_: SecurityException) {
        }
    }

    private fun notifyDone(item: DownloadItem, error: String?) {
        if (!canNotify()) return
        ensureChannel()
        val n = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(item.title)
            .setContentText(error?.let { "Failed: $it" } ?: "Downloaded")
            .setAutoCancel(true)
            .build()
        try {
            NotificationManagerCompat.from(context).notify(item.key.hashCode(), n)
        } catch (_: SecurityException) {
        }
    }

    // ------------------------------------------------------------------ storage

    private fun upsert(item: DownloadItem) {
        _items.update { list -> listOf(item) + list.filterNot { it.key == item.key } }
        persist()
    }

    private fun update(key: String, transform: (DownloadItem) -> DownloadItem) {
        _items.update { list -> list.map { if (it.key == key) transform(it) else it } }
    }

    private fun persist() {
        val arr = JSONArray()
        _items.value.forEach {
            arr.put(
                JSONObject()
                    .put("key", it.key).put("id", it.videoId).put("kind", it.kind.name)
                    .put("title", it.title).put("channel", it.channelName).put("thumb", it.thumbnailUrl ?: "")
                    .put("status", it.status.name).put("uri", it.uri ?: "").put("quality", it.quality ?: "")
                    .put("size", it.sizeBytes).put("error", it.error ?: "")
            )
        }
        runCatching {
            val tmp = File(file.parentFile, file.name + ".tmp")
            tmp.writeText(arr.toString())
            tmp.renameTo(file)
        }
    }

    private fun load(): List<DownloadItem> = try {
        if (!file.exists()) emptyList() else {
            val arr = JSONArray(file.readText())
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                var status = DownloadStatus.valueOf(o.optString("status", "FAILED"))
                var error = o.optString("error").ifBlank { null }
                // Anything unfinished when the app last closed didn't complete.
                if (status == DownloadStatus.RUNNING || status == DownloadStatus.QUEUED) {
                    status = DownloadStatus.FAILED
                    error = "Interrupted. Tap retry."
                }
                DownloadItem(
                    key = o.getString("key"),
                    videoId = o.getString("id"),
                    kind = DownloadKind.valueOf(o.getString("kind")),
                    title = o.optString("title"),
                    channelName = o.optString("channel"),
                    thumbnailUrl = o.optString("thumb").ifBlank { null },
                    status = status,
                    progress = if (status == DownloadStatus.DONE) 1f else 0f,
                    uri = o.optString("uri").ifBlank { null },
                    quality = o.optString("quality").ifBlank { null },
                    sizeBytes = o.optLong("size"),
                    error = error,
                )
            }
        }
    } catch (e: Exception) {
        emptyList()
    }

    companion object {
        private const val CHANNEL = "downloads"
    }
}

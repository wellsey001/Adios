package com.wellsey.adios.ui

import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.google.android.exoplayer2.ui.StyledPlayerView
import com.wellsey.adios.data.DownloadKind
import com.wellsey.adios.data.DownloadStatus
import com.wellsey.adios.data.SponsorBlock

/**
 * The video surface. Shared by the full player, the mini-player, fullscreen and picture-in-picture.
 */
@Composable
fun VideoSurface(
    vm: AppViewModel,
    modifier: Modifier,
    showControls: Boolean,
    onFullscreenToggle: (Boolean) -> Unit,
) {
    val np by vm.nowPlaying.collectAsState()
    Box(modifier.background(Color.Black)) {
        AndroidView(
            factory = { ctx ->
                StyledPlayerView(ctx).apply {
                    layoutParams = FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT,
                    )
                    player = vm.player
                    keepScreenOn = true
                    setShowNextButton(false)
                    setShowPreviousButton(false)
                    setFullscreenButtonClickListener { full -> onFullscreenToggle(full) }
                }
            },
            update = { view ->
                view.useController = showControls
                if (!showControls) view.hideController()
            },
            onRelease = { view -> view.player = null },
            modifier = Modifier.fillMaxSize(),
        )
        val state = np
        if (state != null && state.loading) {
            CircularProgressIndicator(Modifier.align(Alignment.Center))
        }
        if (showControls && state?.error != null) {
            Column(
                Modifier
                    .align(Alignment.Center)
                    .padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(state.error, color = Color.White)
                Button(onClick = { vm.play(state.videoId) }, modifier = Modifier.padding(top = 12.dp)) {
                    Text("Try again")
                }
            }
        }
    }
}

/** Small bar above the tabs while you browse. Tap to open the full player. */
@Composable
fun MiniPlayer(vm: AppViewModel) {
    val npState by vm.nowPlaying.collectAsState()
    val playing by vm.isPlaying.collectAsState()
    val np = npState ?: return
    Column {
        HorizontalDivider()
        Row(
            Modifier
                .fillMaxWidth()
                .height(64.dp)
                .background(MaterialTheme.colorScheme.surfaceVariant)
                .clickable { vm.expandPlayer() },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            VideoSurface(
                vm,
                Modifier
                    .width(114.dp)
                    .fillMaxSize(),
                showControls = false,
                onFullscreenToggle = {},
            )
            Column(
                Modifier
                    .weight(1f)
                    .padding(horizontal = 10.dp)
            ) {
                Text(
                    np.title.ifBlank { "Loading…" },
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    np.channelName,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            IconButton(onClick = { vm.togglePlayPause() }) {
                if (playing) {
                    // Pause glyph drawn from two bars (no pause icon in the core icon set).
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Box(Modifier.width(5.dp).height(18.dp).background(MaterialTheme.colorScheme.onSurface))
                        Box(Modifier.width(5.dp).height(18.dp).background(MaterialTheme.colorScheme.onSurface))
                    }
                } else {
                    Icon(Icons.Filled.PlayArrow, contentDescription = "Play")
                }
            }
            IconButton(onClick = { vm.closePlayer() }) {
                Icon(Icons.Filled.Close, contentDescription = "Close player")
            }
        }
    }
}

@Composable
fun PlayerScreen(
    vm: AppViewModel,
    onFullscreenToggle: (Boolean) -> Unit,
    onShare: (String) -> Unit,
) {
    val npState by vm.nowPlaying.collectAsState()
    val channels by vm.subscriptions.channels.collectAsState()
    val downloads by vm.downloads.items.collectAsState()
    val np = npState ?: return
    val subscribed = np.channelId != null && channels.any { it.id == np.channelId }
    var expanded by remember(np.videoId) { mutableStateOf(false) }

    fun dlState(kind: DownloadKind) = downloads.firstOrNull { it.videoId == np.videoId && it.kind == kind }

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        VideoSurface(
            vm,
            Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f),
            showControls = true,
            onFullscreenToggle = onFullscreenToggle,
        )
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp)
        ) {
            Row(verticalAlignment = Alignment.Top) {
                IconButton(onClick = { vm.collapsePlayer() }) {
                    Icon(Icons.Filled.KeyboardArrowDown, contentDescription = "Minimise player")
                }
                Text(
                    np.title.ifBlank { "Loading…" },
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier
                        .weight(1f)
                        .padding(top = 10.dp),
                )
                IconButton(onClick = { vm.closePlayer() }) { Icon(Icons.Filled.Close, contentDescription = "Close player") }
            }
            Text(
                listOfNotNull(
                    if (np.offline) "Downloaded" else null,
                    np.viewCount?.let { formatViews(it) },
                    np.uploaded,
                    np.quality,
                ).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 12.dp),
            )

            if (np.channelName.isNotBlank()) {
                Row(
                    Modifier.padding(vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        np.channelName,
                        style = MaterialTheme.typography.titleSmall,
                        color = if (np.channelId != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier
                            .weight(1f)
                            .clickable(enabled = np.channelId != null) { vm.openChannel(np.channelId, np.channelName) }
                            .padding(vertical = 8.dp),
                    )
                    if (np.channelId != null) {
                        if (subscribed) {
                            OutlinedButton(onClick = { vm.toggleSubscription(np.channelId, np.channelName) }) {
                                Text("Subscribed")
                            }
                        } else {
                            Button(onClick = { vm.toggleSubscription(np.channelId, np.channelName) }) {
                                Text("Subscribe")
                            }
                        }
                    }
                }
            }

            // Action row: share, downloads, speed, quality, subtitles
            Row(
                Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(onClick = { onShare("https://youtu.be/${np.videoId}") }) { Text("Share") }
                if (!np.offline) {
                    DownloadButton("Download", dlState(DownloadKind.VIDEO)?.status) { vm.download(DownloadKind.VIDEO) }
                    DownloadButton("Audio", dlState(DownloadKind.AUDIO)?.status) { vm.download(DownloadKind.AUDIO) }
                }
                MenuButton(
                    label = "Speed ${formatSpeed(np.speed)}",
                    options = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f).map { formatSpeed(it) to it },
                    selected = np.speed,
                ) { vm.setSpeed(it) }
                if (!np.offline && np.heights.isNotEmpty()) {
                    MenuButton(
                        label = np.quality ?: "Quality",
                        options = np.heights.map { "${it}p" to it },
                        selected = np.currentHeight,
                    ) { vm.changeStream(height = it) }
                }
                if (!np.offline && np.subtitles.isNotEmpty()) {
                    val current = np.subtitles.firstOrNull { it.key == np.subtitleKey }
                    MenuButton(
                        label = if (current == null) "Subtitles off" else "CC: ${current.label}",
                        options = listOf("Off" to "") + np.subtitles.map { it.label to it.key },
                        selected = np.subtitleKey ?: "",
                    ) { key -> vm.changeStream(subtitleKey = key.ifBlank { null }) }
                }
            }

            if (np.segments.isNotEmpty()) {
                val cats = np.segments.map { SponsorBlock.CATEGORIES[it.category] ?: it.category }.distinct()
                Text(
                    "SponsorBlock: ${np.segments.size} segment(s) to skip (${cats.joinToString()})",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(top = 12.dp),
                )
            }

            if (np.description.isNotBlank()) {
                Text(
                    np.description,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = if (expanded) Int.MAX_VALUE else 4,
                    modifier = Modifier
                        .padding(top = 12.dp, bottom = 24.dp)
                        .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(12.dp))
                        .clickable { expanded = !expanded }
                        .padding(12.dp)
                        .animateContentSize(),
                )
            }
        }
    }
}

@Composable
private fun DownloadButton(label: String, status: DownloadStatus?, onClick: () -> Unit) {
    val text = when (status) {
        DownloadStatus.DONE -> "$label ✓"
        DownloadStatus.RUNNING, DownloadStatus.QUEUED -> "$label…"
        else -> label
    }
    OutlinedButton(
        onClick = onClick,
        enabled = status == null || status == DownloadStatus.FAILED,
    ) { Text(text) }
}

@Composable
private fun <T> MenuButton(label: String, options: List<Pair<String, T>>, selected: T?, onPick: (T) -> Unit) {
    var menuOpen by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(onClick = { menuOpen = true }) { Text(label, maxLines = 1) }
        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
            options.forEach { (text, value) ->
                DropdownMenuItem(
                    text = {
                        Text(
                            text,
                            fontWeight = if (value == selected) FontWeight.Bold else FontWeight.Normal,
                            color = if (value == selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                        )
                    },
                    onClick = {
                        menuOpen = false
                        onPick(value)
                    },
                )
            }
        }
    }
}

private fun formatSpeed(s: Float): String =
    (if (s % 1f == 0f) "${s.toInt()}" else s.toString().trimEnd('0')) + "×"

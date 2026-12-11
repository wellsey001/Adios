package com.wellsey.adios.ui

import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.google.android.exoplayer2.ui.StyledPlayerView
import com.wellsey.adios.data.SponsorBlock

/**
 * The video surface. Shared by the normal player screen, fullscreen and picture-in-picture.
 */
@Composable
fun VideoSurface(
    vm: AppViewModel,
    modifier: Modifier,
    showControls: Boolean,
    isFullscreen: Boolean,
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
        if (state?.error != null) {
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

@Composable
fun PlayerScreen(
    vm: AppViewModel,
    onClose: () -> Unit,
    onFullscreenToggle: (Boolean) -> Unit,
    onShare: (String) -> Unit,
) {
    val npState by vm.nowPlaying.collectAsState()
    val channels by vm.subscriptions.channels.collectAsState()
    val np = npState ?: return
    val subscribed = np.channelId != null && channels.any { it.id == np.channelId }
    var expanded by remember(np.videoId) { mutableStateOf(false) }

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        VideoSurface(
            vm,
            Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f),
            showControls = true,
            isFullscreen = false,
            onFullscreenToggle = onFullscreenToggle,
        )
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp)
        ) {
            Row(verticalAlignment = Alignment.Top) {
                Text(
                    np.title.ifBlank { "Loading…" },
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = onClose) { Icon(Icons.Filled.Close, contentDescription = "Close player") }
            }
            Text(
                listOfNotNull(
                    np.viewCount?.let { formatViews(it) },
                    np.uploaded,
                    np.quality,
                ).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            if (np.channelName.isNotBlank()) {
                Row(
                    Modifier.padding(vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(np.channelName, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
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

            Row {
                OutlinedButton(onClick = { onShare("https://youtu.be/${np.videoId}") }) { Text("Share") }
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
                        .padding(top = 12.dp)
                        .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(12.dp))
                        .clickable { expanded = !expanded }
                        .padding(12.dp)
                        .animateContentSize(),
                )
            }
        }
    }
}

@file:OptIn(ExperimentalMaterial3Api::class)

package com.wellsey.adios.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.wellsey.adios.BuildConfig
import com.wellsey.adios.data.DownloadItem
import com.wellsey.adios.data.DownloadKind
import com.wellsey.adios.data.DownloadStatus
import com.wellsey.adios.data.SponsorBlock

// ---------------------------------------------------------------- Feed

@Composable
fun FeedScreen(vm: AppViewModel, onImport: () -> Unit, onSync: () -> Unit) {
    val state by vm.feed.collectAsState()
    val channels by vm.subscriptions.channels.collectAsState()
    val filters by vm.feedFilters.collectAsState()
    val history by vm.history.entries.collectAsState()

    val visible = state.videos.filter { v ->
        !(filters.hideShorts && v.isShort) && !(filters.hideWatched && history[v.id]?.isWatched == true)
    }

    Column(Modifier.fillMaxSize()) {
        TopAppBar(
            title = { Text("Subscriptions") },
            actions = {
                IconButton(onClick = { vm.refreshFeed() }, enabled = !state.loading) {
                    Icon(Icons.Filled.Refresh, contentDescription = "Refresh")
                }
            },
        )
        state.progress?.takeIf { state.loading }?.let { (done, total) ->
            LinearProgressIndicator(
                progress = { if (total == 0) 0f else done.toFloat() / total },
                modifier = Modifier.fillMaxWidth(),
            )
        }
        when {
            channels.isEmpty() -> EmptyState(
                "No subscriptions yet",
                "Bring them over from YouTube with a Takeout file, or copy them across by signing in once. " +
                    "They're stored only on this phone.",
            ) {
                Button(onClick = onImport) { Text("Import Takeout or NewPipe file") }
                Spacer(Modifier.height(8.dp))
                OutlinedButton(onClick = onSync) { Text("Copy from my YouTube account") }
            }
            state.videos.isEmpty() && state.loading -> Box(Modifier.fillMaxSize(), Alignment.Center) {
                CircularProgressIndicator()
            }
            else -> PullToRefreshBox(
                isRefreshing = state.loading,
                onRefresh = { vm.refreshFeed() },
                modifier = Modifier.fillMaxSize(),
            ) {
                LazyColumn(Modifier.fillMaxSize()) {
                    item {
                        Row(
                            Modifier.padding(horizontal = 12.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            FilterChip(
                                selected = filters.hideShorts,
                                onClick = { vm.setHideShorts(!filters.hideShorts) },
                                label = { Text("Hide Shorts") },
                            )
                            FilterChip(
                                selected = filters.hideWatched,
                                onClick = { vm.setHideWatched(!filters.hideWatched) },
                                label = { Text("Hide watched") },
                            )
                        }
                    }
                    if (state.failed.isNotEmpty()) {
                        item {
                            Text(
                                "Couldn't load ${state.failed.size} channel(s): " +
                                    state.failed.take(3).joinToString() +
                                    if (state.failed.size > 3) "…" else "",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                            )
                        }
                    }
                    if (visible.isEmpty()) {
                        item {
                            Text(
                                if (state.videos.isEmpty()) "Pull down to load the latest videos."
                                else "Everything's hidden by your filters.",
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(24.dp),
                            )
                        }
                    }
                    items(visible, key = { it.id }) { v ->
                        VideoCard(v, progress = history[v.id]?.progress) { vm.play(v.id) }
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------- Search

@Composable
fun SearchScreen(vm: AppViewModel) {
    val state by vm.search.collectAsState()
    val history by vm.history.entries.collectAsState()
    var text by rememberSaveable { mutableStateOf(state.query) }
    val keyboard = LocalSoftwareKeyboardController.current

    Column(Modifier.fillMaxSize()) {
        OutlinedTextField(
            value = text,
            onValueChange = { text = it },
            placeholder = { Text("Search, or paste a YouTube link") },
            singleLine = true,
            leadingIcon = { Icon(Icons.Filled.Search, null) },
            trailingIcon = {
                if (text.isNotEmpty()) IconButton(onClick = { text = "" }) { Icon(Icons.Filled.Clear, "Clear") }
            },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { keyboard?.hide(); vm.search(text) }),
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
        )
        when {
            state.loading -> Box(Modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator() }
            state.error != null -> EmptyState("Search failed", state.error!!) {
                Button(onClick = { vm.search(state.query) }) { Text("Try again") }
            }
            state.results.isEmpty() && state.query.isNotEmpty() -> EmptyState("No results", "Try different words.")
            state.results.isEmpty() -> EmptyState(
                "No ads. Ever.",
                "Search for anything. Ad-iós only plays the video itself, so there's nothing to skip.",
            )
            else -> LazyColumn(Modifier.fillMaxSize()) {
                items(state.results, key = { it.id }) { v ->
                    VideoCard(v, progress = history[v.id]?.progress) { vm.play(v.id) }
                }
            }
        }
    }
}

// ---------------------------------------------------------------- Library

@Composable
fun LibraryScreen(vm: AppViewModel, onImport: () -> Unit, onSync: () -> Unit) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    Column(Modifier.fillMaxSize()) {
        TopAppBar(title = { Text("Library") })
        TabRow(selectedTabIndex = tab) {
            listOf("History", "Downloads", "Channels").forEachIndexed { i, label ->
                Tab(selected = tab == i, onClick = { tab = i }, text = { Text(label) })
            }
        }
        when (tab) {
            0 -> HistoryList(vm)
            1 -> DownloadsList(vm)
            else -> ChannelsList(vm, onImport, onSync)
        }
    }
}

@Composable
private fun HistoryList(vm: AppViewModel) {
    val history by vm.history.entries.collectAsState()
    val list = history.values.sortedByDescending { it.watchedAt }
    if (list.isEmpty()) {
        EmptyState("Nothing watched yet", "Videos you watch show up here, with where you got to. Kept only on this phone.")
        return
    }
    LazyColumn(Modifier.fillMaxSize()) {
        item {
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = { vm.clearHistory() }) { Text("Clear history") }
            }
        }
        items(list, key = { it.videoId }) { e ->
            Box {
                VideoCard(e.toVideoItem(), progress = e.progress) { vm.play(e.videoId) }
                IconButton(
                    onClick = { vm.removeFromHistory(e.videoId) },
                    modifier = Modifier.align(Alignment.TopEnd).padding(14.dp),
                ) {
                    Icon(
                        Icons.Filled.Close,
                        contentDescription = "Remove from history",
                        modifier = Modifier
                            .background(MaterialTheme.colorScheme.background.copy(alpha = 0.7f), CircleShape)
                            .padding(4.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun DownloadsList(vm: AppViewModel) {
    val items by vm.downloads.items.collectAsState()
    if (items.isEmpty()) {
        EmptyState(
            "No downloads",
            "Open a video and tap Download to save it, or Audio for just the sound. " +
                "Files go to Movies/Ad-ios and Music/Ad-ios.",
        )
        return
    }
    LazyColumn(Modifier.fillMaxSize()) {
        items(items, key = { it.key }) { d -> DownloadRow(d, vm) }
    }
}

@Composable
private fun DownloadRow(d: DownloadItem, vm: AppViewModel) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(enabled = d.status == DownloadStatus.DONE) { vm.playOffline(d) }
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AsyncImage(
            model = d.thumbnailUrl,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .width(120.dp)
                .aspectRatio(16f / 9f)
                .clip(RoundedCornerShape(8.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant),
        )
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(d.title, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
            val kind = if (d.kind == DownloadKind.VIDEO) "Video" else "Audio"
            val detail = when (d.status) {
                DownloadStatus.QUEUED -> "$kind · waiting"
                DownloadStatus.RUNNING -> "$kind · ${(d.progress * 100).toInt()}%"
                DownloadStatus.DONE -> listOfNotNull(kind, d.quality, formatBytes(d.sizeBytes).ifBlank { null })
                    .joinToString(" · ")
                DownloadStatus.FAILED -> "$kind · ${d.error ?: "failed"}"
            }
            Text(
                detail,
                style = MaterialTheme.typography.bodySmall,
                color = if (d.status == DownloadStatus.FAILED) MaterialTheme.colorScheme.error
                else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
            )
            if (d.status == DownloadStatus.RUNNING) {
                LinearProgressIndicator(
                    progress = { d.progress },
                    modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                )
            }
        }
        when (d.status) {
            DownloadStatus.DONE -> IconButton(onClick = { vm.playOffline(d) }) {
                Icon(Icons.Filled.PlayArrow, contentDescription = "Play ${d.title}")
            }
            DownloadStatus.FAILED -> IconButton(onClick = { vm.retryDownload(d) }) {
                Icon(Icons.Filled.Refresh, contentDescription = "Retry download")
            }
            else -> {}
        }
        if (d.status != DownloadStatus.RUNNING) {
            IconButton(onClick = { vm.deleteDownload(d) }) {
                Icon(Icons.Filled.Delete, contentDescription = "Delete download")
            }
        }
    }
}

@Composable
private fun ChannelsList(vm: AppViewModel, onImport: () -> Unit, onSync: () -> Unit) {
    val channels by vm.subscriptions.channels.collectAsState()
    if (channels.isEmpty()) {
        EmptyState("No channels", "Import your subscriptions, or tap Subscribe on any channel.") {
            Button(onClick = onImport) { Text("Import file") }
            Spacer(Modifier.height(8.dp))
            OutlinedButton(onClick = onSync) { Text("Copy from my YouTube account") }
        }
        return
    }
    LazyColumn(Modifier.fillMaxSize()) {
        item {
            Text(
                "${channels.size} channels",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
        }
        items(channels, key = { it.id }) { ch ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable { vm.openChannel(ch.id, ch.name) }
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AsyncImage(
                    model = ch.avatarUrl,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.surfaceVariant),
                )
                Text(
                    ch.name,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 12.dp),
                )
                IconButton(onClick = { vm.unsubscribe(ch) }) {
                    Icon(Icons.Filled.Close, contentDescription = "Unsubscribe from ${ch.name}")
                }
            }
        }
    }
}

// ---------------------------------------------------------------- Channel page

@Composable
fun ChannelScreen(vm: AppViewModel) {
    val stateOrNull by vm.channel.collectAsState()
    val channels by vm.subscriptions.channels.collectAsState()
    val history by vm.history.entries.collectAsState()
    val state = stateOrNull ?: return
    val subscribed = channels.any { it.id == state.id }

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        TopAppBar(
            title = { Text(state.name.ifBlank { "Channel" }, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            navigationIcon = {
                IconButton(onClick = { vm.closeChannel() }) {
                    Icon(Icons.Filled.ArrowBack, contentDescription = "Back")
                }
            },
        )
        LazyColumn(Modifier.fillMaxSize()) {
            item {
                Row(
                    Modifier.fillMaxWidth().padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    AsyncImage(
                        model = state.avatarUrl,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(64.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.surfaceVariant),
                    )
                    Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                        Text(state.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        state.subscribers?.let {
                            Text(
                                formatViews(it).replace("views", "subscribers").replace("view", "subscriber"),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    if (subscribed) {
                        OutlinedButton(onClick = { vm.toggleSubscription(state.id, state.name) }) { Text("Subscribed") }
                    } else {
                        Button(onClick = { vm.toggleSubscription(state.id, state.name) }) { Text("Subscribe") }
                    }
                }
            }
            when {
                state.loading -> item {
                    Box(Modifier.fillMaxWidth().padding(32.dp), Alignment.Center) { CircularProgressIndicator() }
                }
                state.error != null -> item {
                    Column(Modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(state.error, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Button(onClick = { vm.openChannel(state.id, state.name) }, modifier = Modifier.padding(top = 12.dp)) {
                            Text("Try again")
                        }
                    }
                }
                state.videos.isEmpty() -> item {
                    Text("No videos found.", modifier = Modifier.padding(24.dp))
                }
                else -> items(state.videos, key = { it.id }) { v ->
                    VideoCard(v, progress = history[v.id]?.progress) { vm.play(v.id) }
                }
            }
        }
    }
}

// ---------------------------------------------------------------- Settings

@Composable
fun SettingsScreen(
    vm: AppViewModel,
    onImport: () -> Unit,
    onExport: () -> Unit,
    onSync: () -> Unit,
    onOpenUrl: (String) -> Unit,
) {
    var maxHeight by remember { mutableIntStateOf(vm.settings.maxHeight) }
    var downloadHeight by remember { mutableIntStateOf(vm.settings.downloadHeight) }
    var resume by remember { mutableStateOf(vm.settings.resumePlayback) }
    var sbEnabled by remember { mutableStateOf(vm.settings.sponsorBlockEnabled) }
    var sbCats by remember { mutableStateOf(vm.settings.sponsorBlockCategories) }
    val filters by vm.feedFilters.collectAsState()
    val update by vm.availableUpdate.collectAsState()

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
    ) {
        TopAppBar(title = { Text("Settings") })
        com.wellsey.adios.SeasonalSetting(Modifier.padding(horizontal = 16.dp))

        SectionTitle("Playback")
        Text(
            "Highest quality to stream. Lower saves mobile data.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 16.dp),
        )
        HeightChips(listOf(480, 720, 1080, 1440, 2160), maxHeight) { maxHeight = it; vm.settings.maxHeight = it }
        SettingRow("Resume where you left off", "Pick up part-watched videos from the same spot") {
            Switch(checked = resume, onCheckedChange = { resume = it; vm.settings.resumePlayback = it })
        }

        HorizontalDivider(Modifier.padding(vertical = 8.dp))
        SectionTitle("Look")
        SettingRow("Opening animation", "Plays when you open Ad-iós") {
            val ctx = androidx.compose.ui.platform.LocalContext.current
            var opening by remember { mutableStateOf(com.wellsey.adios.Opening.isOn(ctx)) }
            Switch(checked = opening, onCheckedChange = { opening = it; com.wellsey.adios.Opening.setOn(ctx, it) })
        }

        HorizontalDivider(Modifier.padding(vertical = 8.dp))
        SectionTitle("Feed")
        SettingRow("Hide Shorts", "Leave Shorts out of your subscription feed") {
            Switch(checked = filters.hideShorts, onCheckedChange = { vm.setHideShorts(it) })
        }
        SettingRow("Hide watched videos", "Leave out videos you've finished") {
            Switch(checked = filters.hideWatched, onCheckedChange = { vm.setHideWatched(it) })
        }

        HorizontalDivider(Modifier.padding(vertical = 8.dp))
        SectionTitle("Downloads")
        Text(
            "Video download quality (MP4). Higher takes more space.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 16.dp),
        )
        HeightChips(listOf(360, 480, 720, 1080), downloadHeight) {
            downloadHeight = it; vm.settings.downloadHeight = it
        }

        HorizontalDivider(Modifier.padding(vertical = 8.dp))
        SectionTitle("SponsorBlock")
        SettingRow("Skip sponsor reads and filler", "Community-submitted timestamps. Lookups are anonymised.") {
            Switch(checked = sbEnabled, onCheckedChange = { sbEnabled = it; vm.settings.sponsorBlockEnabled = it })
        }
        if (sbEnabled) {
            SponsorBlock.CATEGORIES.forEach { (key, label) ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clickable {
                            sbCats = if (key in sbCats) sbCats - key else sbCats + key
                            vm.settings.sponsorBlockCategories = sbCats
                        }
                        .padding(horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(checked = key in sbCats, onCheckedChange = null)
                    Text(label)
                }
            }
        }

        HorizontalDivider(Modifier.padding(vertical = 8.dp))
        SectionTitle("Subscriptions")
        SettingButton("Import from Google Takeout or NewPipe", "Pick subscriptions.csv, the Takeout .zip, or a NewPipe export", onImport)
        SettingButton("Copy from my YouTube account", "Signs in once with read-only access, copies the list, then forgets the token", onSync)
        SettingButton("Export subscriptions", "NewPipe-compatible file, for backups or other apps", onExport)

        HorizontalDivider(Modifier.padding(vertical = 8.dp))
        SectionTitle("About")
        SettingButton("Check for updates", "Version ${BuildConfig.VERSION_NAME}") { vm.checkForUpdates() }
        update?.let { u ->
            Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Version ${u.version} is available", Modifier.weight(1f))
                TextButton(onClick = { onOpenUrl(u.apkUrl ?: u.pageUrl) }) { Text("Download") }
            }
        }
        Text(
            "Ad-iós plays videos through NewPipeExtractor and never loads ads, trackers or Google sign-in " +
                "for normal use. Free software under the GPL-3.0 licence.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(16.dp),
        )
    }
}

@Composable
private fun HeightChips(options: List<Int>, selected: Int, onPick: (Int) -> Unit) {
    Row(
        Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        options.forEach { h ->
            FilterChip(
                selected = selected == h,
                onClick = { onPick(h) },
                label = { Text(if (h == 2160) "4K" else "${h}p") },
            )
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 4.dp),
    )
}

@Composable
private fun SettingRow(title: String, subtitle: String, trailing: @Composable () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.width(12.dp))
        trailing()
    }
}

@Composable
private fun SettingButton(title: String, subtitle: String, onClick: () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp)
    ) {
        Text(title)
        Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

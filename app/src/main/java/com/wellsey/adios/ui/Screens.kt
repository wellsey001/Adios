@file:OptIn(ExperimentalMaterial3Api::class)

package com.wellsey.adios.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Close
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
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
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
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.wellsey.adios.BuildConfig
import com.wellsey.adios.data.SponsorBlock

// ---------------------------------------------------------------- Feed

@Composable
fun FeedScreen(vm: AppViewModel, onImport: () -> Unit, onSync: () -> Unit) {
    val state by vm.feed.collectAsState()
    val channels by vm.subscriptions.channels.collectAsState()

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
            state.videos.isEmpty() -> EmptyState(
                "Nothing here yet",
                "Tap refresh to load the latest videos from your ${channels.size} channels.",
            ) {
                Button(onClick = { vm.refreshFeed() }) { Text("Refresh") }
            }
            else -> LazyColumn(Modifier.fillMaxSize()) {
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
                items(state.videos, key = { it.id }) { v -> VideoCard(v) { vm.play(v.id) } }
            }
        }
    }
}

// ---------------------------------------------------------------- Search

@Composable
fun SearchScreen(vm: AppViewModel) {
    val state by vm.search.collectAsState()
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
                items(state.results, key = { it.id }) { v -> VideoCard(v) { vm.play(v.id) } }
            }
        }
    }
}

// ---------------------------------------------------------------- Channels

@Composable
fun ChannelsScreen(vm: AppViewModel, onImport: () -> Unit, onSync: () -> Unit) {
    val channels by vm.subscriptions.channels.collectAsState()
    Column(Modifier.fillMaxSize()) {
        TopAppBar(title = { Text("Channels (${channels.size})") })
        if (channels.isEmpty()) {
            EmptyState("No channels", "Import your subscriptions, or tap Subscribe under any video.") {
                Button(onClick = onImport) { Text("Import file") }
                Spacer(Modifier.height(8.dp))
                OutlinedButton(onClick = onSync) { Text("Copy from my YouTube account") }
            }
            return
        }
        LazyColumn(Modifier.fillMaxSize()) {
            items(channels, key = { it.id }) { ch ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    AsyncImage(
                        model = ch.avatarUrl,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape),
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
    var sbEnabled by remember { mutableStateOf(vm.settings.sponsorBlockEnabled) }
    var sbCats by remember { mutableStateOf(vm.settings.sponsorBlockCategories) }
    val update by vm.availableUpdate.collectAsState()

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
    ) {
        TopAppBar(title = { Text("Settings") })

        SectionTitle("Video quality")
        Text(
            "Highest quality to play. Lower saves mobile data.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 16.dp),
        )
        Row(
            Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            listOf(480, 720, 1080, 1440, 2160).forEach { h ->
                FilterChip(
                    selected = maxHeight == h,
                    onClick = { maxHeight = h; vm.settings.maxHeight = h },
                    label = { Text(if (h == 2160) "4K" else "${h}p") },
                )
            }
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

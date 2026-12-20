package com.wellsey.adios.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.wellsey.adios.data.VideoItem

private val AdiosColors = darkColorScheme(
    primary = Color(0xFF5FC2B4),
    onPrimary = Color(0xFF00201C),
    primaryContainer = Color(0xFF1F6F66),
    onPrimaryContainer = Color(0xFFF4EBD9),
    secondary = Color(0xFFF4EBD9),
    background = Color(0xFF121416),
    surface = Color(0xFF121416),
    surfaceVariant = Color(0xFF22262A),
    onSurfaceVariant = Color(0xFFB8C0C4),
)

@Composable
fun AdiosTheme(content: @Composable () -> Unit) {
    // The accent picked for every app in Knock-Off, if there is one
    val accent = com.wellsey.adios.Suite.accent(androidx.compose.ui.platform.LocalContext.current)
    val colors = if (accent == 0) AdiosColors else Color(com.wellsey.adios.Suite.tuned(accent, true)).let {
        AdiosColors.copy(primary = it, onPrimary = Color(0xFF101214), primaryContainer = androidx.compose.ui.graphics.lerp(it, Color.Black, 0.55f))
    }
    MaterialTheme(colorScheme = colors, content = content)
}

@Composable
fun VideoCard(video: VideoItem, progress: Float? = null, onClick: () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp)
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .clip(RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant)
        ) {
            AsyncImage(
                model = video.thumbnailUrl,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
            if (progress != null && progress > 0.01f) {
                Box(
                    Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth()
                        .height(4.dp)
                        .background(Color(0x66FFFFFF))
                ) {
                    Box(
                        Modifier
                            .fillMaxWidth(progress)
                            .fillMaxHeight()
                            .background(Color(0xFFE8604C))
                    )
                }
            }
            if (video.isShort) {
                Text(
                    "Short",
                    color = Color.White,
                    fontSize = 12.sp,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(6.dp)
                        .background(Color(0xCC000000), RoundedCornerShape(4.dp))
                        .padding(horizontal = 5.dp, vertical = 1.dp),
                )
            }
            video.durationSeconds?.let {
                Text(
                    formatDuration(it),
                    color = Color.White,
                    fontSize = 12.sp,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(bottom = 10.dp, end = 6.dp)
                        .background(Color(0xCC000000), RoundedCornerShape(4.dp))
                        .padding(horizontal = 5.dp, vertical = 1.dp),
                )
            }
        }
        Text(
            video.title,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 8.dp),
        )
        Text(
            listOfNotNull(
                video.channelName.ifBlank { null },
                video.viewCount?.let { formatViews(it) },
                video.publishedMillis?.let { formatAgo(it) } ?: video.uploadedText,
            ).joinToString(" · "),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
fun EmptyState(title: String, body: String, actions: @Composable () -> Unit = {}) {
    Column(
        Modifier
            .fillMaxSize()
            .padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(title, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
        Text(
            body,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 8.dp, bottom = 20.dp),
        )
        actions()
    }
}

fun formatDuration(seconds: Long): String {
    val h = seconds / 3600
    val m = (seconds % 3600) / 60
    val s = seconds % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}

fun formatViews(n: Long): String = when {
    n >= 1_000_000_000 -> "%.1fB views".format(n / 1e9)
    n >= 1_000_000 -> "%.1fM views".format(n / 1e6)
    n >= 1_000 -> "%.0fK views".format(n / 1e3)
    n == 1L -> "1 view"
    else -> "$n views"
}.replace(".0", "")

fun formatAgo(millis: Long): String {
    val diff = (System.currentTimeMillis() - millis).coerceAtLeast(0) / 1000
    fun plural(n: Long, unit: String) = "$n $unit${if (n == 1L) "" else "s"} ago"
    return when {
        diff < 60 -> "just now"
        diff < 3600 -> plural(diff / 60, "minute")
        diff < 86_400 -> plural(diff / 3600, "hour")
        diff < 604_800 -> plural(diff / 86_400, "day")
        diff < 2_592_000 -> plural(diff / 604_800, "week")
        diff < 31_536_000 -> plural(diff / 2_592_000, "month")
        else -> plural(diff / 31_536_000, "year")
    }
}

fun formatBytes(bytes: Long): String = when {
    bytes >= 1L shl 30 -> "%.1f GB".format(bytes / (1L shl 30).toDouble())
    bytes >= 1L shl 20 -> "%.0f MB".format(bytes / (1L shl 20).toDouble())
    bytes > 0 -> "%.0f KB".format(bytes / 1024.0)
    else -> ""
}

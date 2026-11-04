package dev.bogjot.music.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import dev.bogjot.music.MainViewModel
import dev.bogjot.music.R
import dev.bogjot.music.data.Track
import dev.bogjot.music.sources.api.RemoteTrack

/**
 * «Заменить версию»: варианты песни из YouTube Music. ▶ — послушать, нажатие на строку — выбрать.
 */
@Composable
fun VersionDialog(track: Track, main: MainViewModel, onDismiss: () -> Unit) {
    var versions by remember(track.id) { mutableStateOf<List<RemoteTrack>?>(null) }
    var error by remember(track.id) { mutableStateOf<String?>(null) }
    LaunchedEffect(track.id) {
        try {
            versions = main.versionsOf(track)
        } catch (e: Exception) {
            error = e.message ?: "Не удалось найти варианты"
            versions = emptyList()
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = AppColors.Card,
        title = {
            Column {
                Text("Выберите версию")
                Text(
                    "${track.artist} — ${track.title}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = AppColors.TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        },
        text = {
            val list = versions
            when {
                list == null -> Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = Color.White)
                }
                list.isEmpty() -> Text(error ?: "Ничего не нашлось", color = AppColors.TextSecondary)
                else -> LazyColumn(Modifier.heightIn(max = 420.dp)) {
                    items(list) { version ->
                        val current = version.ref.url == track.playbackUrl
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .background(if (current) AppColors.Chip else Color.Transparent)
                                .clickable {
                                    main.chooseVersion(track, version)
                                    onDismiss()
                                }
                                .padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Artwork(version.artworkUrl, Modifier.size(44.dp))
                            Column(
                                Modifier
                                    .weight(1f)
                                    .padding(horizontal = 10.dp),
                            ) {
                                Text(
                                    version.title,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    fontWeight = if (current) FontWeight.Bold else FontWeight.Normal,
                                )
                                Text(
                                    listOfNotNull(
                                        version.artist,
                                        version.durationMs?.let(::formatTime),
                                        if (current) "сейчас" else null,
                                    ).joinToString(" • "),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = AppColors.TextSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            IconButton(onClick = { main.previewVersion(version) }) {
                                AppIcon(R.drawable.ic_play, "Послушать")
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("Закрыть") } },
    )
}

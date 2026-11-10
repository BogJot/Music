package dev.bogjot.music.ui

import android.content.ActivityNotFoundException
import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.bogjot.music.MainViewModel
import dev.bogjot.music.video.VideoExporter.State

/** Окно «Сохранить как видео»: прогресс, готово (Поделиться / Открыть) или ошибка. */
@Composable
fun VideoExportDialog(main: MainViewModel) {
    val state by main.videoExport.collectAsStateWithLifecycle()
    val current = state ?: return
    // «Скрыть» убирает окно, пока видео делается; когда будет готово — окно появится снова.
    var hidden by remember(current::class) { mutableStateOf(false) }
    if (hidden) return
    val context = LocalContext.current

    when (current) {
        is State.Working -> AlertDialog(
            onDismissRequest = { hidden = true },
            containerColor = AppColors.Card,
            title = { Text("Видео из песни") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(current.title, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(
                        "${current.stage} ${(current.fraction * 100).toInt()}%",
                        style = MaterialTheme.typography.bodySmall,
                        color = AppColors.TextSecondary,
                    )
                    LinearProgressIndicator(
                        progress = { current.fraction },
                        color = Color.White,
                        trackColor = AppColors.Divider,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text(
                        "Можно скрыть окно и слушать музыку дальше — видео доделается само.",
                        style = MaterialTheme.typography.bodySmall,
                        color = AppColors.TextSecondary,
                    )
                }
            },
            confirmButton = { TextButton(onClick = { hidden = true }) { Text("Скрыть") } },
            dismissButton = { TextButton(onClick = main::cancelVideo) { Text("Отмена") } },
        )

        is State.Done -> AlertDialog(
            onDismissRequest = main::dismissVideo,
            containerColor = AppColors.Card,
            title = { Text("Видео готово") },
            text = {
                val mb = current.sizeBytes / 1_000_000.0
                val size = if (mb >= 10) "%.0f".format(mb) else "%.1f".format(mb)
                Text("«${current.title}» сохранено в Галерею (папка Movies/Music). Размер: $size МБ.")
            },
            confirmButton = {
                TextButton(onClick = {
                    val send = Intent(Intent.ACTION_SEND)
                        .setType("video/mp4")
                        .putExtra(Intent.EXTRA_STREAM, current.uri)
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    context.startActivity(Intent.createChooser(send, "Поделиться видео"))
                    main.dismissVideo()
                }) { Text("Поделиться") }
            },
            dismissButton = {
                TextButton(onClick = {
                    val view = Intent(Intent.ACTION_VIEW)
                        .setDataAndType(current.uri, "video/mp4")
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    try {
                        context.startActivity(view)
                    } catch (e: ActivityNotFoundException) {
                    }
                    main.dismissVideo()
                }) { Text("Открыть") }
            },
        )

        is State.Failed -> AlertDialog(
            onDismissRequest = main::dismissVideo,
            containerColor = AppColors.Card,
            title = { Text("Видео не получилось") },
            text = { Text("${current.title}\n\n${current.message}") },
            confirmButton = { TextButton(onClick = main::dismissVideo) { Text("Понятно") } },
        )
    }
}

package dev.bogjot.music.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import dev.bogjot.music.library.RiffTransfer

/** Файл для Riff сохранён: что нажать в самом Riff. */
@Composable
fun RiffDialog(saved: RiffTransfer.Saved, onDismiss: () -> Unit) {
    val context = LocalContext.current
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = AppColors.Card,
        title = { Text("Файл для Riff готов") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Песен: ${saved.songs}, плейлистов: ${saved.playlists}. Файл «${saved.fileName}» лежит в «Загрузках».")
                Text("1. Откройте Riff → настройки → «Интеграции» (Integrations).")
                Text("2. У строки «JSON Playlist» нажмите «Import».")
                Text("3. Выберите «${saved.fileName}» в «Загрузках».")
                if (saved.searched > 0) {
                    Text("Без ссылки: ${saved.searched}. Эти песни Riff найдёт сам по названию — иногда может попасться другая версия.")
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Понятно") } },
        dismissButton = { TextButton(onClick = { RiffTransfer.share(context, saved.uri) }) { Text("Отправить файл") } },
    )
}

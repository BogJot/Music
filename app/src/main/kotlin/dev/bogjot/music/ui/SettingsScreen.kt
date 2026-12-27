package dev.bogjot.music.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.bogjot.music.MainViewModel

/** Настройки звука. */
@Composable
fun SettingsScreen(main: MainViewModel, onBack: () -> Unit) {
    val settings = main.playbackSettings
    val values by settings.values.collectAsStateWithLifecycle()
    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) main.exportForPc(uri)
    }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
    ) {
        ScreenHeader("Настройки", onBack = onBack)

        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text("Одинаковая громкость", style = MaterialTheme.typography.titleMedium)
                Text(
                    "Тихие песни звучат чуть громче, громкие — тише, без резких скачков между треками",
                    style = MaterialTheme.typography.bodyMedium,
                    color = AppColors.TextSecondary,
                )
            }
            Switch(
                checked = values.normalize,
                onCheckedChange = settings::setNormalize,
                colors = SwitchDefaults.colors(checkedThumbColor = Color.Black, checkedTrackColor = Color.White),
            )
        }

        Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
            Text("Плавный переход", style = MaterialTheme.typography.titleMedium)
            Text(
                "В конце песни звук плавно затихает, следующая плавно набирает громкость",
                style = MaterialTheme.typography.bodyMedium,
                color = AppColors.TextSecondary,
            )
            Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(0 to "Выкл", 3 to "3 с", 6 to "6 с", 10 to "10 с").forEach { (seconds, label) ->
                    Pill(label, selected = values.fadeSeconds == seconds) { settings.setFadeSeconds(seconds) }
                }
            }
        }

        SoundEffectsPanel(settings)

        Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
            Text("Перенос на компьютер", style = MaterialTheme.typography.titleMedium)
            Text(
                "Сохраняет плейлисты, понравившиеся, «Мои треки» и историю в файл. Перекиньте его на ПК " +
                    "(например, через Telegram) и в программе на ПК нажмите «Импорт с телефона»",
                style = MaterialTheme.typography.bodyMedium,
                color = AppColors.TextSecondary,
            )
            Button(
                onClick = { exportLauncher.launch("music-library.json") },
                colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Color.Black),
                modifier = Modifier.padding(top = 12.dp),
            ) { Text("Сохранить для ПК") }
        }

        Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
            Text("Перенос в Riff", style = MaterialTheme.typography.titleMedium)
            Text(
                "Сохраняет все плейлисты, понравившиеся и «Мои треки» в файл для плеера Riff. " +
                    "Один плейлист можно перенести из его меню «⋮»",
                style = MaterialTheme.typography.bodyMedium,
                color = AppColors.TextSecondary,
            )
            Button(
                onClick = { main.exportForRiff() },
                colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Color.Black),
                modifier = Modifier.padding(top = 12.dp),
            ) { Text("Сохранить для Riff") }
        }
    }
}

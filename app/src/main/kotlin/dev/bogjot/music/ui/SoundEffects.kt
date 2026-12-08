package dev.bogjot.music.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.bogjot.music.playback.PlaybackSettings
import kotlin.math.abs
import kotlin.math.roundToInt

/** Шторка «Звук» на экране песни. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SoundEffectsSheet(settings: PlaybackSettings, onDismiss: () -> Unit) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = AppColors.Card,
    ) {
        Column(Modifier.verticalScroll(rememberScrollState()).navigationBarsPadding()) {
            Text(
                "Звук",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
            SoundEffectsPanel(settings)
            Spacer(Modifier.height(24.dp))
        }
    }
}

/** Басс-буст, ревёрб, скорость и тон. Действуют на все песни, пока не вернёте «Обычно». */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SoundEffectsPanel(settings: PlaybackSettings) {
    val values by settings.values.collectAsStateWithLifecycle()

    // ---------- Бас ----------
    // Бас меняется на ходу плавно — пишем сразу.
    SectionTitle("Басс-буст", "Бас громче, остальное почти не тише. Встроенная защита не даёт звуку хрипеть даже на максимуме.")
    FlowRow(Modifier.padding(horizontal = 16.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(Triple("Выкл", 0f, values.bassHz), Triple("Мягкий", 4f, 90f), Triple("Сильный", 8f, 80f), Triple("Глубокий саб", 11f, 55f), Triple("Максимум", 15f, 70f))
            .forEach { (label, db, hz) ->
                Pill(label, selected = abs(values.bassDb - db) < 0.05f && (db == 0f || abs(values.bassHz - hz) < 0.5f)) { settings.setBass(db, hz) }
            }
    }
    EffectSlider(
        "Сила баса",
        values.bassDb,
        if (values.bassDb < 0.05f) "выкл" else "+${values.bassDb.roundToInt()} дБ",
        range = 0f..PlaybackSettings.MAX_BASS_DB,
        description = "Каждые +6 дБ — бас примерно вдвое громче",
    ) { settings.setBass((it * 2).roundToInt() / 2f, values.bassHz) }
    EffectSlider(
        "Какой бас поднимать",
        values.bassHz,
        "до ${values.bassHz.roundToInt()} Гц",
        range = PlaybackSettings.MIN_BASS_HZ..PlaybackSettings.MAX_BASS_HZ,
        description = "Влево — низкий гул (саб-бас, «качает»), вправо — плотный удар бочки и бас-гитары",
    ) { settings.setBass(values.bassDb, (it / 5).roundToInt() * 5f) }

    // ---------- Ревёрб ----------
    SectionTitle("Ревёрб", "Эхо зала: песня звучит как в комнате, концертном зале или соборе.")
    FlowRow(Modifier.padding(horizontal = 16.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        REVERB_PRESETS.forEach { p ->
            val selected = abs(values.reverbMix - p.mix) < 0.005f && (p.mix == 0f || (abs(values.reverbSize - p.size) < 0.005f && abs(values.reverbDamping - p.damping) < 0.005f))
            Pill(p.label, selected = selected) {
                settings.setReverb(p.mix, if (p.mix == 0f) values.reverbSize else p.size, if (p.mix == 0f) values.reverbDamping else p.damping)
            }
        }
        // Как в роликах «slowed + reverb»: медленнее, ниже и с большим залом.
        val slowedReverb = abs(values.speed - 0.85f) < 0.005f && values.pitchWithSpeed && abs(values.reverbMix - 0.4f) < 0.005f
        Pill("Slowed + reverb", selected = slowedReverb) {
            settings.setSpeed(0.85f, true, 0f)
            settings.setReverb(0.4f, 0.75f, 0.55f)
        }
    }
    EffectSlider(
        "Сколько эха",
        values.reverbMix,
        if (values.reverbMix < 0.005f) "выкл" else "${(values.reverbMix * 100).roundToInt()}%",
        range = 0f..1f,
        description = "0 — без эха, вправо — эха всё больше",
    ) { settings.setReverb((it * 100).roundToInt() / 100f, values.reverbSize, values.reverbDamping) }
    EffectSlider(
        "Размер зала",
        values.reverbSize,
        "хвост ≈ " + "%.1f".format(0.4 * Math.pow(7.0 / 0.4, values.reverbSize.toDouble())).replace('.', ',') + " с",
        range = 0f..1f,
        description = "Влево — небольшая комната, вправо — огромный собор с долгим хвостом",
    ) { settings.setReverb(values.reverbMix, (it * 100).roundToInt() / 100f, values.reverbDamping) }
    EffectSlider(
        "Мягкость эха",
        values.reverbDamping,
        when {
            values.reverbDamping < 0.33f -> "звонкое"
            values.reverbDamping < 0.66f -> "обычное"
            else -> "мягкое"
        },
        range = 0f..1f,
        description = "Влево — звонкое, как в зале с плиткой, вправо — мягкое, как в зале с деревом и коврами",
    ) { settings.setReverb(values.reverbMix, values.reverbSize, (it * 100).roundToInt() / 100f) }

    // ---------- Скорость ----------
    // Смена скорости перезапускает звуковой тракт — меняем по отпусканию ползунка, а не на каждом шаге.
    var speed by remember { mutableFloatStateOf(values.speed) }
    var semitones by remember { mutableFloatStateOf(values.pitchSemitones) }
    LaunchedEffect(values.speed) { speed = values.speed }
    LaunchedEffect(values.pitchSemitones) { semitones = values.pitchSemitones }

    SectionTitle("Скорость", "Работает с любой песней и в фоне.")
    FlowRow(Modifier.padding(horizontal = 16.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(
            Preset("Обычно", 1f, false),
            Preset("Slowed", 0.85f, true),
            Preset("Очень slowed", 0.75f, true),
            Preset("Nightcore", 1.25f, true),
            Preset("Sped up", 1.15f, true),
            Preset("Быстрее, тот же тон", 1.25f, false),
        ).forEach { p ->
            val selected = abs(values.speed - p.speed) < 0.005f && values.pitchWithSpeed == p.linked && (p.linked || abs(values.pitchSemitones) < 0.01f)
            Pill(p.label, selected = selected) { settings.setSpeed(p.speed, p.linked, 0f) }
        }
    }
    EffectSlider(
        "Скорость",
        speed,
        "×" + "%.2f".format(speed).replace('.', ','),
        range = PlaybackSettings.MIN_SPEED..PlaybackSettings.MAX_SPEED,
        description = "Влево — медленнее, вправо — быстрее",
        onChangeFinished = { settings.setSpeed(speed, values.pitchWithSpeed, values.pitchSemitones) },
    ) { v -> speed = if (abs(v - 1f) < 0.03f) 1f else (v * 100).roundToInt() / 100f }

    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("Тон вместе со скоростью", style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Bold)
            Text(
                if (values.pitchWithSpeed) "Как пластинка: медленнее — ниже голос (slowed), быстрее — выше (nightcore)"
                else "Голос звучит как обычно, меняется только темп",
                style = MaterialTheme.typography.bodySmall,
                color = AppColors.TextSecondary,
            )
        }
        Switch(
            checked = values.pitchWithSpeed,
            onCheckedChange = { settings.setSpeed(values.speed, it, values.pitchSemitones) },
            colors = SwitchDefaults.colors(checkedThumbColor = Color.Black, checkedTrackColor = Color.White),
        )
    }
    if (!values.pitchWithSpeed) {
        EffectSlider(
            "Тон",
            semitones,
            when {
                abs(semitones) < 0.01f -> "как в оригинале"
                else -> (if (semitones > 0) "+" else "−") + "%.1f".format(abs(semitones)).replace('.', ',').removeSuffix(",0") + " полутона"
            },
            range = -PlaybackSettings.MAX_SEMITONES..PlaybackSettings.MAX_SEMITONES,
            description = "Выше или ниже, не меняя скорость. 12 полутонов — на октаву",
            onChangeFinished = { settings.setSpeed(values.speed, false, semitones) },
        ) { v -> semitones = (v * 2).roundToInt() / 2f }
    }
}

@Composable
private fun SectionTitle(title: String, text: String) {
    Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 18.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        Text(text, style = MaterialTheme.typography.bodyMedium, color = AppColors.TextSecondary)
    }
}

@Composable
private fun EffectSlider(
    title: String,
    value: Float,
    label: String,
    range: ClosedFloatingPointRange<Float>,
    description: String,
    onChangeFinished: (() -> Unit)? = null,
    onChange: (Float) -> Unit,
) {
    Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            Text(label, style = MaterialTheme.typography.bodyMedium)
        }
        Text(description, style = MaterialTheme.typography.bodySmall, color = AppColors.TextSecondary)
        Slider(
            value = value.coerceIn(range.start, range.endInclusive),
            onValueChange = onChange,
            onValueChangeFinished = onChangeFinished,
            valueRange = range,
            colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = Color.White, inactiveTrackColor = AppColors.Chip),
        )
    }
}

private data class Preset(val label: String, val speed: Float, val linked: Boolean)

private data class ReverbPreset(val label: String, val mix: Float, val size: Float, val damping: Float)

private val REVERB_PRESETS = listOf(
    ReverbPreset("Выкл", 0f, 0.5f, 0.5f),
    ReverbPreset("Комната", 0.22f, 0.2f, 0.55f),
    ReverbPreset("Зал", 0.3f, 0.55f, 0.45f),
    ReverbPreset("Собор", 0.38f, 0.92f, 0.35f),
)

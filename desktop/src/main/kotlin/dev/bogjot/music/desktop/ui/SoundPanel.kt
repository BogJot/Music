package dev.bogjot.music.desktop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.bogjot.music.desktop.SoundSettings
import kotlin.math.abs
import kotlin.math.roundToInt

/** Панель справа: басс-буст, скорость и тон. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SoundPanel(ui: DesktopUi) {
    val player = ui.graph.player
    val library by ui.graph.library.data.collectAsState()
    val s = library.sound
    fun set(change: (SoundSettings) -> SoundSettings) = player.setSound(change(ui.graph.library.data.value.sound))

    Column(Modifier.width(340.dp).fillMaxHeight().background(Palette.Surface)) {
        PanelHeader("Звук", ui) {
            if (s.changed) SmallButton("Сбросить") { player.setSound(SoundSettings()) }
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(bottom = 16.dp)) {
            // ---------- Бас ----------
            Title("Басс-буст", "Бас громче, остальное почти не тише. Защита не даёт звуку хрипеть даже на максимуме.")
            FlowRow(Modifier.padding(horizontal = 18.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(Triple("Выкл", 0f, s.bassHz), Triple("Мягкий", 4f, 90f), Triple("Сильный", 8f, 80f), Triple("Глубокий саб", 11f, 55f), Triple("Максимум", 15f, 70f))
                    .forEach { (label, db, hz) ->
                        Pill(label, selected = abs(s.bassDb - db) < 0.05f && (db == 0f || abs(s.bassHz - hz) < 0.5f)) {
                            set { it.copy(bassDb = db, bassHz = hz) }
                        }
                    }
            }
            SliderBlock("Сила баса", if (s.bassDb < 0.05f) "выкл" else "+${s.bassDb.roundToInt()} дБ", "Каждые +6 дБ — бас примерно вдвое громче",
                s.bassDb, 0f..15f) { v -> set { it.copy(bassDb = (v * 2).roundToInt() / 2f) } }
            SliderBlock("Какой бас поднимать", "до ${s.bassHz.roundToInt()} Гц", "Влево — низкий гул (саб-бас), вправо — плотный удар бочки и бас-гитары",
                s.bassHz, 30f..200f) { v -> set { it.copy(bassHz = (v / 5).roundToInt() * 5f) } }

            // ---------- Скорость ----------
            // Скорость и тон перезапускают звук с того же места — применяем по отпусканию ползунка.
            var speed by remember { mutableFloatStateOf(s.speed) }
            var semitones by remember { mutableFloatStateOf(s.pitchSemitones) }
            LaunchedEffect(s.speed) { speed = s.speed }
            LaunchedEffect(s.pitchSemitones) { semitones = s.pitchSemitones }
            Title("Скорость", "Меняется со следующей секунды — звук перезапустится с того же места.")
            FlowRow(Modifier.padding(horizontal = 18.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(
                    Triple("Обычно", 1f, false), Triple("Slowed", 0.85f, true), Triple("Очень slowed", 0.75f, true),
                    Triple("Nightcore", 1.25f, true), Triple("Sped up", 1.15f, true), Triple("Быстрее, тот же тон", 1.25f, false),
                ).forEach { (label, sp, linked) ->
                    val selected = abs(s.speed - sp) < 0.005f && s.pitchWithSpeed == linked && (linked || abs(s.pitchSemitones) < 0.01f)
                    Pill(label, selected = selected) { set { it.copy(speed = sp, pitchWithSpeed = linked, pitchSemitones = 0f) } }
                }
            }
            SliderBlock("Скорость", "×" + "%.2f".format(speed).replace('.', ','), "Влево — медленнее, вправо — быстрее",
                speed, 0.5f..2f, onFinished = { set { it.copy(speed = speed) } }) { v ->
                speed = if (abs(v - 1f) < 0.03f) 1f else (v * 100).roundToInt() / 100f
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Тон вместе со скоростью", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                    Text(
                        if (s.pitchWithSpeed) "Как пластинка: медленнее — ниже (slowed), быстрее — выше (nightcore)"
                        else "Голос звучит как обычно, меняется только темп",
                        fontSize = 12.sp, color = Palette.TextSecondary,
                    )
                }
                Switch(
                    checked = s.pitchWithSpeed,
                    onCheckedChange = { on -> set { it.copy(pitchWithSpeed = on) } },
                    colors = SwitchDefaults.colors(checkedThumbColor = Color.Black, checkedTrackColor = Color.White),
                )
            }
            if (!s.pitchWithSpeed) {
                val label = if (abs(semitones) < 0.01f) "как в оригинале"
                else (if (semitones > 0) "+" else "−") + "%.1f".format(abs(semitones)).replace('.', ',').removeSuffix(",0") + " полутона"
                SliderBlock("Тон", label, "Выше или ниже, не меняя скорость. 12 полутонов — на октаву",
                    semitones, -12f..12f, onFinished = { set { it.copy(pitchSemitones = semitones) } }) { v ->
                    semitones = (v * 2).roundToInt() / 2f
                }
            }
        }
    }
}

@Composable
private fun Title(title: String, text: String) {
    Column(Modifier.padding(start = 18.dp, end = 18.dp, top = 14.dp)) {
        Text(title, fontSize = 16.sp, fontWeight = FontWeight.Bold)
        Text(text, fontSize = 12.sp, color = Palette.TextSecondary)
    }
}

@Composable
private fun SliderBlock(
    title: String,
    label: String,
    description: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onFinished: (() -> Unit)? = null,
    onChange: (Float) -> Unit,
) {
    Column(Modifier.padding(start = 18.dp, end = 18.dp, top = 10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, fontSize = 14.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            Text(label, fontSize = 13.sp)
        }
        Text(description, fontSize = 12.sp, color = Palette.TextSecondary)
        Slider(
            value = value.coerceIn(range.start, range.endInclusive),
            onValueChange = onChange,
            onValueChangeFinished = onFinished,
            valueRange = range,
            colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = Color.White, inactiveTrackColor = Palette.Chip),
            modifier = Modifier.height(28.dp),
        )
    }
}

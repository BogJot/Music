package dev.bogjot.music.desktop.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.bogjot.music.desktop.NetProxy
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.util.concurrent.TimeUnit

/**
 * «Подключение»: через что программа ходит в интернет. Если YouTube у вас открывается только
 * через VPN — здесь указывается прокси VPN-программы и сразу проверяется, видны ли сервисы.
 */
@Composable
fun NetworkDialog(ui: DesktopUi, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    var useManual by remember { mutableStateOf(NetProxy.manual != null) }
    var kind by remember { mutableStateOf(NetProxy.manual?.kind ?: NetProxy.Kind.SOCKS) }
    var address by remember { mutableStateOf(NetProxy.manual?.let { "${it.host}:${it.port}" } ?: "127.0.0.1:10808") }
    var results by remember { mutableStateOf<List<Pair<String, String?>>?>(null) }
    var checking by remember { mutableStateOf(false) }
    val systemProxy = remember { NetProxy.systemProxy() }

    fun apply(): Boolean {
        val m = if (useManual) NetProxy.parse((if (kind == NetProxy.Kind.HTTP) "http://" else "socks5://") + address) else null
        if (useManual && m == null) { results = listOf("Адрес" to "нужно так: 127.0.0.1:10808"); return false }
        NetProxy.setManual(m)
        // Старые прямые соединения больше не нужны.
        ui.graph.client.connectionPool.evictAll()
        return true
    }

    fun check() {
        if (!apply()) return
        checking = true
        results = null
        scope.launch {
            val client = ui.graph.client.newBuilder().callTimeout(12, TimeUnit.SECONDS).build()
            val sites = listOf("YouTube" to "https://www.youtube.com/generate_204", "YouTube Music" to "https://music.youtube.com/", "SoundCloud" to "https://soundcloud.com/")
            results = sites.map { (name, url) ->
                name to withContext(Dispatchers.IO) {
                    runCatching { client.newCall(Request.Builder().url(url).head().build()).execute().use { null } }
                        .exceptionOrNull()?.let { it.message ?: it.javaClass.simpleName }
                }
            }
            checking = false
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Подключение") },
        text = {
            Column(Modifier.width(460.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "Если YouTube у вас открывается только через VPN, а программа пишет «Проблема с сетью» — " +
                        "либо включите в VPN режим для всех программ (TUN / «системный VPN»), либо укажите здесь " +
                        "прокси из настроек VPN-программы (обычно 127.0.0.1 и порт 10808, 10809, 2080 или 7890).",
                    fontSize = 13.sp, color = Palette.TextSecondary,
                )
                Text(
                    "Прокси Windows: " + (systemProxy ?: "не задан"),
                    fontSize = 13.sp,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Pill("Как в Windows", selected = !useManual) { useManual = false }
                    Pill("Свой прокси", selected = useManual) { useManual = true }
                }
                if (useManual) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Pill("SOCKS5", selected = kind == NetProxy.Kind.SOCKS) { kind = NetProxy.Kind.SOCKS }
                        Pill("HTTP", selected = kind == NetProxy.Kind.HTTP) { kind = NetProxy.Kind.HTTP }
                    }
                    OutlinedTextField(value = address, onValueChange = { address = it }, singleLine = true, label = { Text("Адрес и порт") })
                    if (kind == NetProxy.Kind.SOCKS) {
                        Text("С SOCKS5 песни SoundCloud ffmpeg загрузит напрямую; если они не играют — выберите HTTP-порт VPN-программы.", fontSize = 12.sp, color = Palette.TextSecondary)
                    }
                }
                if (checking) Text("Проверяю…", fontSize = 13.sp)
                results?.forEach { (name, error) ->
                    Text(
                        if (error == null) "✓ $name — доступен" else "✗ $name — $error",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        color = if (error == null) Color(0xFF4ADE80) else Palette.Accent,
                    )
                }
            }
        },
        confirmButton = {
            Row {
                TextButton(onClick = { check() }) { Text("Проверить") }
                TextButton(onClick = { if (apply()) onDismiss() }) { Text("Сохранить") }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Закрыть") } },
    )
}

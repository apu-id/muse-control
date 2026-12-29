package id.apu.musecontrol

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import java.io.File

/** account = "" shows every account. */
@Composable
fun LogPanel(accounts: List<Account>, start: String, onClose: () -> Unit) {
    val context = LocalContext.current
    var account by remember { mutableStateOf(start) }
    var level by remember { mutableStateOf("Semua") }
    var category by remember { mutableStateOf("Semua") }
    var query by remember { mutableStateOf("") }
    var detail by remember { mutableStateOf(
        context.getSharedPreferences("ui_list", 0).getBoolean("log_detail", false)) }
    var version by remember { mutableIntStateOf(0) }
    var confirm by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    val all = remember(version) { AppLog.read(context) }
    val shown = all.filter { logMatches(it, level, category, account, query, detail, AppLog.identitySalt(context)) }
    // Nama lokal saja; log/ekspor bawa hash identitas, bukan id mentah.
    val names = accounts.flatMap { listOf(it.id to it.label,
        identityKeyForLog(it.id) to it.label,
        AppLog.identityKey(context, it.id) to it.label) }.toMap()
    // Exported text uses short ids, because labels may contain e-mail addresses.
    // Ekspor/salin/bagikan: redaksi ulang sebagai lapis kedua.
    fun text(lines: List<LogLine>) = lines.joinToString("\n") {
        "${it.time} ${it.level} [${it.tag}] ${logAccountDisplay(it.account)} ${redact(it.message)}"
    }
    val exporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        if (uri != null) message = runCatching {
            context.contentResolver.openOutputStream(uri, "wt")!!.use { it.write(text(shown).toByteArray()) }
            "Log disimpan"
        }.getOrDefault("Gagal menyimpan log")
    }
    BackHandler { onClose() }

    Column(Modifier.systemBarsPadding().padding(horizontal = 16.dp).fillMaxSize().padding(vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            TextButton(onClose, Modifier.heightIn(min = 48.dp)) { Text("‹ Kembali") }
            Column(Modifier.weight(1f)) {
                Text("Log", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Text("${shown.size} baris · ${AppLog.ROTATION_INFO}", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Box {
                OutlinedButton({ menu = true }, Modifier.heightIn(min = 48.dp)) { Text(if (account.isEmpty()) "Semua akun" else names[account] ?: account.take(8)) }
                DropdownMenu(menu, { menu = false }) {
                    DropdownMenuItem({ Text("Semua akun") }, { account = ""; menu = false })
                    accounts.forEach { a -> DropdownMenuItem({ Text(a.label) }, { account = a.id; menu = false }) }
                }
            }
        }
        // Filter 1 baris geser: level + kategori; cari + toggle detail ringkas.
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            listOf("Semua", "DEBUG", "INFO", "WARN", "ERROR").forEach { l -> McChip(text = l, selected = level == l, onClick = { level = l }) }
            LOG_CATEGORIES.forEach { c -> McChip(text = c, selected = category == c, onClick = { category = c }) }
            McChip(text = if (detail) "Detail ON" else "Detail", selected = detail, onClick = {
                detail = !detail
                context.getSharedPreferences("ui_list", 0).edit().putBoolean("log_detail", detail).apply()
            })
        }
        OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth().heightIn(min = 48.dp),
            label = { Text("Cari log") }, singleLine = true)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            TextButton({ version++ }, Modifier.heightIn(min = 48.dp)) { Text("Muat ulang") }
            TextButton({
                // Limited so the clipboard transaction stays small.
                context.getSystemService(ClipboardManager::class.java)
                    .setPrimaryClip(ClipData.newPlainText("log", text(shown.takeLast(500))))
                message = "Disalin (maks. 500 baris terbaru)"
            }, Modifier.heightIn(min = 48.dp), enabled = shown.isNotEmpty()) { Text("Salin") }
            TextButton({
                runCatching {
                    val file = File(File(context.cacheDir, "logs").apply { mkdirs() }, "muse-control-log.txt")
                    file.writeText(text(shown))
                    val uri = FileProvider.getUriForFile(context, context.packageName + ".logs", file)
                    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_STREAM, uri)
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    send.clipData = ClipData.newRawUri("log", uri)
                    context.startActivity(Intent.createChooser(send, "Bagikan log"))
                }.onFailure { message = "Gagal membagikan log" }
            }, Modifier.heightIn(min = 48.dp), enabled = shown.isNotEmpty()) { Text("Bagikan") }
            TextButton({ exporter.launch("muse-control-log.txt") }, Modifier.heightIn(min = 48.dp), enabled = shown.isNotEmpty()) { Text("Ekspor") }
            // Sekali tap, opt-in: kirim log teredaksi ke endpoint
            // tailnet-only PC (Tailscale harus nyala).
            TextButton({
                if (debugLogSendAllowed(true, shown.size)) {
                    message = "Mengirim log debug…"
                    val payload = text(shown.takeLast(1000))
                    Thread {
                        var conn: java.net.HttpURLConnection? = null
                        val ok = runCatching {
                            val c = (java.net.URL(DEBUG_LOG_URL)
                                .openConnection() as java.net.HttpURLConnection).also { conn = it }
                            c.requestMethod = "POST"; c.doOutput = true
                            c.connectTimeout = 8000; c.readTimeout = 8000
                            c.setRequestProperty("Content-Type", "text/plain")
                            c.outputStream.use { it.write(payload.toByteArray()) }
                            c.responseCode in 200..299
                        }.getOrDefault(false)
                        runCatching { conn?.disconnect() }
                        android.os.Handler(android.os.Looper.getMainLooper()).post {
                            message = if (ok) "Log debug terkirim via Tailscale"
                                else "Gagal kirim (Tailscale nyala?), pakai Bagikan"
                        }
                    }.start()
                }
            }, Modifier.heightIn(min = 48.dp), enabled = shown.isNotEmpty()) { Text("Kirim log debug") }
            TextButton({ confirm = true }, Modifier.heightIn(min = 48.dp)) { Text("Hapus") }
        }
        AnimatedVisibility(message.isNotEmpty()) {
            Card(shape = RoundedCornerShape(CardRadius),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
                Text(message, Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    color = MaterialTheme.colorScheme.onSecondaryContainer)
            }
        }
        if (shown.isEmpty()) Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(CardRadius)) {
            Column(Modifier.fillMaxWidth().padding(28.dp),
                horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally) {
                Text("Belum ada log", fontWeight = FontWeight.SemiBold)
                Text("untuk filter ini", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            itemsIndexed(shown.asReversed(), key = { i, it -> i.toString() + it.time + it.account + it.message }) { _, line ->
                val dark = isSystemInDarkTheme()
                val accent = when (line.level) {
                    "ERROR" -> MaterialTheme.colorScheme.error
                    "WARN" -> if (dark) Color(0xFFFFD166) else Color(0xFF7A4D00)
                    "INFO" -> MaterialTheme.colorScheme.tertiary
                    else -> MaterialTheme.colorScheme.onSurfaceVariant }
                Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(CardRadius),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
                    Row(Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Box(Modifier.width(4.dp).heightIn(min = 36.dp).clip(RoundedCornerShape(50)).background(accent))
                        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                                InfoPill(line.level, accent)
                                Text((if (detail) line.time else line.time.take(16)) +
                                    " · ${line.tag} · " +
                                    (if (detail) logAccountDisplay(line.account)
                                     else names[line.account]
                                         ?: logAccountDisplay(line.account)),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Text(line.message, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
                        }
                    }
                }
            }
        }
    }
    if (confirm) AlertDialog(onDismissRequest = { confirm = false },
        title = { Text(if (account.isEmpty()) "Hapus semua log?" else "Hapus log akun ini?") },
        confirmButton = { TextButton({ AppLog.clear(context, account); confirm = false; version++ }) { Text("Hapus") } },
        dismissButton = { TextButton({ confirm = false }) { Text("Batal") } })
}

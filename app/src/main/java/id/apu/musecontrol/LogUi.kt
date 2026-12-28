package id.apu.musecontrol

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
    var version by remember { mutableIntStateOf(0) }
    var confirm by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    val all = remember(version) { AppLog.read(context) }
    val shown = all.filter { (account.isEmpty() || it.account == account) && (level == "Semua" || it.level == level) }
    val names = accounts.associate { it.id to it.label }
    // Exported text uses short ids, because labels may contain e-mail addresses.
    fun text(lines: List<LogLine>) = lines.joinToString("\n") {
        "${it.time} ${it.level} [${it.tag}] ${it.account.take(8)} ${it.message}"
    }
    val exporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        if (uri != null) message = runCatching {
            context.contentResolver.openOutputStream(uri, "wt")!!.use { it.write(text(shown).toByteArray()) }
            "Log disimpan"
        }.getOrDefault("Gagal menyimpan log")
    }
    BackHandler { onClose() }

    Column(Modifier.systemBarsPadding().padding(16.dp).fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row {
            TextButton(onClose) { Text("‹ Kembali") }
            Box {
                OutlinedButton({ menu = true }) { Text(if (account.isEmpty()) "Semua akun" else names[account] ?: account.take(8)) }
                DropdownMenu(menu, { menu = false }) {
                    DropdownMenuItem({ Text("Semua akun") }, { account = ""; menu = false })
                    accounts.forEach { a -> DropdownMenuItem({ Text(a.label) }, { account = a.id; menu = false }) }
                }
            }
        }
        Row(Modifier.horizontalScroll(rememberScrollState())) {
            listOf("Semua", "DEBUG", "INFO", "WARN", "ERROR").forEach { l -> Chip(l, level == l) { level = l } }
        }
        Row(Modifier.horizontalScroll(rememberScrollState())) {
            TextButton({ version++ }) { Text("Muat ulang") }
            TextButton({
                // Limited so the clipboard transaction stays small.
                context.getSystemService(ClipboardManager::class.java)
                    .setPrimaryClip(ClipData.newPlainText("log", text(shown.takeLast(500))))
                message = "Disalin (maks. 500 baris terbaru)"
            }, enabled = shown.isNotEmpty()) { Text("Salin") }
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
            }, enabled = shown.isNotEmpty()) { Text("Bagikan") }
            TextButton({ exporter.launch("muse-control-log.txt") }, enabled = shown.isNotEmpty()) { Text("Ekspor") }
            TextButton({ confirm = true }) { Text("Hapus") }
        }
        if (message.isNotEmpty()) Text(message, color = MaterialTheme.colorScheme.primary)
        if (shown.isEmpty()) Text("Belum ada log untuk filter ini")
        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(shown.asReversed()) {
                Column {
                    Text("${it.time} · ${it.level} · ${it.tag} · ${names[it.account] ?: it.account.take(8)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = when (it.level) { "ERROR" -> Color(0xFFFF8A80); "WARN" -> Color(0xFFFFD166); else -> Color(0xFF9E9AA7) })
                    Text(it.message, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
    if (confirm) AlertDialog(onDismissRequest = { confirm = false },
        title = { Text(if (account.isEmpty()) "Hapus semua log?" else "Hapus log akun ini?") },
        confirmButton = { TextButton({ AppLog.clear(context, account); confirm = false; version++ }) { Text("Hapus") } },
        dismissButton = { TextButton({ confirm = false }) { Text("Batal") } })
}

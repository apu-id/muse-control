package id.apu.musecontrol

import android.hardware.biometrics.BiometricPrompt
import android.net.Uri
import android.os.Bundle
import android.os.CancellationSignal
import android.os.SystemClock
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.text.input.PasswordVisualTransformation
import org.json.JSONArray
import java.io.File
import java.time.LocalDate
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import java.util.UUID

class MainActivity : ComponentActivity() {
    private var locked by mutableStateOf(false)
    private var tick by mutableIntStateOf(0)
    private var stoppedAt = 0L

    private fun flag(name: String) = File(filesDir, name)
    private fun setFlag(name: String, on: Boolean) {
        if (on) flag(name).createNewFile() else flag(name).delete()
        tick++
    }

    private fun unlock() {
        BiometricPrompt.Builder(this).setTitle("Muse Control").setDeviceCredentialAllowed(true).build()
            .authenticate(CancellationSignal(), mainExecutor, object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(r: BiometricPrompt.AuthenticationResult) { locked = false }
            })
    }

    override fun onStart() {
        super.onStart()
        if (flag("lock").exists() && stoppedAt > 0 && SystemClock.elapsedRealtime() - stoppedAt > 60000) locked = true
    }
    override fun onStop() { stoppedAt = SystemClock.elapsedRealtime(); super.onStop() }
    override fun onResume() { super.onResume(); tick++ }

    private var cookieFor = ""
    private var logFor by mutableStateOf<String?>(null)

    private fun move(list: List<Account>, a: Account, step: Int): List<Account> {
        val i = list.indexOfFirst { it.id == a.id }
        var j = i + step
        while (j in list.indices && list[j].pinned != a.pinned) j += step
        if (i < 0 || j !in list.indices) return list
        return list.toMutableList().also { java.util.Collections.swap(it, i, j) }
    }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        locked = flag("lock").exists()
        val store = Store(this)
        setContent {
            MaterialTheme(colorScheme = AppColors, shapes = AppShapes) {
                Surface(Modifier.fillMaxSize()) {
                    if (locked) Column(Modifier.systemBarsPadding().fillMaxSize().padding(24.dp),
                        verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                        AccountAvatar("Muse", null)
                        Spacer(Modifier.height(16.dp))
                        Text("Muse Control", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                        Text("Terkunci", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.height(20.dp))
                        Button({ unlock() }, Modifier.fillMaxWidth()) { Text("Buka kunci") }
                    } else Crossfade(logFor, label = "screen") { account ->
                        if (account != null) LogPanel(store.load(), account) { logFor = null }
                        else Main(store)
                    }
                }
            }
        }
    }

    @Composable
    private fun Main(store: Store) {
        var list by remember { mutableStateOf(store.load()) }
        var label by remember { mutableStateOf("") }
        var proxy by remember { mutableStateOf("") }
        var phrase by remember { mutableStateOf("") }
        var message by remember { mutableStateOf("") }
        var editing by remember { mutableStateOf<Account?>(null) }
        val events = remember(tick) { Events.read(this) }

        var query by remember { mutableStateOf("") }
        var filter by remember { mutableStateOf("Semua") }
        val cookies = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null && cookieFor.isNotEmpty()) message = runCatching {
                val text = contentResolver.openInputStream(uri)!!.use { String(it.readNBytesCompat(1_000_000)) }
                val parsed = parseCookies(text, System.currentTimeMillis() / 1000)
                require(parsed.first.isNotEmpty())
                val arr = JSONArray(parsed.first.map { JSONArray(listOf(it.first, it.second)) })
                flag("cookies_$cookieFor").writeText(store.sealText(arr.toString()))
                Slots.reset(this@MainActivity, cookieFor)
                "Cookie: ${parsed.first.size} siap, ${parsed.second} dilewati. Buka akunnya, lalu hapus file cookie."
            }.getOrDefault("Tidak ada cookie yang valid di file itu")
        }
        val backup = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
            if (uri != null) message = runCatching {
                contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
                Backups.enable(this@MainActivity, uri, phrase)
                "Backup harian aktif"
            }.getOrDefault("Lokasi ini tidak bisa dipakai untuk backup")
        }
        fun update(new: List<Account>) { list = new; store.save(new) }
        fun transfer(uri: Uri?, export: Boolean) {
            if (uri == null) return
            message = runCatching {
                if (export) {
                    val data = JSONArray(list.map { it.json() }).toString().toByteArray()
                    contentResolver.openOutputStream(uri, "wt")!!.use { it.write(Vault.seal(data, phrase.toCharArray())) }
                    "Ekspor selesai"
                } else {
                    val bytes = contentResolver.openInputStream(uri)!!.use { it.readBytes() }
                    val arr = JSONArray(String(Vault.open(bytes, phrase.toCharArray())))
                    val new = List(arr.length()) { Account.from(arr.getJSONObject(it)) }
                    require(new.all { it.id.matches(Regex("[0-9a-f]{32}")) })
                    update((new + list).distinctBy { it.id })
                    "Impor: ${new.size} akun"
                }
            }.getOrDefault("Gagal: passphrase salah atau file rusak")
        }
        val exporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { transfer(it, true) }
        val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { transfer(it, false) }

        val view = LocalView.current
        val clipboard = LocalClipboardManager.current
        fun pasteProxy(set: (String) -> Unit) { clipboard.getText()?.text?.let(set) }
        fun proxyHint(text: String): String = when {
            text.isBlank() -> "Tempel URL utuh; panjang token tampil di sini"
            text.trim() == "-" -> "Proxy dihapus"
            else -> parseProxy(text)?.let { proxySummary(it) + " — cek tokenLen utuh sebelum simpan" } ?: "Format proxy salah"
        }
        var byRecent by remember { mutableStateOf(false) }
        var statusFilter by remember { mutableStateOf<String?>(null) }
        val statuses = events.filter { it[2] == "status" }.associate { it[1] to it[3] }
        var showAdd by remember { mutableStateOf(false) }
        var unlockConfirm by remember { mutableStateOf<Account?>(null) }
        var bulkConfirm by remember { mutableStateOf(false) }
        var bulkRunning by remember { mutableStateOf(false) }
        // State cek yang kedaluwarsa saat slot pause/proses mati: catat hasil
        // final belum-jelas di sini, jangan biarkan kartu "jalan" selamanya.
        LaunchedEffect(tick) {
            UnlockStateStore.expired(this@MainActivity).forEach { id ->
                UnlockStateStore.clear(this@MainActivity, id)
                UnlockQueue.pop(this@MainActivity, id)
                Events.add(this@MainActivity, id, "unlock", "belum-jelas")
            }
        }
        // Bulk serial: slot selesai -> balik Main -> buka antrian berikutnya (maks 3).
        LaunchedEffect(tick, bulkRunning) {
            if (!bulkRunning) return@LaunchedEffect
            val nextId = UnlockQueue.peek(this@MainActivity)
            val next = list.firstOrNull { it.id == nextId }
            if (next == null) { bulkRunning = false; UnlockQueue.clear(this@MainActivity); message = "Cek video bulk selesai, hasil di tiap kartu" }
            else { Recent.mark(this@MainActivity, next.id); Slots.open(this@MainActivity, next, unlock = true) }
        }
        var showSettings by remember { mutableStateOf(false) }
        var release by remember { mutableStateOf<ReleaseInfo?>(null) }
        var updateMsg by remember { mutableStateOf("") }
        var updateBusy by remember { mutableStateOf(false) }
        var updateProgress by remember { mutableFloatStateOf(-1f) }
        val currentVer = remember { Updater.currentVersion(this@MainActivity) }
        fun checkUpdate(manual: Boolean) {
            if (updateBusy) return
            updateBusy = true
            if (manual) updateMsg = "Mengecek update…"
            Thread {
                val r = runCatching { Updater.fetchLatest() }.getOrNull()
                runOnUiThread {
                    updateBusy = false
                    when {
                        r == null -> if (manual) updateMsg = "Belum ada rilis / gagal cek update"
                        compareVersions(r.version, currentVer) > 0 -> {
                            release = r
                            updateMsg = "Update ${r.version} tersedia"
                        }
                        else -> if (manual) updateMsg = "Sudah versi terbaru ($currentVer)"
                    }
                }
            }.start()
        }
        fun downloadUpdate() {
            val r = release ?: return
            if (!Updater.canInstall(this@MainActivity)) {
                updateMsg = "Izinkan install dari Muse Control dulu, lalu ketuk lagi"
                Updater.requestInstallPermission(this@MainActivity)
                return
            }
            updateBusy = true; updateProgress = 0f; updateMsg = "Mengunduh ${r.version}…"
            Thread {
                val apk = runCatching {
                    Updater.download(this@MainActivity, r) { p ->
                        runOnUiThread { updateProgress = p }
                    }
                }.getOrNull()
                runOnUiThread {
                    updateBusy = false; updateProgress = -1f
                    if (apk == null) updateMsg = "Unduhan gagal, coba lagi"
                    else { updateMsg = "Membuka installer…"; Updater.install(this@MainActivity, apk) }
                }
            }.start()
        }
        LaunchedEffect(Unit) { checkUpdate(manual = false) }
        Column(Modifier.systemBarsPadding().padding(horizontal = 16.dp).verticalScroll(rememberScrollState()).padding(vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(Modifier.fillMaxWidth().fadeSlide().padding(top = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                AccountAvatar("Muse", if (list.any { statuses[it.id] == "Hidup" }) "Hidup" else null)
                Column(Modifier.weight(1f)) {
                    Text("Muse Control", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    Text("${list.size} akun · ${list.count { statuses[it.id] == "Hidup" }} hidup · v$currentVer",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button({ showAdd = !showAdd }, Modifier.weight(1f).heightIn(min = 48.dp)) { Text(if (showAdd) "Tutup" else "+ Akun") }
                OutlinedButton({ showSettings = !showSettings }, Modifier.weight(1f).heightIn(min = 48.dp)) { Text(if (showSettings) "Tutup" else "Pengaturan") }
                OutlinedButton({ logFor = "" }, Modifier.heightIn(min = 48.dp)) { Text("Log") }
            }
            if (list.isNotEmpty()) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton({ bulkConfirm = true }, Modifier.weight(1f), enabled = !bulkRunning) {
                    Text(if (bulkRunning) "Cek video bulk jalan…" else "Cek video bulk (maks 3 akun hidup)")
                }
                if (bulkRunning) TextButton({ bulkRunning = false; UnlockQueue.clear(this@MainActivity); message = "Antrian cek video dibatalkan" }) { Text("Batal antrian") }
            }
            AnimatedVisibility(message.isNotEmpty()) {
                Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
                    Text(message, Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        color = MaterialTheme.colorScheme.onSecondaryContainer, style = MaterialTheme.typography.bodyMedium)
                }
            }
            release?.let { r ->
                Card(Modifier.fillMaxWidth().fadeSlide(1), shape = RoundedCornerShape(22.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                    border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f))) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            InfoPill("UPDATE", MaterialTheme.colorScheme.primary)
                            Text(r.version, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        }
                        Text("Versi sekarang $currentVer", style = MaterialTheme.typography.bodySmall)
                        if (r.notes.isNotEmpty()) Text(r.notes, style = MaterialTheme.typography.bodySmall)
                        if (updateBusy && updateProgress >= 0f) LinearProgressIndicator(
                            progress = { updateProgress.coerceIn(0f, 1f) }, Modifier.fillMaxWidth())
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button({ downloadUpdate() }, enabled = !updateBusy) { Text("Unduh & install") }
                            TextButton({ release = null }) { Text("Nanti") }
                        }
                    }
                }
            }

            AnimatedVisibility(showAdd) { Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SectionTitle("Tambah akun", "Proxy per akun, kosong berarti tanpa proxy")
                    OutlinedTextField(label, { label = it }, Modifier.fillMaxWidth(), label = { Text("Label akun") }, singleLine = true)
                    OutlinedTextField(proxy, { proxy = it }, Modifier.fillMaxWidth(), singleLine = false, maxLines = 3,
                        visualTransformation = MaskProxyPassword,
                        label = { Text("Proxy (kosong = tanpa)") }, placeholder = { Text("wss://host/ws?k=token") },
                        supportingText = { Text(proxyHint(proxy)) })
                    TextButton({ pasteProxy { proxy = it } }) { Text("Tempel dari clipboard") }
                    Button({
                        val p = parseProxy(proxy.trim())
                        if (label.isBlank() || p == null) message = "Label atau format proxy salah"
                        else {
                            val id = UUID.randomUUID().toString().replace("-", "")
                            update(list + Account(id, label.trim(), p.type, p.host, p.port, p.user, p.pass, path = p.path))
                            label = ""; proxy = ""; message = ""; showAdd = false
                        }
                    }) { Text("Simpan akun") }
                }
            } }

            AnimatedVisibility(showSettings) { Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SectionTitle("Pengaturan", "Keamanan, backup, dan update")
                    SectionTitle("Akun & keamanan")
                    val auto = remember(tick) { flag("auto_on").exists() }
                    val lock = remember(tick) { flag("lock").exists() }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Auto-approve global", Modifier.weight(1f)); Switch(auto, { setFlag("auto_on", it) })
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Kunci aplikasi", Modifier.weight(1f)); Switch(lock, { setFlag("lock", it) })
                    }
                    SectionTitle("Backup & ekspor", "Passphrase melindungi file ekspor/backup")
                    OutlinedTextField(phrase, { phrase = it }, Modifier.fillMaxWidth(), singleLine = true,
                        label = { Text("Passphrase (min. 10)") }, visualTransformation = PasswordVisualTransformation())
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton({ exporter.launch("muse-control.mcv") }, enabled = phrase.length >= 10) { Text("Ekspor") }
                        OutlinedButton({ importer.launch(arrayOf("*/*")) }, enabled = phrase.isNotEmpty()) { Text("Impor") }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton({ backup.launch("muse-control-backup.mcv") }, enabled = phrase.length >= 10) { Text("Backup harian") }
                        TextButton({ Backups.disable(this@MainActivity); message = "Backup harian mati" }) { Text("Matikan") }
                    }
                    Text(remember(tick) { Backups.status(this@MainActivity) }, style = MaterialTheme.typography.bodySmall)
                    SectionTitle("Update aplikasi")
                    Text("Versi $currentVer", style = MaterialTheme.typography.bodySmall)
                    if (updateMsg.isNotEmpty()) Text(updateMsg, style = MaterialTheme.typography.bodySmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton({ checkUpdate(manual = true) }, enabled = !updateBusy) { Text("Cek update") }
                        if (release != null) Button({ downloadUpdate() }, enabled = !updateBusy) { Text("Unduh & install") }
                    }
                    SectionTitle("Privasi & log")
                    Text("Log auto-approve", style = MaterialTheme.typography.labelLarge)
                    val log = events.filter { it[2] == "approve" }.takeLast(20).reversed()
                    if (log.isEmpty()) Text("Belum ada", style = MaterialTheme.typography.bodySmall)
                    log.forEach { Text("${it[0]}  ${it[3]}", style = MaterialTheme.typography.bodySmall) }
                }
            } }

            if (list.isEmpty()) Card(Modifier.fillMaxWidth().fadeSlide(2), shape = RoundedCornerShape(24.dp)) {
                Column(Modifier.fillMaxWidth().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    AccountAvatar("Muse", null)
                    Text("Belum ada akun", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text("Tambah akun pertama untuk mulai.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Button({ showAdd = true }, Modifier.heightIn(min = 48.dp)) { Text("Tambah akun") }
                }
            } else {
                OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), placeholder = { Text("Cari akun") },
                    singleLine = true, shape = RoundedCornerShape(14.dp))
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("Semua", "Utama", "Farm", "Bebas").forEach { g -> Chip(g, filter == g) { filter = g } }
                    listOf("Hidup", "Mati", "Captcha").forEach { s ->
                        Chip("$s ${list.count { statuses[it.id] == s }}", statusFilter == s) {
                            view.tick(); statusFilter = if (statusFilter == s) null else s
                        }
                    }
                    Chip("Terakhir", byRecent) { view.tick(); byRecent = !byRecent }
                }
            }

            val activeId = list.maxByOrNull { Recent.at(this@MainActivity, it.id) }?.takeIf { Recent.at(this@MainActivity, it.id) > 0 }?.id
            val shown = list.filter { (filter == "Semua" || it.group == filter) && it.label.contains(query.trim(), ignoreCase = true) &&
                    (statusFilter == null || statuses[it.id] == statusFilter) }
                .sortedByDescending { if (byRecent) Recent.at(this@MainActivity, it.id) else 0L }
                .sortedByDescending { it.pinned }
            if (list.isNotEmpty() && shown.isEmpty()) Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp)) {
                Column(Modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("Tidak ada akun yang cocok")
                    TextButton({ query = ""; filter = "Semua"; statusFilter = null }, Modifier.heightIn(min = 48.dp)) { Text("Hapus filter") }
                }
            }
            shown.forEachIndexed { index, a ->
                fun last(kind: String) = events.lastOrNull { it[1] == a.id && it[2] == kind }
                val status = last("status")
                val exit = last("exit")
                val due = runCatching { !LocalDate.parse(a.reset).isAfter(LocalDate.now()) }.getOrDefault(false)
                key(a.id) { Card(Modifier.fillMaxWidth().fadeSlide(index + 2).animateContentSize().clickable {
                    view.tick(); Recent.mark(this@MainActivity, a.id); Slots.open(this@MainActivity, a) },
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                    border = androidx.compose.foundation.BorderStroke(1.dp,
                        if (a.id == activeId) accountAccent(a.id).copy(alpha = 0.7f)
                        else MaterialTheme.colorScheme.outlineVariant)) {
                    Column(Modifier.fillMaxWidth().padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            AccountAvatar(a.label, status?.get(3), a.id,
                                remember(a.id, tick) { Avatars.load(this@MainActivity, a.id) },
                                remember(a.id, tick) { Avatars.loadAnimated(this@MainActivity, a.id) },
                                remember(a.id, tick) { Avatars.videoFile(this@MainActivity, a.id) })
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text(a.label, style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold, maxLines = 1)
                                Text(listOfNotNull(a.group,
                                    if (a.pinned) "Pin" else null,
                                    if (a.strict) "Ketat" else null,
                                    if (a.id == activeId) "Sedang dipakai" else null
                                ).joinToString(" · "),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                                Row(verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    StatusLine(status?.get(3), status?.get(3) ?: "Belum dicek")
                                    Text(if (a.type == "none") "Tanpa proxy"
                                        else "Exit " + (exit?.get(3) ?: "belum dicek"),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                                }
                            }
                        }
                        // Quota: bar persen dari Usage, fallback manual berlabel.
                        val quotaInfo = remember(a.id, tick) { QuotaCache.load(this@MainActivity, a.id) }
                        val manualPct = a.quota.trim().removeSuffix("%").toIntOrNull()?.coerceIn(0, 100)
                        when {
                            quotaInfo != null -> Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                LinearProgressIndicator(
                                    progress = { quotaInfo.percentUsed / 100f },
                                    modifier = Modifier.fillMaxWidth().height(8.dp)
                                        .clip(RoundedCornerShape(50)),
                                    color = if (quotaInfo.percentUsed >= 90)
                                        MaterialTheme.colorScheme.error
                                        else MaterialTheme.colorScheme.primary,
                                    trackColor = MaterialTheme.colorScheme.surfaceVariant)
                                Text(quotaInfo.label(), style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            manualPct != null -> Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                LinearProgressIndicator(
                                    progress = { manualPct / 100f },
                                    modifier = Modifier.fillMaxWidth().height(8.dp)
                                        .clip(RoundedCornerShape(50)),
                                    trackColor = MaterialTheme.colorScheme.surfaceVariant)
                                Text("Quota manual $manualPct% terpakai" +
                                    if (a.reset.isNotEmpty()) " · reset ${a.reset}" else "",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            else -> Text("Quota belum terbaca (" +
                                remember(a.id, tick) { QuotaCache.reason(this@MainActivity, a.id) } +
                                ") — buka akun, Settings → Usage",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        if (due) Text("Jadwal reset manual sudah lewat · ${a.reset}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error)
                        last("unlock")?.let { Text(unlockLabel(it[3]) + " · " + it[0],
                            style = MaterialTheme.typography.bodySmall,
                            color = if (it[3] == "bisa") MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.onSurfaceVariant) }
                        Text(status?.let { "Terakhir dicek ${it[0]}" } ?: "Belum pernah dicek",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        // Aksi utama di thumb zone kartu: target 48dp, gap 8dp.
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button({ view.tick(); Recent.mark(this@MainActivity, a.id)
                                Slots.open(this@MainActivity, a) },
                                Modifier.weight(1f).heightIn(min = 48.dp)) { Text("Buka") }
                            OutlinedButton({ unlockConfirm = a },
                                Modifier.weight(1f).heightIn(min = 48.dp)) { Text("Cek video") }
                            OutlinedButton({ editing = a },
                                Modifier.weight(0.7f).heightIn(min = 48.dp)) { Text("Atur") }
                        }
                    }
                } }
            }
        }

        unlockConfirm?.let { a ->
            AlertDialog(onDismissRequest = { unlockConfirm = null },
                title = { Text("Cek video ${a.label}?") },
                text = { Text("Flow adaptif: cek exit negara resmi, status login/captcha, kirim pesan cek sekali, tes video sekali. Ini cek ketersediaan, bukan janji unlock. Gagal berhenti, tidak spam. Akun tanpa proxy / exit bukan resmi tidak dikirim apa pun.") },
                confirmButton = { TextButton({ unlockConfirm = null; UnlockQueue.clear(this@MainActivity); Recent.mark(this@MainActivity, a.id); Slots.open(this@MainActivity, a, unlock = true) }) { Text("Gas cek") } },
                dismissButton = { TextButton({ unlockConfirm = null }) { Text("Batal") } })
        }
        if (bulkConfirm) {
            val targets = list.filter { statuses[it.id] == "Hidup" }.take(UnlockQueue.MAX)
            AlertDialog(onDismissRequest = { bulkConfirm = false },
                title = { Text("Cek video bulk ${targets.size} akun?") },
                text = { Text(if (targets.isEmpty()) "Tidak ada akun berstatus Hidup. Buka akunnya dulu sampai status Hidup."
                    else "Serial satu-satu, maks 3: " + targets.joinToString(", ") { it.label } + ". Tiap akun flow adaptif sendiri, gagal berhenti di akun itu, lanjut antrian berikutnya.") },
                confirmButton = { TextButton({
                    bulkConfirm = false
                    if (targets.isNotEmpty()) {
                        UnlockQueue.set(this@MainActivity, targets.map { it.id })
                        bulkRunning = true
                        tick++
                    }
                }, enabled = targets.isNotEmpty()) { Text("Gas bulk") } },
                dismissButton = { TextButton({ bulkConfirm = false }) { Text("Batal") } })
        }

        editing?.let { a ->
            var quota by remember(a.id) { mutableStateOf(a.quota) }
            var reset by remember(a.id) { mutableStateOf(a.reset) }
            var name by remember(a.id) { mutableStateOf(a.label) }
            var group by remember(a.id) { mutableStateOf(a.group) }
            var pinned by remember(a.id) { mutableStateOf(a.pinned) }
            var newProxy by remember(a.id) { mutableStateOf("") }
            var proxyError by remember(a.id) { mutableStateOf(false) }
            var newBackup by remember(a.id) { mutableStateOf("") }
            var backupError by remember(a.id) { mutableStateOf(false) }
            var strict by remember(a.id) { mutableStateOf(a.strict) }
            val auto = remember(tick) { flag("auto_${a.id}").exists() }
            AlertDialog(onDismissRequest = { editing = null },
                title = { Text(a.label) },
                text = {
                    Column(Modifier.verticalScroll(rememberScrollState())) {
                        OutlinedTextField(name, { name = it }, label = { Text("Label") })
                        Text("Proxy saat ini: " + proxySummary(a))
                        OutlinedTextField(newProxy, { newProxy = it; proxyError = false }, isError = proxyError, singleLine = false, maxLines = 3,
                            visualTransformation = MaskProxyPassword,
                            label = { Text("Proxy baru") },
                            supportingText = { Text(if (proxyError) "Format salah" else if (newProxy.isBlank()) "Kosong = tetap, - = tanpa proxy" else proxyHint(newProxy)) })
                        TextButton({ pasteProxy { newProxy = it; proxyError = false } }) { Text("Tempel proxy dari clipboard") }
                        val spare = parseProxy(a.backup)?.takeIf { it.type != "none" }
                        Text("Cadangan saat ini: " + (spare?.let { "${it.type}://${it.host}:${it.port}" } ?: "tidak ada"))
                        OutlinedTextField(newBackup, { newBackup = it; backupError = false }, isError = backupError, singleLine = false, maxLines = 3,
                            visualTransformation = MaskProxyPassword, label = { Text("Proxy cadangan baru") },
                            supportingText = { Text(if (backupError) "Format salah atau belum ada proxy utama" else if (newBackup.isBlank()) "Kosong = tetap, - = hapus" else proxyHint(newBackup)) })
                        TextButton({ pasteProxy { newBackup = it; backupError = false } }) { Text("Tempel cadangan dari clipboard") }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Tolak jika exit gagal", Modifier.weight(1f)); Switch(strict, { strict = it })
                        }
                        if (strict) Text("Proxy cadangan tidak dipakai. Akun tanpa proxy ditolak.",
                            style = MaterialTheme.typography.bodySmall)
                        Row {
                            listOf("Utama", "Farm", "Bebas").forEach { g ->
                                TextButton({ group = g }) { Text(if (group == g) "[$g]" else g) }
                            }
                        }
                        Row { Switch(pinned, { pinned = it }); Text("  Pin di atas") }
                        Row {
                            TextButton({ update(move(list, a, -1)) }) { Text("Naik") }
                            TextButton({ update(move(list, a, 1)) }) { Text("Turun") }
                        }
                        TextButton({ editing = null; logFor = a.id }) { Text("Lihat log") }
                        TextButton({ cookieFor = a.id; editing = null; cookies.launch(arrayOf("*/*")) }) { Text("Impor cookie") }
                        Text(remember(a.id, tick) { QuotaCache.load(this@MainActivity, a.id) }
                            ?.label() ?: ("Quota belum terbaca (" +
                                QuotaCache.reason(this@MainActivity, a.id) +
                                "). Buka akun ini, lalu Settings → Usage di muse.ai."),
                            style = MaterialTheme.typography.bodySmall)
                        OutlinedTextField(quota, { quota = it }, label = { Text("Kuota % terpakai (manual, fallback)") })
                        OutlinedTextField(reset, { reset = it }, label = { Text("Reset (YYYY-MM-DD)") })
                        Row { Switch(auto, { setFlag("auto_${a.id}", it) }); Text("  Auto-approve akun ini") }
                        TextButton({ update(list.filter { it.id != a.id }); flag("cookies_${a.id}").delete(); Avatars.delete(this@MainActivity, a.id); QuotaCache.delete(this@MainActivity, a.id); Slots.reset(this@MainActivity, a.id); setFlag("auto_${a.id}", false); editing = null }) { Text("Hapus akun", color = MaterialTheme.colorScheme.error) }
                    }
                },
                confirmButton = {
                    TextButton(save@{
                        val primary = editProxy(a, newProxy)
                        if (primary == null) { proxyError = true; return@save }
                        // Removing the primary also removes the backup.
                        val edited = if (primary.type == "none" && newBackup.trim() in listOf("", "-")) primary
                            else editBackup(primary, newBackup)
                        if (edited == null) { backupError = true; return@save }
                        val changed = edited != a || strict != a.strict
                        update(list.map { if (it.id == a.id) it.copy(type = edited.type, host = edited.host, port = edited.port,
                            user = edited.user, pass = edited.pass, path = edited.path, backup = edited.backup, strict = strict, label = name.trim().ifEmpty { it.label }, group = group, pinned = pinned,
                            quota = quota.trim(), reset = reset.trim()) else it })
                        if (changed) {
                            Slots.stop(this@MainActivity, a.id)
                            Events.add(this@MainActivity, a.id, "exit", "belum dicek")
                            Events.add(this@MainActivity, a.id, "status", "Belum dicek")
                            tick++
                        }
                        editing = null
                    }) { Text("Simpan") }
                })
        }
    }
}

private fun java.io.InputStream.readNBytesCompat(max: Int): ByteArray {
    val out = java.io.ByteArrayOutputStream()
    val buffer = ByteArray(8192)
    while (true) {
        val n = read(buffer)
        if (n < 0) return out.toByteArray()
        require(out.size() + n <= max)
        out.write(buffer, 0, n)
    }
}

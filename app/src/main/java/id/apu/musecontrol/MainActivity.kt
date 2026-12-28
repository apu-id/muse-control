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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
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

        val savedUi = remember { UiPrefs.load(this@MainActivity) }
        var query by rememberSaveable { mutableStateOf(savedUi.query) }
        // Cari ciut default (anti-scroll HP): buka via chip 🔍,
        // query tersimpan tetap tampil sebagai field.
        var searchOpen by rememberSaveable { mutableStateOf(savedUi.query.isNotEmpty()) }
        var filter by rememberSaveable { mutableStateOf(savedUi.filter) }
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
        var pendingImport by remember { mutableStateOf<Transfer.Parsed?>(null) }
        fun transfer(uri: Uri?, export: Boolean) {
            if (uri == null) return
            message = runCatching {
                if (export) {
                    // Format 2: akun+proxy (terenkripsi) + quota cache +
                    // hasil cek video + avatar. Tanpa cookie/sesi login.
                    val data = Transfer.build(this@MainActivity, list)
                    contentResolver.openOutputStream(uri, "wt")!!.use { it.write(Vault.seal(data, phrase.toCharArray())) }
                    "Ekspor selesai (akun, quota, hasil cek, avatar; tanpa cookie/sesi)"
                } else {
                    val bytes = contentResolver.openInputStream(uri)!!.use { it.readBytes() }
                    val parsed = Transfer.parse(Vault.open(bytes, phrase.toCharArray()))
                    require(parsed.accounts.all { it.id.matches(Regex("[0-9a-f]{32}")) })
                    // Konfirmasi dulu sebelum menimpa akun yang sama.
                    pendingImport = parsed
                    "Impor siap: periksa konfirmasi, belum ada yang ditimpa."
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
        var byRecent by rememberSaveable { mutableStateOf(savedUi.byRecent) }
        var statusFilter by rememberSaveable { mutableStateOf(savedUi.statusFilter) }
        LaunchedEffect(query, filter, statusFilter, byRecent) {
            UiPrefs.save(this@MainActivity, UiListState(query, filter, statusFilter, byRecent))
        }
        // Guard dobel-tap aksi buka/cek/usage/tes per akun.
        val lastTap = remember { mutableMapOf<String, Long>() }
        fun guard(key: String): Boolean {
            val now = SystemClock.elapsedRealtime()
            if (!tapAllowed(lastTap[key] ?: 0L, now)) return false
            lastTap[key] = now; return true
        }
        var pathBusy by remember { mutableStateOf(setOf<String>()) }
        fun testPath(a: Account) {
            if (a.id in pathBusy || !guard("path-" + a.id)) return
            pathBusy = pathBusy + a.id
            message = "Tes proxy ${a.label} jalan…"
            Thread {
                val result = runCatching { PathTest.run(this@MainActivity, a) }
                    .getOrDefault("Tes proxy ${a.label}: gagal")
                runOnUiThread { pathBusy = pathBusy - a.id; message = result; tick++ }
            }.start()
        }
        val statuses = events.filter { it[2] == "status" }.associate { it[1] to it[3] }
        var showAdd by remember { mutableStateOf(false) }
        var unlockConfirm by remember { mutableStateOf<Account?>(null) }
        var bulkConfirm by remember { mutableStateOf(false) }
        var bulkRunning by remember { mutableStateOf(false) }
        // State cek yang kedaluwarsa saat slot pause/proses mati: catat hasil
        // final belum-jelas di sini, jangan biarkan kartu "jalan" selamanya.
        LaunchedEffect(tick) {
            val done = mutableSetOf<String>()
            UnlockStateStore.expired(this@MainActivity).forEach { id ->
                UnlockStateStore.clear(this@MainActivity, id)
                UnlockQueue.pop(this@MainActivity, id)
                Events.add(this@MainActivity, id, "unlock", "belum-jelas")
                done += id
            }
            // Antrian lama macet (proses mati/bulk tidak tuntas, hasil final
            // belum tercatat): finalisasi belum-jelas, bersihkan, JANGAN kirim
            // ulang pesan/tes. Antrian hidup file-nya muda (pop menulis ulang).
            val stale = staleQueueIds(UnlockQueue.ids(this@MainActivity),
                UnlockQueue.ageMs(this@MainActivity)).filter { it !in done }
            if (stale.isNotEmpty()) {
                stale.forEach { id ->
                    UnlockStateStore.clear(this@MainActivity, id)
                    Events.add(this@MainActivity, id, "unlock", "belum-jelas")
                    AppLog.add(this@MainActivity, "WARN", "unlock", id,
                        "antrian cek video lama macet, difinalisasi belum-jelas tanpa kirim ulang")
                }
                UnlockQueue.clear(this@MainActivity)
                bulkRunning = false
                message = "Antrian cek video lama dibersihkan, hasil belum diketahui di kartu"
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
        // Section Pengaturan collapse/expand, state persisten.
        var settingsOpen by remember {
            mutableStateOf(UiPrefs.loadSettingsOpen(this@MainActivity)) }
        fun toggleSection(id: String) {
            settingsOpen = SettingsSections.toggle(settingsOpen, id)
            UiPrefs.saveSettingsOpen(this@MainActivity, settingsOpen)
        }
        // Konfirmasi nyalakan auto-approve: "global" atau id akun.
        var autoConfirm by remember { mutableStateOf<String?>(null) }
        // Dismiss banner persisten per tanda akun auto-approve:
        // akun baru nyala = tanda berubah = banner tampil lagi.
        var autoBannerDismissed by remember {
            mutableStateOf(UiPrefs.loadAutoBannerDismissed(this@MainActivity)) }
        var headerOpen by rememberSaveable { mutableStateOf(false) }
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
                        isNewerRelease(r.version, currentVer) -> {
                            release = r
                            updateMsg = "Update ${r.version} tersedia"
                        }
                        else -> if (manual) updateMsg =
                            "Rilis ${r.version} lebih tua/sama dengan $currentVer, ditolak (anti-downgrade)"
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
                val result = runCatching {
                    Updater.download(this@MainActivity, r) { p ->
                        runOnUiThread { updateProgress = p }
                    }
                }
                runOnUiThread {
                    updateBusy = false; updateProgress = -1f
                    val apk = result.getOrNull()
                    if (apk == null) updateMsg = "Update berhenti: " +
                        (result.exceptionOrNull()?.message ?: "unduhan gagal")
                    else { updateMsg = "Membuka installer…"; Updater.install(this@MainActivity, apk) }
                }
            }.start()
        }
        LaunchedEffect(Unit) { checkUpdate(manual = false) }
        // Anti-scroll swarm: chrome idle 118dp (padding 8 + header 56 +
        // gap 6 + filter satu baris 48), banner masalah +46 = 164dp.
        // Kartu 88dp gap 8 -> layar 740dp = 6 akun utuh tanpa scroll.
        // Hitungan di AntiScrollLayout + unit test.
        Column(Modifier.systemBarsPadding().padding(horizontal = 12.dp).verticalScroll(rememberScrollState()).padding(vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)) {
            val health = if (list.isEmpty()) null else remember(tick, list) { healthSummary(
                list.map { it.label },
                list.map { statuses[it.id] },
                list.map { QuotaCache.load(this@MainActivity, it.id)?.percentLeft },
                events.filter { it[2] == "unlock" }.map { it[0] to it[3] }) }
            Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).fadeSlide(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AccountAvatar("Muse", if (list.any { statuses[it.id] == "Hidup" }) "Hidup" else null,
                    size = 40.dp)
                Column(Modifier.weight(1f)) {
                    Text("Muse Control", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("${list.size} akun · ${list.count { statuses[it.id] == "Hidup" }} online · v$currentVer",
                        style = MaterialTheme.typography.bodySmall, maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                TextButton({ headerOpen = !headerOpen }, Modifier.heightIn(min = 48.dp)
                    .semantics { contentDescription =
                        if (headerOpen) "Ciutkan header" else "Buka detail header" }) {
                    Text(if (headerOpen) "Ciutkan ▴" else "Detail ▾", maxLines = 1, softWrap = false) }
            }
            AnimatedVisibility(headerOpen) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    health?.let { Text(it.compactLine(),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.semantics {
                            contentDescription = "Ringkasan. " + it.compactLine() }) }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button({ showAdd = !showAdd }, Modifier.weight(1f).heightIn(min = 48.dp)) { Text(if (showAdd) "Tutup" else "+ Akun") }
                        OutlinedButton({ showSettings = true }, Modifier.weight(1f).heightIn(min = 48.dp)) { Text("Pengaturan") }
                        OutlinedButton({ logFor = "" }, Modifier.heightIn(min = 48.dp)) { Text("Log") }
                    }
                    if (list.isNotEmpty()) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton({ bulkConfirm = true }, Modifier.weight(1f), enabled = !bulkRunning) {
                            Text(if (bulkRunning) "Cek video bulk jalan…" else "Cek video bulk (maks 3 akun online)")
                        }
                        if (bulkRunning) TextButton({ bulkRunning = false; UnlockQueue.clear(this@MainActivity); message = "Antrian cek video dibatalkan" }) { Text("Batal antrian") }
                    }
                }
            }
            // Banner pesan (termasuk Tes proxy): bisa ditutup, hilang sendiri
            // sesudah 6 detik, dan dibersihkan saat app pause.
            LaunchedEffect(message) {
                if (message.isNotEmpty()) { kotlinx.coroutines.delay(6000); message = "" }
            }
            DisposableEffect(Unit) {
                val obs = androidx.lifecycle.LifecycleEventObserver { _, e ->
                    if (e == androidx.lifecycle.Lifecycle.Event.ON_PAUSE) message = ""
                }
                lifecycle.addObserver(obs)
                onDispose { lifecycle.removeObserver(obs) }
            }
            AnimatedVisibility(message.isNotEmpty()) {
                Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
                    Row(Modifier.heightIn(min = 40.dp).padding(start = 12.dp, end = 4.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Text(message, Modifier.weight(1f), maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            color = MaterialTheme.colorScheme.onSecondaryContainer, style = MaterialTheme.typography.bodySmall)
                        TextButton({ message = "" }, Modifier.widthIn(min = 48.dp).heightIn(min = 40.dp)
                            .semantics { contentDescription = "Tutup pesan" }) { Text("✕") }
                    }
                }
            }
            // Warning auto-approve: satu banner global bisa ditutup, bukan tiap kartu.
            val autoEffective = list.filter {
                flag("auto_on").exists() && flag("auto_${it.id}").exists() }
            val autoEffectiveLabels = autoEffective.map { it.label }
            val autoSignature = autoEffective.joinToString(",") { it.id }
            if (autoEffectiveLabels.isNotEmpty() && autoBannerDismissed != autoSignature) {
                Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)) {
                    Row(Modifier.heightIn(min = 40.dp).padding(start = 12.dp, end = 4.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Text("⚠ Auto-approve ON (${autoEffectiveLabels.joinToString(", ")}): " +
                            "kartu approval email/MCP diklik otomatis.",
                            Modifier.weight(1f), color = MaterialTheme.colorScheme.onErrorContainer,
                            style = MaterialTheme.typography.bodySmall, maxLines = 1,
                            overflow = TextOverflow.Ellipsis)
                        TextButton({ autoBannerDismissed = autoSignature
                            UiPrefs.saveAutoBannerDismissed(this@MainActivity, autoSignature) },
                            Modifier.widthIn(min = 48.dp).heightIn(min = 40.dp)
                            .semantics { contentDescription = "Tutup peringatan auto-approve" }) { Text("✕") }
                    }
                }
            }
            release?.let { r ->
                // Banner update satu baris 48dp, detail di Pengaturan.
                Card(Modifier.fillMaxWidth().fadeSlide(1), shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                    border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f))) {
                    Column(Modifier.padding(horizontal = 12.dp, vertical = 4.dp)) {
                        Row(Modifier.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Update ${r.version}", Modifier.weight(1f),
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Bold, maxLines = 1,
                                overflow = TextOverflow.Ellipsis)
                            Button({ downloadUpdate() }, enabled = !updateBusy,
                                modifier = Modifier.heightIn(min = 48.dp),
                                contentPadding = PaddingValues(horizontal = 10.dp)) {
                                Text("Unduh", maxLines = 1, softWrap = false) }
                            TextButton({ release = null },
                                Modifier.widthIn(min = 48.dp).heightIn(min = 48.dp)) {
                                Text("Nanti", maxLines = 1, softWrap = false) }
                        }
                        if (updateBusy && updateProgress >= 0f) LinearProgressIndicator(
                            progress = { updateProgress.coerceIn(0f, 1f) }, Modifier.fillMaxWidth())
                    }
                }
            }

            AnimatedVisibility(showAdd) { Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SectionTitle("Tambah akun", "Proxy per akun, kosong berarti tanpa proxy")
                    OutlinedTextField(label, { label = it }, Modifier.fillMaxWidth(), label = { Text("Label akun") }, singleLine = true)
                    OutlinedTextField(proxy, { proxy = it }, Modifier.fillMaxWidth(), singleLine = false, maxLines = 3,
                        visualTransformation = MaskProxyPassword,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, autoCorrectEnabled = false, imeAction = ImeAction.Done),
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

            // Error update: section Update auto-terbuka (accordion satu).
            LaunchedEffect(showSettings, updateMsg) {
                if (showSettings && updateMsg.contains(
                        Regex("gagal|berhenti|ditolak|tidak bisa", RegexOption.IGNORE_CASE))) {
                    settingsOpen = SettingsSections.openForError("update")
                    UiPrefs.saveSettingsOpen(this@MainActivity, settingsOpen)
                }
            }
            if (showSettings) Dialog(onDismissRequest = { showSettings = false },
                properties = DialogProperties(usePlatformDefaultWidth = false)) {
                Surface(Modifier.fillMaxSize().systemBarsPadding()) {
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                    .padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            SectionTitle("Pengaturan", "Keamanan, backup, dan update")
                        }
                        TextButton({ showSettings = false }, Modifier.heightIn(min = 48.dp)
                            .semantics { contentDescription = "Tutup pengaturan" }) { Text("Tutup ✕") }
                    }
                    CollapsibleSection("Akun & keamanan",
                        subtitle = "Auto-approve " +
                            (if (flag("auto_on").exists()) "ON" else "OFF") +
                            " · Kunci " + (if (flag("lock").exists()) "ON" else "OFF"),
                        open = "keamanan" in settingsOpen,
                        onToggle = { toggleSection("keamanan") }) {
                    val auto = remember(tick) { flag("auto_on").exists() }
                    val lock = remember(tick) { flag("lock").exists() }
                    Row(Modifier.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("Auto-approve global", Modifier.weight(1f))
                        Switch(auto, { if (it) autoConfirm = "global" else setFlag("auto_on", false) })
                    }
                    Row(Modifier.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("Kunci aplikasi", Modifier.weight(1f)); Switch(lock, { setFlag("lock", it) })
                    }
                    }
                    CollapsibleSection("Backup & ekspor",
                        subtitle = remember(tick) { Backups.status(this@MainActivity) },
                        open = "backup" in settingsOpen,
                        onToggle = { toggleSection("backup") }) {
                    Text("Passphrase melindungi file ekspor/backup",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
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
                    }
                    CollapsibleSection("Update aplikasi",
                        subtitle = "Versi $currentVer" +
                            (release?.let { " · update ${it.version} tersedia" } ?: ""),
                        open = "update" in settingsOpen,
                        onToggle = { toggleSection("update") }) {
                    Text("Versi $currentVer", style = MaterialTheme.typography.bodySmall)
                    if (updateMsg.isNotEmpty()) Text(updateMsg, style = MaterialTheme.typography.bodySmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton({ checkUpdate(manual = true) }, enabled = !updateBusy) { Text("Cek update") }
                        if (release != null) Button({ downloadUpdate() }, enabled = !updateBusy) { Text("Unduh & install") }
                    }
                    }
                    CollapsibleSection("Privasi & log",
                        subtitle = "${events.count { it[2] == "approve" }} log auto-approve",
                        open = "privasi" in settingsOpen,
                        onToggle = { toggleSection("privasi") }) {
                    Text("Log auto-approve", style = MaterialTheme.typography.labelLarge)
                    val log = events.filter { it[2] == "approve" }.takeLast(20).reversed()
                    if (log.isEmpty()) Text("Belum ada", style = MaterialTheme.typography.bodySmall)
                    log.forEach { Text("${it[0]}  ${it[3]}", style = MaterialTheme.typography.bodySmall) }
                    }
                }
            } }

            if (list.isEmpty()) Card(Modifier.fillMaxWidth().fadeSlide(2), shape = RoundedCornerShape(24.dp)) {
                Column(Modifier.fillMaxWidth().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    AccountAvatar("Muse", null)
                    Text("Belum ada akun", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text("1. Tambah akun\n2. Buka akun, login\n3. Cek status, kuota, dan proxy di kartu",
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Button({ showAdd = true }, Modifier.heightIn(min = 48.dp)) { Text("Tambah akun") }
                }
            } else {
                // Anti-scroll: cari ikon expand + filter SATU baris chip
                // geser horizontal 48dp, Grup (G·) + Status (S·) berlabel
                // singkat + hitungan. Field cari hanya saat dibuka.
                if (searchOpen) OutlinedTextField(query, { query = it },
                    Modifier.fillMaxWidth(), placeholder = { Text("Cari akun") },
                    singleLine = true, shape = RoundedCornerShape(14.dp),
                    trailingIcon = { TextButton({
                        query = ""; searchOpen = false },
                        Modifier.widthIn(min = 48.dp).heightIn(min = 40.dp)
                            .semantics { contentDescription = "Tutup cari" }) { Text("✕") } },
                    keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, imeAction = ImeAction.Search))
                Row(Modifier.horizontalScroll(rememberScrollState()),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (!searchOpen) Chip("🔍", query.isNotEmpty()) { searchOpen = true }
                    listOf("Semua", "Utama", "Farm", "Bebas").forEach { g ->
                        val n = if (g == "Semua") list.size else list.count { it.group == g }
                        Chip("G·$g $n", filter == g) { filter = g }
                    }
                    Text("│", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Chip("S·Semua ${list.size}", statusFilter == null) { statusFilter = null }
                    listOf("Hidup", "Mati", "Captcha", "Belum dicek").forEach { st ->
                        val n = list.count {
                            if (st == "Belum dicek")
                                statuses[it.id] !in listOf("Hidup", "Mati", "Captcha")
                            else statuses[it.id] == st }
                        Chip("S·${statusLabel(st)} $n", statusFilter == st) {
                            view.tick(); statusFilter = if (statusFilter == st) null else st
                        }
                    }
                    Chip("Terakhir", byRecent) { view.tick(); byRecent = !byRecent }
                }
            }

            val activeId = list.maxByOrNull { Recent.at(this@MainActivity, it.id) }?.takeIf { Recent.at(this@MainActivity, it.id) > 0 }?.id
            val shown = list.filter { (filter == "Semua" || it.group == filter) && it.label.contains(query.trim(), ignoreCase = true) &&
                    (statusFilter == null || statuses[it.id] == statusFilter ||
                        (statusFilter == "Belum dicek" &&
                            statuses[it.id] !in listOf("Hidup", "Mati", "Captcha"))) }
                .sortedByDescending { if (byRecent) Recent.at(this@MainActivity, it.id) else 0L }
                .sortedByDescending { it.pinned }
            if (list.isNotEmpty() && shown.isEmpty()) Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp)) {
                Column(Modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("Tidak ada akun yang cocok")
                    Text("Filter aktif: grup $filter" +
                        (statusFilter?.let { " · status ${statusLabel(it)}" } ?: "") +
                        (query.trim().takeIf { it.isNotEmpty() }?.let { " · cari \"$it\"" } ?: ""),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    TextButton({ query = ""; searchOpen = false; filter = "Semua"; statusFilter = null }, Modifier.heightIn(min = 48.dp)) { Text("Hapus filter") }
                }
            }
            shown.forEachIndexed { index, a ->
                fun last(kind: String) = events.lastOrNull { it[1] == a.id && it[2] == kind }
                val status = last("status")
                val exit = last("exit")
                val due = runCatching { !LocalDate.parse(a.reset).isAfter(LocalDate.now()) }.getOrDefault(false)
                // Kartu anti-scroll min 88dp: padding 10+10, baris utama
                // 52 (avatar 44, Buka 48, overflow 48), gap 6, bar kuota 6.
                // Nama+status+jam satu baris, exit+kuota satu baris ringkas,
                // aksi sekunder di overflow ⋮. Font 1.3 kartu tumbuh
                // (heightIn min), teks ellipsis, info penuh di semantics.
                val quotaInfo = remember(a.id, tick) { QuotaCache.load(this@MainActivity, a.id) }
                val manualPct = a.quota.trim().removeSuffix("%").toIntOrNull()?.coerceIn(0, 100)
                val unlockLast = last("unlock")
                val cardError = exit?.get(3) in listOf("proxy gagal", "diblokir") ||
                    status?.get(3) in listOf("Mati", "Captcha")
                val queueIds = remember(tick) { UnlockQueue.ids(this@MainActivity) }
                val quotaReason = remember(a.id, tick) {
                    QuotaCache.reason(this@MainActivity, a.id) }
                val cekRunning = unlockLast?.get(3) == "jalan" || a.id in queueIds
                // Label state avatar terakhir (working/making/waiting/
                // connecting/milestone); idle tanpa label.
                val avatarState = remember(a.id, tick) {
                    Avatars.lastState(this@MainActivity, a.id) }
                val avatarStateText = avatarStateLabel(avatarState)
                val quotaLine = when {
                    quotaInfo != null -> quotaInfo.shortLabel()
                    manualPct != null -> "Kuota ${100 - manualPct}%"
                    else -> "Kuota —"
                }
                val quotaFull = when {
                    quotaInfo != null -> quotaInfo.label()
                    manualPct != null -> "Kuota manual $manualPct% terpakai" +
                        (if (a.reset.isNotEmpty()) " · reset ${a.reset}" else "")
                    else -> "Kuota belum terbaca, " + quotaReasonLabel(quotaReason)
                }
                key(a.id) { Card(Modifier.fillMaxWidth().heightIn(min = 88.dp).fadeSlide(index + 2)
                    .semantics { contentDescription = "Akun ${a.label}, status " +
                        statusLabel(status?.get(3)) +
                        (status?.get(0)?.let { " jam $it" } ?: "") +
                        (if (a.id == activeId) ", sedang dipakai" else "") +
                        (avatarStateText?.let { ", avatar $it" } ?: "") +
                        ", exit ${exit?.get(3) ?: "belum dicek"}" +
                        (if (status?.get(3) == "Mati") " (terakhir)" else "") +
                        ", $quotaFull" +
                        (unlockLast?.let { ", " + unlockLabel(it[3]) + " " + it[0] } ?: "") },
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                    border = androidx.compose.foundation.BorderStroke(1.dp,
                        if (a.id == activeId) accountAccent(a.id).copy(alpha = 0.7f)
                        else MaterialTheme.colorScheme.outlineVariant)) {
                    var cardVisible by remember(a.id) { mutableStateOf(false) }
                    var menuOpen by remember(a.id) { mutableStateOf(false) }
                    Column(Modifier.fillMaxWidth().padding(horizontal = Space.md, vertical = 10.dp)
                        .onGloballyPositioned { c ->
                            val b = c.boundsInWindow()
                            cardVisible = b.bottom > 0f && b.top < view.height.toFloat()
                        },
                        verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(Modifier.heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                            AccountAvatar(a.label, status?.get(3), a.id,
                                remember(a.id, tick) { Avatars.load(this@MainActivity, a.id) },
                                remember(a.id, tick) { Avatars.loadAnimated(this@MainActivity, a.id) },
                                remember(a.id, tick) { Avatars.videoFile(this@MainActivity, a.id) },
                                animate = cardVisible, size = 44.dp)
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                // Status teks saja: Online/Offline/Captcha
                                // + jam, warna di teks status, tanpa dot.
                                Text(buildAnnotatedString {
                                    append(listOfNotNull(a.label,
                                        if (a.pinned) "📌" else null,
                                        // "dipakai" bikin jam kepotong ellipsis
                                        // (screenshot muse0): penanda cukup
                                        // border aksen + semantics di bawah.
                                        if (a.id == activeId) "▶" else null
                                    ).joinToString(" ") + " · ")
                                    withStyle(SpanStyle(color = statusColor(status?.get(3)))) {
                                        append(statusLabel(status?.get(3)) +
                                            (status?.get(0)?.takeLast(5)?.let { " · $it" } ?: ""))
                                    }
                                    if (avatarStateText != null) append(" · $avatarStateText")
                                },
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold, maxLines = 1,
                                    overflow = TextOverflow.Ellipsis)
                                Text(cardExitQuotaLine(exit?.get(3), status?.get(3),
                                        quotaLine, noProxy = a.type == "none") +
                                    (unlockLast?.let { unlockCardLabel(it[3]) }
                                        ?.let { " · $it" } ?: ""),
                                    style = MaterialTheme.typography.bodySmall, maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    // Offline: baris exit stale abu, bukan merah aktif.
                                    color = when {
                                        status?.get(3) == "Mati" ->
                                            MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f)
                                        cardError || due -> MaterialTheme.colorScheme.error
                                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                                    })
                            }
                            Button({ if (guard("open-" + a.id)) { view.tick(); Recent.mark(this@MainActivity, a.id)
                                Slots.open(this@MainActivity, a) } },
                                Modifier.widthIn(min = 64.dp).heightIn(min = 48.dp)
                                    .semantics { contentDescription = "Buka akun ${a.label}" },
                                shape = RoundedCornerShape(ButtonRadius),
                                contentPadding = PaddingValues(horizontal = 10.dp)) {
                                Text("Buka", maxLines = 1, softWrap = false) }
                            Box {
                                OutlinedButton({ menuOpen = true },
                                    Modifier.size(48.dp)
                                        .semantics { contentDescription = "Aksi lain akun ${a.label}" },
                                    shape = RoundedCornerShape(ButtonRadius),
                                    contentPadding = PaddingValues(0.dp)) { Text("⋮") }
                                DropdownMenu(menuOpen, { menuOpen = false }) {
                                    if (cekRunning) DropdownMenuItem(
                                        text = { Text("Batal video") },
                                        onClick = { menuOpen = false
                                            UnlockQueue.pop(this@MainActivity, a.id)
                                            UnlockStateStore.clear(this@MainActivity, a.id)
                                            Events.add(this@MainActivity, a.id, "unlock", "dibatalkan")
                                            bulkRunning = false; tick++
                                            message = "Cek video ${a.label} dibatalkan, hasil tercatat" })
                                    else DropdownMenuItem(
                                        text = { Text("Cek video") },
                                        onClick = { menuOpen = false
                                            if (guard("cek-" + a.id)) unlockConfirm = a })
                                    DropdownMenuItem(
                                        text = { Text(when {
                                            a.id in pathBusy -> "Tes proxy…"
                                            cardError -> "Ulangi proxy"
                                            else -> "Tes proxy" }) },
                                        enabled = a.id !in pathBusy,
                                        onClick = { menuOpen = false; testPath(a) })
                                    DropdownMenuItem(
                                        text = { Text("Usage") },
                                        onClick = { menuOpen = false
                                            if (guard("usage-" + a.id)) { view.tick()
                                                Recent.mark(this@MainActivity, a.id)
                                                Slots.open(this@MainActivity, a, usage = true) } })
                                    DropdownMenuItem(
                                        text = { Text("Refresh avatar") },
                                        onClick = { menuOpen = false
                                            if (guard("avatar-" + a.id)) { view.tick()
                                                Recent.mark(this@MainActivity, a.id)
                                                Slots.open(this@MainActivity, a,
                                                    refreshAvatar = true) } })
                                    DropdownMenuItem(
                                        text = { Text("Atur ⚙") },
                                        onClick = { menuOpen = false
                                            if (guard("atur-" + a.id)) editing = a })
                                }
                            }
                        }
                        QuotaBar(quotaInfo?.let { it.percentUsed / 100f }
                            ?: manualPct?.let { it / 100f },
                            (quotaInfo?.percentUsed ?: manualPct ?: 0) >= 90,
                            height = 6.dp)
                    }
                } }
            }
        }

        autoConfirm?.let { target ->
            val label = if (target == "global") "global (semua akun yang akunnya ON)"
                else list.firstOrNull { it.id == target }?.label ?: target
            AlertDialog(onDismissRequest = { autoConfirm = null },
                title = { Text("Nyalakan auto-approve?") },
                text = { Text("Auto-approve $label akan mengklik kartu approval secara otomatis, " +
                    "termasuk persetujuan email dan MCP, tanpa kamu lihat dulu. " +
                    "Hanya nyalakan kalau kamu paham risikonya.") },
                confirmButton = { TextButton({
                    if (target == "global") setFlag("auto_on", true) else setFlag("auto_$target", true)
                    autoBannerDismissed = ""
                    UiPrefs.saveAutoBannerDismissed(this@MainActivity, "")
                    autoConfirm = null; tick++
                }) { Text("Nyalakan") } },
                dismissButton = { TextButton({ autoConfirm = null }) { Text("Batal") } })
        }
        pendingImport?.let { parsed ->
            val overwrite = parsed.accounts.filter { n -> list.any { it.id == n.id } }
            val fresh = parsed.accounts.size - overwrite.size
            AlertDialog(onDismissRequest = { pendingImport = null },
                title = { Text("Impor ${parsed.accounts.size} akun?") },
                text = { Text("$fresh akun baru. ${overwrite.size} akun sama akan ditimpa" +
                    (if (overwrite.isNotEmpty()) ": " + overwrite.joinToString(", ") { it.label } else "") +
                    ". Kuota, hasil cek, dan avatar ikut. Cookie/sesi login tidak ditimpa.") },
                confirmButton = { TextButton({
                    pendingImport = null
                    update((parsed.accounts + list).distinctBy { it.id })
                    val extra = Transfer.applyExtras(this@MainActivity, parsed)
                    tick++
                    message = "Impor: ${parsed.accounts.size} akun$extra. Sesi login tidak disentuh."
                }) { Text("Impor") } },
                dismissButton = { TextButton({ pendingImport = null; message = "Impor dibatalkan, tidak ada yang ditimpa" }) { Text("Batal") } })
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
                text = { Text(if (targets.isEmpty()) "Tidak ada akun berstatus Online. Buka akunnya dulu sampai status Online."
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
                    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(Space.sm)) {
                        OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), label = { Text("Label") })
                        Text("Proxy saat ini: " + proxySummary(a))
                        OutlinedTextField(newProxy, { newProxy = it; proxyError = false }, isError = proxyError, singleLine = false, maxLines = 3,
                            visualTransformation = MaskProxyPassword,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, autoCorrectEnabled = false, imeAction = ImeAction.Done),
                            label = { Text("Proxy baru") },
                            supportingText = { Text(if (proxyError) "Format salah" else if (newProxy.isBlank()) "Kosong = tetap, - = tanpa proxy" else proxyHint(newProxy)) })
                        TextButton({ pasteProxy { newProxy = it; proxyError = false } }, Modifier.heightIn(min = 48.dp)) { Text("Tempel proxy dari clipboard") }
                        val spare = parseProxy(a.backup)?.takeIf { it.type != "none" }
                        Text("Cadangan saat ini: " + (spare?.let { "${it.type}://${it.host}:${it.port}" } ?: "tidak ada"))
                        OutlinedTextField(newBackup, { newBackup = it; backupError = false }, isError = backupError, singleLine = false, maxLines = 3,
                            visualTransformation = MaskProxyPassword,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, autoCorrectEnabled = false, imeAction = ImeAction.Done), label = { Text("Proxy cadangan baru") },
                            supportingText = { Text(if (backupError) "Format salah atau belum ada proxy utama" else if (newBackup.isBlank()) "Kosong = tetap, - = hapus" else proxyHint(newBackup)) })
                        TextButton({ pasteProxy { newBackup = it; backupError = false } }, Modifier.heightIn(min = 48.dp)) { Text("Tempel cadangan dari clipboard") }
                        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Text("Blokir kalau proxy gagal", Modifier.weight(1f))
                            Switch(strict, { strict = it })
                        }
                        Text("Proxy gagal = halaman diblokir, app tidak memakai IP asli. " +
                            "Proxy cadangan tidak dipakai dan akun tanpa proxy ditolak.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text("Grup", style = MaterialTheme.typography.labelLarge)
                        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                            listOf("Utama", "Farm", "Bebas").forEach { g ->
                                Chip(g, group == g) { group = g }
                            }
                        }
                        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Text("Pin di atas", Modifier.weight(1f))
                            Switch(pinned, { pinned = it })
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                            OutlinedButton({ update(move(list, a, -1)) },
                                Modifier.weight(1f).heightIn(min = 48.dp)) { Text("Naik") }
                            OutlinedButton({ update(move(list, a, 1)) },
                                Modifier.weight(1f).heightIn(min = 48.dp)) { Text("Turun") }
                        }
                        TextButton({ editing = null; logFor = a.id }, Modifier.heightIn(min = 48.dp)) { Text("Lihat log") }
                        TextButton({ cookieFor = a.id; editing = null; cookies.launch(arrayOf("*/*")) }, Modifier.heightIn(min = 48.dp)) { Text("Impor cookie") }
                        Text(remember(a.id, tick) { QuotaCache.load(this@MainActivity, a.id) }
                            ?.label() ?: ("Kuota belum terbaca — " +
                                quotaReasonLabel(QuotaCache.reason(this@MainActivity, a.id)) +
                                ". Ketuk Buka Usage."),
                            style = MaterialTheme.typography.bodySmall)
                        TextButton({ editing = null; Recent.mark(this@MainActivity, a.id)
                            Slots.open(this@MainActivity, a, usage = true) }) { Text("Buka Usage") }
                        OutlinedTextField(quota, { quota = it }, label = { Text("Kuota % terpakai (manual, fallback)") })
                        OutlinedTextField(reset, { reset = it }, label = { Text("Reset (YYYY-MM-DD)") })
                        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Text("Auto-approve akun ini", Modifier.weight(1f))
                            Switch(auto, { if (it) autoConfirm = a.id else setFlag("auto_${a.id}", false) })
                        }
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

package id.apu.musecontrol

import android.app.ActivityManager
import android.hardware.biometrics.BiometricPrompt
import android.net.Uri
import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Settings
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
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.focusable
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
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.positionInParent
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
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level); Slots.trim(this, level)
    }

    private var cookieFor = ""
    private var logFor by mutableStateOf<String?>(null)
    // Batal pindah dari slot: buka lagi akun sebelumnya utuh sekali.
    private var reopenAccountId by mutableStateOf<String?>(null)
    private var reopenGeneration by mutableStateOf<Int?>(null)
    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent); setIntent(intent)
        intent.getStringExtra("reopenAccountId")
            ?.takeIf { it.isNotBlank() }?.let { reopenAccountId = it }
        reopenGeneration =
            if (intent.hasExtra("reopenGeneration"))
                intent.getIntExtra("reopenGeneration", -1) else null
        tick++
    }

    private fun move(list: List<Account>, a: Account, step: Int): List<Account> {
        val i = list.indexOfFirst { it.id == a.id }
        var j = i + step
        while (j in list.indices && (list[j].pinned != a.pinned || list[j].group != a.group)) j += step
        if (i < 0 || j !in list.indices) return list
        return list.toMutableList().also { java.util.Collections.swap(it, i, j) }
    }

    /** DeepSeek: bersihkan kartu slot lama, proses tetap hidup. */
    private fun cleanUpSlotTasks(mainTaskId: Int) {
        runCatching {
            val am = getSystemService(ACTIVITY_SERVICE) as ActivityManager
            am.appTasks.forEach { appTask ->
                if (appTask.taskInfo.taskId != mainTaskId)
                    appTask.setExcludeFromRecents(true)
            }
        }
    }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        cleanUpSlotTasks(taskId)
        locked = flag("lock").exists()
        intent?.getStringExtra("reopenAccountId")
            ?.takeIf { it.isNotBlank() }?.let { reopenAccountId = it }
        reopenGeneration =
            if (intent?.hasExtra("reopenGeneration") == true)
                intent.getIntExtra("reopenGeneration", -1) else null
        val store = Store(this)
        setContent {
            MaterialTheme(colorScheme = appColorScheme(), shapes = AppShapes, typography = AppTypography) {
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
        LaunchedEffect(list.size) { Slots.noteAccountCount(this@MainActivity, list.size) }
        LaunchedEffect(reopenAccountId, list) {
            val id = reopenAccountId ?: return@LaunchedEffect
            val gen = reopenGeneration
            reopenAccountId = null; reopenGeneration = null
            // Notif basi sesudah logout/ganti jalur: generasi
            // tidak cocok = jatuh ke daftar, tidak buka akun.
            if (gen != null &&
                gen != Slots.accountGeneration(this@MainActivity, id))
                return@LaunchedEffect
            list.firstOrNull { it.id == id }?.let { prev ->
                Recent.mark(this@MainActivity, prev.id)
                Slots.open(this@MainActivity, prev) }
        }
        var label by remember { mutableStateOf("") }
        var proxy by remember { mutableStateOf("") }
        var addError by remember { mutableStateOf("") }
        var confirmDiscardAdd by remember { mutableStateOf(false) }
        val addBtnFocus = remember { FocusRequester() }
        val chipFocus = remember { FocusRequester() }
        var phrase by remember { mutableStateOf("") }
        var message by remember { mutableStateOf("") }
        var lastMessage by remember { mutableStateOf("") }
        fun notice(text: String) { message = text; lastMessage = text }
        fun notice(a: Account, text: String) {
            // Banner foreground selalu berlabel akun asal; notif
            // latar akun Ditangguhkan tetap mati (backgroundNoticeLabel).
            notice("[${a.label}] $text")
        }
        var editing by remember { mutableStateOf<Account?>(null) }
        val cardFocus = remember { mutableMapOf<String, FocusRequester>() }
        var lastDialogAccount by remember { mutableStateOf<String?>(null) }
        LaunchedEffect(editing) {
            if (editing == null) lastDialogAccount?.let { id ->
                runCatching { cardFocus[id]?.requestFocus() } }
        }
        val events = remember(tick) { Events.read(this) }
        val sharedExitOn = remember(tick) {
            SharedExit.load(this@MainActivity).first }

        val savedUi = remember { UiPrefs.load(this@MainActivity) }
        var query by rememberSaveable { mutableStateOf(savedUi.query) }
        // Cari ciut default (anti-scroll HP): buka via chip 🔍,
        // query tersimpan tetap tampil sebagai field.
        var searchOpen by rememberSaveable { mutableStateOf(savedUi.query.isNotEmpty()) }
        var showSwitcher by remember { mutableStateOf(false) }
        var padat by rememberSaveable { mutableStateOf(UiPrefs.loadPadat(this@MainActivity)) }
        var filter by rememberSaveable { mutableStateOf(savedUi.filter) }
        val cookies = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null && cookieFor.isNotEmpty()) message = runCatching {
                val text = contentResolver.openInputStream(uri)!!.use { String(it.readNBytesCompat(1_000_000)) }
                val parsed = parseCookies(text, System.currentTimeMillis() / 1000)
                require(parsed.first.isNotEmpty())
                val arr = JSONArray(parsed.first.map { JSONArray(listOf(it.first, it.second)) })
                flag("cookies_$cookieFor").writeText(store.sealText(arr.toString()))
                // Impor cookie = identitas bisa berganti: avatar/kuota/
                // state lama wajib invalidasi, jangan ketukar orang.
                if (identityChangeInvalidates("impor-cookie")) {
                    Avatars.delete(this@MainActivity, cookieFor)
                    QuotaCache.delete(this@MainActivity, cookieFor)
                    flag("webstate_$cookieFor").delete()
                    flag("webpos_$cookieFor").delete()
                }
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
        fun update(new: List<Account>) { list = new; store.save(new); Slots.noteAccountCount(this@MainActivity, new.size) }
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
            text.isBlank() -> "Tempel alamat utuh; /us = exit US (default), /ws = exit JP"
            text.trim() == "-" -> "Jalur khusus dihapus"
            else -> parseProxy(text)?.let { plainUiText(proxySummary(it)) + " — periksa panjang kunci utuh sebelum simpan" } ?: "Format jalur khusus salah"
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
        // Loop14 hasil PathTest baris sendiri 48dp (bukan
        // banner pesan 1 baris kepotong, bukan slot kartu).
        var pathResult by remember { mutableStateOf("") }
        var pathOpenerId by remember { mutableStateOf<String?>(null) }
        val pathResultFocus = remember { FocusRequester() }
        LaunchedEffect(pathResult) {
            if (pathResult.isNotEmpty())
                runCatching { pathResultFocus.requestFocus() } }
        // Penanda generasi: respons lama tidak menimpa data baru.
        val pathGen = remember { mutableMapOf<String, Long>() }
        fun testPath(a: Account) {
            if (a.id in pathBusy || !guard("path-" + a.id)) return
            val gen = (pathGen[a.id] ?: 0L) + 1
            pathGen[a.id] = gen
            pathBusy = pathBusy + a.id
            pathOpenerId = a.id
            notice(a, if (a.type == "none")
                "Tes jalur langsung tidak dijalankan"
                else "Tes jalur jalan… Tes ini memeriksa jalur keluar akun ini saja, bukan akun lain.")
            Thread {
                val result = runCatching { PathTest.run(this@MainActivity, a) }
                    .getOrDefault("Tes jalur ${a.label}: gagal")
                runOnUiThread {
                    pathBusy = pathBusy - a.id
                    if (responseGenerationAccepted(pathGen[a.id] ?: 0L, gen)) {
                        pathResult = result; tick++ } }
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
                notice("Antrean cek video lama dibersihkan, hasil belum diketahui di kartu")
            }
        }
        // Bulk serial: slot selesai -> balik Main -> buka antrian berikutnya (maks 3).
        LaunchedEffect(tick, bulkRunning) {
            if (!bulkRunning) return@LaunchedEffect
            val nextId = UnlockQueue.peek(this@MainActivity)
            val next = list.firstOrNull { it.id == nextId }
            if (next == null) { bulkRunning = false; UnlockQueue.clear(this@MainActivity); message = "Cek video banyak akun selesai, hasil di tiap kartu" }
            else { Recent.mark(this@MainActivity, next.id); Slots.open(this@MainActivity, next, unlock = true, userTap = false) }
        }
        val mainScroll = rememberLazyListState()
        // Jangkar akun teratas terlihat (bukan piksel) buat balik
        // dari navigasi; ganti filter sengaja = mulai atas, posisi
        // lama tidak dipulihkan.
        var topAnchorId by rememberSaveable { mutableStateOf<String?>(null) }
        var prevShownIds by remember { mutableStateOf(listOf<String>()) }
        // TalkBack filter beruntun: umumkan hasil terakhir saja
        // sesudah tenang, bukan tiap chip.
        var filterAnnounced by remember { mutableIntStateOf(-1) }
        var filterChangedAt by remember { mutableLongStateOf(0L) }
        var focusedAccountId by remember { mutableStateOf<String?>(null) }
        // Loop9 banner masalah view fokusabel sendiri.
        val bannerFocus = remember { FocusRequester() }
        var lastProblemIndex by remember { mutableIntStateOf(-1) }
        var highlightAccountId by remember { mutableStateOf<String?>(null) }
        val cardOffsets = remember { mutableMapOf<String, Int>() }
        var pendingScrollId by remember { mutableStateOf<String?>(null) }
        // Loop7: sorot tahan min 1,5dtk lalu sampai fokus pindah
        // (bukan timer pendek); daftar berubah berhenti seketika
        // di efek shownProblemKey di bawah.
        LaunchedEffect(highlightAccountId, focusedAccountId) {
            val hl = highlightAccountId
            if (hl != null && focusedAccountId != null &&
                    focusedAccountId != hl) {
                kotlinx.coroutines.delay(1500)
                if (highlightHoldShouldClear(highlightAccountId,
                        focusedAccountId, listOf(hl), listOf(hl),
                        1_500))
                    highlightAccountId = null } }
        // Loop6: banner scroll nyata ke kartu jauh; reduce-motion/
        // jauh = lompat, dekat = geser halus, terlihat = diam.
        LaunchedEffect(pendingScrollId) {
            val target = pendingScrollId ?: return@LaunchedEffect
            val idx = list.indexOfFirst { it.id == target }
            if (idx >= 0) {
                runCatching { mainScroll.animateScrollToItem(idx) }
                runCatching { cardFocus[target]?.requestFocus() }
            }
            pendingScrollId = null
        }
        var prevFilterKey by remember { mutableStateOf("") }
        val filterKey = "$filter|$statusFilter|$byRecent"
        LaunchedEffect(filterKey) {
            if (prevFilterKey.isNotEmpty() && prevFilterKey != filterKey) {
                scrollRestoreAnchor(true, topAnchorId, emptyList())
                runCatching { mainScroll.scrollToItem(0) }
            }
            prevFilterKey = filterKey
        }
        var showSettings by rememberSaveable { mutableStateOf(false) }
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
        var showHeaderDetail by rememberSaveable { mutableStateOf(false) }
        var release by remember { mutableStateOf<ReleaseInfo?>(null) }
        var updateMsg by remember { mutableStateOf("") }
        var updateBusy by remember { mutableStateOf(false) }
        var updateProgress by remember { mutableFloatStateOf(-1f) }
        // Loop13 batal updater atomik + fokus hasil gagal/batal.
        val updateCancel = remember {
            java.util.concurrent.atomic.AtomicBoolean(false) }
        // Loop14 aksi disconnect socket aktif + pembuka mana
        // yang memicu (banner/Pengaturan) buat fokus balik.
        val updateDisconnect = remember {
            java.util.concurrent.atomic.AtomicReference<(() -> Unit)?>(null) }
        var updateCancelRequested by remember { mutableStateOf(false) }
        var updateCancelAnnouncedKey by remember {
            mutableStateOf("") }
        var updateOpener by remember { mutableStateOf("banner") }
        val updateMsgFocus = remember { FocusRequester() }
        val updateBannerFocus = remember { FocusRequester() }
        val updateSettingsFocus = remember { FocusRequester() }
        fun requestUpdateCancel() {
            // Loop20 satu kunci umumkan batal per versi:
            // banner+Pengaturan permukaan kedua diam.
            val key = updaterCancelAnnounceKey(
                release?.version ?: "tanpa-versi")
            if (updateCancelRequested ||
                key == updateCancelAnnouncedKey) return
            updateCancelAnnouncedKey = key
            updateCancelRequested = true
            updateCancel.set(true)
            updateMsg = updaterCancelRequestedLabel()
            // Disconnect di thread IO, bukan UI; satu kunci
            // unduhan, permukaan kedua tidak umumkan lagi.
            val act = updateDisconnect.get()
            if (act != null) Thread { act() }.start()
        }
        LaunchedEffect(updateMsg) {
            when {
                updateMsg == updaterCancelledLabel() -> {
                    // Loop16 fokus berantai satu lompatan:
                    // pembuka -> banner -> judul pesan, berhenti
                    // di yang mendarat, tidak muter balik.
                    val openerFocus = if (focusChainTargetValidated(
                            true,
                            updateMsg == updaterCancelledLabel(),
                            true) == "pembuka" &&
                        updaterTerminalFocus(true, updateOpener) ==
                            "pengaturan")
                        updateSettingsFocus else updateBannerFocus
                    val landed = runCatching {
                        openerFocus.requestFocus(); true }
                        .getOrDefault(false) ||
                        runCatching {
                            updateBannerFocus.requestFocus(); true }
                            .getOrDefault(false) ||
                        runCatching {
                            updateMsgFocus.requestFocus(); true }
                            .getOrDefault(false)
                    // Umumkan sesudah mendarat: liveRegion
                    // updateMsg polite sekali, landed dicatat
                    // helper anti umumkan sebelum fokus.
                    announceAfterFocusLanded(landed, false, false) }
                updateMsg.contains("Update berhenti") ||
                updateMsg.contains("Tidak ada jalur lain") ->
                    runCatching { updateMsgFocus.requestFocus() }
            } }
        val currentVer = remember { Updater.currentVersion(this@MainActivity) }
        fun checkUpdate(manual: Boolean) {
            if (updateBusy) return
            updateBusy = true
            if (manual) updateMsg = "Mengecek update… (" +
                updaterRouteLabel() + ")"
            Thread {
                val r = runCatching { Updater.fetchLatest() }.getOrNull()
                runOnUiThread {
                    updateBusy = false
                    when {
                        r == null -> if (manual) updateMsg = updaterFailLabel()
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
        fun downloadUpdate(opener: String = "banner") {
            updateOpener = opener
            val r = release ?: return
            if (!Updater.canInstall(this@MainActivity)) {
                updateMsg = "Izinkan install dari Muse Control dulu, lalu ketuk lagi"
                Updater.requestInstallPermission(this@MainActivity)
                return
            }
            updateCancel.set(false); updateCancelRequested = false
            updateCancelAnnouncedKey = ""
            updateDisconnect.set(null)
            updateBusy = true; updateProgress = 0f; updateMsg = "Mengunduh ${r.version}…"
            var announcedMilestone = -1
            Thread {
                val result = runCatching {
                    Updater.download(this@MainActivity, r, { p ->
                        runOnUiThread {
                            updateProgress = p
                            // Loop12: umumkan tonggak 0/50/100 saja.
                            val m = updaterProgressMilestone(
                                (p * 100).toInt(), announcedMilestone)
                            if (m >= 0) { announcedMilestone = m
                                updateMsg = "Mengunduh pembaruan, $m%" }
                        }
                    }, cancelled = { updateCancel.get() },
                    registerCancel = { act ->
                        updateDisconnect.set(act)
                        if (updateCancel.get()) act() })
                }
                runOnUiThread {
                    updateBusy = false; updateProgress = -1f
                    updateDisconnect.set(null)
                    val apk = result.getOrNull()
                    if (apk == null) updateMsg =
                        if (updateCancel.get() ||
                            result.exceptionOrNull()?.message ==
                                "dibatalkan-user")
                            updaterCancelledLabel()
                        else "Update berhenti: " +
                            (result.exceptionOrNull()?.message
                                ?: "unduhan gagal") +
                            ". Tidak ada jalur lain yang dipakai."
                    // Batal sesudah rename sebelum installer:
                    // state terminal batal menang, APK dibuang.
                    else if (updateCancel.get()) {
                        apk.delete(); updateMsg = updaterCancelledLabel() }
                    else { updateMsg = "Membuka installer…"; Updater.install(this@MainActivity, apk) }
                }
            }.start()
        }
        // Loop11: TIDAK ada cek update otomatis background
        // (updaterRoute auto=tahan-manual); direct hanya
        // ketukan manual user, tanpa data akun.
        // Anti-scroll swarm: chrome idle 118dp (padding 8 + header 56 +
        // gap 6 + filter satu baris 48), banner masalah +46 = 164dp.
        // Kartu 88dp gap 8 -> layar 740dp = 6 akun utuh tanpa scroll.
        // Hitungan di AntiScrollLayout + unit test.
        val activeId = list.maxByOrNull { Recent.at(this@MainActivity, it.id) }
            ?.takeIf { Recent.at(this@MainActivity, it.id) > 0 }?.id
        val shown = list.filter { (filter == "Semua" || it.group == filter) &&
                accountMatchesQuery(it.label, it.group, query) &&
                (statusFilter == null || statuses[it.id] == statusFilter ||
                    (statusFilter == "Belum dicek" &&
                        statuses[it.id] !in listOf("Hidup", "Mati", "Captcha"))) }
            .sortedByDescending { if (byRecent) Recent.at(this@MainActivity, it.id) else 0L }
            .sortedByDescending { it.pinned }
        // Loop6: daftar/status berubah = sorot berhenti, jangan
        // mengejar kartu yang pulih/terfilter/urutan bergeser.
        val shownProblemKey = shown.joinToString(",") {
            it.id + ":" + (statuses[it.id] ?: "") }
        LaunchedEffect(shownProblemKey) {
            val problems = shown.filter {
                statuses[it.id] == "Mati" ||
                    statuses[it.id] == "Captcha" }.map { it.id }
            if (highlightShouldClear(highlightAccountId,
                    shown.map { it.id }, problems)) {
                // Loop8: fokus balik nyata hanya bila fokus
                // sebelumnya di kartu sorot yang hilang; fokus
                // di tempat lain tidak dicuri, label saja.
                val stealFocus = bannerFocusShouldSteal(
                    focusedAccountId != null &&
                        (focusedAccountId == highlightAccountId ||
                            focusedAccountId !in shown.map { it.id }),
                    problems.isNotEmpty())
                highlightAccountId = null; pendingScrollId = null
                // Loop7: umumkan sekali keadaan akhir daftar.
                message = bannerListChangedLabel(problems.size)
                if (stealFocus && problems.isNotEmpty()) {
                    // Fokus mendarat di banner sendiri, bukan
                    // kartu; ketuk banner baru ke kartu.
                    focusedAccountId = null
                    runCatching { bannerFocus.requestFocus() } } }
        }
        // Fokus kartu hilang karena terfilter: pindah ke kartu
        // pertama. Jumlah hasil diumumkan di baris filter (liveRegion,
        // cuma berubah saat user ganti filter/cari, polling diam).
        LaunchedEffect(shown.map { it.id }, message.isNotEmpty()) {
            // Jangkar terhapus/terfilter/banner tengah: cadangan akun
            // terdekat, posisi tidak lompat ke atas diam-diam.
            val ids = shown.map { it.id }
            if (topAnchorId != null && topAnchorId !in ids)
                topAnchorId = bannerScrollAnchor(topAnchorId, prevShownIds, ids)
            if (ids.isNotEmpty()) prevShownIds = ids
        }
        LaunchedEffect(filterKey, query, shown.size) {
            filterChangedAt = SystemClock.elapsedRealtime()
            kotlinx.coroutines.delay(announceDelayMs(false))
            if (filterAnnounceDue(filterChangedAt,
                    SystemClock.elapsedRealtime()))
                filterAnnounced = shown.size
        }
        LaunchedEffect(filterKey, query, shown.map { it.id }) {
            val target = focusAfterFilter(focusedAccountId, shown.map { it.id })
            if (focusedAccountId != null && target != focusedAccountId &&
                target != null) {
                focusedAccountId = target
                runCatching { cardFocus[target]?.requestFocus() }
            }
        }
        val aliveNow = remember(tick, list) { Slots.aliveIds() }
        LiquidBackground(animate = true) {
        Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().systemBarsPadding().padding(horizontal = 16.dp).padding(vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val health = if (list.isEmpty()) null else remember(tick, list) { healthSummary(
                list.map { it.label },
                list.map { statuses[it.id] },
                list.map { QuotaCache.load(this@MainActivity, it.id)?.percentLeft },
                events.filter { it[2] == "unlock" }.map { it[0] to it[3] }) }
            GlassTopBar(Modifier.heightIn(min = 56.dp).fadeSlide()) {
                Column(Modifier.weight(1f)) {
                    Text("Muse Control", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("${list.size} akun \u00b7 ${readyHeaderLabel(readyCountIntersect(aliveNow, list.map { it.id }), list.size)}",
                        style = MaterialTheme.typography.bodySmall, maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                LiquidButton({ searchOpen = !searchOpen }, accent = false,
                    modifier = Modifier.size(48.dp),
                    contentDescriptionText = "Cari akun",
                    contentPadding = PaddingValues(0.dp)) {
                    Text("\uD83D\uDD0D", maxLines = 1, softWrap = false) }
                var headerMenu by remember { mutableStateOf(false) }
                Box {
                    LiquidButton({ headerMenu = true }, accent = false,
                        modifier = Modifier.size(48.dp),
                        contentDescriptionText = "Menu",
                        contentPadding = PaddingValues(0.dp)) { Text("\u22EE") }
                    DropdownMenu(headerMenu, { headerMenu = false }) {
                        DropdownMenuItem(text = { Text("Pengaturan") },
                            onClick = { headerMenu = false; showSettings = true })
                        DropdownMenuItem(text = { Text("Log") },
                            onClick = { headerMenu = false; logFor = "" })
                        DropdownMenuItem(
                            text = { Text(if (!padat) "\u2713 Nyaman" else "Nyaman") },
                            onClick = { headerMenu = false; padat = false
                                UiPrefs.savePadat(this@MainActivity, false) })
                        DropdownMenuItem(
                            text = { Text(if (padat) "\u2713 Padat" else "Padat") },
                            onClick = { headerMenu = false; padat = true
                                UiPrefs.savePadat(this@MainActivity, true) })
                    }
                }
            }
            val lowestQuota = remember(tick, list) {
                list.mapNotNull { a ->
                    QuotaCache.load(this@MainActivity, a.id)
                        ?.let { a to it } }
                    .minByOrNull { it.second.percentLeft } }
            @OptIn(ExperimentalLayoutApi::class)
            FlowRow(Modifier.fillMaxWidth()
                .heightIn(min = 48.dp).focusRequester(chipFocus)
                .focusable(),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                // Label chip pendek anti-overflow; teks penuh di Ringkasan.
                McChip(text = if (list.isEmpty()) "Belum ada akun" else
                    "Siap ${readyCountIntersect(aliveNow, list.map { it.id })}/${list.size}",
                    selected = false, onClick = { showHeaderDetail = true })
                McChip(text = lowestQuota?.let {
                        "Sisa terendah ${it.second.percentLeft}%" }
                        ?: "Sisa belum terbaca",
                    selected = false, onClick = { showHeaderDetail = true })
            }
            // Satu baris sebab gagal langsung di home.
            val exitStates = events.filter { it[2] == "exit" }
                .associate { it[1] to it[3] }
            plainUiText(homeFailLine(list.map { it.label },
                list.map { statuses[it.id] },
                list.map { exitStates[it.id] }) ?: "").takeIf { it.isNotEmpty() }?.let { line ->
                Text(line, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    maxLines = 2, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.semantics {
                        liveRegion = LiveRegionMode.Polite
                        contentDescription = line })
            }
            if (showHeaderDetail) AlertDialog(
                onDismissRequest = { showHeaderDetail = false
                    runCatching { chipFocus.requestFocus() } },
                title = { Text("Ringkasan",
                    Modifier.semantics { heading() }) },
                text = { Column(Modifier.verticalScroll(
                        rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("${list.count { statuses[it.id] == "Hidup" }} " +
                        "dari ${list.size} akun tersambung.")
                    Text(plainUiText(cacheSummaryLabel(readyCountIntersect(aliveNow, list.map { it.id }),
                        list.size, list.count { it.pinned },
                        Slots.maxAlive(this@MainActivity, list.size)) +
                        " siap dibuka tanpa muat ulang."))
                    Text(plainUiText(quotaChipLabel(lowestQuota?.first?.label,
                        lowestQuota?.second?.percentLeft,
                        lowestQuota?.second?.checkedAt
                            ?.takeIf { it > 0 }?.let {
                                dataAgeLabel(
                                    System.currentTimeMillis() - it) })))
                    if (lastMessage.isNotEmpty())
                        Text(plainUiText(persistentStatusOneLine(lastMessage)))
                    if (list.isNotEmpty()) OutlinedButton(
                        { showHeaderDetail = false; bulkConfirm = true },
                        Modifier.fillMaxWidth().heightIn(min = 48.dp),
                        enabled = !bulkRunning) {
                        Text(if (bulkRunning) "Cek video banyak akun jalan…"
                            else "Cek video banyak akun (maks 3 tersambung)") }
                    if (bulkRunning) TextButton({
                        bulkRunning = false
                        UnlockQueue.clear(this@MainActivity)
                        message = "Antrean cek video dibatalkan" }) {
                        Text("Batal antrean") }
                } },
                confirmButton = { TextButton({
                        showHeaderDetail = false
                        runCatching { chipFocus.requestFocus() } },
                    Modifier.heightIn(min = 48.dp)) { Text("Tutup") } })
            // Banner pesan (termasuk Tes proxy): bisa ditutup, hilang sendiri
            // sesudah 6 detik, dan dibersihkan saat app pause.
            // Teks status menetap sampai ditutup sendiri (getar/toast
            // bukan satu-satunya tanda); salinan terakhir bisa dibaca
            // ulang di dialog Ringkasan sesudah banner ditutup.
            DisposableEffect(Unit) {
                val obs = androidx.lifecycle.LifecycleEventObserver { _, e ->
                    if (e == androidx.lifecycle.Lifecycle.Event.ON_PAUSE) message = ""
                }
                lifecycle.addObserver(obs)
                onDispose { lifecycle.removeObserver(obs) }
            }
            AnimatedVisibility(message.isNotEmpty()) {
                Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(CardRadius),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
                    Row(Modifier.heightIn(min = 48.dp).padding(start = 12.dp, end = 4.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Text(plainUiText(message), Modifier.weight(1f)
                            .semantics { liveRegion =
                                // Assertive cuma kritis/penghalang;
                                // rutin+timeout polite.
                                if (announceModeLabel(message) == "assertive")
                                    LiveRegionMode.Assertive
                                else LiveRegionMode.Polite },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            color = MaterialTheme.colorScheme.onSecondaryContainer, style = MaterialTheme.typography.bodySmall)
                        TextButton({ message = "" }, Modifier.widthIn(min = 48.dp).heightIn(min = 48.dp)
                            .semantics { contentDescription = "Tutup pesan" }) { Text("✕") }
                    }
                }
            }
            // Loop14 baris hasil PathTest 48dp permukaan tes:
            // satu simpul polite sekali, tanpa IP/rute/exit,
            // tidak mengubah slot status/exit kartu.
            AnimatedVisibility(pathResult.isNotEmpty()) {
                Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(CardRadius),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
                    Row(Modifier.heightIn(min = pathTestResultRowDp().dp)
                        .padding(start = 12.dp, end = 4.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Text(plainUiText(pathResult) + "\nTes ini memeriksa jalur keluar akun ini saja, bukan akun lain.", Modifier.weight(1f)
                            .focusRequester(pathResultFocus)
                            .focusable()
                            .semantics { liveRegion = LiveRegionMode.Polite
                                contentDescription = plainUiText(pathResult) +
                                    ". Tes ini memeriksa jalur keluar akun ini saja, bukan akun lain." },
                            maxLines = 3, overflow = TextOverflow.Ellipsis,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            style = MaterialTheme.typography.bodySmall)
                        TextButton({ pathResult = ""
                            // Loop16 tutup PathTest: fokus balik
                            // pembuka, tanpa umumkan ulang.
                            val opener = pathOpenerId
                            // Loop17 pembuka hilang/basi:
                            // fokus judul akun pertama tampil,
                            // tanpa umumkan ulang, tidak muter.
                            val target = if (focusChainTargetValidated(
                                    opener != null,
                                    opener != null &&
                                    opener in shown.map { it.id },
                                    false) == "pembuka") opener
                                else shown.firstOrNull()?.id
                            if (target != null) runCatching {
                                cardFocus[target]?.requestFocus() } },
                            Modifier.widthIn(min = 48.dp).heightIn(min = 48.dp)
                                .semantics { contentDescription = "Tutup hasil tes jalur" }) { Text("✕") }
                    }
                }
            }
            // Warning auto-approve: satu banner global bisa ditutup, bukan tiap kartu.
            val autoEffective = list.filter {
                autoApproveEffective(flag("auto_on").exists(),
                    flag("auto_${it.id}").exists()) }
            val autoEffectiveLabels = autoEffective.map { it.label }
            val autoSignature = autoEffective.joinToString(",") { it.id }
            if (autoEffectiveLabels.isNotEmpty() && autoBannerDismissed != autoSignature) {
                Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(CardRadius),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)) {
                    Row(Modifier.heightIn(min = 48.dp).padding(start = 12.dp, end = 4.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Text("⚠ Auto-approve ON (${autoEffectiveLabels.joinToString(", ")}): " +
                            "kartu approval diklik otomatis, termasuk saat akun di latar. Kartu bayar/hapus/kirim tetap dilewati.",
                            Modifier.weight(1f), color = MaterialTheme.colorScheme.onErrorContainer,
                            style = MaterialTheme.typography.bodySmall, maxLines = 1,
                            overflow = TextOverflow.Ellipsis)
                        TextButton({ autoBannerDismissed = autoSignature
                            UiPrefs.saveAutoBannerDismissed(this@MainActivity, autoSignature) },
                            Modifier.widthIn(min = 48.dp).heightIn(min = 48.dp)
                            .semantics { contentDescription = "Tutup peringatan auto-approve" }) { Text("✕") }
                    }
                }
            }
            // Loop3: satu banner ringkasan akun bermasalah (48dp,
            // simbol+teks, polite sekali per perubahan), detail
            // tetap di kartu; menggantikan baris filter sementara.
            val problemSummary = disconnectSummary(
                list.map { it.label }, list.map { statuses[it.id] })
            if (problemSummary != null) {
                // Loop4: ketuk banner -> fokus kartu bermasalah
                // pertama urutan daftar tampil (stabil, bukan
                // paling baru putus); tidak membuka akun otomatis.
                val problemStatuses = shown.map { statuses[it.id] }
                val problemTotal = problemStatuses.count {
                    it == "Mati" || it == "Captcha" }
                val nextIdx = nextProblemIndex(problemStatuses,
                    lastProblemIndex)
                val nextProblem = shown.getOrNull(nextIdx)
                val problemPos = shown.indices.filter {
                    problemStatuses[it] == "Mati" ||
                        problemStatuses[it] == "Captcha" }
                    .indexOf(nextIdx) + 1
                Card(Modifier.fillMaxWidth()
                    .focusRequester(bannerFocus)
                    .semantics { contentDescription = plainUiText(
                        bannerFocusLabel(problemTotal,
                            problemPos, problemTotal)) }
                    .clickable {
                        if (nextProblem == null) {
                            message = "Semua akun tersambung"
                            lastProblemIndex = -1
                        } else {
                            lastProblemIndex = nextIdx
                            focusedAccountId = nextProblem.id
                            highlightAccountId = nextProblem.id
                            pendingScrollId = nextProblem.id
                            runCatching {
                                cardFocus[nextProblem.id]?.requestFocus() }
                            message = "Akun bermasalah $problemPos " +
                                "dari $problemTotal: " + nextProblem.label
                        }
                    }, shape = RoundedCornerShape(CardRadius),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
                    Row(Modifier.heightIn(min = 48.dp)
                        .padding(horizontal = 12.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Text(plainUiText(problemSummary), Modifier.weight(1f)
                            .semantics { liveRegion = LiveRegionMode.Polite
                                contentDescription = plainUiText(problemSummary) +
                                    " Ketuk untuk ke akun bermasalah berikutnya." },
                            maxLines = 2, overflow = TextOverflow.Ellipsis,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            style = MaterialTheme.typography.bodySmall)
                        Text(problemPositionLabel(problemPos, problemTotal), color = MaterialTheme.colorScheme
                            .onSecondaryContainer,
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Bold)
                    }
                }
            }
            release?.let { r ->
                // Banner update satu baris 48dp, detail di Pengaturan.
                Card(Modifier.fillMaxWidth().fadeSlide(1), shape = RoundedCornerShape(CardRadius),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                    border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f))) {
                    Column(Modifier.padding(horizontal = 12.dp, vertical = 4.dp)) {
                        Row(Modifier.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Update ${r.version}", Modifier.weight(1f),
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Bold, maxLines = 1,
                                overflow = TextOverflow.Ellipsis)
                            Button({ downloadUpdate("banner") }, enabled = !updateBusy,
                                modifier = Modifier.heightIn(min = 48.dp)
                                    .focusRequester(updateBannerFocus),
                                contentPadding = PaddingValues(horizontal = 10.dp)) {
                                Text("Unduh & install", maxLines = 1, softWrap = false) }
                            TextButton({ release = null },
                                Modifier.widthIn(min = 48.dp).heightIn(min = 48.dp)) {
                                Text("Nanti", maxLines = 1, softWrap = false) }
                        }
                        if (updateBusy && updateProgress >= 0f) {
                            LinearProgressIndicator(
                                progress = { updateProgress.coerceIn(0f, 1f) },
                                Modifier.fillMaxWidth())
                            OutlinedButton({ requestUpdateCancel() },
                                Modifier.heightIn(min = 48.dp),
                                enabled = !updateCancelRequested) {
                                Text(if (updateCancelRequested)
                                    updaterCancelRequestedLabel()
                                    else updaterCancelLabel()) } }
                    }
                }
            }

            if (showAdd) {
                fun closeAdd() { showAdd = false; addError = ""
                    confirmDiscardAdd = false
                    runCatching { addBtnFocus.requestFocus() } }
                fun requestCloseAdd() {
                    if (addAccountDirty(label, proxy))
                        confirmDiscardAdd = true else closeAdd() }
                BackHandler { requestCloseAdd() }
                Dialog(onDismissRequest = { requestCloseAdd() },
                    properties = DialogProperties(
                        usePlatformDefaultWidth = false)) {
                Surface(shape = RoundedCornerShape(CardRadius),
                    modifier = Modifier.fillMaxWidth()
                        .padding(horizontal = 16.dp)
                        .widthIn(max = 480.dp).imePadding()) {
                Column(Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Column(Modifier.heightIn(max = 520.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Tambah akun",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.semantics { heading() })
                    Text("Jalur keluar per akun, kosong berarti langsung. " +
                        "Kalau jalur khusus gagal, koneksi ditahan dan tidak dialihkan ke internet biasa.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (addError.isNotEmpty()) Text(addError,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.semantics {
                            liveRegion = LiveRegionMode.Assertive })
                    OutlinedTextField(label, { label = it; if (it.isNotBlank()) addError = "" },
                        Modifier.fillMaxWidth(),
                        isError = addError.contains("label", true),
                        label = { Text("Label akun") }, singleLine = true,
                        placeholder = { Text("Contoh: muse 6") },
                        supportingText = { Text(if (addError.contains("label", true))
                            "Isi nama akun dulu, contoh: muse 6"
                            else "Nama bebas buat membedakan akun") })
                    OutlinedTextField(proxy, { proxy = it }, Modifier.fillMaxWidth(),
                        isError = proxy.isNotBlank() && parseProxy(proxy.trim()) == null,
                        singleLine = false, maxLines = 3,
                        visualTransformation = MaskProxyPassword,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, autoCorrectEnabled = false, imeAction = ImeAction.Done),
                        label = { Text("Jalur khusus (kosong = langsung)") }, placeholder = { Text("wss://host/ws?k=token") },
                        supportingText = { Text(if (proxy.isNotBlank() && parseProxy(proxy.trim()) == null) "Format jalur khusus belum benar. Contoh: wss://host/ws?k=token" else proxyHint(proxy)) })
                    TextButton({ pasteProxy { proxy = it } },
                        Modifier.heightIn(min = 48.dp)) {
                        Text("Tempel dari papan klip", maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis) }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button({
                            val p = parseProxy(proxy.trim())
                            if (label.isBlank())
                                addError = "Isi label akun dulu."
                            else if (p == null)
                                addError = "Format jalur khusus belum benar. " +
                                    "Kosongkan kalau tanpa jalur khusus, atau " +
                                    "pakai contoh wss://host/ws?k=token."
                            else {
                                val id = UUID.randomUUID().toString().replace("-", "")
                                update(list + Account(id, label.trim(), p.type, p.host, p.port, p.user, p.pass, path = p.path))
                                label = ""; proxy = ""; message = ""
                                closeAdd()
                            }
                        }, Modifier.weight(1f).heightIn(min = 48.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp)) {
                            Text("Simpan akun", maxLines = 1, softWrap = false,
                                overflow = TextOverflow.Ellipsis) }
                        OutlinedButton({ requestCloseAdd() },
                            Modifier.heightIn(min = 48.dp)) {
                            Text("Batal", maxLines = 1, softWrap = false) }
                    }
                    if (confirmDiscardAdd) AlertDialog(
                        onDismissRequest = { confirmDiscardAdd = false },
                        title = { Text("Buang isian?") },
                        text = { Text("Nama/jalur khusus yang sudah diisi " +
                            "belum disimpan.") },
                        confirmButton = { TextButton({
                                label = ""; proxy = ""; closeAdd() },
                            Modifier.heightIn(min = 48.dp)) {
                            Text("Buang") } },
                        dismissButton = { TextButton({
                                confirmDiscardAdd = false },
                            Modifier.heightIn(min = 48.dp)) {
                            Text("Lanjut isi") } })
                } }
                }
            }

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
                Column(Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState())
                    .padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            SectionTitle("Pengaturan", null)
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
                        Text("Auto-approve semua akun", Modifier.weight(1f))
                        Switch(auto, { if (it) autoConfirm = "global" else setFlag("auto_on", false) },
                            Modifier.semantics {
                                contentDescription = autoApproveSwitchLabel(auto, "global")
                                stateDescription = if (auto) "menyala" else "mati" })
                    }
                    Row(Modifier.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("Kunci aplikasi", Modifier.weight(1f)); Switch(lock, { setFlag("lock", it) })
                    }
                    val notifyDone = remember(tick) {
                        runCatching { flag("notify_done_on").readText()
                            .trim() != "0" }.getOrDefault(true) }
                    Row(Modifier.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Beri tahu saat selesai")
                            Text("Beri tahu saat akun selesai bekerja, " +
                                "termasuk saat akun tidak dibuka. " +
                                "Bukan untuk unduhan/update.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Switch(notifyDone, {
                            flag("notify_done_on").writeText(
                                if (it) "1" else "0"); tick++ },
                            Modifier.semantics {
                                contentDescription = "Beri tahu saat selesai"
                                stateDescription = if (notifyDone)
                                    "menyala" else "mati" })
                    }
                    Surface(shape = RoundedCornerShape(CardRadius),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        border = androidx.compose.foundation.BorderStroke(1.dp,
                            MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(horizontal = Space.md, vertical = Space.sm),
                        verticalArrangement = Arrangement.spacedBy(Space.xs)) {
                    val sliderMax = sliderEffectiveMax(list.size) // jujur 1..min(24,jumlah akun)
                    var pendingCacheMax by remember { mutableStateOf<Int?>(null) }
                    var undoCacheMax by remember { mutableStateOf<Int?>(null) }
                    var undoPinId by remember { mutableStateOf<String?>(null) }
                    var cacheMax by remember(tick, sliderMax) {
                        mutableIntStateOf(Slots.maxAlive(this@MainActivity, list.size)
                            .coerceIn(SLOT_CACHE_MIN, sliderMax)) }
                    Row(Modifier.heightIn(min = 48.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Text("Akun siap tanpa muat ulang", Modifier.weight(1f),
                            style = MaterialTheme.typography.labelLarge)
                        Surface(shape = RoundedCornerShape(50),
                            color = MaterialTheme.colorScheme.primaryContainer) {
                            Text("$cacheMax akun",
                                Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                maxLines = 1, softWrap = false)
                        }
                    }
                    Text("$cacheMax akun siap, pindah tanpa muat " +
                        "ulang. Akun di luar itu (termasuk yang " +
                        "tersembunyi dari daftar) dimuat lagi saat " +
                        "dibuka. Saran aman HP ini: " +
                        "${recommendedCacheMax(list.size, Slots.totalMemGb(this@MainActivity))} " +
                        "akun (boleh lebih, makin boros RAM/baterai; " +
                        "memori kritis sistem tetap bisa menutup akun).",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    fun applyCache(rawNext: Int) {
                        val next = clampStoredCache(rawNext, list.size)
                        val old = Slots.maxAlive(this@MainActivity, list.size)
                        if (slotCacheNeedsConfirm(old, next, Slots.aliveIds().size))
                            pendingCacheMax = next
                        else {
                            undoCacheMax = old
                            flag("webview_cache_max").writeText(next.toString())
                            Slots.noteAccountCount(this@MainActivity, list.size)
                            tick++
                        }
                    }
                    // Sematan penuh/melebihi cap: jalan keluar sekali
                    // ketuk, bukan cuma label error.
                    if (list.count { it.pinned } >= cacheMax) {
                        val oldestPinned = list.firstOrNull { it.pinned }
                        Row(Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (pinOverflowAction(list.count { it.pinned },
                                    cacheMax, sliderMax) == "naikkan-cap" ||
                                cacheMax < sliderMax)
                                Button({ cacheMax++; view.tick()
                                    applyCache(cacheMax) },
                                    Modifier.weight(1f).heightIn(min = 48.dp)) {
                                    Text("Naikkan ke ${cacheMax + 1}",
                                        maxLines = 1, softWrap = false) }
                            // Pilihan aman (naikkan cap) dekat/utama;
                            // lepas sematan jauh sesudah spacer +
                            // urungkan, bukan ketuk tak sengaja.
                            Spacer(Modifier.weight(0.5f))
                            if (oldestPinned != null)
                                OutlinedButton({
                                    undoPinId = oldestPinned.id
                                    update(list.map {
                                        if (it.id == oldestPinned.id)
                                            it.copy(pinned = false) else it })
                                    notice(plainUiText(pinReleaseUndoLabel(
                                        oldestPinned.label)))
                                }, Modifier.heightIn(min = 48.dp)) {
                                    Text("Lepas sematan ${oldestPinned.label}",
                                        maxLines = 2) }
                        }
                    }
                    undoPinId?.let { pinId ->
                        val pinLabel = list.firstOrNull { it.id == pinId }
                            ?.label ?: pinId
                        Row(Modifier.heightIn(min = 48.dp)
                            .semantics { liveRegion = LiveRegionMode.Polite },
                            verticalAlignment = Alignment.CenterVertically) {
                            Text(plainUiText(pinReleaseUndoLabel(pinLabel)),
                                Modifier.weight(1f),
                                style = MaterialTheme.typography.bodySmall)
                            TextButton({
                                update(list.map {
                                    if (it.id == pinId)
                                        it.copy(pinned = true) else it })
                                undoPinId = null
                                notice("Sematan $pinLabel dipasang lagi")
                            }, Modifier.heightIn(min = 48.dp)) {
                                Text("Urungkan") }
                        }
                    }
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedButton({ if (cacheMax > SLOT_CACHE_MIN) {
                                cacheMax--; view.tick(); applyCache(cacheMax) } },
                            enabled = list.size > 1 && cacheMax > SLOT_CACHE_MIN,
                            modifier = Modifier.size(48.dp)
                                .semantics { contentDescription = "Kurangi akun siap" },
                            contentPadding = PaddingValues(0.dp)) { Text("−") }
                    Slider(value = cacheMax.toFloat(),
                        enabled = list.size > 1,
                        onValueChange = { val next = it.toInt()
                                .coerceIn(SLOT_CACHE_MIN, sliderMax)
                            if (next != cacheMax) view.tick()
                            cacheMax = next },
                        onValueChangeFinished = { applyCache(cacheMax) },
                        valueRange = SLOT_CACHE_MIN.toFloat()..maxOf(2, sliderMax).toFloat(),
                        steps = (sliderMax - SLOT_CACHE_MIN - 1).coerceAtLeast(0),
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                            .semantics { contentDescription = plainUiText(
                                sliderValueLabel(cacheMax) + ", " + slotCacheLabel(cacheMax, list.size)) })
                        OutlinedButton({ if (cacheMax < sliderMax) {
                                cacheMax++; view.tick(); applyCache(cacheMax) } },
                            enabled = list.size > 1 && cacheMax < sliderMax,
                            modifier = Modifier.size(48.dp)
                                .semantics { contentDescription = "Tambah akun siap" },
                            contentPadding = PaddingValues(0.dp)) { Text("+") }
                    }
                    readySliderWarning(cacheMax)?.let { warn ->
                        Text(warn, style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.semantics {
                                liveRegion = LiveRegionMode.Polite
                                contentDescription = warn })
                    }
                    Row(Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("1", style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text("$sliderMax", style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text("Makin banyak, makin boros RAM/baterai.",
                            Modifier.weight(1f), style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        TextButton({ cacheMax = SLOT_CACHE_DEFAULT.coerceAtMost(sliderMax)
                            applyCache(cacheMax) },
                            Modifier.heightIn(min = 48.dp)) { Text("Reset") }
                    }
                    undoCacheMax?.let { prev ->
                        LaunchedEffect(prev, cacheMax) {
                            kotlinx.coroutines.delay(UNDO_WINDOW_MS)
                            if (undoCacheMax == prev) undoCacheMax = null }
                        Row(Modifier.heightIn(min = 48.dp)
                            .semantics { liveRegion = LiveRegionMode.Polite },
                            verticalAlignment = Alignment.CenterVertically) {
                            Text(plainUiText("Akun siap diubah ke $cacheMax. " + undoHonestLabel(prev)),
                                Modifier.weight(1f),
                                style = MaterialTheme.typography.bodySmall)
                            TextButton({ cacheMax = prev
                                flag("webview_cache_max").writeText(prev.toString())
                                undoCacheMax = null; tick++ },
                                Modifier.heightIn(min = 48.dp)) { Text("Urungkan") }
                        }
                    }
                    pendingCacheMax?.let { target ->
                        AlertDialog(onDismissRequest = { pendingCacheMax = null
                            cacheMax = Slots.maxAlive(this@MainActivity, list.size) },
                            title = { Text("Kurangi akun siap?") },
                            text = { val order = slotSuspendOrder(
                                    Slots.aliveIds(),
                                    list.maxByOrNull { Recent.at(this@MainActivity, it.id) }?.id,
                                    list.filter { it.pinned }.map { it.id }.toSet(), target)
                                Text(order.size.toString() +
                                " akun akan dimuat lagi saat dibuka (paling lama tidak dipakai dulu): " +
                                order.joinToString(", ") { id ->
                                    list.firstOrNull { it.id == id }?.label ?: id } +
                                ". Akun dibuka + pin favorit aman. Halaman dimatikan, " +
                                "sesi/cookie tetap, bukan logout.") },
                            confirmButton = { TextButton({
                                undoCacheMax = Slots.maxAlive(this@MainActivity, list.size)
                                flag("webview_cache_max").writeText(target.toString())
                                Slots.suspendExcess(this@MainActivity, target)
                                pendingCacheMax = null; tick++ },
                                Modifier.heightIn(min = 48.dp)) { Text("Kurangi") } },
                            dismissButton = { TextButton({ pendingCacheMax = null
                                cacheMax = Slots.maxAlive(this@MainActivity, list.size) },
                                Modifier.heightIn(min = 48.dp)) { Text("Batal") } })
                    }
                    }
                    }
                    }
                    CollapsibleSection("Jalur internet bersama",
                        subtitle = if (sharedExitOn)
                            "Nyala: semua akun lewat exit bersama"
                            else "Mati: tiap akun exit sendiri",
                        open = "bersama" in settingsOpen,
                        onToggle = { toggleSection("bersama") }) {
                    val sharedNow = remember(tick) {
                        SharedExit.load(this@MainActivity) }
                    var sharedMain by remember { mutableStateOf(
                        sharedNow.second?.let {
                            proxyUrl(ProxySpec(it.type, it.host,
                                it.port, it.user, it.pass, it.path))
                        } ?: "") }
                    var sharedBackup by remember {
                        mutableStateOf(sharedNow.second?.backup ?: "") }
                    var sharedError by remember { mutableStateOf("") }
                    Text("Satu exit dipakai semua akun barengan. " +
                        "Exit per akun tetap tersimpan dan dipakai " +
                        "lagi kalau mode ini dimatikan. Exit bersama " +
                        "mati = semua akun ditahan, tidak dialihkan " +
                        "ke internet biasa. Ganti mode/exit memuat " +
                        "ulang akun yang terbuka.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(Modifier.heightIn(min = 48.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Text("Pakai exit bersama", Modifier.weight(1f))
                        Switch(sharedNow.first, { want ->
                            val main = parseProxy(sharedMain)
                            if (want && (main == null ||
                                    main.type == "none")) {
                                sharedError = "Isi exit bersama " +
                                    "utama dulu, baru nyalakan."
                            } else {
                                sharedError = ""
                                val tpl = if (main != null &&
                                        main.type != "none")
                                    Account("__shared__", "Bersama",
                                        main.type, main.host, main.port,
                                        main.user, main.pass,
                                        backup = sharedBackup.trim(),
                                        strict = true, path = main.path)
                                    else sharedNow.second
                                SharedExit.save(this@MainActivity,
                                    want, tpl)
                                list.forEach { Events.add(this@MainActivity,
                                    it.id, "exit", "belum dicek") }
                                Slots.clearAll(this@MainActivity)
                                tick++
                            }
                        }, Modifier.semantics {
                            contentDescription = "Pakai exit bersama"
                            stateDescription = if (sharedNow.first)
                                "menyala" else "mati" })
                    }
                    OutlinedTextField(sharedMain, { sharedMain = it },
                        Modifier.fillMaxWidth(),
                        label = { Text("Exit bersama utama") },
                        placeholder = { Text("wss://host/ws?k=token") },
                        singleLine = true)
                    OutlinedTextField(sharedBackup,
                        { sharedBackup = it }, Modifier.fillMaxWidth(),
                        label = { Text("Exit bersama cadangan (boleh kosong)") },
                        singleLine = true)
                    if (sharedError.isNotEmpty()) Text(sharedError,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall)
                    Button({
                        val main = parseProxy(sharedMain)
                        val backupOk = sharedBackup.isBlank() ||
                            parseProxy(sharedBackup)?.type != "none"
                        if (main == null || main.type == "none" ||
                                !backupOk) {
                            sharedError = "Format exit tidak terbaca. " +
                                "Contoh wss://host/ws?k=token atau " +
                                "socks5://user:pass@host:port."
                        } else {
                            sharedError = ""
                            SharedExit.save(this@MainActivity,
                                sharedNow.first,
                                Account("__shared__", "Bersama",
                                    main.type, main.host, main.port,
                                    main.user, main.pass,
                                    backup = sharedBackup.trim(),
                                    strict = true, path = main.path))
                            list.forEach { Events.add(this@MainActivity,
                                it.id, "exit", "belum dicek") }
                            if (sharedNow.first)
                                Slots.clearAll(this@MainActivity)
                            tick++
                            notice("Exit bersama tersimpan")
                        }
                    }, Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                        Text("Simpan exit bersama") }
                    }
                    CollapsibleSection("Backup & ekspor",
                        subtitle = remember(tick) { plainUiText(Backups.status(this@MainActivity)) },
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
                    Text(remember(tick) { plainUiText(Backups.status(this@MainActivity)) }, style = MaterialTheme.typography.bodySmall)
                    }
                    CollapsibleSection("Update aplikasi",
                        subtitle = "Versi $currentVer" +
                            (release?.let { " · update ${it.version} tersedia" } ?: ""),
                        open = "update" in settingsOpen,
                        onToggle = { toggleSection("update") }) {
                    Text("Versi $currentVer", style = MaterialTheme.typography.bodySmall)
                    if (updateMsg.isNotEmpty()) Text(plainUiText(updateMsg),
                        Modifier.focusRequester(updateMsgFocus)
                            .focusable()
                            .semantics { liveRegion =
                                LiveRegionMode.Polite },
                        style = MaterialTheme.typography.bodySmall)
                    if (updateBusy && updateProgress >= 0f)
                        LinearProgressIndicator(
                            progress = { updateProgress.coerceIn(0f, 1f) },
                            Modifier.fillMaxWidth())
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton({ checkUpdate(manual = true) }, enabled = !updateBusy,
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp)) {
                            Text("Cek update", maxLines = 1) }
                        if (release != null) Button({ downloadUpdate("pengaturan") }, enabled = !updateBusy,
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                                .focusRequester(updateSettingsFocus)) {
                            Text("Unduh & install", maxLines = 1) }
                    }
                    if (updateBusy && updateProgress >= 0f)
                        OutlinedButton({ requestUpdateCancel() },
                            Modifier.fillMaxWidth().heightIn(min = 48.dp),
                            enabled = !updateCancelRequested) {
                            Text(if (updateCancelRequested)
                                updaterCancelRequestedLabel()
                                else updaterCancelLabel(), maxLines = 1) }
                    }
                    CollapsibleSection("Privasi & izin",
                        subtitle = "${events.count { it[2] == "approve" }} log auto-approve",
                        open = "privasi" in settingsOpen,
                        onToggle = { toggleSection("privasi") }) {
                    // Status izin segar tiap Pengaturan dibuka (tick resume),
                    // dicabut di luar langsung kelihatan di sini.
                    Text("Izin aplikasi", style = MaterialTheme.typography.labelLarge)
                    val permState = remember(tick) { listOf(
                        Manifest.permission.RECORD_AUDIO, Manifest.permission.CAMERA,
                        Manifest.permission.POST_NOTIFICATIONS).associateWith {
                        checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED } }
                    fun permOn(p: String) = permState[p] == true
                    listOf("Mikrofon (call)" to Manifest.permission.RECORD_AUDIO,
                        "Kamera (call)" to Manifest.permission.CAMERA,
                        "Notifikasi (unduhan + selesai bekerja)" to Manifest.permission.POST_NOTIFICATIONS)
                        .forEach { (label, perm) ->
                            Row(Modifier.heightIn(min = 48.dp),
                                verticalAlignment = Alignment.CenterVertically) {
                                Text(label, Modifier.weight(1f))
                                Text(if (permOn(perm)) "Aktif" else "Belum aktif",
                                    color = if (permOn(perm))
                                        MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.error)
                            }
                        }
                    Row(Modifier.heightIn(min = 48.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Text("Lokasi", Modifier.weight(1f))
                        Text("Selalu ditolak", color = MaterialTheme.colorScheme.primary)
                    }
                    Text("Izin Android berlaku per-app, tapi mic/kamera hanya " +
                        "diteruskan ke muse.ai akun yang sedang meminta call. " +
                        "Akun lain tidak kebawa grant-nya.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton({ runCatching { startActivity(Intent(
                            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                            Uri.parse("package:$packageName"))) } },
                            Modifier.heightIn(min = 48.dp)) {
                            Text("Buka Pengaturan Android") }
                        if (!permOn(Manifest.permission.POST_NOTIFICATIONS))
                            OutlinedButton({
                                requestPermissions(arrayOf(
                                    Manifest.permission.POST_NOTIFICATIONS), 4103)
                            }, Modifier.heightIn(min = 48.dp)) {
                                Text("Izinkan notifikasi") }
                    }
                    Text("Log auto-approve", style = MaterialTheme.typography.labelLarge)
                    val log = events.filter { it[2] == "approve" }.takeLast(20).reversed()
                    if (log.isEmpty()) Text("Belum ada", style = MaterialTheme.typography.bodySmall)
                    log.forEach { Text("${it[0]}  " + plainUiText(it[3]), style = MaterialTheme.typography.bodySmall) }
                    }
                }
            } }

            if (list.isEmpty()) Card(Modifier.fillMaxWidth().fadeSlide(2), shape = RoundedCornerShape(CardRadius)) {
                Column(Modifier.fillMaxWidth().padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    AccountAvatar("Muse", null)
                    Text("Belum ada akun", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text("1. Tambah akun\n2. Buka akun, login\n3. Cek status, sisa pemakaian, dan jalur keluar di kartu",
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Button({ addError = ""; showAdd = true },
                        Modifier.heightIn(min = 48.dp),
                        contentPadding = PaddingValues(horizontal = 16.dp)) {
                        Text("Tambah akun", maxLines = 1, softWrap = false) }
                }
            } else {
                // Anti-scroll: cari ikon expand + filter SATU baris chip
                // geser horizontal 48dp, Grup (G·) + Status (S·) berlabel
                // singkat + hitungan. Field cari hanya saat dibuka.
                if (searchOpen) OutlinedTextField(query, { query = it },
                    Modifier.fillMaxWidth(), placeholder = { Text("Cari akun") },
                    singleLine = true, shape = RoundedCornerShape(CardRadius),
                    trailingIcon = { TextButton({
                        query = ""; searchOpen = false },
                        Modifier.widthIn(min = 48.dp).heightIn(min = 48.dp)
                            .semantics { contentDescription = "Tutup cari" }) { Text("✕") } },
                    keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, imeAction = ImeAction.Search))
                // Banner gantikan baris filter sementara: chrome tetap,
                // daftar tidak lompat. Banner sendiri di atas (48dp).
                val bannerActive = message.isNotEmpty() || release != null ||
                    problemSummary != null ||
                    (autoEffectiveLabels.isNotEmpty() &&
                        autoBannerDismissed != autoSignature)
                // Chip switcher SELALU terlihat, banner tidak
                // menyembunyikannya; filter lain yang digantikan.
                Row(Modifier.fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .semantics { liveRegion = LiveRegionMode.Polite
                        contentDescription = plainUiText(filterResultLabel(
                            if (filterAnnounced >= 0) filterAnnounced
                            else shown.size)) },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    McChip(text = "\u21C4 Akun", selected = false, onClick = { showSwitcher = true })
                    if (!bannerReplacesFilter(bannerActive)) {
                    var groupMenu by remember { mutableStateOf(false) }
                    Box {
                        McChip(text = if (filter=="Semua") "Grup \u25BE" else "$filter \u25BE", selected = filter != "Semua",
                            onClick = { groupMenu = true })
                        DropdownMenu(groupMenu, { groupMenu = false }) {
                            listOf("Semua", "Utama", "Farm", "Bebas").forEach { g ->
                                val n = if (g == "Semua") list.size else list.count { it.group == g }
                                DropdownMenuItem(
                                    text = { Text((if (filter == g) "\u2713 " else "") + "$g ($n)") },
                                    onClick = { groupMenu = false; filter = g })
                            }
                        }
                    }
                    var statusMenu by remember { mutableStateOf(false) }
                    Box {
                        McChip(text = (statusFilter?.let { plainStatusLabel(it) } ?: "Status") + " \u25BE",
                            selected = statusFilter != null,
                            onClick = { statusMenu = true })
                        DropdownMenu(statusMenu, { statusMenu = false }) {
                            DropdownMenuItem(
                                text = { Text((if (statusFilter == null) "\u2713 " else "") + "Semua (${list.size})") },
                                onClick = { statusMenu = false; statusFilter = null })
                            listOf("Hidup", "Mati", "Captcha", "Belum dicek").forEach { st ->
                                val n = list.count {
                                    if (st == "Belum dicek")
                                        statuses[it.id] !in listOf("Hidup", "Mati", "Captcha")
                                    else statuses[it.id] == st }
                                DropdownMenuItem(
                                    text = { Text((if (statusFilter == st) "\u2713 " else "") + "${plainStatusLabel(st)} ($n)") },
                                    onClick = { statusMenu = false; view.tick()
                                        statusFilter = if (statusFilter == st) null else st })
                            }
                            DropdownMenuItem(
                                text = { Text((if (byRecent) "\u2713 " else "") + "Terakhir dibuka") },
                                onClick = { statusMenu = false; view.tick(); byRecent = !byRecent })
                        }
                    }
                    }
                }
                if (showSwitcher) {
                    val recentFirst = list.sortedByDescending { Recent.at(this@MainActivity, it.id) }
                    ProfileSwitcherSheet(
                        items = recentFirst.mapIndexed { i, a ->
                            ProfileSwitcherItem(
                                id = a.id, label = a.label,
                                status = statuses[a.id],
                                exitLabel = events.lastOrNull { it[1] == a.id && it[2] == "exit" }?.get(3) ?: "",
                                active = i == 0 && Recent.at(this@MainActivity, a.id) > 0)
                        },
                        onSelect = { item ->
                            showSwitcher = false
                            list.firstOrNull { it.id == item.id }?.let { a ->
                                Recent.mark(this@MainActivity, a.id)
                                Slots.open(this@MainActivity, a) }
                        },
                        onDismiss = { showSwitcher = false })
                }
            }

            if (list.isNotEmpty() && shown.isEmpty()) Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(CardRadius)) {
                Column(Modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(plainUiText(emptyFilterLabel(query, filter, statusFilter)),
                        modifier = Modifier.semantics {
                            contentDescription = plainUiText(emptyFilterLabel(query, filter, statusFilter)) })
                    Text("Reset filter buat tampilkan semua akun",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    TextButton({ query = ""; searchOpen = false; filter = "Semua"; statusFilter = null }, Modifier.heightIn(min = 48.dp)) { Text("Reset filter") }
                }
            }
            val sections = if (byRecent) {
                val pin = shown.filter { it.pinned }.map { it.id }
                val rest = shown.filter { !it.pinned }.map { it.id }
                listOfNotNull(
                    pin.takeIf { it.isNotEmpty() }?.let { "Disematkan" to it },
                    rest.takeIf { it.isNotEmpty() }?.let { "Terakhir dibuka" to it })
            } else accountSections(shown.map { it.id to it.pinned },
                shown.map { it.group })
            @OptIn(ExperimentalFoundationApi::class)
            LazyColumn(state = mainScroll,
                modifier = Modifier.weight(1f).fillMaxWidth(),
                // Padding bawah FAB +Tambah (56+16): kartu terakhir
                // bisa digeser bebas, Buka tidak ketutup tombol.
                contentPadding = PaddingValues(bottom = 88.dp),
                verticalArrangement = Arrangement.spacedBy(if (padat) 8.dp else 12.dp)) {
            sections.forEach { (title, ids) ->
            stickyHeader(key = "hdr-${sections.indexOfFirst { it.first == title }}-$title", contentType = "header") {
                Surface(color = androidx.compose.ui.graphics.Color.Transparent,
                    modifier = Modifier.fillMaxWidth()) {
                    Text(title, Modifier.padding(vertical = 2.dp),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold, maxLines = 1,
                        overflow = TextOverflow.Ellipsis)
                }
            }
            items(ids, key = { "acct-$it" }, contentType = { "account" }) { id ->
                val a = shown.first { it.id == id }
                val index = shown.indexOfFirst { it.id == id }
                fun last(kind: String) = events.lastOrNull { it[1] == a.id && it[2] == kind }
                val status = last("status")
                val exit = last("exit")
                val due = quotaResetDue(a.reset, LocalDate.now(java.time.ZoneId.systemDefault()))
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
                // Loop10 label menunggu posisi nyata dari set
                // akun exit gagal urutan daftar (dihitung saat
                // komposisi/fokus, kartu tidak ikut pindah).
                val waitIds = shown.filter { s ->
                    events.lastOrNull { it[1] == s.id &&
                        it[2] == "exit" }?.get(3) in
                        listOf("proxy gagal", "diblokir") }.map { it.id }
                // Loop14 label antre jujur per-slot (registry
                // lintas proses ditolak, posisi gabungan
                // tidak diklaim).
                val queueIds = remember(tick) { UnlockQueue.ids(this@MainActivity) }
                // Loop4 status awam dari state nyata: Tes jalur
                // berjalan = memeriksa, antre cek/exit gagal =
                // menunggu giliran. Posisi antre gabungan tidak
                // diklaim (antre per akun).
                val checkingExit = a.id in pathBusy
                val waitingTurn = a.id in waitIds ||
                    (a.id in queueIds &&
                        unlockLast?.get(3) != "jalan")
                val plainCardState = when {
                    checkingExit -> "memeriksa jalur keluar"
                    waitingTurn -> "menunggu giliran"
                    else -> null }
                val waitLabel = if (waitingTurn && !checkingExit)
                    ", menunggu giliran" else ""
                val exitCheckedAt = exit?.takeIf {
                    it[3].isNotBlank() && it[3] != "belum dicek" }
                    ?.get(0)?.takeLast(5)
                    ?.takeIf { it.matches(Regex("\\d\\d:\\d\\d")) }
                val quotaReason = remember(a.id, tick) {
                    QuotaCache.reason(this@MainActivity, a.id) }
                val cekRunning = unlockLast?.get(3) == "jalan" || a.id in queueIds
                // Label state avatar terakhir (working/making/waiting/
                // connecting/milestone); idle tanpa label.
                val avatarState = remember(a.id, tick) {
                    Avatars.lastState(this@MainActivity, a.id) }
                val avatarStateText = plainAvatarStateLabel(avatarState)
                // TTL jitter per akun: kedaluwarsa tidak bareng,
                // refresh tidak stampede (batas ttlRefreshAllowed).
                val quotaStale = quotaInfo != null && ttlExpiredMonotonic(
                    "quota", quotaInfo.checkedAt,
                    System.currentTimeMillis(),
                    quotaInfo.checkedElapsed,
                    android.os.SystemClock.elapsedRealtime(),
                    ttlJitterMs("quota", a.id))
                val avatarAge = remember(a.id, tick) {
                    Avatars.cacheCheckedAt(this@MainActivity, a.id) }
                val quotaLine = plainUiText(when {
                    quotaInfo != null -> quotaInfo.shortLabel() +
                        if (quotaStale) " lama" else ""
                    manualPct != null -> "Sisa ${100 - manualPct}%"
                    else -> "sisa ?"
                })
                val quotaFull = plainUiText(when {
                    quotaInfo != null -> quotaInfo.label()
                    manualPct != null -> "Pemakaian manual $manualPct% · sisa ${100 - manualPct}%" +
                        (if (a.reset.isNotEmpty()) " · " + quotaResetLabel(a.reset, java.time.ZoneId.systemDefault().id) else "")
                    else -> "Sisa pemakaian belum terbaca — " + quotaReasonLabel(quotaReason)
                })
                val cardInteraction = remember(a.id) { MutableInteractionSource() }
                val cardPressed by cardInteraction.collectIsPressedAsState()
                val cardFocused by cardInteraction.collectIsFocusedAsState()
                Card(
                    modifier = Modifier.fillMaxWidth().heightIn(min = densityCardMinDp(padat).dp)
                    .animateItem()
                    .combinedClickable(
                        interactionSource = cardInteraction,
                        indication = androidx.compose.foundation.LocalIndication.current,
                        onClick = { if (guard("open-" + a.id)) { view.tick()
                            Recent.mark(this@MainActivity, a.id)
                            Slots.open(this@MainActivity, a) } },
                        onLongClickLabel = if (a.pinned) "Lepas sematan" else "Sematkan favorit",
                        onLongClick = {
                            val cap = Slots.maxAlive(this@MainActivity, list.size)
                            if (!a.pinned && !pinAllowed(
                                    list.count { it.pinned }, cap, false))
                                notice(a, plainUiText(pinCapLabel(
                                    list.count { it.pinned }, cap)) +
                                    ". Sematan ditolak.")
                            else { update(list.map {
                                    if (it.id == a.id) it.copy(
                                        pinned = !it.pinned) else it })
                                notice(a, if (a.pinned)
                                    "Sematan ${a.label} dilepas"
                                    else "${a.label} disematkan") } })
                    .onGloballyPositioned { c ->
                        cardOffsets[a.id] =
                            c.positionInParent().y.toInt() }
                    .then(if (cardMaxHeightDp(
                            androidx.compose.ui.platform.LocalDensity.current.fontScale)
                            == Int.MAX_VALUE) Modifier
                        else Modifier.heightIn(max = 112.dp))
                    .fadeSlide(index + 2)
                    // Kartu satu grup baca: semantics gabung di kartu,
                    // tombol Buka/⋮ tetap fokus sendiri di dalamnya.
                    .liquidGlass(shape = RoundedCornerShape(16.dp),
                        glowIntensity = if (a.pinned) 1.1f else 1f,
                        fillBrush = if (exit?.get(3) in listOf("proxy gagal", "diblokir"))
                            androidx.compose.ui.graphics.Brush.linearGradient(listOf(
                                MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.82f),
                                MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.62f)))
                        else LiquidGlassTokens.glassFill(alphaScale = if (a.pinned) 1.15f else 1f))
                    .semantics { contentDescription = "Akun ${a.label}, status " +
                        plainStatusLabel(status?.get(3)) +
                        (status?.get(0)?.let { " jam $it" } ?: "") +
                        (if (a.id == activeId) ", aktif sedang dipakai" else "") +
                        (if (a.pinned) ", dipin" else "") +
                        ", halaman " + (if (a.id in aliveNow)
                            "siap dibuka" else "dimuat lagi saat dibuka") +
                        (avatarStateText?.let { ", $it" } ?: "") +
                        (if (avatarAge > 0) ", avatar " + plainUiText(cacheAgeLabel(
                            "avatar", avatarAge,
                            System.currentTimeMillis())) else "") +
                        ", " + (if (checkingExit)
                            "memeriksa jalur keluar"
                            else plainExitLabel(exit?.get(3),
                                a.type == "none")) +
                        (exitCheckedAt?.let {
                            ", jalur keluar terakhir dicek pukul $it" }
                            ?: "") + waitLabel +
                        (if (status?.get(3) == "Mati") " (terakhir)" else "") +
                        ", " + plainUiText(quotaTalkBackLabel(quotaInfo?.percentLeft
                            ?: manualPct?.let { 100 - it })) + ", $quotaFull" +
                        ", " + plainUiText(cardDataStateLabel(exit?.get(3), status?.get(3),
                            quotaInfo != null || manualPct != null,
                            exit?.get(3) in listOf("proxy gagal", "diblokir"))) +
                        (unlockLast?.let { ", " + plainUiText(unlockLabel(it[3])) + " " + it[0] } ?: "") },
                    shape = RoundedCornerShape(16.dp),
                    elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
                    colors = CardDefaults.cardColors(containerColor = androidx.compose.ui.graphics.Color.Transparent),
                    border = androidx.compose.foundation.BorderStroke(
                        if (cardPressed || cardFocused ||
                            a.id == highlightAccountId) 2.dp else 1.dp,
                        when {
                            a.id == highlightAccountId ->
                                MaterialTheme.colorScheme.error
                            cardPressed || cardFocused ->
                                MaterialTheme.colorScheme.primary
                            a.id == activeId -> accountAccent(a.id).copy(alpha = 0.7f)
                            else -> MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f) })) {
                    var cardVisible by remember(a.id) { mutableStateOf(false) }
                    var menuOpen by remember(a.id) { mutableStateOf(false) }
                    Column(Modifier.fillMaxWidth().padding(horizontal = if (padat) 12.dp else 16.dp, vertical = if (padat) 8.dp else 12.dp)
                        .onGloballyPositioned { c ->
                            val b = c.boundsInWindow()
                            cardVisible = b.bottom > 0f && b.top < view.height.toFloat()
                            // Jangkar akun teratas terlihat (bukan piksel).
                            if (b.top >= 0f && b.top < view.height.toFloat() &&
                                index == shown.indexOfFirst {
                                    it.id == a.id }) topAnchorId = a.id
                            if (cardVisible && b.top in 0f..400f)
                                topAnchorId = a.id
                        },
                        verticalArrangement = Arrangement.spacedBy(if (padat) 2.dp else 4.dp)) {
                        Row(Modifier.heightIn(min = if (padat) 40.dp else 48.dp), verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                            // Decode avatar besar di background thread,
                            // terbatas 256px; kartu tampil inisial dulu.
                            val avatarBmp by produceState<android.graphics.Bitmap?>(
                                null, a.id, tick) {
                                value = kotlinx.coroutines.withContext(
                                    kotlinx.coroutines.Dispatchers.IO) {
                                    Avatars.load(this@MainActivity, a.id) } }
                            val avatarAnim by produceState<
                                android.graphics.drawable.AnimatedImageDrawable?>(
                                null, a.id, tick) {
                                value = kotlinx.coroutines.withContext(
                                    kotlinx.coroutines.Dispatchers.IO) {
                                    Avatars.loadAnimated(this@MainActivity, a.id) } }
                            AccountAvatar(a.label, status?.get(3), a.id,
                                avatarBmp, avatarAnim,
                                remember(a.id, tick) { Avatars.videoFile(this@MainActivity, a.id) },
                                animate = cardVisible, size = densityAvatarDp(padat).dp)
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                // Status teks saja: Online/Offline/Captcha
                                // + jam, warna di teks status, tanpa dot.
                                Text(listOfNotNull(a.label,
                                        if (a.pinned) "\uD83D\uDCCC" else null,
                                        if (a.id == activeId) "\u25B6" else null)
                                        .joinToString(" "),
                                    Modifier.fillMaxWidth(),
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                                Text(statusSymbol(status?.get(3)) + " " +
                                        plainStatusLabel(status?.get(3)) +
                                        (status?.get(0)?.takeLast(5)?.let { " \u00b7 $it" } ?: "") +
                                        (avatarStateText?.let { " \u00b7 $it" } ?: ""),
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Medium,
                                    color = statusColor(status?.get(3)),
                                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    if (a.id in waitIds) Box(
                                        Modifier.widthIn(min = waitPillMinWidthDp(
                                                waitIds.size,
                                                androidx.compose.ui.platform.LocalDensity.current.fontScale).dp)
                                            .heightIn(min = waitPillHeightDp(
                                                androidx.compose.ui.platform.LocalDensity.current.fontScale).dp,
                                                max = waitPillHeightDp(
                                                androidx.compose.ui.platform.LocalDensity.current.fontScale).dp)
                                            .clip(RoundedCornerShape(14.dp))
                                            // Loop15 pill semantics gabung
                                            // label kartu, bukan simpul
                                            // TalkBack terpisah per pill.
                                            .semantics { contentDescription =
                                                "Akun ${a.label}, " +
                                                (plainCardState ?:
                                                    "menunggu giliran") }
                                            .background(MaterialTheme.colorScheme.errorContainer)
                                            .padding(horizontal = 8.dp),
                                        contentAlignment = Alignment.CenterStart) {
                                        Text(if (exit?.get(3) in listOf("proxy gagal", "diblokir"))
                                                PROXY_FAILED_LABEL
                                            else "⏳ " + (plainCardState ?:
                                                "menunggu giliran"),
                                            style = MaterialTheme.typography.bodySmall
                                                .copy(fontFeatureSettings = "tnum"),
                                            color = MaterialTheme.colorScheme.onErrorContainer,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis) }
                                    else Row(Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Text(plainUiText(cardExitQuotaLine(exit?.get(3), status?.get(3),
                                            quotaLine,
                                            noProxy = !sharedExitOn &&
                                                a.type == "none",
                                            verifiedAt = exitCheckedAt)) +
                                        (if (sharedExitOn) " · " + exitModeLabel(true) else "") +
                                        (plainCardState?.let { " · $it" } ?: "") +
                                        (unlockLast?.let { unlockCardLabel(it[3]) }
                                            ?.let { " · " + plainUiText(it) } ?: ""),
                                        Modifier.weight(1f),
                                        style = MaterialTheme.typography.bodySmall,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                        color = when {
                                            status?.get(3) == "Mati" ->
                                                MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f)
                                            exit?.get(3) in listOf("proxy gagal", "diblokir") || due ->
                                                MaterialTheme.colorScheme.error
                                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                                        })
                                        Surface(shape = RoundedCornerShape(50),
                                            color = if (a.id in aliveNow)
                                                MaterialTheme.colorScheme.primaryContainer
                                            else MaterialTheme.colorScheme.surfaceVariant) {
                                            Text(if (a.id in aliveNow)
                                                "Siap" else "Belum siap",
                                                Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = if (a.id in aliveNow)
                                                    MaterialTheme.colorScheme.onPrimaryContainer
                                                else MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1, softWrap = false)
                                        }
                                    }
                            }
                            LiquidButton({ if (guard("open-" + a.id)) { view.tick(); Recent.mark(this@MainActivity, a.id)
                                Slots.open(this@MainActivity, a) } },
                                Modifier.widthIn(min = 64.dp).heightIn(min = if (padat) 40.dp else 48.dp)
                                    .focusRequester(cardFocus.getOrPut(a.id) { FocusRequester() })
                                    .onFocusChanged { if (it.isFocused)
                                        focusedAccountId = a.id },
                                contentDescriptionText = "Buka akun ${a.label}",
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 12.dp)) {
                                Text(if (androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp < 360) "↪" else "Buka", maxLines = 1, softWrap = false) }
                            Box {
                                LiquidButton({ menuOpen = true }, accent = false,
                                    modifier = Modifier.size(if (padat) 40.dp else 48.dp),
                                    contentDescriptionText = "Aksi lain akun ${a.label}",
                                    contentPadding = PaddingValues(0.dp)) { Text("⋮") }
                                DropdownMenu(menuOpen, { menuOpen = false }) {
                                    if (cekRunning) DropdownMenuItem(
                                        text = { Text("Batal video") },
                                        onClick = { menuOpen = false
                                            UnlockQueue.pop(this@MainActivity, a.id)
                                            UnlockStateStore.clear(this@MainActivity, a.id)
                                            Events.add(this@MainActivity, a.id, "unlock", "dibatalkan")
                                            bulkRunning = false; tick++
                                            notice(a, "Cek video dibatalkan, hasil tercatat") })
                                    else DropdownMenuItem(
                                        text = { Text("Cek video") },
                                        onClick = { menuOpen = false
                                            if (guard("cek-" + a.id)) unlockConfirm = a })
                                    DropdownMenuItem(
                                        text = { Text(when {
                                            a.id in pathBusy -> "Tes jalur…"
                                            else -> "Tes jalur" }) },
                                        enabled = a.id !in pathBusy,
                                        onClick = { menuOpen = false; testPath(a) })
                                    DropdownMenuItem(
                                        text = { Text("Buka Usage") },
                                        onClick = { menuOpen = false
                                            if (guard("usage-" + a.id)) { view.tick()
                                                Recent.mark(this@MainActivity, a.id)
                                                Slots.open(this@MainActivity, a, usage = true) } })
                                    DropdownMenuItem(
                                        text = { Text("Muat ulang avatar") },
                                        onClick = { menuOpen = false
                                            if (guard("avatar-" + a.id)) { view.tick()
                                                Recent.mark(this@MainActivity, a.id)
                                                Slots.open(this@MainActivity, a,
                                                    refreshAvatar = true) } })
                                    DropdownMenuItem(
                                        text = { Text(if (a.pinned) "Lepas sematan favorit" else "Sematkan favorit (tetap siap)") },
                                        onClick = { menuOpen = false
                                            val cap = Slots.maxAlive(
                                                this@MainActivity, list.size)
                                            if (!a.pinned && !pinAllowed(
                                                    list.count { it.pinned },
                                                    cap, false))
                                                notice(a, plainUiText(pinCapLabel(
                                                    list.count { it.pinned },
                                                    cap)) + ". Sematan ditolak.")
                                            else update(list.map {
                                                if (it.id == a.id) it.copy(
                                                    pinned = !it.pinned)
                                                else it }) })
                                    DropdownMenuItem(
                                        text = { Text("Naik") },
                                        onClick = { menuOpen = false; update(move(list, a, -1)) })
                                    DropdownMenuItem(
                                        text = { Text("Turun") },
                                        onClick = { menuOpen = false; update(move(list, a, 1)) })
                                    // Satu aksi satu nama: halaman
                                    // sehat dimuat ulang, koneksi
                                    // gagal dicoba lagi.
                                    DropdownMenuItem(
                                        text = { Text(if (cardError)
                                            "Coba lagi koneksi"
                                            else "Muat ulang halaman") },
                                        onClick = { menuOpen = false
                                            if (guard("open-" + a.id)) { view.tick()
                                                Recent.mark(this@MainActivity, a.id)
                                                Slots.open(this@MainActivity, a) } })
                                    DropdownMenuItem(
                                        text = { Text("Atur ⚙") },
                                        onClick = { menuOpen = false
                                            if (guard("atur-" + a.id)) { lastDialogAccount = a.id; editing = a } })
                                }
                            }
                        }
                        QuotaBar(quotaInfo?.let { it.percentUsed / 100f }
                            ?: manualPct?.let { it / 100f },
                            (quotaInfo?.percentUsed ?: manualPct ?: 0) >= 90,
                            height = if (padat) 4.dp else 6.dp)
                    }
                }
            }
            }
            }

        }
        LiquidButton({ addError = ""; showAdd = true },
            Modifier.align(Alignment.BottomEnd).systemBarsPadding()
                .padding(end = 16.dp, bottom = 16.dp)
                .heightIn(min = 56.dp).focusRequester(addBtnFocus),
            shape = RoundedCornerShape(16.dp),
            contentDescriptionText = "Tambah akun",
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp)) {
            Text("+ Tambah", maxLines = 1, softWrap = false) }
        }
        }
        autoConfirm?.let { target ->
            val label = if (target == "global") "semua akun"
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
                    ". Sisa pemakaian, hasil cek, dan avatar ikut. Cookie/sesi login tidak ditimpa.") },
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
                text = { Text("Periksa jalur keluar negara resmi, status login/verifikasi, kirim satu pesan cek, lalu tes video sekali. Ini cek ketersediaan, bukan janji video terbuka. Gagal berhenti, tidak diulang terus. Akun tanpa jalur khusus atau jalur keluarnya bukan negara resmi tidak dikirim apa pun.") },
                confirmButton = { TextButton({ unlockConfirm = null; UnlockQueue.clear(this@MainActivity); Recent.mark(this@MainActivity, a.id); Slots.open(this@MainActivity, a, unlock = true) }) { Text("Gas cek") } },
                dismissButton = { TextButton({ unlockConfirm = null }) { Text("Batal") } })
        }
        if (bulkConfirm) {
            val targets = list.filter { statuses[it.id] == "Hidup" }.take(UnlockQueue.MAX)
            AlertDialog(onDismissRequest = { bulkConfirm = false },
                title = { Text("Cek video ${targets.size} akun?") },
                text = { Text(if (targets.isEmpty()) "Tidak ada akun yang tersambung. Buka akunnya dulu sampai tersambung."
                    else "Satu-satu, maks 3: " + targets.joinToString(", ") { it.label } + ". Tiap akun diperiksa sendiri-sendiri, gagal berhenti di akun itu, lanjut antrean berikutnya.") },
                confirmButton = { TextButton({
                    bulkConfirm = false
                    if (targets.isNotEmpty()) {
                        UnlockQueue.set(this@MainActivity, targets.map { it.id })
                        bulkRunning = true
                        tick++
                    }
                }, enabled = targets.isNotEmpty()) { Text("Mulai cek") } },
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
            var confirmDelete by remember(a.id) { mutableStateOf(false) }
            var confirmProxyOff by remember(a.id) { mutableStateOf(false) }
            val auto = remember(tick) { flag("auto_${a.id}").exists() }
            val editExit = events.lastOrNull {
                it[1] == a.id && it[2] == "exit" }
            val editExitCheckedAt = editExit?.takeIf {
                it[3].isNotBlank() && it[3] != "belum dicek" }
                ?.get(0)?.takeLast(5)
                ?.takeIf { it.matches(Regex("\\d\\d:\\d\\d")) }
            AlertDialog(onDismissRequest = { editing = null },
                title = { Text(a.label) },
                text = {
                    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(Space.sm)) {
                        OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), label = { Text("Label") })
                        Text("Jalur khusus saat ini: " + plainUiText(proxySummary(a)))
                        if (confirmProxyOff) Text(
                            "Konfirmasi: jalur khusus dimatikan, akun jalan langsung lewat internet biasa. Ketuk Simpan lagi untuk lanjut.",
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall)
                        OutlinedTextField(newProxy, { newProxy = it; proxyError = false }, isError = proxyError, singleLine = false, maxLines = 3,
                            visualTransformation = MaskProxyPassword,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, autoCorrectEnabled = false, imeAction = ImeAction.Done),
                            label = { Text("Jalur khusus baru") },
                            supportingText = { Text(if (proxyError) "Format salah" else if (newProxy.isBlank()) "Kosong = tetap, - = tanpa jalur khusus" else proxyHint(newProxy)) })
                        TextButton({ pasteProxy { newProxy = it; proxyError = false } }, Modifier.heightIn(min = 48.dp)) { Text("Tempel jalur khusus dari papan klip") }
                        val spare = parseProxy(a.backup)?.takeIf { it.type != "none" }
                        Text("Cadangan saat ini: " + (spare?.let { "${it.type}://${it.host}:${it.port}" } ?: "tidak ada"))
                        OutlinedTextField(newBackup, { newBackup = it; backupError = false }, isError = backupError, singleLine = false, maxLines = 3,
                            visualTransformation = MaskProxyPassword,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, autoCorrectEnabled = false, imeAction = ImeAction.Done), label = { Text("Jalur cadangan baru") },
                            supportingText = { Text(if (backupError) "Format salah atau belum ada jalur khusus utama" else if (newBackup.isBlank()) "Kosong = tetap, - = hapus" else proxyHint(newBackup)) })
                        TextButton({ pasteProxy { newBackup = it; backupError = false } }, Modifier.heightIn(min = 48.dp)) { Text("Tempel cadangan dari papan klip") }
                        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Text("Tahan koneksi kalau jalur khusus gagal", Modifier.weight(1f))
                            Switch(strict, { strict = it })
                        }
                        Text("Kalau jalur khusus gagal, koneksi ditahan dan tidak dialihkan ke internet biasa. " +
                            (editExitCheckedAt?.let {
                                "Jalur keluar terakhir dicek pukul $it. " }
                                ?: "Jalur keluar belum dicek. ") +
                            "Jalur cadangan tidak dipakai dalam mode ini dan akun tanpa jalur khusus ditolak.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text("Grup", style = MaterialTheme.typography.labelLarge)
                        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                            listOf("Utama", "Farm", "Bebas").forEach { g ->
                                McChip(text = g, selected = group == g, onClick = { group = g })
                            }
                        }
                        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Text("Sematkan favorit (tetap siap)", Modifier.weight(1f))
                            Switch(pinned, { want ->
                                val cap = Slots.maxAlive(
                                    this@MainActivity, list.size)
                                if (want && !a.pinned && !pinAllowed(
                                        list.count { it.pinned }, cap, false))
                                    notice(a, plainUiText(pinCapLabel(
                                        list.count { it.pinned }, cap)) +
                                        ". Sematan ditolak.")
                                else pinned = want })
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                            OutlinedButton({ update(move(list, a, -1)) },
                                Modifier.weight(1f).heightIn(min = 48.dp)) { Text("Naik") }
                            OutlinedButton({ update(move(list, a, 1)) },
                                Modifier.weight(1f).heightIn(min = 48.dp)) { Text("Turun") }
                        }
                        TextButton({ editing = null; logFor = a.id }, Modifier.heightIn(min = 48.dp)) { Text("Lihat log") }
                        TextButton({ cookieFor = a.id; editing = null; cookies.launch(arrayOf("*/*")) }, Modifier.heightIn(min = 48.dp)) { Text("Impor cookie") }
                        Text(plainUiText(remember(a.id, tick) { QuotaCache.load(this@MainActivity, a.id) }
                            ?.label() ?: ("Sisa pemakaian belum terbaca — " +
                                quotaReasonLabel(QuotaCache.reason(this@MainActivity, a.id)) +
                                ". Ketuk Buka Usage.")),
                            style = MaterialTheme.typography.bodySmall)
                        TextButton({ editing = null; Recent.mark(this@MainActivity, a.id)
                            Slots.open(this@MainActivity, a, usage = true) }) { Text("Buka Usage") }
                        OutlinedTextField(quota, { quota = it }, label = { Text("Pemakaian % (manual)") })
                        OutlinedTextField(reset, { reset = it }, label = { Text("Reset (YYYY-MM-DD)") })
                        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Text("Auto-approve akun ini saja", Modifier.weight(1f))
                            Switch(auto, { if (it) autoConfirm = a.id else setFlag("auto_${a.id}", false) },
                                Modifier.semantics {
                                    contentDescription = autoApproveSwitchLabel(auto, a.label)
                                    stateDescription = if (auto) "menyala" else "mati" })
                        }
                        TextButton({ confirmDelete = true }, Modifier.heightIn(min = 48.dp)) { Text("Hapus akun", color = MaterialTheme.colorScheme.error) }
                        if (confirmDelete) AlertDialog(
                            onDismissRequest = { confirmDelete = false },
                            title = { Text("Hapus akun ${a.label}?") },
                            text = { Text("Akun, avatar, dan data sisa pemakaian tersimpan dihapus dari app. Sesi di server tidak dihapus.") },
                            confirmButton = { TextButton({ confirmDelete = false
                                topAnchorId = scrollAnchorFallback(
                                    a.id, list.map { it.id },
                                    list.filter { it.id != a.id }
                                        .map { it.id })
                                Avatars.cancelPending(this@MainActivity, a.id, "hapus-akun")
                                update(list.filter { it.id != a.id })
                                flag("cookies_${a.id}").delete()
                                if (identityChangeInvalidates("hapus-akun")) {
                                    Avatars.delete(this@MainActivity, a.id)
                                    QuotaCache.delete(this@MainActivity, a.id)
                                    flag("webstate_${a.id}").delete()
                                    flag("webpos_${a.id}").delete()
                                }
                                runCatching { getSystemService(
                                    android.app.NotificationManager::class.java)
                                    .cancel(doneNotifyTag(a.id), doneNotifyId(a.id)) }
                                Slots.reset(this@MainActivity, a.id, purgeProfile = true)
                                setFlag("auto_${a.id}", false); editing = null },
                                Modifier.heightIn(min = 48.dp)) {
                                Text("Hapus", color = MaterialTheme.colorScheme.error) } },
                            dismissButton = { TextButton({ confirmDelete = false },
                                Modifier.heightIn(min = 48.dp)) { Text("Batal") } })
                    }
                },
                confirmButton = {
                    TextButton(save@{
                        if (newProxy.trim() == "-" && a.type != "none" && !confirmProxyOff) {
                            confirmProxyOff = true; return@save }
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
                            Avatars.cancelPending(this@MainActivity, a.id, "ganti-exit")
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

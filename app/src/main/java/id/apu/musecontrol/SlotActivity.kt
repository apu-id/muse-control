package id.apu.musecontrol

import android.app.Activity
import android.app.ActivityManager
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import java.io.File
import kotlin.random.Random
import android.webkit.CookieManager
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.JavascriptInterface
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.widget.TextView
import androidx.webkit.ProxyConfig
import androidx.webkit.ProxyController
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import org.json.JSONObject
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.URL
import kotlin.concurrent.thread
import java.util.concurrent.atomic.AtomicBoolean

private const val HOME = "https://muse.ai/"
private const val IP_CHECK = "https://ipinfo.io/json"

class Slot0 : SlotActivity()
class Slot1 : SlotActivity()
class Slot2 : SlotActivity()
class Slot3 : SlotActivity()
class Slot4 : SlotActivity()
class Slot5 : SlotActivity()

open class SlotActivity : Activity() {
    private var web: WebView? = null
    private lateinit var root: LinearLayout
    private lateinit var status: TextView

    private val handler = Handler(Looper.getMainLooper())
    private var accountId = ""
    private var accountLabel = ""
    // Host terakhir, ditulis dari UI thread. Bridge JS jalan di thread lain dan
    // WebView.url hanya boleh dibaca dari UI thread (di luar itu exception,
    // dulu ketelan JS sehingga log avatar nol). Bridge cukup baca cache ini.
    @Volatile private var lastHost = ""
    private var avatarBridge: AvatarBridge? = null
    // Unlock video adaptif per akun: fase 0 diam, 1 kirim pesan, 2 tunggu balasan,
    // 3 kirim tes, 4 tunggu hasil. Tiap pesan dikirim sekali; gagal = berhenti.
    private var unlockMode = false
    private var usageMode = false
    private var usageNavTries = 0
    private var unlockPhase = 0
    private var unlockTries = 0
    private var unlockDeadline = 0L
    private var unlockSentAt = 0L
    private var unlockSawBusy = false
    private var lastExit: String? = null
    private val avatarPingLogged = AtomicBoolean(false)

    private val approve = object : Runnable {
        override fun run() {
            val w = web ?: return
            val on = File(filesDir, "auto_on").exists() && File(filesDir, "auto_$accountId").exists()
            if (on && onMuse(w.url)) w.evaluateJavascript(approveJs()) {
                if (it == "true") Events.add(this@SlotActivity, accountId, "approve", accountLabel)
            }
            handler.postDelayed(this, Random.nextLong(4000, 9000))
        }
    }

    /** Judul task Recents selalu keadaan sekarang, tidak nempel
     *  "Cek video jalan" sesudah selesai. */
    private fun setTaskTitle(text: String) {
        runCatching { setTaskDescription(
            ActivityManager.TaskDescription(text)) }
    }

    private fun onMuse(url: String?): Boolean {
        val u = Uri.parse(url ?: return false)
        return u.scheme == "https" && (u.host == "muse.ai" || u.host?.endsWith(".muse.ai") == true)
    }

    private var lastStatus = ""

    private fun report(value: String) {
        if (value == lastStatus) return
        lastStatus = value
        Events.add(this, accountId, "status", value)
    }

    private fun checkStatus(w: WebView) {
        val url = w.url ?: return
        lastHost = Uri.parse(url).host?.lowercase() ?: ""
        if (url.contains("checkpoint") || url.contains("captcha")) report("Captcha")
        else if (!onMuse(url)) report("Mati")
        else w.evaluateJavascript(STATUS_JS) {
            val value = it.trim('"').takeIf { s -> s == "Mati" || s == "Hidup" } ?: "Belum dicek"
            report(value)
            if (value != "Mati") { captureAvatar(w); captureQuota(w) }
        }
    }

    // The site changes pages without reloading, so check repeatedly while visible.
    private val watch = object : Runnable {
        override fun run() {
            val w = web ?: return
            if (w.progress == 100) checkStatus(w)
            handler.postDelayed(this, 5000)
        }
    }

    private var lastAvatarAt = 0L
    private var avatarTries = 0
    private var avatarFailKey = ""
    private var avatarFailStreak = 0
    private var avatarStopped = false
    private var avatarForceRefresh = false
    private var avatarProbes = 0
    private var lastAvatarProbeAt = 0L
    private var lastAvatarJsCode = ""
    private var avatarPendingPrevState = ""

    private val avatarRetry = object : Runnable {
        override fun run() {
            val w = web ?: return
            if (avatarStopped) return
            captureAvatar(w)
        }
    }

    private fun captureAvatar(w: WebView) {
        val now = System.currentTimeMillis()
        lastHost = Uri.parse(w.url ?: "").host?.lowercase() ?: lastHost
        if (!onMuse(w.url)) return
        // Sinkron state: belum ada avatar/refresh eksplisit = capture;
        // selain itu probe state ringan berkala terbatas selama slot
        // terbuka (15 dtk, maks 40x). State sama tidak capture/log.
        val hasCache = Avatars.hasValid(applicationContext, accountId)
        val probe = hasCache && !avatarForceRefresh
        if (probe && !avatarProbeAllowed(avatarProbes, lastAvatarProbeAt, now)) return
        if (!probe && !avatarForceRefresh &&
            Avatars.recentlyChecked(applicationContext, accountId) &&
            now - lastAvatarAt < 3_600_000) return
        if (!probe && avatarTries >= 20) {
            if (now - lastAvatarAt < 120_000) return
            avatarTries = 0
            AppLog.add(applicationContext, "DEBUG", "avatar", accountId, "avatar retry ronde baru")
        }
        val minGap = 8_000L
        if (!probe && now - lastAvatarAt < minGap) {
            handler.removeCallbacks(avatarRetry)
            handler.postDelayed(avatarRetry, minGap - (now - lastAvatarAt))
            return
        }
        lastAvatarAt = now
        if (probe) { avatarProbes++; lastAvatarProbeAt = now } else avatarTries++
        if (!probe) AppLog.add(applicationContext, "DEBUG", "avatar", accountId,
            "avatar capture mulai percobaan $avatarTries")
        runCatching {
            w.evaluateJavascript("window.__mcAvatarMode=" +
                (if (probe) 1 else if (avatarForceRefresh) 2 else 0) +
                ";" + AVATAR_JS) { result ->
                val code = (result ?: "null").trim('"')
                    .replace(Regex("[^A-Za-z0-9._-]"), "").take(70).ifEmpty { "kosong" }
                // Probe berkala: log kode hanya saat berubah, anti spam.
                if (code != lastAvatarJsCode) {
                    lastAvatarJsCode = code
                    AppLog.add(applicationContext, "DEBUG", "avatar", accountId, "avatar js: $code")
                }
            }
        }.onFailure {
            AppLog.add(applicationContext, "WARN", "avatar", accountId,
                "avatar gagal: evaluate-" + it.javaClass.simpleName)
        }
        if (!probe) {
            handler.removeCallbacks(avatarRetry)
            val delay = avatarRetryDelayMs(avatarFailStreak)
            if (delay > 0) handler.postDelayed(avatarRetry, delay)
        }
    }

    private var lastQuotaAt = 0L
    /** Quota dari Settings/Usage akun ini sendiri; tanpa navigasi paksa. */
    private fun captureQuota(w: WebView, force: Boolean = false) {
        val now = System.currentTimeMillis()
        if (!force && now - lastQuotaAt < 15_000) return
        if (force && now - lastQuotaAt < 2_000) return
        if (!onMuse(w.url)) {
            if (usageMode) AppLog.add(applicationContext, "WARN", "quota", accountId,
                "quota belum terbaca: host-salah-" +
                    (Uri.parse(w.url ?: "").host ?: "kosong"))
            return
        }
        lastQuotaAt = now
        runCatching {
            w.evaluateJavascript(QUOTA_JS) { raw ->
                runCatching {
                    val inner = if (raw != null && raw.startsWith("\""))
                        JSONObject("{\"v\":" + raw + "}").getString("v") else raw ?: ""
                    val o = JSONObject(inner)
                    if (o.optInt("ok") == 1) {
                        val q = parseQuotaText(o.optString("text"))
                        if (q != null) {
                            QuotaCache.save(applicationContext, accountId,
                                q.copy(checkedAt = System.currentTimeMillis()))
                            // Kuota terbaca = sesi login terverifikasi:
                            // status kartu ikut Hidup + jam, bukan
                            // "Belum dicek" padahal baru dicek.
                            report("Hidup")
                            AppLog.add(applicationContext, "INFO", "quota", accountId,
                                "quota terbaca ${q.percentUsed}% terpakai, exit ${lastExit ?: "belum dicek"}, proxy ${account.type}")
                        } else {
                            QuotaCache.saveReason(applicationContext, accountId, "persen-tidak-ketemu")
                            AppLog.add(applicationContext, "WARN", "quota", accountId,
                                "quota belum terbaca: persen-tidak-ketemu")
                        }
                    } else {
                        val reason = o.optString("reason", "label-tidak-ketemu")
                        if (reason != "belum-buka-usage" || usageMode) {
                            QuotaCache.saveReason(applicationContext, accountId, reason)
                            AppLog.add(applicationContext, "WARN", "quota", accountId,
                                "quota belum terbaca: $reason")
                        }
                    }
                }
            }
        }
    }

    /** Buka Usage atas tap user: klik Settings lalu Usage, capture sesudahnya. */
    private var lastUsageCode = ""
    private val usageNav = object : Runnable {
        override fun run() {
            val w = web ?: return
            if (!usageMode) return
            val delay = usageNavDelayMs(usageNavTries)
            if (delay < 0) {
                usageMode = false
                QuotaCache.saveReason(applicationContext, accountId, "settings-tidak-ketemu")
                AppLog.add(applicationContext, "WARN", "quota", accountId,
                    "buka usage berhenti: Settings tidak ketemu sesudah $usageNavTries percobaan, buka manual")
                return
            }
            usageNavTries++
            if (!onMuse(w.url)) { handler.postDelayed(this, delay); return }
            w.evaluateJavascript(USAGE_NAV_JS) { raw ->
                val code = (raw ?: "").trim('"')
                if (code != lastUsageCode) AppLog.add(applicationContext, "INFO", "quota", accountId,
                    "buka usage: $code")
                lastUsageCode = code
                captureQuota(w, force = true)
                if (code == "usage-terbuka") {
                    handler.postDelayed({ captureQuota(w, force = true) }, 2500)
                    usageMode = false
                } else handler.postDelayed(this, delay)
            }
        }
    }
    private fun startUsageNav() {
        if (!usageMode) return
        usageNavTries = 0; lastUsageCode = ""
        handler.removeCallbacks(usageNav)
        handler.postDelayed(usageNav, 1500)
    }

    inner class AvatarBridge {
        private fun onMuseCached() = lastHost == "muse.ai" || lastHost.endsWith(".muse.ai")

        @JavascriptInterface fun ping(code: String) {
            if (avatarPingLogged.compareAndSet(false, true))
                AppLog.add(applicationContext, "DEBUG", "avatar", accountId, "avatar bridge ok")
        }

        @JavascriptInterface fun shouldSaveState(state: String, hash: String): Boolean {
            val cleanState = state.filter { it.isLetter() || it == '_' }.take(32)
            val clean = hash.filter { it.isLetterOrDigit() }.take(32)
            val last = Avatars.lastState(applicationContext, accountId)
            val decision = avatarStateDecision(last, cleanState,
                Avatars.hasStateCache(applicationContext, accountId, cleanState),
                clean.isNotEmpty() &&
                    clean == Avatars.srcHash(applicationContext, accountId, cleanState),
                avatarForceRefresh)
            return when (decision) {
                "simpan" -> {
                    avatarPendingPrevState = last
                    Avatars.pendingState(accountId, cleanState)
                    Avatars.pendingSrcHash(accountId, clean)
                    true
                }
                "ganti-cache" -> {
                    // State berubah, file state itu sudah ada: ganti
                    // penunjuk saja, tanpa capture ulang.
                    Avatars.setLastState(applicationContext, accountId, cleanState)
                    AppLog.add(applicationContext, "INFO", "avatar", accountId,
                        "avatar-state-$cleanState")
                    false
                }
                else -> false // sama/lewati: diam, anti spam
            }
        }

        @JavascriptInterface fun fail(code: String) {
            runCatching {
                if (!onMuseCached()) return
                val clean = code.replace(Regex("[^A-Za-z0-9.-]"), "").take(60)
                val key = avatarFailKey(clean)
                avatarFailStreak = if (key == avatarFailKey) avatarFailStreak + 1 else 1
                avatarFailKey = key
                if (avatarRetryDelayMs(avatarFailStreak) < 0) {
                    avatarStopped = true
                    handler.removeCallbacks(avatarRetry)
                    AppLog.add(applicationContext, "WARN", "avatar", accountId,
                        "avatar berhenti ronde ini: $clean x$avatarFailStreak, coba lagi saat slot dibuka ulang")
                } else AppLog.add(applicationContext, "WARN", "avatar", accountId,
                    "avatar gagal: $clean")
            }.onFailure {
                AppLog.add(applicationContext, "WARN", "avatar", accountId,
                    "avatar gagal: bridge-" + it.javaClass.simpleName)
            }
        }

        @JavascriptInterface fun saveData(dataUrl: String) {
            runCatching {
                if (!onMuseCached()) return
                val state = Avatars.pendingStateOf(accountId)
                if (Avatars.saveDataUrl(applicationContext, accountId, dataUrl, state)) {
                    avatarTries = 0; avatarFailStreak = 0; avatarFailKey = ""
                    avatarForceRefresh = false
                    if (state != avatarPendingPrevState) AppLog.add(
                        applicationContext, "INFO", "avatar", accountId, "avatar-state-$state")
                    AppLog.add(applicationContext, "DEBUG", "avatar", accountId, "avatar tersimpan")
                } else AppLog.add(applicationContext, "WARN", "avatar", accountId, "avatar gagal: data")
            }.onFailure {
                AppLog.add(applicationContext, "WARN", "avatar", accountId,
                    "avatar gagal: bridge-" + it.javaClass.simpleName)
            }
        }

        @JavascriptInterface fun saveUrl(url: String) {
            runCatching {
                if (!onMuseCached()) return
                val uri = Uri.parse(url)
                val host = uri.host?.lowercase() ?: return
                // Hanya https publik; unduh lewat proxy akun, jangan pernah direct kalau akun berproxy.
                if (uri.scheme != "https" || host == "localhost" || host.endsWith(".local")) {
                    AppLog.add(applicationContext, "WARN", "avatar", accountId, "avatar gagal: url-ditolak")
                    return
                }
                if (account.type != "none" && forwarder == null) {
                    AppLog.add(applicationContext, "WARN", "avatar", accountId, "avatar gagal: proxy-belum-siap")
                    return
                }
                thread {
                    val ok = runCatching {
                        val conn = if (account.type == "none") URL(url).openConnection()
                            else URL(url).openConnection(Proxy(Proxy.Type.HTTP,
                                InetSocketAddress("127.0.0.1", forwarder!!.port)))
                        conn.connectTimeout = 15000; conn.readTimeout = 15000
                        CookieManager.getInstance().getCookie(url)?.let { conn.setRequestProperty("Cookie", it) }
                        conn.getInputStream().use { input ->
                            val bytes = input.readBytes()
                            Avatars.saveBytes(applicationContext, accountId, bytes,
                                Avatars.pendingStateOf(accountId))
                        }
                    }.getOrDefault(false)
                    if (ok) { avatarTries = 0; avatarFailStreak = 0; avatarFailKey = ""
                        val state = Avatars.lastState(applicationContext, accountId)
                        if (state != avatarPendingPrevState) AppLog.add(
                            applicationContext, "INFO", "avatar", accountId,
                            "avatar-state-$state") }
                    AppLog.add(applicationContext, if (ok) "DEBUG" else "WARN", "avatar", accountId, if (ok) "avatar tersimpan" else "avatar gagal: unduh")
                }
            }.onFailure {
                AppLog.add(applicationContext, "WARN", "avatar", accountId,
                    "avatar gagal: bridge-" + it.javaClass.simpleName)
            }
        }
    }


    private fun unlockLog(msg: String) = AppLog.add(applicationContext, "INFO", "unlock", accountId, msg)

    private var unlockFinalDone = false
    private fun unlockSave() {
        if (unlockPhase != 0) UnlockStateStore.save(applicationContext, accountId,
            UnlockState(unlockPhase, unlockDeadline, unlockSentAt, unlockTries, unlockSawBusy))
    }
    // Deadline tetap hidup walau activity pause: handler main looper jalan
    // selama proses hidup; kalau proses mati, state persisten difinalisasi
    // saat slot/Main dibuka lagi. Hasil final tidak boleh hilang.
    private val unlockDeadlineCheck = object : Runnable {
        override fun run() {
            if (unlockPhase == 0 || unlockFinalDone) return
            if (System.currentTimeMillis() > unlockDeadline) unlockFinish("belum-jelas")
            else scheduleUnlockDeadline()
        }
    }
    private fun scheduleUnlockDeadline() {
        handler.removeCallbacks(unlockDeadlineCheck)
        if (unlockPhase == 0) return
        handler.postDelayed(unlockDeadlineCheck,
            (unlockDeadline - System.currentTimeMillis()).coerceIn(500L, 300_000L))
    }

    private fun unlockFinish(code: String) {
        if (unlockFinalDone) return
        if (unlockPhase == 0 && code != "tanpa-proxy" && code != "proxy-gagal") return
        unlockFinalDone = true
        unlockPhase = 0
        handler.removeCallbacks(unlockPoll)
        handler.removeCallbacks(unlockDeadlineCheck)
        UnlockStateStore.clear(applicationContext, accountId)
        Events.add(applicationContext, accountId, "unlock", code)
        if (!isDestroyed) {
            status.text = "${accountLabel} | " + unlockLabel(code)
            setTaskTitle("$accountLabel · " + unlockLabel(code))
        }
        UnlockQueue.pop(applicationContext, accountId)
        handler.postDelayed({ if (!isDestroyed) home() }, 2500)
    }

    private val unlockPoll = object : Runnable {
        override fun run() {
            val w = web ?: return
            if (unlockPhase == 0) return
            val now = System.currentTimeMillis()
            if (now > unlockDeadline) { unlockFinish("belum-jelas"); return }
            when (unlockPhase) {
                1, 3 -> unlockSend(w)
                2, 4 -> w.evaluateJavascript(UNLOCK_RESULT_JS) { raw ->
                    val code = (raw ?: "").trim('"')
                    when {
                        unlockPhase == 4 && (code == "bisa" || code == "locked-403") -> unlockFinish(code)
                        code == "sibuk" -> { unlockSawBusy = true; unlockSave(); handler.postDelayed(this, 4000) }
                        code == "siap" && (unlockSawBusy || now - unlockSentAt > 20_000) -> {
                            if (unlockPhase == 2) {
                                unlockPhase = 3; unlockTries = 0; unlockSawBusy = false
                                unlockDeadline = now + 60_000
                                unlockSave(); scheduleUnlockDeadline()
                                w.evaluateJavascript(UNLOCK_BASELINE_JS) {}
                                unlockLog("balasan cek selesai, kirim tes video sekali")
                                handler.postDelayed(this, 1000)
                            } else handler.postDelayed(this, 4000)
                        }
                        else -> handler.postDelayed(this, 4000)
                    }
                }
            }
        }
    }

    private fun unlockSend(w: WebView) {
        if (!onMuse(w.url)) { handler.postDelayed(unlockPoll, 3000); return }
        if (lastStatus == "Captcha") { unlockFinish("captcha"); return }
        if (lastStatus == "Mati") { unlockFinish("perlu-login"); return }
        if (lastStatus != "Hidup") { handler.postDelayed(unlockPoll, 3000); return }
        val text = if (unlockPhase == 1) UNLOCK_PHRASE else UNLOCK_TEST
        w.evaluateJavascript(unlockSendJs(JSONObject.quote(text))) { raw ->
            if ((raw ?: "").trim('"') != "terisi") {
                if (++unlockTries >= 2) unlockFinish("composer-tidak-ada")
                else { unlockSave(); handler.postDelayed(unlockPoll, 5000) }
                return@evaluateJavascript
            }
            handler.postDelayed({
                if (unlockPhase == 0) return@postDelayed
                w.evaluateJavascript(UNLOCK_CLICK_JS) { clicked ->
                    if ((clicked ?: "").trim('"') == "terkirim") {
                        unlockSentAt = System.currentTimeMillis()
                        unlockSawBusy = false
                        unlockLog(if (unlockPhase == 1) "pesan cek terkirim sekali" else "tes video terkirim sekali")
                        unlockPhase = if (unlockPhase == 1) 2 else 4
                        unlockDeadline = unlockSentAt + if (unlockPhase == 2) 120_000 else 240_000
                        unlockSave(); scheduleUnlockDeadline()
                        handler.postDelayed(unlockPoll, 4000)
                    } else if (++unlockTries >= 2) unlockFinish("kirim-gagal")
                    else { unlockSave(); handler.postDelayed(unlockPoll, 5000) }
                }
            }, 900)
        }
    }

    private fun unlockStart() {
        if (unlockFinalDone) return
        // Pulihkan state persisten (pause/pindah slot/proses mati). Fase 2/4
        // berarti pesan/tes SUDAH terkirim: lanjut tunggu hasil, jangan kirim ulang.
        if (unlockPhase == 0) UnlockStateStore.load(applicationContext, accountId)?.let { st ->
            unlockPhase = st.phase; unlockDeadline = st.deadline
            unlockSentAt = st.sentAt; unlockTries = st.tries; unlockSawBusy = st.sawBusy
            unlockMode = true
            unlockLog("cek video dipulihkan fase ${st.phase}")
        }
        if (!unlockMode) return
        if (unlockPhase != 0 && System.currentTimeMillis() > unlockDeadline) {
            unlockFinish("belum-jelas"); return
        }
        when {
            account.type == "none" -> { if (unlockPhase == 0) unlockPhase = 1; unlockFinish("tanpa-proxy") }
            lastExit == null -> { if (unlockPhase == 0) unlockPhase = 1; unlockFinish("proxy-gagal") }
            !officialExit(lastExit) -> { if (unlockPhase == 0) unlockPhase = 1; unlockFinish("exit-bukan-resmi") }
            unlockPhase != 0 -> {
                status.text = "${accountLabel} | Cek video jalan…"; setTaskTitle("$accountLabel · Cek video jalan")
                unlockSave(); scheduleUnlockDeadline()
                handler.removeCallbacks(unlockPoll); handler.postDelayed(unlockPoll, 2000)
            }
            else -> {
                unlockPhase = 1; unlockTries = 0
                unlockDeadline = System.currentTimeMillis() + 90_000
                Events.add(this, accountId, "unlock", "jalan")
                unlockLog("cek video mulai, exit resmi")
                status.text = "${accountLabel} | Cek video jalan…"; setTaskTitle("$accountLabel · Cek video jalan")
                unlockSave(); scheduleUnlockDeadline()
                handler.postDelayed(unlockPoll, 4000)
            }
        }
    }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val requested = Account.from(JSONObject(intent.getStringExtra("account")!!))
        // Read the stored account, so a task restored from Recents never uses an outdated proxy.
        val a = runCatching { Store(this).load().firstOrNull { it.id == requested.id } }.getOrNull()
        if (a == null) { finish(); return }
        unlockMode = intent.getBooleanExtra("unlock", false)
        usageMode = intent.getBooleanExtra("usage", false)
        avatarForceRefresh = intent.getBooleanExtra("refreshAvatar", false)
        accountId = a.id
        accountLabel = a.label
        setTaskTitle(a.label)
        account = a
        // Must run before any WebView or CookieManager use in this process.
        runCatching { WebView.setDataDirectorySuffix("acc_" + a.id) }.onFailure { AppLog.add(this, "ERROR", "slot", a.id, "direktori data gagal: ${it.javaClass.simpleName}"); finish(); return }
        AppLog.add(this, "DEBUG", "slot", a.id, "proses slot siap")
        root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; fitsSystemWindows = true
            setBackgroundColor(Color.rgb(16, 15, 20)) }
        status = TextView(this).apply { text = a.label; setPadding(16, 12, 16, 12)
            setTextColor(Color.rgb(242, 239, 247)); textSize = 15f; typeface = Typeface.DEFAULT_BOLD
            maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END }
        val bar = LinearLayout(this).apply { gravity = android.view.Gravity.CENTER_VERTICAL; setPadding(8, 4, 8, 4)
            background = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                intArrayOf(Color.rgb(58, 36, 30), Color.rgb(42, 36, 56), Color.rgb(23, 53, 43))) }
        bar.addView(Button(this, null, android.R.attr.borderlessButtonStyle).apply { text = "‹ Akun"; setTextColor(Color.rgb(255, 181, 155)); setOnClickListener { tick(); home() } })
        bar.addView(status, LinearLayout.LayoutParams(0, -2, 1f))
        bar.addView(Button(this, null, android.R.attr.borderlessButtonStyle).apply {
            text = "↻"; setTextColor(Color.rgb(255, 181, 155)); textSize = 18f
            contentDescription = "Muat ulang halaman"
            setOnClickListener { tick(); web?.reload() }
        })
        root.addView(bar)
        setContentView(root)
        if (a.type == "none") {
            if (unlockMode) { unlockStart(); if (!a.strict) load(a) }
            else if (a.strict) blockExit("akun tanpa proxy") else load(a)
            return
        }
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE) ||
            !WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            AppLog.add(this, "ERROR", "proxy", a.id, "WebView tidak mendukung proxy aman, halaman diblokir")
            status.text = "Diblokir: WebView HP ini tidak mendukung proxy yang aman"
            return
        }
        connect(a)
    }

    private lateinit var account: Account
    private var forwarder: Forwarder? = null
    private var retry: Button? = null
    private val probing = AtomicBoolean(false)

    private var placeholder: android.view.View? = null
    private var webWrap: FrameLayout? = null
    private var loadingOverlay: LinearLayout? = null
    private var loadingText: TextView? = null

    /** Overlay loading di atas WebView: fase tampil sampai first paint /
     *  halaman selesai, tidak pernah hitam kosong. */
    private fun showLoading(phase: String) {
        val wrap = webWrap ?: return
        if (loadingOverlay == null) {
            val d = resources.displayMetrics.density
            val box = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = android.view.Gravity.CENTER
                setPadding((24 * d).toInt(), (24 * d).toInt(), (24 * d).toInt(), (24 * d).toInt())
                setBackgroundColor(Color.rgb(16, 15, 20))
            }
            box.addView(ProgressBar(this))
            loadingText = TextView(this).apply {
                setTextColor(Color.rgb(242, 239, 247)); textSize = 15f
                gravity = android.view.Gravity.CENTER
                setPadding(0, (16 * d).toInt(), 0, 0)
            }
            box.addView(loadingText)
            box.addView(skeleton(this))
            loadingOverlay = box
            wrap.addView(box, FrameLayout.LayoutParams(-1, -1))
        }
        loadingText?.text = phase
        loadingOverlay?.visibility = android.view.View.VISIBLE
    }
    private fun hideLoading() { loadingOverlay?.visibility = android.view.View.GONE }

    private fun showSkeleton(show: Boolean) {
        placeholder?.let { root.removeView(it) }
        placeholder = null
        if (show) placeholder = skeleton(this).also { root.addView(it, LinearLayout.LayoutParams(-1, 0, 1f)) }
    }

    // Reads progress only; does not touch how the page loads.
    private fun trackProgress(w: WebView) {
        val line = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal)
        root.addView(line, 1, LinearLayout.LayoutParams(-1, (3 * resources.displayMetrics.density).toInt()))
        val poll = object : Runnable {
            override fun run() {
                if (web !== w) { root.removeView(line); return }
                line.progress = w.progress
                line.visibility = if (w.progress < 100) android.view.View.VISIBLE else android.view.View.INVISIBLE
                handler.postDelayed(this, if (w.progress < 100) 200L else 1000L)
            }
        }
        handler.post(poll)
    }

    private fun connect(a: Account) {
        showSkeleton(true)
        retry?.let { root.removeView(it) }
        retry = null
        status.text = "Mengecek proxy..."
        showLoading("Mengecek proxy akun ini…")
        val f = Forwarder(a,
            {
                AppLog.add(applicationContext, "WARN", "proxy", a.id, "koneksi lewat proxy gagal: $it")
                if (a.strict || unlockPhase != 0) runOnUiThread { probeExit() }
            },
            { n ->
                AppLog.add(applicationContext, "WARN", "proxy", a.id,
                    "exit pindah ke proxy " + if (n == 1) "cadangan" else "utama")
                // After the page is up, look up and record the new exit.
                runOnUiThread { val current = forwarder; if (web != null && current != null) check(a, current) }
            })
        forwarder = f
        f.start()
        AppLog.add(this, "DEBUG", "proxy", a.id, "mengecek proxy " + proxySummary(a) + ", WebView slot ini lewat forwarder lokal akun ini")
        val config = ProxyConfig.Builder().addProxyRule("http://127.0.0.1:${f.port}").build()
        ProxyController.getInstance().setProxyOverride(config, mainExecutor) { check(a, f) }
    }

    /** Strict mode: two failed probes in a row block the page. */
    private fun probeExit() {
        val f = forwarder ?: return
        if (f.blocked || !probing.compareAndSet(false, true)) return
        thread {
            val dead = !f.healthy() && !f.healthy()
            probing.set(false)
            if (dead) runOnUiThread { if (f === forwarder && !f.blocked) blockExit("proxy tidak bisa dipakai") }
        }
    }
    // Health poll juga jalan selama cek video, bukan cuma mode ketat:
    // proxy abort di tengah cek harus jadi hasil final proxy-gagal.
    private fun healthWanted() = web != null && (account.strict || unlockPhase != 0)

    private val health = object : Runnable {
        override fun run() {
            if (web == null) return
            probeExit()
            handler.postDelayed(this, 30000)
        }
    }

    private fun blockExit(reason: String) {
        showSkeleton(false)
        root.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
        forwarder?.block()
        handler.removeCallbacks(watch)
        handler.removeCallbacks(approve)
        handler.removeCallbacks(health)
        handler.removeCallbacks(avatarRetry)
        handler.removeCallbacks(unlockPoll)
        if (unlockPhase != 0) unlockFinish("proxy-gagal")
        hideLoading()
        web?.let { it.stopLoading(); it.destroy() }
        webWrap?.let { root.removeView(it) }
        webWrap = null; loadingOverlay = null; loadingText = null
        web = null
        AppLog.add(this, "ERROR", "proxy", accountId, "exit diblokir: $reason")
        Events.add(this, accountId, "exit", "diblokir")
        status.text = "Diblokir: $reason"
        if (account.type != "none") showRetry()
    }

    private fun showRetry() {
        if (retry != null) return
        retry = Button(this).apply { text = "Coba lagi"; setTextColor(Color.rgb(74, 23, 0)); background = GradientDrawable().apply { setColor(Color.rgb(255, 181, 155)); cornerRadius = 28f }; setOnClickListener { connect(account) } }
        root.addView(retry)
    }

    private fun check(a: Account, f: Forwarder, attempt: Int = 0) {
        val port = f.port
        thread {
            val result = runCatching {
                val proxy = Proxy(Proxy.Type.HTTP, InetSocketAddress("127.0.0.1", port))
                val c = URL(IP_CHECK).openConnection(proxy)
                c.connectTimeout = 45000
                c.readTimeout = 45000
                val o = JSONObject(c.getInputStream().bufferedReader().readText())
                o.getString("country") + " / " + o.optString("city")
            }
            runOnUiThread {
                if (isDestroyed || f !== forwarder || f.blocked) return@runOnUiThread
                result.exceptionOrNull()?.let { e ->
                    val cls = e.javaClass.simpleName
                    if (proxyRetryable(cls) && attempt < 2) {
                        AppLog.add(this, "WARN", "proxy", a.id,
                            "cek exit: ${proxyErrorLabel(cls)}, coba lagi ${attempt + 1}/2")
                        handler.postDelayed({ if (f === forwarder && !f.blocked) check(a, f, attempt + 1) },
                            if (attempt == 0) 3_000L else 8_000L)
                        return@runOnUiThread
                    }
                    AppLog.add(this, "ERROR", "proxy", a.id, "cek exit: ${proxyErrorLabel(cls)}")
                }
                val exit = result.getOrNull()?.let { if (f.onBackup) "$it (cadangan)" else it }
                lastExit = exit
                if (exit == null && unlockMode) { unlockStart(); return@runOnUiThread }
                if (exit == null && a.strict) { blockExit("cek exit gagal"); return@runOnUiThread }
                Events.add(this, a.id, "exit", exit ?: "proxy gagal")
                if (exit == null) { showSkeleton(false); status.text = "Proxy mati: halaman tidak dimuat"; if (web == null) showRetry() }
                else { status.text = "${a.label} | exit: $exit"; if (web == null) load(a); unlockStart() }
            }
        }
    }

    private fun load(a: Account) {
        showSkeleton(false)
        val w = WebView(this)
        web = w
        // Bridge terdaftar paling awal, sebelum loadUrl apa pun.
        avatarBridge = AvatarBridge()
        w.addJavascriptInterface(avatarBridge!!, "McAvatar")
        AppLog.add(this, "DEBUG", "avatar", a.id, "avatar bridge terdaftar")
        w.settings.javaScriptEnabled = true
        w.settings.domStorageEnabled = true
        if (a.type != "none") {
            w.settings.safeBrowsingEnabled = false
            // WebRTC uses UDP, which would bypass the proxy.
            WebViewCompat.addDocumentStartJavaScript(w,
                "for(const k of ['RTCPeerConnection','webkitRTCPeerConnection'])" +
                "Object.defineProperty(window,k,{value:undefined,configurable:false});", setOf("*"))
        }
        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(w, true)
        w.webViewClient = object : WebViewClient() {
            override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                if (request.isForMainFrame) {
                    AppLog.add(applicationContext, "ERROR", "halaman", accountId, "gagal dimuat, error ${error.errorCode}")
                    showLoading("Halaman gagal dimuat. Ketuk ↻ untuk coba lagi.")
                }
            }
            override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, response: WebResourceResponse) {
                if (request.isForMainFrame) AppLog.add(applicationContext, "WARN", "sesi", accountId, "HTTP ${response.statusCode}")
            }
            override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                AppLog.add(applicationContext, "ERROR", "slot", accountId, "renderer WebView mati (crash=${detail.didCrash()})")
                return false
            }
            override fun onPageStarted(view: WebView, url: String, favicon: android.graphics.Bitmap?) {
                lastHost = Uri.parse(url).host?.lowercase() ?: lastHost
                showLoading("Memuat halaman Muse…")
            }
            override fun onPageFinished(view: WebView, url: String) {
                // First paint selesai: overlay turun, halaman interaktif.
                hideLoading()
                lastHost = Uri.parse(url).host?.lowercase() ?: ""
                // Host only: paths and queries can carry tokens.
                AppLog.add(applicationContext, "DEBUG", "halaman", accountId, "selesai dimuat: ${Uri.parse(url).host}")
                if (onMuse(url)) handler.postDelayed({ if (web === view) captureAvatar(view) }, 2500)
                if (usageMode) startUsageNav()
                else if (onMuse(url)) captureQuota(view)
            }
        }
        w.setBackgroundColor(Color.rgb(16, 15, 20))
        val wrap = FrameLayout(this)
        wrap.addView(w, FrameLayout.LayoutParams(-1, -1))
        webWrap = wrap
        root.addView(wrap, LinearLayout.LayoutParams(-1, 0, 1f))
        showLoading("Memuat halaman Muse…")
        trackProgress(w)
        applyCookies(a.id)
        lastHost = Uri.parse(HOME).host?.lowercase() ?: ""
        w.loadUrl(HOME)
        handler.removeCallbacks(approve)
        handler.postDelayed(approve, 5000)
        handler.removeCallbacks(watch)
        handler.postDelayed(watch, 6000)
        handler.removeCallbacks(health)
        if (a.strict || unlockPhase != 0) handler.postDelayed(health, 30000)
    }

    private fun applyCookies(id: String) {
        val f = File(filesDir, "cookies_$id")
        if (!f.exists()) return
        val result = runCatching {
            val arr = org.json.JSONArray(Store(this).openText(f.readText()))
            val cm = CookieManager.getInstance()
            repeat(arr.length()) { val c = arr.getJSONArray(it); cm.setCookie(c.getString(0), c.getString(1)) }
            cm.flush()
            "${arr.length()} cookie diterapkan"
        }.getOrDefault("Gagal menerapkan cookie")
        f.delete()
        Events.add(this, id, "cookie", result)
    }

    private fun home() {
        setTaskTitle(accountLabel)
        startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() { if (web?.canGoBack() == true) web?.goBack() else home() }
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.getBooleanExtra("usage", false)) { usageMode = true; startUsageNav() }
        if (intent.getBooleanExtra("refreshAvatar", false)) {
            avatarForceRefresh = true; avatarStopped = false
            avatarProbes = 0; lastAvatarProbeAt = 0L
            web?.let { captureAvatar(it) }
        }
        if (intent.getBooleanExtra("unlock", false) && unlockPhase == 0 && !unlockFinalDone) {
            unlockMode = true; unlockStart()
        }
    }
    override fun onResume() {
        super.onResume(); web?.onResume()
        handler.removeCallbacks(watch); handler.postDelayed(watch, 3000)
        handler.removeCallbacks(approve); handler.postDelayed(approve, 5000)
        handler.removeCallbacks(health); if (healthWanted()) handler.post(health)
        handler.removeCallbacks(avatarRetry)
        handler.postDelayed(avatarRetry, 3000)
        if (usageMode) startUsageNav()
        if (unlockPhase != 0) {
            // Deadline dicek duluan saat resume; lewat = hasil final, bukan gantung.
            if (System.currentTimeMillis() > unlockDeadline) unlockFinish("belum-jelas")
            else {
                scheduleUnlockDeadline()
                handler.removeCallbacks(unlockPoll); handler.postDelayed(unlockPoll, 2000)
            }
        }
    }
    override fun onPause() {
        // Poll halaman berhenti, tapi deadline-check TIDAK dimatikan dan state
        // disimpan: hasil final tetap tercatat walau user pindah app/slot.
        unlockSave(); scheduleUnlockDeadline()
        handler.removeCallbacks(unlockPoll); handler.removeCallbacks(avatarRetry); handler.removeCallbacks(usageNav)
        handler.removeCallbacks(health); handler.removeCallbacks(watch)
        handler.removeCallbacks(approve); web?.onPause()
        CookieManager.getInstance().flush(); super.onPause()
    }
    override fun onDestroy() {
        // Slot ditutup user/sistem di tengah cek: finalisasi sekarang,
        // jangan tinggalkan kartu "jalan" dan antrian bulk macet.
        if (unlockPhase != 0 && !unlockFinalDone) unlockFinish("belum-jelas")
        super.onDestroy()
    }
}

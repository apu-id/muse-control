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
import android.webkit.WebSettings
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
import androidx.webkit.WebSettingsCompat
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
class Slot6 : SlotActivity()
class Slot7 : SlotActivity()
class Slot8 : SlotActivity()
class Slot9 : SlotActivity()
class Slot10 : SlotActivity()
class Slot11 : SlotActivity()
class Slot12 : SlotActivity()
class Slot13 : SlotActivity()
class Slot14 : SlotActivity()
class Slot15 : SlotActivity()
class Slot16 : SlotActivity()
class Slot17 : SlotActivity()
class Slot18 : SlotActivity()
class Slot19 : SlotActivity()
class Slot20 : SlotActivity()
class Slot21 : SlotActivity()
class Slot22 : SlotActivity()
class Slot23 : SlotActivity()

open class SlotActivity : Activity() {
    private var web: WebView? = null
    private lateinit var root: LinearLayout
    private lateinit var status: TextView

    private val handler = Handler(Looper.getMainLooper())
    private var accountId = ""
    private var accountLabel = ""
    private var prevAccountId = ""
    private var prevAccountLabel = ""
    private var loadingRetryAttempts = 0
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
    private var openStartedAt = 0L
    private var pageReadyAt = 0L
    private var firstPaintLogged = false
    private var resumed = false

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

    /** Prefetch avatar/kuota mati di metered/hemat baterai/background;
     *  aksi eksplisit user tetap jalan. */
    private fun prefetchOk(explicit: Boolean): Boolean {
        val cm = getSystemService(android.net.ConnectivityManager::class.java)
        val metered = runCatching { cm.isActiveNetworkMetered }
            .getOrDefault(false)
        val powerSave = runCatching {
            getSystemService(android.os.PowerManager::class.java)
                .isPowerSaveMode }.getOrDefault(false)
        return prefetchAllowed(resumed, metered, powerSave, explicit)
    }
    private fun networkUp(): Boolean = runCatching {
        val cm = getSystemService(android.net.ConnectivityManager::class.java)
        cm.activeNetwork != null }.getOrDefault(true)
    /** Identitas berganti (logout/login ulang): avatar/kuota/state
     *  lama invalidasi, jangan wariskan ke orang berikutnya. */
    private fun invalidateIdentityCache(event: String) {
        Avatars.cancelPending(applicationContext, accountId, event)
        if (!identityChangeInvalidates(event)) return
        Avatars.delete(applicationContext, accountId)
        QuotaCache.delete(applicationContext, accountId)
        File(filesDir, "webstate_$accountId").delete()
        File(filesDir, "webpos_$accountId").delete()
        AppLog.add(applicationContext, "INFO", "sesi", accountId,
            "cache identitas diinvalidasi: $event")
    }
    private fun report(value: String) {
        if (value == lastStatus) return
        val prev = lastStatus
        lastStatus = value
        Events.add(this, accountId, "status", value)
        // Mati/Captcha -> Hidup = login ulang, bisa orang lain:
        // cache identitas lama dibuang sebelum capture baru.
        if (value == "Hidup" && prev in listOf("Mati", "Captcha"))
            invalidateIdentityCache("login-ulang")
    }

    private fun checkStatus(w: WebView) {
        val url = w.url ?: return
        lastHost = Uri.parse(url).host?.lowercase() ?: ""
        if (url.contains("checkpoint") || url.contains("captcha")) {
            report("Captcha"); hideLoading()
            status.text = checkpointHelpText(accountLabel)
            status.contentDescription = checkpointHelpText(accountLabel)
        }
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
        if (!prefetchOk(avatarForceRefresh)) return
        val now = System.currentTimeMillis()
        val delay = probeDelayMs(pageReadyAt, now, avatarForceRefresh)
        if (delay > 0) {
            handler.removeCallbacks(avatarRetry)
            handler.postDelayed(avatarRetry, delay); return
        }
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
        if (!prefetchOk(force || usageMode)) return
        val now = System.currentTimeMillis()
        val delay = probeDelayMs(pageReadyAt, now, force || usageMode)
        if (delay > 0) {
            handler.postDelayed({ if (web === w) captureQuota(w) }, delay); return
        }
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
                                q.copy(checkedAt = System.currentTimeMillis(),
                                    checkedElapsed = android.os.SystemClock.elapsedRealtime()))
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
        openStartedAt = System.currentTimeMillis()
        val requested = Account.from(JSONObject(intent.getStringExtra("account")!!))
        // Read the stored account, so a task restored from Recents never uses an outdated proxy.
        val a = runCatching { Store(this).load().firstOrNull { it.id == requested.id } }.getOrNull()
        if (a == null) { finish(); return }
        unlockMode = intent.getBooleanExtra("unlock", false)
        usageMode = intent.getBooleanExtra("usage", false)
        avatarForceRefresh = intent.getBooleanExtra("refreshAvatar", false)
        accountId = a.id
        accountLabel = a.label
        prevAccountId = intent.getStringExtra("prevAccountId") ?: ""
        prevAccountLabel = intent.getStringExtra("prevAccountLabel") ?: ""
        // Process death/rotasi: state tersimpan akun lain ditolak,
        // jangan pulihkan sesi/cache akun sebelumnya ke slot ini.
        if (state != null) {
            val savedId = state.getString("accountId") ?: ""
            if (slotIdentityDecision(savedId, a.id, false) ==
                "tolak-beda-akun") {
                AppLog.add(this, "ERROR", "slot", a.id,
                    "state tersimpan beda akun ditolak, cold jujur")
                File(filesDir, "webstate_${a.id}").delete()
                File(filesDir, "webpos_${a.id}").delete()
            }
        }
        setTaskTitle(a.label)
        account = a
        trimDiskCache(a.id)
        // Must run before any WebView or CookieManager use in this process.
        runCatching { WebView.setDataDirectorySuffix("acc_" + a.id) }.onFailure { AppLog.add(this, "ERROR", "slot", a.id, "direktori data gagal: ${it.javaClass.simpleName}"); finish(); return }
        AppLog.add(this, "DEBUG", "slot", a.id, "proses slot siap")
        root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; fitsSystemWindows = true
            setBackgroundColor(materialYouColor(this@SlotActivity, "background")) }
        status = TextView(this).apply { text = a.label
            contentDescription = "Akun ${a.label}"
            accessibilityLiveRegion = android.view.View.ACCESSIBILITY_LIVE_REGION_POLITE
            setPadding(16, 12, 16, 12)
            setTextColor(materialYouColor(this@SlotActivity, "onSurface")); textSize = 15f; typeface = Typeface.DEFAULT_BOLD
            maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END }
        val bar = LinearLayout(this).apply { gravity = android.view.Gravity.CENTER_VERTICAL; setPadding(8, 4, 8, 4)
            setBackgroundColor(materialYouColor(this@SlotActivity, "surface")) }
        bar.addView(Button(this, null, android.R.attr.borderlessButtonStyle).apply { text = "‹ Akun"
            contentDescription = "Kembali ke daftar akun dari ${a.label}"; minHeight = (48 * resources.displayMetrics.density).toInt(); setTextColor(materialYouColor(this@SlotActivity, "primary")); setOnClickListener { tick(); home() } })
        bar.addView(status, LinearLayout.LayoutParams(0, -2, 1f))
        bar.addView(Button(this, null, android.R.attr.borderlessButtonStyle).apply {
            text = "↻"; minHeight = (48 * resources.displayMetrics.density).toInt(); minWidth = (48 * resources.displayMetrics.density).toInt(); setTextColor(materialYouColor(this@SlotActivity, "primary")); textSize = 18f
            contentDescription = "Muat ulang halaman"
            setOnClickListener { tick()
                AppLog.add(this@SlotActivity, "INFO", "halaman", accountId,
                    "refresh-alasan: manual")
                web?.reload() }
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
    private var retryStop: Button? = null
    private var retryDefer: Button? = null
    private val probing = AtomicBoolean(false)

    private var placeholder: android.view.View? = null
    private var webWrap: FrameLayout? = null
    private var loadingOverlay: LinearLayout? = null
    private var loadingText: TextView? = null
    private var loadingActions: LinearLayout? = null
    private var loadingLogin: Button? = null
    private var loadingRetry: Button? = null
    private var loadingCancel: Button? = null
    private var loadingDefer: Button? = null
    /** Satu aksi utama menonjol, sisanya sekunder polos: timeout
     *  belum pasti tidak mendorong login ulang sekuat coba lagi. */
    private fun styleTimeoutButton(b: Button?, primary: Boolean) {
        b ?: return
        if (primary) {
            b.background = GradientDrawable().apply {
                setColor(materialYouColor(this@SlotActivity, "primary"))
                cornerRadius = 28f }
            b.setTextColor(materialYouColor(this@SlotActivity, "onPrimary"))
            b.elevation = 2f
        } else {
            b.background = GradientDrawable().apply {
                setColor(Color.TRANSPARENT); cornerRadius = 28f }
            b.setTextColor(materialYouColor(this@SlotActivity, "primary"))
            b.elevation = 0f
        }
    }
    private fun applyTimeoutEmphasis(cause: String) {
        val primary = timeoutPrimaryAction(cause)
        styleTimeoutButton(loadingRetry, primary == "coba-lagi")
        styleTimeoutButton(loadingLogin, primary == "login-ulang")
        styleTimeoutButton(loadingCancel, false)
    }
    private var loadingCause = ""
    // Umumkan sekali per perubahan: sebab sama tanpa pulih di
    // antaranya diam; pulih lalu gagal lagi diumumkan lagi.
    private var lastTimeoutAnnouncedCause: String? = null
    private var timeoutRecovered = true
    private var retryCountdownUntil = 0L
    private var retryPending: Runnable? = null
    private var retryAction: (() -> Unit)? = null
    private var exitRetryAttempts = 0
    private val retryCountdownTick = object : Runnable {
        override fun run() {
            // Sisa dari jam monotonik: benar sesudah app latar.
            // Countdown tampil hanya kalau retry terjadwal.
            val remain = retryCountdownRemaining(retryCountdownUntil,
                android.os.SystemClock.elapsedRealtime())
            if (!retryCountdownVisible(retryPending != null, remain))
                return
            val label = retryCountdownLabel(remain,
                maxOf(loadingRetryAttempts, exitRetryAttempts))
            // Visual saja: contentDescription tidak diubah per
            // tick, TalkBack cuma dengar awal+akhir (liveRegion
            // polite tidak spam tiap hitungan).
            status.text = "$accountLabel | $label"
            loadingText?.text = label
            handler.postDelayed(this, 250L)
        }
    }
    /** Backoff terjadwal otomatis + hitung mundur angka lebar
     *  tetap. Selalu ada Coba sekarang / Berhenti-Batal / Tunda,
     *  semua 48dp aktif selama countdown, tanpa tekanan waktu.
     *  Retry satu akun tidak mengunci app/akun lain. */
    private fun startRetryCountdown(backoffMs: Long, action: () -> Unit) {
        cancelRetryCountdown()
        retryAction = action
        retryCountdownUntil =
            android.os.SystemClock.elapsedRealtime() + backoffMs
        val announce = retryCountdownAnnounce("awal")
        status.contentDescription = announce
        loadingText?.contentDescription = announce
        // Tick visual berikutnya jangan diumumkan: liveRegion
        // mati selama countdown, nyala lagi di akhir/tunda.
        status.accessibilityLiveRegion =
            android.view.View.ACCESSIBILITY_LIVE_REGION_NONE
        loadingText?.accessibilityLiveRegion =
            android.view.View.ACCESSIBILITY_LIVE_REGION_NONE
        loadingActions?.visibility = android.view.View.VISIBLE
        loadingRetry?.apply {
            visibility = android.view.View.VISIBLE
            isEnabled = true; text = retryNowLabel()
            contentDescription = retryNowLabel() +
                " memuat akun $accountLabel, tanpa menunggu hitung mundur"
        }
        retry?.apply {
            isEnabled = true; text = retryNowLabel()
            contentDescription = retryNowLabel() +
                " cek exit akun $accountLabel, tanpa menunggu hitung mundur"
        }
        loadingDefer?.visibility = android.view.View.VISIBLE
        retryDefer?.visibility = android.view.View.VISIBLE
        loadingCancel?.apply {
            isEnabled = true
            text = retryStopLabel(prevAccountLabel.ifBlank { null })
            contentDescription = text
        }
        retryStop?.apply { isEnabled = true }
        val task = Runnable { runRetryNow() }
        retryPending = task
        handler.post(retryCountdownTick)
        handler.postDelayed(task, backoffMs)
    }
    /** Coba sekarang / countdown habis: umumkan akhir sekali. */
    private fun runRetryNow() {
        val action = retryAction ?: return
        retryPending?.let { handler.removeCallbacks(it) }
        retryPending = null; retryAction = null
        handler.removeCallbacks(retryCountdownTick)
        retryCountdownUntil = 0L
        loadingDefer?.visibility = android.view.View.GONE
        retryDefer?.visibility = android.view.View.GONE
        status.accessibilityLiveRegion =
            android.view.View.ACCESSIBILITY_LIVE_REGION_POLITE
        loadingText?.accessibilityLiveRegion =
            android.view.View.ACCESSIBILITY_LIVE_REGION_POLITE
        val announce = retryCountdownAnnounce("akhir")
        status.contentDescription = announce
        loadingText?.contentDescription = announce
        timeoutRecovered = true
        action()
    }
    /** Tunda: batalkan jadwal otomatis, tetap di layar gagal,
     *  coba manual kapan saja. Bukan tekanan waktu. */
    private fun deferRetry() {
        if (retryPending == null) return
        cancelRetryCountdown()
        val msg = retryCountdownAnnounce("tunda") ?: return
        status.text = "$accountLabel | $msg"
        status.contentDescription = msg
        loadingText?.text = msg
        loadingText?.contentDescription = msg
        loadingRetry?.apply {
            isEnabled = retryAllowedForCause(loadingCause,
                loadingRetryAttempts)
            text = if (isEnabled) "Coba lagi" else "Coba lagi habis"
        }
        retry?.apply {
            isEnabled = loadingRetryAllowed(exitRetryAttempts)
            text = if (isEnabled) "Coba lagi" else "Coba lagi habis"
        }
    }
    private fun cancelRetryCountdown() {
        retryPending?.let { handler.removeCallbacks(it) }
        retryPending = null; retryAction = null
        handler.removeCallbacks(retryCountdownTick)
        retryCountdownUntil = 0L
        loadingDefer?.visibility = android.view.View.GONE
        retryDefer?.visibility = android.view.View.GONE
        status.accessibilityLiveRegion =
            android.view.View.ACCESSIBILITY_LIVE_REGION_POLITE
        loadingText?.accessibilityLiveRegion =
            android.view.View.ACCESSIBILITY_LIVE_REGION_POLITE
    }
    private var loadingStartedAt = 0L
    private var loadingFinished = true
    private val loadingTimeout = Runnable {
        if (skeletonTimedOut(loadingStartedAt,
                android.os.SystemClock.elapsedRealtime(), loadingFinished)) {
            val cause = loadingTimeoutCause(networkUp(),
                lastExit != null, lastStatus.ifEmpty { null },
                account.type != "none")
            loadingCause = cause
            // Retry sudah terjadwal: countdown + Coba sekarang/
            // Batal/Tunda tetap tampil, timeout tidak menimpanya.
            if (retryPending != null) {
                loadingActions?.visibility = android.view.View.VISIBLE
                loadingRetry?.apply {
                    visibility = android.view.View.VISIBLE
                    isEnabled = true; text = retryNowLabel() }
                loadingDefer?.visibility = android.view.View.VISIBLE
                return@Runnable
            }
            // Belum pasti/sesi: tawarkan login ulang, bukan vonis.
            // Sebab tidak sembuh sendiri tidak di-retry: sesi
            // kedaluwarsa/checkpoint tombol coba lagi disembunyikan.
            loadingLogin?.visibility =
                if (cause in listOf("belum-pasti", "sesi-kedaluwarsa"))
                    android.view.View.VISIBLE else android.view.View.GONE
            loadingRetry?.visibility =
                if (retryAllowedForCause(cause, loadingRetryAttempts))
                    android.view.View.VISIBLE else android.view.View.GONE
            loadingCancel?.apply {
                isEnabled = true
                text = retryStopLabel(prevAccountLabel.ifBlank { null })
                contentDescription = text
            }
            val msg = loadingTimeoutText(accountLabel, cause,
                prevAccountLabel.ifBlank { null })
            // Sekali per perubahan: tick sama diam, pulih lalu
            // gagal sebab beda/sama diumumkan lagi.
            if (timeoutAnnounceOnce(lastTimeoutAnnouncedCause, cause,
                    timeoutRecovered)) {
                lastTimeoutAnnouncedCause = cause
                timeoutRecovered = false
                status.text = msg
                status.contentDescription = msg
                loadingText?.text = msg
                loadingText?.contentDescription = msg
            }
            loadingActions?.visibility = android.view.View.VISIBLE
            applyTimeoutEmphasis(cause)
            AppLog.add(this, "WARN", "halaman", accountId,
                "skeleton timeout sebab=$cause, coba lagi/batal ditampilkan")
            if (account.type != "none" && web == null) showRetry()
        }
    }
    private fun armLoadingTimeout() {
        if (loadingFinished || loadingStartedAt == 0L) {
            loadingStartedAt = android.os.SystemClock.elapsedRealtime()
            loadingFinished = false
        }
        handler.removeCallbacks(loadingTimeout)
        handler.postDelayed(loadingTimeout, SKELETON_TIMEOUT_MS)
    }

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
                setBackgroundColor(materialYouColor(this@SlotActivity, "background"))
            }
            box.addView(ProgressBar(this))
            loadingText = TextView(this).apply {
                accessibilityLiveRegion =
                    android.view.View.ACCESSIBILITY_LIVE_REGION_POLITE
                setTextColor(materialYouColor(this@SlotActivity, "onSurface")); textSize = 15f
                gravity = android.view.Gravity.CENTER
                setPadding(0, (16 * d).toInt(), 0, 0)
            }
            box.addView(loadingText)
            loadingActions = LinearLayout(this).apply {
                // Vertikal: nama batal tujuan utuh font besar,
                // tombol tidak saling desak/elipsis.
                orientation = LinearLayout.VERTICAL
                gravity = android.view.Gravity.CENTER
                visibility = android.view.View.GONE
                loadingRetry = Button(this@SlotActivity).apply {
                    text = "Coba lagi"
                    contentDescription = "Coba lagi memuat akun $accountLabel"
                    minHeight = (48 * d).toInt()
                    // Lebar minimum tetap: label countdown/coba
                    // sekarang tidak menggeser tombol/kartu.
                    minWidth = (220 * d).toInt(); maxLines = 1
                    setOnClickListener { tick()
                        // Selama countdown tombol ini = Coba sekarang.
                        if (retryPending != null) {
                            runRetryNow(); return@setOnClickListener }
                        if (!retryAllowedForCause(loadingCause,
                                loadingRetryAttempts)) {
                            text = if (loadingCause in listOf(
                                    "sesi-kedaluwarsa", "checkpoint"))
                                "Login ulang dulu" else "Coba lagi habis"
                            isEnabled = false
                            return@setOnClickListener }
                        val backoff = retryBackoffMs(loadingRetryAttempts)
                        loadingRetryAttempts++
                        // Countdown terjadwal; Coba sekarang/Batal/
                        // Tunda selalu bisa ketuk selama menunggu.
                        startRetryCountdown(backoff) {
                            loadingFinished = true
                            handler.removeCallbacks(loadingTimeout)
                            if (account.type != "none" && web == null)
                                connect(account) else web?.reload()
                            if (retryAllowedForCause(loadingCause,
                                    loadingRetryAttempts)) {
                                isEnabled = true; text = "Coba lagi"
                            } else {
                                isEnabled = false
                                text = "Coba lagi habis"
                            }
                        } } }
                addView(loadingRetry)
                loadingLogin = Button(this@SlotActivity).apply {
                    text = "Login ulang"
                    contentDescription = "Login ulang akun $accountLabel"
                    minHeight = (48 * d).toInt()
                    visibility = android.view.View.GONE
                    setOnClickListener { tick()
                        cancelRetryCountdown()
                        loadingFinished = true
                        handler.removeCallbacks(loadingTimeout)
                        web?.loadUrl(HOME) } }
                addView(loadingLogin)
                loadingCancel = Button(this@SlotActivity).apply {
                    // Nama tujuan utuh font besar: boleh 2 baris,
                    // tidak elipsis.
                    maxLines = cancelLabelMaxLines(
                        resources.configuration.fontScale)
                    ellipsize = null
                    text = retryStopLabel(prevAccountLabel.ifBlank { null })
                    contentDescription = text
                    minHeight = (48 * d).toInt()
                    // Selalu bisa ketuk, termasuk selama backoff.
                    isEnabled = true
                    setOnClickListener { tick(); cancelMove() } }
                addView(loadingCancel)
                loadingDefer = Button(this@SlotActivity).apply {
                    text = retryDeferLabel()
                    contentDescription = retryDeferLabel() +
                        ", coba manual kapan saja tanpa tekanan waktu"
                    minHeight = (48 * d).toInt()
                    minWidth = (220 * d).toInt(); maxLines = 1
                    visibility = android.view.View.GONE
                    isEnabled = true
                    setOnClickListener { tick(); deferRetry() } }
                addView(loadingDefer)
            }
            box.addView(loadingActions)
            box.addView(skeleton(this, accountLabel, lastStatusLine(),
                runCatching { Avatars.load(applicationContext, accountId) }
                    .getOrNull()))
            loadingOverlay = box
            wrap.addView(box, FrameLayout.LayoutParams(-1, -1))
        }
        loadingText?.text = phase
        // Countdown terjadwal: jangan timpa pengumuman awal
        // TalkBack dengan fase/tick berikutnya.
        if (retryPending == null)
            loadingText?.contentDescription = phase
        else loadingActions?.visibility = android.view.View.VISIBLE
        loadingOverlay?.visibility = android.view.View.VISIBLE
        armLoadingTimeout()
    }
    private fun hideLoading() {
        // Pulih: retry terjadwal tidak relevan lagi, batalkan
        // biar tidak reload dobel; countdown hilang bersamanya.
        cancelRetryCountdown()
        timeoutRecovered = true
        loadingFinished = true; loadingStartedAt = 0L
        handler.removeCallbacks(loadingTimeout)
        loadingActions?.visibility = android.view.View.GONE
        loadingOverlay?.visibility = android.view.View.GONE
    }

    private fun showSkeleton(show: Boolean) {
        placeholder?.let { root.removeView(it) }
        placeholder = null
        if (show) {
            placeholder = skeleton(this, accountLabel, lastStatusLine(),
                runCatching { Avatars.load(applicationContext, accountId) }
                    .getOrNull()).also {
                root.addView(it, LinearLayout.LayoutParams(-1, 0, 1f)) }
            armLoadingTimeout()
        }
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
        retryStop?.let { root.removeView(it) }
        retryStop = null
        retryDefer?.let { root.removeView(it) }
        retryDefer = null
        status.text = "${a.label} | Mengecek proxy…"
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
        webWrap = null; loadingOverlay = null; loadingText = null; loadingActions = null
        loadingRetry = null; loadingLogin = null; loadingCancel = null; loadingDefer = null
        web = null
        AppLog.add(this, "ERROR", "proxy", accountId, "exit diblokir: $reason")
        Events.add(this, accountId, "exit", "diblokir")
        status.text = "Diblokir: $reason"
        if (account.type != "none") showRetry()
    }

    private fun showRetry() {
        if (retry != null) return
        // Retry exit berbatas + backoff hitung mundur, bukan ketuk
        // beruntun tanpa batas; Berhenti selalu bisa, akun lain
        // tidak terkunci.
        retry = Button(this).apply {
            text = if (loadingRetryAllowed(exitRetryAttempts))
                "Coba lagi" else "Coba lagi habis"
            isEnabled = loadingRetryAllowed(exitRetryAttempts)
            minHeight = (48 * resources.displayMetrics.density).toInt()
            minWidth = (220 * resources.displayMetrics.density).toInt()
            maxLines = 1
            setTextColor(materialYouColor(this@SlotActivity, "onPrimary"))
            background = GradientDrawable().apply {
                setColor(materialYouColor(this@SlotActivity, "primary"))
                cornerRadius = 28f }
            setOnClickListener {
                // Selama countdown tombol ini = Coba sekarang.
                if (retryPending != null) {
                    runRetryNow(); return@setOnClickListener }
                if (!loadingRetryAllowed(exitRetryAttempts)) {
                    text = "Coba lagi habis"; isEnabled = false
                    return@setOnClickListener
                }
                val backoff = retryBackoffMs(exitRetryAttempts)
                exitRetryAttempts++
                startRetryCountdown(backoff) { connect(account) }
            }
        }
        root.addView(retry)
        retryStop = Button(this).apply {
            text = retryStopLabel(prevAccountLabel.ifBlank { null })
            contentDescription = text
            minHeight = (48 * resources.displayMetrics.density).toInt()
            isEnabled = true
            setOnClickListener { tick(); cancelMove() }
        }
        root.addView(retryStop)
        retryDefer = Button(this).apply {
            text = retryDeferLabel()
            contentDescription = retryDeferLabel() +
                ", coba manual kapan saja tanpa tekanan waktu"
            minHeight = (48 * resources.displayMetrics.density).toInt()
            minWidth = (220 * resources.displayMetrics.density).toInt()
            maxLines = 1
            visibility = android.view.View.GONE
            isEnabled = true
            setOnClickListener { tick(); deferRetry() }
        }
        root.addView(retryDefer)
        // Retry sudah terjadwal (cek exit otomatis) sebelum
        // tombol ini dibuat: tampilkan jalan keluarnya juga.
        if (retryPending != null) {
            retry?.apply { isEnabled = true; text = retryNowLabel() }
            retryDefer?.visibility = android.view.View.VISIBLE
        }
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
                        exitRetryAttempts = attempt + 1
                        startRetryCountdown(retryBackoffMs(attempt)) {
                            if (f === forwarder && !f.blocked)
                                check(a, f, attempt + 1)
                        }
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
        w.setBackgroundColor(materialYouColor(this, "background"))
        web = w
        // Bridge terdaftar paling awal, sebelum loadUrl apa pun.
        avatarBridge = AvatarBridge()
        w.addJavascriptInterface(avatarBridge!!, "McAvatar")
        AppLog.add(this, "DEBUG", "avatar", a.id, "avatar bridge terdaftar")
        // Optimasi WebView aman (webViewPerfProfile): hardware accel di
        // manifest, HTTP cache + service worker situs (LOAD_DEFAULT),
        // DOM storage/database per data-directory akun ini, renderer
        // penting saat foreground dan waived saat tersembunyi (cache
        // akun lain tidak rebutan), pre-raster terbatas 1 WebView/slot.
        w.settings.javaScriptEnabled = true
        w.settings.domStorageEnabled = true
        @Suppress("DEPRECATION") w.settings.databaseEnabled = true
        w.settings.cacheMode = WebSettings.LOAD_DEFAULT
        w.settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
        w.settings.mediaPlaybackRequiresUserGesture = false
        w.settings.setSupportZoom(true)
        w.settings.builtInZoomControls = true
        w.settings.displayZoomControls = false
        w.settings.textZoom = 100
        runCatching { w.setRendererPriorityPolicy(
            WebView.RENDERER_PRIORITY_IMPORTANT, true) }
        if (WebViewFeature.isFeatureSupported(WebViewFeature.OFF_SCREEN_PRERASTER))
            runCatching { WebSettingsCompat.setOffscreenPreRaster(w.settings, true) }
        if (a.type == "none") {
            if (WebViewFeature.isFeatureSupported(WebViewFeature.SAFE_BROWSING_ENABLE))
                runCatching { WebSettingsCompat.setSafeBrowsingEnabled(w.settings, true) }
        } else {
            // Safe Browsing lookup tidak lewat proxy akun: matikan di akun
            // proxy biar tidak bypass/bocor; mixed-never + fail-closed tetap.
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
                AppLog.add(applicationContext, "ERROR", "slot", accountId,
                    "renderer WebView mati (crash=${detail.didCrash()}), buat ulang")
                // Buat ulang WebView akun ini saja; slot lain tidak disentuh.
                handler.post {
                    runCatching { saveWebState(view) }
                    webWrap?.let { root.removeView(it) }
                    webWrap = null; loadingOverlay = null; loadingText = null; loadingActions = null
                    runCatching { view.destroy() }; web = null
                    status.text = "$accountLabel | Renderer mati, memuat ulang…"
                    load(account)
                }
                return true
            }
            override fun onPageStarted(view: WebView, url: String, favicon: android.graphics.Bitmap?) {
                lastHost = Uri.parse(url).host?.lowercase() ?: lastHost
                showLoading("Memuat halaman ${a.label}…")
            }
            override fun onPageFinished(view: WebView, url: String) {
                // Logout/ganti exit: instance WebView lama dihancurkan,
                // jangan tampilkan sesi/akun lama berkedip.
                if (url.contains("logout", true) || url.contains("signout", true)) {
                    AppLog.add(applicationContext, "INFO", "sesi", accountId,
                        "logout terdeteksi, WebView instance dihancurkan")
                    invalidateIdentityCache("logout")
                    report("Mati")
                    handler.removeCallbacksAndMessages(null)
                    view.stopLoading(); view.destroy(); web = null
                    status.text = "$accountLabel | Logout, buka lagi dari daftar"
                    return
                }
                // First paint selesai: overlay turun, halaman interaktif.
                hideLoading()
                loadingRetryAttempts = 0
                exitRetryAttempts = 0
                cancelRetryCountdown()
                pageReadyAt = System.currentTimeMillis()
                if (!firstPaintLogged) {
                    firstPaintLogged = true
                    AppLog.add(applicationContext, "INFO", "halaman", accountId,
                        "buka slot cold selesai ${pageReadyAt - openStartedAt}ms")
                }
                saveWebState(view)
                lastHost = Uri.parse(url).host?.lowercase() ?: ""
                // Host only: paths and queries can carry tokens.
                AppLog.add(applicationContext, "DEBUG", "halaman", accountId, "selesai dimuat: ${Uri.parse(url).host}")
                if (onMuse(url)) handler.postDelayed({ if (web === view) captureAvatar(view) }, 8500)
                if (usageMode) startUsageNav()
                else if (onMuse(url)) captureQuota(view)
            }
        }
        w.setBackgroundColor(materialYouColor(this, "background"))
        val wrap = FrameLayout(this)
        wrap.addView(w, FrameLayout.LayoutParams(-1, -1))
        webWrap = wrap
        root.addView(wrap, LinearLayout.LayoutParams(-1, 0, 1f))
        showLoading("Memuat halaman ${a.label}…")
        trackProgress(w)
        // Preconnect muse.ai LEWAT forwarder proxy akun ini (CONNECT
        // tunnel, tanpa bypass): DNS+TLS upstream hangat sebelum load.
        if (a.type != "none") forwarder?.let { f -> thread {
            runCatching {
                java.net.Socket("127.0.0.1", f.port).use { sock ->
                    sock.soTimeout = 8000
                    sock.getOutputStream().write(
                        "CONNECT muse.ai:443 HTTP/1.1\r\nHost: muse.ai:443\r\n\r\n"
                            .toByteArray())
                    sock.getInputStream().read(ByteArray(256))
                }
                AppLog.add(applicationContext, "DEBUG", "proxy", a.id,
                    "preconnect muse.ai lewat proxy ok")
            }
        } }
        applyCookies(a.id)
        lastHost = Uri.parse(HOME).host?.lowercase() ?: ""
        // Renderer/proses mati sebelumnya: pulihkan state+scroll+URL akun
        // ini dari simpanan; gagal = HOME. Alasan load selalu dilog.
        val hadState = File(filesDir, "webstate_${a.id}").exists()
        val restored = restoreWebState(w)
        AppLog.add(this, "INFO", "halaman", a.id,
            "refresh-alasan: " + if (restored) "pulihkan-state"
            else if (hadState) "proses-mati-pulih-gagal-cold" else "cold-pertama" +
            " routing=" + routingKey(a.id, a.type, a.host, a.port)
                .substringBefore("|") + " exit-sendiri")
        if (!restored) w.loadUrl(HOME)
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

    /** Status+exit terakhir akun ini buat skeleton timeout. */
    private fun lastStatusLine(): String {
        val events = runCatching { Events.read(applicationContext) }
            .getOrDefault(emptyList())
        val st = events.lastOrNull { it[1] == accountId && it[2] == "status" }
        val ex = events.lastOrNull { it[1] == accountId && it[2] == "exit" }
        return listOfNotNull(
            st?.let { statusLabel(it[3]) + " " + it[0] },
            ex?.let { "exit " + it[3] }).joinToString(" · ")
    }
    /** Batal pindah: kembali akun sebelumnya utuh lewat Main
     *  (slot proses ini tidak boleh memanggil Slots.open, map-nya
     *  kosong dan bisa membunuh slot lain). */
    private fun cancelMove() {
        cancelRetryCountdown()
        setTaskTitle(accountLabel)
        val intent = Intent(this, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (prevAccountId.isNotBlank() && prevAccountId != accountId)
            intent.putExtra("reopenAccountId", prevAccountId)
        startActivity(intent)
    }
    private fun home() {
        cancelRetryCountdown()
        setTaskTitle(accountLabel)
        startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    /** Cap disk cache per profil akun (64MB), file cache tertua dulu.
     *  Hanya folder Cache profil akun ini, sebelum WebView dibuat;
     *  cookie/state/sesi tidak disentuh. Folder tidak ada = diam. */
    private fun trimDiskCache(id: String) {
        runCatching {
            val base = filesDir.parentFile ?: return
            val roots = listOf(File(base, "app_webview_acc_$id"),
                File(base, "app_webview/acc_$id"))
            for (rootDir in roots) {
                if (!rootDir.isDirectory) continue
                // Hanya folder cache murni di dalam profil ini;
                // storage sesi/login (Cookies/Local Storage/IndexedDB/
                // Service Worker/dll) tidak pernah dihapus, symlink
                // keluar profil ditolak.
                val rootCanon = rootDir.canonicalPath
                val files = rootDir.walkTopDown().filter { f ->
                    f.isFile && diskCachePathSafe(f.path) &&
                        runCatching { f.canonicalPath.startsWith(rootCanon) }
                            .getOrDefault(false) }.toList()
                var excess = diskCacheTrimBytes(files.sumOf { it.length() })
                if (excess <= 0) continue
                var deleted = 0
                for (f in files.sortedBy { it.lastModified() }) {
                    if (excess <= 0) break
                    val len = f.length()
                    if (f.delete()) { excess -= len; deleted++ }
                }
                AppLog.add(this, "INFO", "slot", id,
                    "disk cache profil dirapikan ke cap ${DISK_CACHE_CAP_MB}MB, $deleted file lama dihapus")
            }
        }
    }
    /** Simpan state/scroll/URL per akun (file di data app, tanpa isi
     *  halaman/cookie): renderer mati tidak mulai dari nol. */
    private fun saveWebState(w: WebView) {
        runCatching {
            val bundle = Bundle()
            w.saveState(bundle)
            val out = java.io.ByteArrayOutputStream()
            android.os.Parcel.obtain().apply {
                bundle.writeToParcel(this, 0)
                out.write(marshall()); recycle()
            }
            File(filesDir, "webstate_$accountId").writeBytes(out.toByteArray())
            File(filesDir, "webpos_$accountId").writeText(
                listOf(w.url ?: "", w.scrollX, w.scrollY).joinToString("\n"))
        }
    }
    private fun restoreWebState(w: WebView): Boolean {
        val stateFile = File(filesDir, "webstate_$accountId")
        val posFile = File(filesDir, "webpos_$accountId")
        if (!stateFile.exists()) return false
        return runCatching {
            val parcel = android.os.Parcel.obtain()
            val bytes = stateFile.readBytes()
            parcel.unmarshall(bytes, 0, bytes.size); parcel.setDataPosition(0)
            val bundle = Bundle.CREATOR.createFromParcel(parcel)
            parcel.recycle()
            val backForward = w.restoreState(bundle)
            val pos = if (posFile.exists()) posFile.readLines() else emptyList()
            val url = pos.getOrNull(0).orEmpty()
            if (backForward == null && onMuse(url)) {
                w.loadUrl(url)
                val sx = pos.getOrNull(1)?.toIntOrNull() ?: 0
                val sy = pos.getOrNull(2)?.toIntOrNull() ?: 0
                handler.postDelayed({ w.scrollTo(sx, sy) }, 1500)
            } else if (backForward == null) return@runCatching false
            true
        }.getOrElse {
            // Webstate format lama/rusak: buang, cold jujur, jangan
            // loop gagal pulih tiap buka. Sesi cookie tidak disentuh.
            stateFile.delete(); posFile.delete()
            AppLog.add(applicationContext, "WARN", "halaman", accountId,
                "webstate lama/rusak dibuang, cold")
            false
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() { home() } // Back selalu ke daftar akun
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        // Kunci identitas: intent akun lain ke slot hidup ditolak,
        // cache/sesi akun ini tidak pernah tampil buat akun lain.
        val requestedId = runCatching {
            Account.from(JSONObject(intent.getStringExtra("account")!!)).id
        }.getOrNull() ?: ""
        if (slotIdentityDecision(accountId, requestedId, web != null) ==
            "tolak-beda-akun") {
            AppLog.add(applicationContext, "ERROR", "slot", accountId,
                "intent beda akun ditolak di slot hidup, kembali daftar")
            home(); return
        }
        setIntent(intent)
        prevAccountId = intent.getStringExtra("prevAccountId") ?: prevAccountId
        prevAccountLabel = intent.getStringExtra("prevAccountLabel")
            ?: prevAccountLabel
        // Keluar-masuk slot/pindah akun: WebView cache hidup = tampil apa
        // adanya, JANGAN reload/connect/cek proxy ulang.
        val kind = slotOpenKind(true, web != null, web?.url)
        AppLog.add(this, "INFO", "slot", accountId,
            "buka slot $kind" + if (kind == "cache-hit") " tanpa reload" else "")
        openStartedAt = System.currentTimeMillis()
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
        super.onResume(); resumed = true
        // Countdown latar: sisa monotonik dihitung ulang; lewat
        // waktu = jalan sekarang, belum = tick visual lanjut.
        if (retryPending != null) {
            if (retryCountdownRemaining(retryCountdownUntil,
                    android.os.SystemClock.elapsedRealtime()) <= 0L)
                runRetryNow()
            else handler.post(retryCountdownTick)
        }
        forwarder?.backgroundPaused = false // resume eksplisit membuka dial
        web?.onResume()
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
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        web?.let { saveWebState(it) }
        // Slot background + memori rendah: usir diri sendiri (state sudah
        // disimpan, buka lagi pulih tanpa mulai nol). Foreground aman.
        if (!resumed && level >=
            android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW &&
            unlockPhase == 0) {
            AppLog.add(this, "WARN", "slot", accountId,
                "Ditangguhkan memori rendah (trim $level), sesi tetap")
            handler.removeCallbacksAndMessages(null)
            web?.let { it.stopLoading(); it.onPause(); it.destroy() }; web = null
            finish()
        }
    }
    override fun onPause() {
        resumed = false
        forwarder?.backgroundPaused = true // dial baru ditahan, socket tetap
        web?.let { saveWebState(it) }
        // Poll halaman berhenti, tapi deadline-check TIDAK dimatikan dan state
        // disimpan: hasil final tetap tercatat walau user pindah app/slot.
        unlockSave(); scheduleUnlockDeadline()
        handler.removeCallbacks(unlockPoll); handler.removeCallbacks(avatarRetry); handler.removeCallbacks(usageNav)
        handler.removeCallbacks(health); handler.removeCallbacks(watch)
        handler.removeCallbacks(approve)
        // Background: auto-approve/polling/media pause semua.
        web?.evaluateJavascript(
            "document.querySelectorAll('video,audio').forEach(m=>m.pause())", null)
        web?.onPause()
        CookieManager.getInstance().flush(); super.onPause()
    }
    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString("accountId", accountId)
        outState.putString("prevAccountId", prevAccountId)
        outState.putString("prevAccountLabel", prevAccountLabel)
        web?.let { saveWebState(it) }
    }
    override fun onConfigurationChanged(
        newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        // Rotasi background: jangan relayout/sentuh UI, simpan state
        // saja; foreground WebView menyesuaikan ukuran sendiri.
        if (!resumed) web?.let { saveWebState(it) }
    }
    override fun onDestroy() {
        cancelRetryCountdown()
        // Slot ditutup user/sistem di tengah cek: finalisasi sekarang,
        // jangan tinggalkan kartu "jalan" dan antrian bulk macet.
        if (unlockPhase != 0 && !unlockFinalDone) unlockFinish("belum-jelas")
        web?.let { saveWebState(it); it.stopLoading(); it.destroy() }
        web = null
        super.onDestroy()
    }
}

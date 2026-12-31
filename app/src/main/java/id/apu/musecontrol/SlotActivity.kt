package id.apu.musecontrol

import android.app.Activity
import android.app.ActivityManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import android.os.Build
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
import android.webkit.HttpAuthHandler
import android.webkit.WebChromeClient
import android.webkit.PermissionRequest
import android.webkit.GeolocationPermissions
import android.webkit.ValueCallback
import android.webkit.URLUtil
import android.webkit.ServiceWorkerClient
import android.webkit.ServiceWorkerController
import android.webkit.WebStorage
import android.Manifest
import android.app.AlertDialog
import android.content.ContentValues
import android.provider.MediaStore
import android.provider.Settings
import android.content.pm.PackageManager
import android.widget.Toast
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
import java.net.HttpURLConnection
import java.net.URL
import kotlin.concurrent.thread
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.Semaphore
import java.util.concurrent.ConcurrentHashMap
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.IntentFilter
import android.media.ExifInterface
import androidx.core.app.NotificationCompat
import androidx.core.content.FileProvider
import android.media.AudioManager
import android.media.AudioDeviceInfo
import android.os.StatFs
import android.os.Environment
import android.view.View
import java.io.IOException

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
    companion object { @Volatile var suffixAccountId = ""
        private val downloadSlots = Semaphore(2) }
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
    private data class PendingPerm(val request: PermissionRequest,
        val resources: Array<String>, val accountId: String, val accountLabel: String,
        val epoch: Int = 0)
    private val permQueue = ArrayDeque<PendingPerm>()
    private var permDialogActive = false
    private var activePerm: PendingPerm? = null
    private var permDialog: AlertDialog? = null
    // Loop4: auto-stop background menaikkan epoch; grant dialog
    // lama sesudahnya kalah race, tidak menghidupkan mic/kamera.
    private var mediaEpoch = 0
    private var mediaIndicator: TextView? = null
    private val grantedMedia = mutableSetOf<String>()
    private var filePathCallback: ValueCallback<Array<Uri>>? = null
    private var fileCallbackAccountId = ""
    private var fileCallbackAccountLabel = ""
    private data class DownloadJob(val id: Int, val url: String, val ua: String?,
        val cd: String?, val mime: String?, val accountId: String, val label: String)
    private val downloadCancel = ConcurrentHashMap<Int, AtomicBoolean>()
    // Loop17 jeda manual per unduhan, menang atas otomatis.
    private val downloadManualPaused =
        ConcurrentHashMap<Int, AtomicBoolean>()
    private val downloadJobs = ConcurrentHashMap<Int, DownloadJob>()
    // Loop19 bar unduhan in-app satu slot aksi + restart aging.
    private val downloadRestart =
        java.util.Collections.synchronizedSet(mutableSetOf<Int>())
    // Loop20 job unduhan aktif buat hitungan bar satu.
    private val downloadActiveIds =
        java.util.Collections.synchronizedSet(mutableSetOf<Int>())
    @Volatile private var downloadUiJobId = -1
    @Volatile private var downloadUiState = ""
    @Volatile private var downloadUiDone = 0L
    @Volatile private var downloadUiTotal = 0L
    @Volatile private var downloadUiPausedSince = 0L
    private var downloadBar: LinearLayout? = null
    private var downloadBarText: TextView? = null
    private var downloadPauseBtn: Button? = null
    private var downloadCancelBtn: Button? = null
    private var downloadReceiver: BroadcastReceiver? = null
    // Picker/izin/pengaturan eksternal bukan background beneran.
    // 0.7.0.0.9: hitungan, bukan boolean — picker + dialog izin
    // bisa tumpang tindih; satu yang balik tidak boleh menghapus
    // tanda yang lain (itu yang bikin onStop/onPause membekukan
    // slot di tengah upload/chat = "sering putus").
    private var externalDepth = 0
    private var externalReason = ""
    private var externalSince = 0L
    private val expectingExternal: Boolean get() = externalDepth > 0
    // File picker sudah balik, salinan cache + unggahan halaman
    // jalan: cleanup/background tidak boleh menyentuhnya.
    @Volatile private var uploadPreparing = false
    private fun expectExternal(reason: String) {
        externalDepth++; externalReason = reason
        externalSince = android.os.SystemClock.elapsedRealtime()
        AppLog.add(this, "INFO", "slot", accountId,
            "keluar sementara ($reason) akun $accountLabel, slot/chat/upload tidak diputus")
    }
    private fun externalReturned(reason: String) {
        val heldMs = android.os.SystemClock.elapsedRealtime() - externalSince
        externalDepth = (externalDepth - 1).coerceAtLeast(0)
        AppLog.add(this, "INFO", "slot", accountId,
            "balik dari $reason sesudah ${heldMs}ms, sisa keluar=$externalDepth, " +
            "halaman tidak dimuat ulang")
    }
    private var suaraSaja = false
    private val mediaWatch = object : Runnable {
        override fun run() {
            if (grantedMedia.isNotEmpty()) {
                refreshMediaPermissions(); updateMediaIndicator()
                handler.postDelayed(this, 5000)
            }
        }
    }

    private var lastApproveSkipLogAt = 0L
    private var lastApproveSkipReason = ""
    /** Poll auto-approve jalan selama slot/proses hidup, termasuk
     *  latar (akun tidak dibuka tetap bisa approve). Berhenti saat
     *  destroy/logout; toggle off = poll ringan tanpa klik.
     *  Interval latar lebih renggang anti boros. */
    private val approve = object : Runnable {
        override fun run() {
            if (isDestroyed || !identityValid) return
            val w = web
            val on = autoApproveEffective(
                File(filesDir, "auto_on").exists(),
                File(filesDir, "auto_$accountId").exists())
            if (on && w != null && onMuse(w.url))
                w.evaluateJavascript(approveJs()) { raw ->
                    if (raw == "\"clicked\"")
                        Events.add(this@SlotActivity, accountId,
                            "approve", accountLabel)
                    else approveSkipReason(raw)?.let { reason ->
                        // Diagnostik teredaksi anti spam: alasan
                        // sama maksimal sekali per 5 menit.
                        val now = System.currentTimeMillis()
                        if (reason != lastApproveSkipReason ||
                                now - lastApproveSkipLogAt > 300_000) {
                            lastApproveSkipReason = reason
                            lastApproveSkipLogAt = now
                            AppLog.add(applicationContext, "WARN",
                                "approve", accountId,
                                "kartu approval dilewati: $reason")
                        }
                    }
                }
            handler.postDelayed(this,
                if (resumed) Random.nextLong(4000, 9000) else 15_000)
        }
    }

    /** Judul task Recents selalu keadaan sekarang, tidak nempel
     *  "Cek video jalan" sesudah selesai. */
    private fun setTaskTitle(text: String) {
        runCatching { setTaskDescription(
            ActivityManager.TaskDescription(text)) }
    }

    private fun museOrigin(origin: String?): Boolean {
        val u = Uri.parse(origin ?: return false)
        return u.scheme == "https" && (u.host == "muse.ai" || u.host?.endsWith(".muse.ai") == true)
    }
    private fun permLabel(resources: Array<String>): String = resources.map {
        if (it == PermissionRequest.RESOURCE_AUDIO_CAPTURE) "mikrofon" else "kamera"
    }.distinct().joinToString(" + ")
    /** Rute suara sekarang, ditampilkan apa adanya (tidak dipaksa
     *  pindah): Bluetooth > headset kabel > speaker. */
    private fun audioRouteLabel(): String = runCatching {
        val am = getSystemService(AudioManager::class.java)
        val outs = am.getDevices(AudioManager.GET_DEVICES_OUTPUTS).toList()
        when {
            outs.any { it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO ||
                it.type == AudioDeviceInfo.TYPE_BLE_HEADSET } -> "Bluetooth"
            outs.any { it.type == AudioDeviceInfo.TYPE_WIRED_HEADSET ||
                it.type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES ||
                it.type == AudioDeviceInfo.TYPE_USB_HEADSET } -> "headset"
            am.isSpeakerphoneOn -> "speaker"
            else -> "speaker/earpiece HP"
        }
    }.getOrDefault("tidak terbaca")
    private fun updateMediaIndicator() {
        val relay = if (::account.isInitialized && account.type != "none") " · relay" else ""
        val route = if (PermissionRequest.RESOURCE_AUDIO_CAPTURE in grantedMedia)
            " · suara ${audioRouteLabel()}" else ""
        val labels = grantedMedia.map {
            (if (it == PermissionRequest.RESOURCE_AUDIO_CAPTURE) "● Mic " else "● Kamera ") +
                accountLabel + relay + route
        }
        mediaIndicator?.apply {
            text = labels.joinToString(" ")
            visibility = if (labels.isEmpty()) android.view.View.GONE else android.view.View.VISIBLE
            contentDescription = if (labels.isEmpty()) "" else
                "${labels.joinToString(" dan ")} diizinkan untuk akun $accountLabel"
        }
    }
    private fun refreshMediaPermissions() {
        val revoked = grantedMedia.filter { r ->
            val perm = if (r == PermissionRequest.RESOURCE_AUDIO_CAPTURE)
                Manifest.permission.RECORD_AUDIO else Manifest.permission.CAMERA
            checkSelfPermission(perm) != PackageManager.PERMISSION_GRANTED }
        if (revoked.isEmpty()) return
        grantedMedia.removeAll(revoked.toSet()); updateMediaIndicator()
        // Cabut di tengah sesi: track halaman dihentikan sekarang,
        // bukan indikator doang yang turun sementara call jalan terus.
        stopMediaTracks()
        AppLog.add(this, "WARN", "izin", accountId,
            "izin ${permLabel(revoked.toTypedArray())} dicabut di luar untuk akun $accountLabel, turun tenang")
        Toast.makeText(this,
            "Izin ${permLabel(revoked.toTypedArray())} akun $accountLabel dicabut, call berhenti. Akun tetap bisa dipakai.",
            Toast.LENGTH_LONG).show()
    }
    private fun grantPerm(pending: PendingPerm, resources: Array<String>) {
        // Izin per-app tidak kebawa: grant WebView hanya akun peminta ini.
        if (pending.accountId != accountId || pending.epoch != mediaEpoch) {
            denyPerm(pending, false); return }
        if (resources.isEmpty()) { denyPerm(pending, true); return }
        pending.request.grant(resources)
        grantedMedia.addAll(resources); updateMediaIndicator()
        runCatching { File(filesDir, "busy_$accountId")
            .writeText("call") }
        handler.removeCallbacks(mediaWatch); handler.postDelayed(mediaWatch, 5000)
        if (PermissionRequest.RESOURCE_AUDIO_CAPTURE in resources)
            AppLog.add(this, "INFO", "izin", pending.accountId,
                "rute suara akun ${pending.accountLabel}: ${audioRouteLabel()}")
        AppLog.add(this, "INFO", "izin", pending.accountId,
            "${permLabel(resources)} muse.ai diizinkan untuk akun ${pending.accountLabel}")
        finishPermDialog()
    }
    private fun stopMediaTracks() {
        web?.evaluateJavascript(
            "document.querySelectorAll('video,audio').forEach(m=>{" +
            "try{m.srcObject&&m.srcObject.getTracks().forEach(t=>t.stop())}catch(e){}" +
            "try{m.pause()}catch(e){}})", null)
    }
    /** Background beneran: kamera/mik berhenti, indikator bersih.
     *  Balik foreground user mulai call lagi dari halaman. */
    private fun stopMediaForBackground() {
        mediaEpoch++
        // Dialog izin yang masih antre/terbuka kalah dari auto-stop:
        // ditolak + ditutup, bukan grant sesudah balik foreground.
        permQueue.forEach { runCatching { it.request.deny() } }
        permQueue.clear()
        activePerm?.let { runCatching { it.request.deny() } }
        activePerm = null; permDialogActive = false
        permDialog?.dismiss(); permDialog = null
        if (grantedMedia.isEmpty()) return
        val labels = permLabel(grantedMedia.toTypedArray())
        stopMediaTracks(); grantedMedia.clear(); updateMediaIndicator()
        if (!uploadPreparing) runCatching {
            File(filesDir, "busy_$accountId").delete() }
        handler.removeCallbacks(mediaWatch)
        AppLog.add(this, "INFO", "izin", accountId,
            "$labels akun $accountLabel dihentikan saat background")
        Toast.makeText(this,
            "$labels akun $accountLabel berhenti di background. Mulai lagi dari call.",
            Toast.LENGTH_LONG).show()
    }
    private fun denyPerm(pending: PendingPerm, offerSettings: Boolean) {
        runCatching { pending.request.deny() }
        AppLog.add(this, "WARN", "izin", pending.accountId,
            "${permLabel(pending.resources)} ditolak untuk akun ${pending.accountLabel}")
        if (!offerSettings || isDestroyed || isFinishing) { finishPermDialog(); return }
        AlertDialog.Builder(this)
            .setTitle("Izin ${permLabel(pending.resources)} belum aktif")
            .setMessage("Akun ${pending.accountLabel} tetap bisa dipakai tanpa izin ini. " +
                "Kalau mau call, aktifkan izin Muse Control di Pengaturan Android, lalu coba lagi.")
            .setPositiveButton("Buka Pengaturan") { _, _ ->
                expectExternal("pengaturan-izin"); runCatching { startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:$packageName"))) }
                finishPermDialog()
            }
            .setNegativeButton("Nanti") { _, _ -> finishPermDialog() }
            .setOnCancelListener { finishPermDialog() }
            .show()
    }
    private fun finishPermDialog() {
        permDialogActive = false; activePerm = null; permDialog = null
        handler.post { processPermQueue() }
    }
    private fun processPermQueue() {
        if (permDialogActive || isDestroyed || isFinishing) return
        val pending = permQueue.removeFirstOrNull() ?: return
        permDialogActive = true; activePerm = pending
        val missing = pending.resources.mapNotNull { r -> when (r) {
            PermissionRequest.RESOURCE_AUDIO_CAPTURE -> Manifest.permission.RECORD_AUDIO
            PermissionRequest.RESOURCE_VIDEO_CAPTURE -> Manifest.permission.CAMERA
            else -> null } }.filter {
                checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED
            }.toTypedArray()
        val wantedNow = if (suaraSaja) pending.resources.filter {
            it == PermissionRequest.RESOURCE_AUDIO_CAPTURE }.toTypedArray()
            else pending.resources
        val missingNow = missing.filter { perm ->
            wantedNow.any { r -> perm == when (r) {
                PermissionRequest.RESOURCE_AUDIO_CAPTURE -> Manifest.permission.RECORD_AUDIO
                else -> Manifest.permission.CAMERA } } }.toTypedArray()
        if (missingNow.isEmpty()) { suaraSaja = false; grantPerm(pending, wantedNow); return }
        // Izin hanya pas dibutuhkan, penjelasan menyebut akun asal dulu.
        // Tolak kamera tidak membunuh suara: ada jalan "Suara saja".
        val both = pending.resources.size > 1
        val dlg = AlertDialog.Builder(this)
            .setTitle("Izinkan ${permLabel(pending.resources)}?")
            .setMessage("muse.ai akun ${pending.accountLabel} meminta ${permLabel(pending.resources)} " +
                "untuk call. Izin Android berlaku untuk Muse Control, tapi hanya diteruskan " +
                "ke muse.ai akun ini saat diminta. Lokasi tetap ditolak." +
                if (both) " Kamera boleh ditolak, suara tetap jalan." else "")
            .setPositiveButton(if (both) "Keduanya" else "Lanjut") { _, _ ->
                suaraSaja = false; expectExternal("dialog-izin-android")
                requestPermissions(missing, 4101) }
            .setNegativeButton("Tidak") { _, _ -> suaraSaja = false; denyPerm(pending, false) }
            .setOnCancelListener { suaraSaja = false; denyPerm(pending, false) }
        if (both) dlg.setNeutralButton("Suara saja") { _, _ ->
            suaraSaja = true; expectExternal("dialog-izin-android")
            if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED) {
                suaraSaja = false
                grantPerm(pending, arrayOf(PermissionRequest.RESOURCE_AUDIO_CAPTURE))
            } else requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 4101)
        }
        permDialog = dlg.show()
    }
    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode != 4101) return
        externalReturned("dialog-izin-android")
        val pending = activePerm ?: return
        val pool = if (suaraSaja) pending.resources.filter {
            it == PermissionRequest.RESOURCE_AUDIO_CAPTURE }.toTypedArray()
            else pending.resources
        suaraSaja = false
        val granted = pool.filter { r ->
            val perm = when (r) {
                PermissionRequest.RESOURCE_AUDIO_CAPTURE -> Manifest.permission.RECORD_AUDIO
                PermissionRequest.RESOURCE_VIDEO_CAPTURE -> Manifest.permission.CAMERA
                else -> null
            }
            perm != null && checkSelfPermission(perm) == PackageManager.PERMISSION_GRANTED
        }.toTypedArray()
        if (granted.isNotEmpty()) grantPerm(pending, granted) else denyPerm(pending, true)
    }
    @Deprecated("file picker WebView")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != 4102) return
        externalReturned("file-picker")
        val cb = filePathCallback; val ownerId = fileCallbackAccountId
        val ownerLabel = fileCallbackAccountLabel
        filePathCallback = null; fileCallbackAccountId = ""; fileCallbackAccountLabel = ""
        if (cb == null) {
            AppLog.add(this, "WARN", "upload", ownerId,
                "hasil file picker datang tanpa callback (sebab putus: callback-hilang)")
            return
        }
        // Hasil picker hanya balik ke akun asal yang memintanya.
        if (ownerId != accountId || web == null) {
            AppLog.add(this, "WARN", "upload", ownerId,
                "hasil file picker ditolak, akun asal $ownerLabel sudah tidak aktif " +
                "(sebab putus: akun-asal-tidak-aktif)")
            cb.onReceiveValue(null); return
        }
        val uris = when {
            resultCode != RESULT_OK || data == null -> null
            data.clipData != null -> Array(data.clipData!!.itemCount) { data.clipData!!.getItemAt(it).uri }
            data.data != null -> arrayOf(data.data!!)
            else -> null
        }
        if (uris == null) {
            AppLog.add(this, "INFO", "upload", accountId,
                "file picker dibatalkan user akun $ownerLabel, halaman/chat tetap jalan")
            cb.onReceiveValue(null); return
        }
        if (!pickerCopyAllowed(uris.size, 0)) {
            AppLog.add(this, "WARN", "upload", accountId,
                "file picker melebihi batas 20 file akun $ownerLabel, " +
                "unggahan dibatalkan (sebab putus: picker-cap)")
            Toast.makeText(this, "Maksimal 20 file sekali pilih untuk $ownerLabel",
                Toast.LENGTH_LONG).show(); cb.onReceiveValue(null); return
        }
        // Semua file disalin ke cache akun ini dulu: URI picker asli
        // tidak pernah diteruskan (grant-nya tidak persisten dan
        // tidak kebawa akun lain), foto dibuang EXIF GPS/waktu/zona.
        // Gagal salin/strip = batal jujur, bukan unggah mentah.
        // 0.7.0.0.9: salin di thread latar — mp4 besar disalin di UI
        // thread membekukan slot (halaman/chat terlihat putus dan
        // picker dibuka ulang). Callback WebView dipanggil sekali
        // di UI thread sesudah salinan siap; cleanup cache ditahan
        // selama persiapan biar file baru tidak ikut terhapus cap.
        uploadPreparing = true
        pickerCancel.set(false); pickerDoneFiles = 0
        pickerText?.text = pickerProgressLabel(0, uris.size, ownerLabel)
        pickerText?.contentDescription = pickerText?.text
        pickerBar?.visibility = android.view.View.VISIBLE
        val pickedAt = android.os.SystemClock.elapsedRealtime()
        thread(isDaemon = true) {
            var copiedTotal = 0L
            val copiedFiles = mutableListOf<File>()
            var lastShownPercent = 0
            // Loop6 persen per byte: total dari OpenableColumns;
            // ada yang tak diketahui = fallback persen file.
            val pickerTotalBytes = uris.sumOf { uri ->
                runCatching {
                    contentResolver.query(uri, arrayOf(
                        android.provider.OpenableColumns.SIZE),
                        null, null, null)?.use { c ->
                        if (c.moveToFirst() && !c.isNull(0))
                            c.getLong(0) else -1L } ?: -1L
                }.getOrDefault(-1L) }
            val pickerBytesKnown = pickerTotalBytes > 0 &&
                uris.all { uri -> runCatching {
                    contentResolver.query(uri, arrayOf(
                        android.provider.OpenableColumns.SIZE),
                        null, null, null)?.use { c ->
                        c.moveToFirst() && !c.isNull(0) &&
                            c.getLong(0) >= 0 } ?: false
                }.getOrDefault(false) }
            val cleaned = uris.map { uri ->
                val type = contentResolver.getType(uri) ?: ""
                runCatching {
                    val dir = File(cacheDir, "upload_clean/$accountId").apply { mkdirs() }
                    val ext = type.substringAfter('/').substringBefore(';')
                        .replace(Regex("[^A-Za-z0-9]"), "").ifBlank { "bin" }
                    val tmp = File(dir, "up_${System.nanoTime()}.$ext")
                    try {
                        contentResolver.openInputStream(uri)?.use { inp ->
                            tmp.outputStream().use { out ->
                                val buf = ByteArray(64 * 1024)
                                while (true) {
                                    if (pickerCancel.get())
                                        error("picker-batal")
                                    val n = inp.read(buf); if (n < 0) break
                                    copiedTotal += n
                                    if (!pickerCopyAllowed(uris.size, copiedTotal))
                                        error("picker-cap-50mb")
                                    out.write(buf, 0, n)
                                    // Persen byte monoton, throttle
                                    // tonggak sama, batal berhenti.
                                    if (pickerBytesKnown &&
                                            !pickerCancel.get()) {
                                        val bp = pickerPercentMonotonic(
                                            lastShownPercent,
                                            pickerBytePercent(
                                                copiedTotal,
                                                pickerTotalBytes) ?: 0)
                                        if (pickerProgressShouldUpdate(
                                                lastShownPercent, bp)) {
                                            val ms = pickerMilestone(
                                                lastShownPercent, bp)
                                            lastShownPercent = bp
                                            runOnUiThread {
                                                pickerText?.text =
                                                    pickerCombinedProgressLabelMb(
                                                        pickerDoneFiles,
                                                        uris.size,
                                                        copiedTotal,
                                                        pickerTotalBytes,
                                                        ownerLabel)
                                                pickerText?.contentDescription =
                                                    pickerText?.text
                                                if (ms != null)
                                                    pickerText?.text?.let {
                                                        pickerText?.announceForAccessibility(it) } } } }
                                } } } ?: error("baca file gagal")
                    } catch (e: Exception) { tmp.delete(); throw e }
                    if (type.startsWith("image/")) runCatching {
                        val ex = ExifInterface(tmp.absolutePath)
                        listOf(ExifInterface.TAG_GPS_LATITUDE, ExifInterface.TAG_GPS_LONGITUDE,
                            ExifInterface.TAG_GPS_LATITUDE_REF, ExifInterface.TAG_GPS_LONGITUDE_REF,
                            ExifInterface.TAG_GPS_ALTITUDE, ExifInterface.TAG_GPS_TIMESTAMP,
                            ExifInterface.TAG_DATETIME_ORIGINAL, ExifInterface.TAG_DATETIME,
                            "OffsetTime", "OffsetTimeOriginal", "OffsetTimeDigitized")
                            .forEach { ex.setAttribute(it, null) }
                        ex.saveAttributes()
                    }
                    copiedFiles.add(tmp)
                    pickerDoneFiles++
                    val pct = pickerPercent(pickerDoneFiles, uris.size)
                    if (pickerProgressShouldUpdate(lastShownPercent, pct)) {
                        val milestone = pickerMilestone(lastShownPercent, pct)
                        lastShownPercent = pct
                        runOnUiThread {
                            pickerText?.text = pickerProgressLabel(
                                pickerDoneFiles, uris.size, ownerLabel)
                            pickerText?.contentDescription = pickerText?.text
                            if (milestone != null)
                                pickerText?.text?.let { label ->
                                    pickerText?.announceForAccessibility(label) } } }
                    FileProvider.getUriForFile(this, "$packageName.logs", tmp)
                }.onFailure { e ->
                    AppLog.add(applicationContext, "ERROR", "upload", accountId,
                        "salin file picker gagal akun $ownerLabel: " +
                        "${e.javaClass.simpleName} (sebab putus: salin-file-gagal)")
                }.getOrNull()
            }
            runOnUiThread {
                uploadPreparing = false
                pickerBar?.visibility = android.view.View.GONE
                if (pickerCancel.get()) {
                    // Batal bukan error: salinan cache parsial
                    // dibersihkan (sumber user tidak disentuh),
                    // tidak terkirim, draft/chat utuh, tanpa retry.
                    thread(isDaemon = true) {
                        copiedFiles.forEach { runCatching { it.delete() } } }
                    val msg = pickerCancelLabel(pickerDoneFiles,
                        uris.size, ownerLabel)
                    AppLog.add(applicationContext, "INFO", "upload",
                        accountId, msg)
                    Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
                    status.contentDescription = msg
                    status.announceForAccessibility(msg)
                    runCatching { cb.onReceiveValue(null) }
                    return@runOnUiThread
                }
                if (isDestroyed || web == null || ownerId != accountId) {
                    AppLog.add(applicationContext, "WARN", "upload", accountId,
                        "slot mati sebelum file siap akun $ownerLabel " +
                        "(sebab putus: slot-mati-saat-salin)")
                    runCatching { cb.onReceiveValue(null) }; return@runOnUiThread
                }
                if (cleaned.any { it == null }) {
                    Toast.makeText(this, "File gagal disiapkan aman (salin/EXIF), unggahan dibatalkan",
                        Toast.LENGTH_LONG).show(); cb.onReceiveValue(null); return@runOnUiThread
                }
                // Renderer WebView proses terpisah: beri izin baca
                // eksplisit ke URI salinan, tanpa itu unggahan bisa
                // gagal diam-diam dan halaman minta picker lagi.
                cleaned.filterNotNull().forEach { u ->
                    runCatching { grantUriPermission(packageName, u,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION) } }
                AppLog.add(this, "INFO", "upload", accountId,
                    "file picker kembali ke akun $ownerLabel: ${uris.size} file siap " +
                    "${android.os.SystemClock.elapsedRealtime() - pickedAt}ms, " +
                    "EXIF lokasi dibuang, halaman tidak dimuat ulang")
                cb.onReceiveValue(cleaned.filterNotNull().toTypedArray())
            }
        }
    }


    /** Cap cache unggahan: maks 20 file / 50MB, tertua dulu;
     *  sisa parsial >1 jam dibuang. Hanya cache app sendiri. */
    /** Cleanup numpang momen yang sudah ada (buka slot, hasil
     *  picker, unduhan selesai/gagal, background), jalan di
     *  thread latar: tidak ada timer/polling khusus, UI tidak
     *  menanggung walk cache. */
    private fun cleanupLater() {
        // Jangan hapus salinan yang baru disiapkan/ditunggu halaman:
        // cap cache yang menghapus file upload aktif = unggahan putus.
        if (uploadPreparing || filePathCallback != null) {
            AppLog.add(this, "DEBUG", "upload", accountId,
                "cleanup cache unggahan ditunda, upload akun $accountLabel jalan")
            return
        }
        thread(isDaemon = true) { cleanupUploadCache() }
    }
    private fun cleanupUploadCache() {
        runCatching {
            // Scope akun ini saja: cleanup slot ini tidak boleh
            // menghapus cache upload akun lain.
            val base = File(cacheDir, "upload_clean/$accountId")
            if (!base.isDirectory) return
            val now = System.currentTimeMillis()
            var files = base.walkTopDown().filter { it.isFile }.toList()
            files.filter { now - it.lastModified() > 3600_000 }
                .forEach { it.delete() }
            files = base.walkTopDown().filter { it.isFile }
                .sortedBy { it.lastModified() }.toList()
            var total = files.sumOf { it.length() }; var count = files.size
            // File <10 menit bisa sedang diunggah halaman: cap
            // hanya mengusir yang lebih tua dari itu.
            for (f in files.filter { now - it.lastModified() > 600_000 }) {
                if (count <= 20 && total <= 50L * 1024 * 1024) break
                val len = f.length(); if (f.delete()) { total -= len; count-- }
            }
        }
    }
    /** Loop19 update bar unduhan dari thread unduhan:
     *  event-driven saja (tanpa polling/timer), label di
     *  tempat, fokus tidak disentuh. */
    private fun updateDownloadBar(job: DownloadJob, state: String,
                                  done: Long, total: Long,
                                  pausedSince: Long = 0L) {
        downloadUiJobId = job.id; downloadUiState = state
        downloadUiDone = done; downloadUiTotal = total
        downloadUiPausedSince = pausedSince
        val other = downloadOtherActiveCount(
            downloadActiveIds.toSet(), job.id)
        runOnUiThread {
            if (downloadUiJobId != job.id) return@runOnUiThread
            downloadBar?.visibility = android.view.View.VISIBLE
            downloadBarText?.text = downloadInAppBarLabel(
                state, job.label, done, total, other)
            downloadPauseBtn?.apply {
                text = downloadPauseButtonStateLabel(state)
                isEnabled = downloadPauseEnabled(state)
                contentDescription = downloadInAppSemanticsLabel(
                    state, job.label, done, total,
                    if (pausedSince > 0L)
                        android.os.SystemClock.elapsedRealtime() -
                            pausedSince else 0L, other) }
            downloadCancelBtn?.apply {
                isEnabled = downloadCancelEnabled(state)
                contentDescription =
                    "Batalkan unduhan akun ${job.label}" } } }
    private fun hideDownloadBar(jobId: Int) {
        downloadActiveIds.remove(jobId)
        if (downloadUiJobId != jobId) return
        downloadUiState = ""
        runOnUiThread {
            if (downloadUiJobId == jobId)
                downloadBar?.visibility =
                    android.view.View.GONE } }
    private fun onDownloadPauseTap() {
        val job = downloadJobs[downloadUiJobId] ?: return
        when (downloadInAppAction(downloadUiState)) {
            "jeda" -> {
                downloadManualPaused[job.id]?.set(true)
                updateDownloadBar(job, "dijeda", downloadUiDone,
                    downloadUiTotal,
                    android.os.SystemClock.elapsedRealtime()) }
            "lanjut" -> {
                downloadManualPaused[job.id]?.set(false)
                updateDownloadBar(job, "jalan", downloadUiDone,
                    downloadUiTotal) }
            "unduh-ulang" -> {
                // Parsial lama dibuang, mulai nol lewat gerbang
                // generasi sekarang di startDownload (bukan
                // resume socket/URL lama lintas exit).
                downloadRestart.add(job.id)
                updateDownloadBar(job, "mengunduh-ulang", 0L,
                    downloadUiTotal)
                downloadCancel[job.id]?.set(true) } } }
    private fun onDownloadCancelTap() {
        val job = downloadJobs[downloadUiJobId] ?: return
        if (downloadUiState == "membatalkan") return
        downloadRestart.remove(job.id)
        updateDownloadBar(job, "membatalkan", downloadUiDone,
            downloadUiTotal)
        downloadCancel[job.id]?.set(true) }
    private fun notifyDownload(job: DownloadJob, title: String, text: String,
            progress: Int = -1, retry: Boolean = false) {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("unduh", "Unduhan",
            NotificationManager.IMPORTANCE_LOW))
        val b = NotificationCompat.Builder(this, "unduh")
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(title).setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setOnlyAlertOnce(true).setOngoing(progress in 0..99)
            // Preview layar kunci sembunyi isi (nama file/akun
            // detail): publik cuma label umum tanpa isi.
            .setVisibility(NotificationCompat.VISIBILITY_SECRET)
            .setPublicVersion(NotificationCompat.Builder(this, "unduh")
                .setSmallIcon(android.R.drawable.stat_sys_download)
                .setContentTitle("Muse Control")
                .setContentText("Ada unduhan").build())
        if (progress >= 0) b.setProgress(100, progress, progress == 0)
        // Ketuk notif mendarat akun asal unduhan ini, bukan akun
        // yang kebetulan terakhir dibuka.
        val open = Intent(this, MainActivity::class.java)
            .setData(android.net.Uri.parse(
                "musecontrol://unduh/${job.accountId}/${job.id}"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            .putExtra("reopenAccountId", job.accountId)
            .putExtra("reopenGeneration",
                Slots.accountGeneration(this, job.accountId))
        b.setContentIntent(PendingIntent.getActivity(this, job.id * 4 + 2,
            open, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
        b.setAutoCancel(progress >= 100 || retry)
        fun action(act: String, label: String): NotificationCompat.Action {
            val code = job.id * 4 + when {
                act.endsWith("DL_PAUSE") || act.endsWith("DL_RESUME") -> 1
                retry -> 3
                else -> 0 }
            val pi = PendingIntent.getBroadcast(this, code,
                Intent(act).setPackage(packageName)
                    .setData(android.net.Uri.parse(
                        "musecontrol://unduh/${job.accountId}/${job.id}/$act"))
                    .putExtra("dlId", job.id)
                    .putExtra("dlAccountId", job.accountId)
                    .putExtra("dlGeneration",
                        Slots.accountGeneration(this, job.accountId)),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            return NotificationCompat.Action(0, label, pi)
        }
        if (progress in 0..99) {
            // Loop17 tombol Jeda/Lanjutkan manual di notif,
            // label aksi berikutnya, keadaan di teks notif.
            val manual = downloadManualPaused[job.id]?.get() == true
            b.addAction(action(
                if (manual) "id.apu.musecontrol.DL_RESUME"
                else "id.apu.musecontrol.DL_PAUSE",
                downloadPauseButtonLabel(manual)))
            b.addAction(action("id.apu.musecontrol.DL_CANCEL", "Batalkan")) }
        if (retry) b.addAction(action("id.apu.musecontrol.DL_RETRY", "Coba lagi unduhan akun ${job.label}"))
        runCatching { nm.notify(downloadNotifyTag(job.accountId, job.id),
            job.id, b.build()) }
    }
    private fun ensureDownloadReceiver() {
        if (downloadReceiver != null) return
        downloadReceiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) {
                val id = i.getIntExtra("dlId", -1); val job = downloadJobs[id] ?: return
                // Aksi unduhan akun/job/generasi lain ditolak:
                // broadcast semua slot tidak boleh salah sasaran.
                if (!downloadActionValid(i.getStringExtra("dlAccountId"),
                        job.accountId, id, job.id,
                        i.getIntExtra("dlGeneration", -1),
                        Slots.accountGeneration(c, job.accountId)) ||
                    job.accountId != accountId) return
                when {
                    i.action?.endsWith("DL_CANCEL") == true -> {
                        // Loop20 batal notifikasi membunuh
                        // restart aging pending, bukan cuma
                        // socket; bar jujur membatalkan.
                        downloadRestart.remove(id)
                        if (downloadUiJobId == id)
                            updateDownloadBar(job, "membatalkan",
                                downloadUiDone, downloadUiTotal)
                        downloadCancel[id]?.set(true) }
                    i.action?.endsWith("DL_PAUSE") == true -> {
                        downloadManualPaused[id]?.set(true)
                        if (downloadUiJobId == id &&
                            downloadUiState == "jalan")
                            updateDownloadBar(job, "dijeda",
                                downloadUiDone, downloadUiTotal,
                                android.os.SystemClock
                                    .elapsedRealtime()) }
                    i.action?.endsWith("DL_RESUME") == true -> {
                        downloadManualPaused[id]?.set(false)
                        if (downloadUiJobId == id &&
                            downloadUiState == "dijeda")
                            updateDownloadBar(job, "jalan",
                                downloadUiDone, downloadUiTotal) }
                    job.accountId == accountId -> startDownload(job)
                }
            }
        }
        registerReceiver(downloadReceiver, IntentFilter().apply {
            addAction("id.apu.musecontrol.DL_CANCEL")
            addAction("id.apu.musecontrol.DL_PAUSE")
            addAction("id.apu.musecontrol.DL_RESUME")
            addAction("id.apu.musecontrol.DL_RETRY") },
            Context.RECEIVER_NOT_EXPORTED)
    }
    private fun uniqueDownloadName(name: String): String {
        fun exists(n: String): Boolean = runCatching {
            contentResolver.query(MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                arrayOf(MediaStore.Downloads._ID),
                "${MediaStore.Downloads.DISPLAY_NAME}=? AND ${MediaStore.Downloads.RELATIVE_PATH} LIKE ?",
                arrayOf(n, "%Muse Control%"), null)?.use { it.moveToFirst() } ?: false
        }.getOrDefault(false)
        if (!exists(name)) return name
        val dot = name.lastIndexOf('.')
        val stem = if (dot > 0) name.substring(0, dot) else name
        val ext = if (dot > 0) name.substring(dot) else ""
        var i = 1; while (exists("$stem ($i)$ext")) i++
        return "$stem ($i)$ext"
    }
    private fun startDownload(job: DownloadJob) {
        ensureDownloadReceiver(); downloadJobs[job.id] = job
        val cancel = AtomicBoolean(false); downloadCancel[job.id] = cancel
        downloadManualPaused[job.id] = AtomicBoolean(false)
        val a = account; val f = forwarder
        val gateGen = exitGateGeneration
        // Exit mati = gagal tertutup, tidak pernah dialihkan IP asli.
        if (job.accountId != accountId || !identityValid ||
                gateHeld("download", gateGen)) {
            hideDownloadBar(job.id)
            notifyDownload(job, "Unduhan akun ${job.label} diblokir",
                "Jalur internet akun ${job.label} tidak tersedia. Coba lagi dari akun yang sama.",
                retry = true); return
        }
        // Loop9 dedupe: retry download sama saat masih jalan
        // tidak bikin antrean/thread kedua.
        val dlKey = retryDedupeKey(job.accountId,
            "download:${job.id}", gateGen)
        if (!activeDownloadKeys.add(dlKey)) {
            AppLog.add(this, "INFO", "unduh", job.accountId,
                "retry unduhan duplikat akun ${job.label} diabaikan, yang jalan tetap satu")
            return
        }
        downloadActiveIds.add(job.id)
        val rawName = URLUtil.guessFileName(job.url, job.cd, job.mime)
            .replace(Regex("[^A-Za-z0-9._-]"), "_").ifBlank { "unduhan" }
        Toast.makeText(this, "Mengunduh $rawName akun ${job.label} ke Download/Muse Control",
            Toast.LENGTH_SHORT).show()
        // Restart aging: label Mengunduh ulang 0,0 tetap
        // sampai progres pertama, tidak ditimpa jalan 0 MB.
        if (!(downloadUiJobId == job.id &&
                downloadUiState == "mengunduh-ulang"))
            updateDownloadBar(job, "jalan", 0L, 0L)
        thread(isDaemon = true) {
            var uri: Uri? = null
            runCatching {
                downloadSlots.acquire() // streaming cap 2 per slot, sisanya antre
                try {
                    var current = job.url; var redirects = 0
                    while (true) {
                        if (cancel.get()) error("dibatalkan")
                        // Loop9: tiap hop redirect/resume izin
                        // ulang akun+generasi + https, exit sama.
                        if (!redirectGatePermit(
                                exitGateSingleFlightKey(job.accountId, gateGen),
                                exitGateSingleFlightKey(accountId,
                                    exitGateGeneration),
                                gateAllows("redirect", gateGen),
                                current.startsWith("https://")))
                            error("exit mati di tengah unduhan")
                        val hdrs = buildMap {
                            CookieManager.getInstance().getCookie(current)
                                ?.let { put("Cookie", it) }
                            job.ua?.let { put("User-Agent", it) } }
                        val resp = if (a.type == "none") null
                            else forwarder!!.httpsOpen(current, hdrs, 60000)
                        val direct = if (resp == null)
                            (URL(current).openConnection() as HttpURLConnection)
                                .apply { instanceFollowRedirects = false
                                    connectTimeout = 15000; readTimeout = 60000
                                    hdrs.forEach { (k, v) -> setRequestProperty(k, v) } }
                            else null
                        val code = resp?.status ?: direct!!.responseCode
                        if (code in 301..308 && code != 304) {
                            val loc = resp?.header("Location") ?: direct!!.getHeaderField("Location")
                                ?: error("redirect tanpa tujuan")
                            resp?.close(); direct?.disconnect()
                            require(++redirects <= 5) { "redirect terlalu banyak" }
                            // Redirect tetap terikat exit akun ini, https saja.
                            current = URL(URL(current), loc).toString(); continue
                        }
                        require(code in 200..299) { "HTTP $code" }
                        val name = uniqueDownloadName(rawName)
                        val total = resp?.header("Content-Length")?.toLongOrNull() ?: direct?.contentLengthLong ?: -1L
                        // Storage penuh disebut apa adanya sebelum nulis.
                        val free = runCatching {
                            StatFs(Environment.getExternalStorageDirectory().path)
                                .availableBytes }.getOrDefault(Long.MAX_VALUE)
                        if (total > 0 && free < total)
                            error("penyimpanan penuh: butuh ${total / 1048576}MB, " +
                                "sisa ${free / 1048576}MB")
                        val values = ContentValues().apply {
                            put(MediaStore.Downloads.DISPLAY_NAME, name)
                            put(MediaStore.Downloads.RELATIVE_PATH, "Download/Muse Control")
                            job.mime?.let { put(MediaStore.Downloads.MIME_TYPE, it) }
                            put(MediaStore.Downloads.IS_PENDING, 1)
                        }
                        uri = contentResolver.insert(
                            MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                            ?: error("folder Download tidak bisa ditulis")
                        var done = 0L; var lastPct = -1
                        // Loop16 pause hanya resumable
                        // (Accept-Ranges), hysteresis anti-flap,
                        // resume izin ulang akun+generasi+gerbang.
                        val resumable = (resp?.header("Accept-Ranges") ?: direct?.getHeaderField(
                            "Accept-Ranges"))?.contains("bytes",
                            ignoreCase = true) == true
                        var dlPaused = false
                        var fgIdleSince = 0L
                        // Loop17 kepemilikan jeda + aging.
                        var manualNotified = false
                        var resumeQueueNotified = false
                        var autoPausedSince = 0L
                        var agingNotified = false
                        contentResolver.openOutputStream(uri!!)?.use { out ->
                            (resp?.body ?: direct!!.inputStream).use { inp ->
                                val buf = ByteArray(64 * 1024)
                                while (true) {
                                    if (cancel.get()) error("dibatalkan")
                                    if (!gateAllows("download", gateGen))
                                        error("exit mati di tengah unduhan")
                                    val nowMs = android.os.SystemClock
                                        .elapsedRealtime()
                                    val fgLoading = !loadingFinished
                                    if (fgLoading) fgIdleSince = 0L
                                    else if (fgIdleSince == 0L)
                                        fgIdleSince = nowMs
                                    val manualPaused =
                                        downloadManualPaused[job.id]
                                            ?.get() == true
                                    if (manualPaused) {
                                        if (!manualNotified) {
                                            manualNotified = true
                                            resumeQueueNotified = false
                                            updateDownloadBar(job,
                                                "dijeda", done, total,
                                                nowMs)
                                            notifyDownload(job,
                                                "Unduhan dijeda",
                                                downloadManualPauseLabel(
                                                    job.label) + " · " +
                                                    downloadMbLabel(
                                                        done, total),
                                                if (total > 0)
                                                    (done * 100 /
                                                        total).toInt()
                                                else 0) }
                                        Thread.sleep(200)
                                        continue }
                                    if (manualNotified) {
                                        manualNotified = false
                                        // Lanjut manual saat
                                        // foreground sibuk =
                                        // antre giliran berlabel.
                                        if (fgLoading &&
                                            !resumeQueueNotified) {
                                            resumeQueueNotified = true
                                            notifyDownload(job,
                                                "Unduhan menunggu",
                                                downloadResumeQueueLabel(
                                                    job.label),
                                                if (total > 0)
                                                    (done * 100 /
                                                        total).toInt()
                                                else 0) } }
                                    when (downloadPauseDecision(
                                            fgLoading, resumable,
                                            if (fgLoading &&
                                                loadingStartedAt > 0L)
                                                nowMs - loadingStartedAt
                                            else 0L, dlPaused,
                                            if (fgIdleSince > 0L)
                                                nowMs - fgIdleSince
                                            else 0L)) {
                                        "pause" -> {
                                            if (!dlPaused) {
                                                dlPaused = true
                                                updateDownloadBar(job,
                                                    "dijeda", done,
                                                    total, nowMs)
                                                notifyDownload(job,
                                                    "Unduhan dijeda",
                                                    downloadPauseLabel(
                                                        job.label,
                                                        accountLabel),
                                                    if (total > 0)
                                                        (done * 100 /
                                                            total).toInt()
                                                    else 0) }
                                            if (autoPausedSince == 0L)
                                                autoPausedSince = nowMs
                                            if (!agingNotified &&
                                                downloadPauseAgingAction(
                                                    false,
                                                    nowMs -
                                                        autoPausedSince) ==
                                                    "tawarkan-lanjut-batal") {
                                                agingNotified = true
                                                updateDownloadBar(job,
                                                    "kedaluwarsa",
                                                    done, total,
                                                    autoPausedSince)
                                                notifyDownload(job,
                                                    "Unduhan dijeda lama",
                                                    downloadAgingExpiredLabel(job.label) + " " +
                                                        downloadAgingExpiredShortLabel() +
                                                        " · " +
                                                        downloadMbLabel(
                                                            done, total),
                                                    if (total > 0)
                                                        (done * 100 /
                                                            total).toInt()
                                                    else 0) }
                                            Thread.sleep(200)
                                            continue }
                                        "resume" -> {
                                            // Loop19 aging kedaluwarsa
                                            // = keputusan pengguna
                                            // (Unduh ulang/Batalkan),
                                            // tidak lanjut otomatis
                                            // diam-diam.
                                            if (agingNotified) {
                                                Thread.sleep(200)
                                                continue }
                                            if (!downloadResumeAllowed(
                                                    job.accountId ==
                                                        accountId,
                                                    gateGen ==
                                                        exitGateGeneration,
                                                    gateAllows("download",
                                                        gateGen)))
                                                error("exit mati di tengah unduhan")
                                            dlPaused = false
                                            updateDownloadBar(job,
                                                "jalan", done, total)
                                            autoPausedSince = 0L
                                            agingNotified = false
                                            notifyDownload(job,
                                                "Unduhan dilanjutkan",
                                                downloadResumeLabel(
                                                    job.label),
                                                if (total > 0)
                                                    (done * 100 /
                                                        total).toInt()
                                                else 0) }
                                    }
                                    val n = inp.read(buf); if (n < 0) break
                                    out.write(buf, 0, n); done += n
                                    val pct = if (total > 0)
                                        (done * 100 / total).toInt() else 0
                                    if (pct != lastPct && pct % 5 == 0) {
                                        lastPct = pct
                                        updateDownloadBar(job,
                                            "jalan", done, total)
                                        notifyDownload(job,
                                            "Mengunduh akun ${job.label}: $name",
                                            "Download/Muse Control · $pct% · " +
                                                downloadMbLabel(done, total) +
                                                " · akun asal ${job.label}",
                                            pct)
                                    }
                                }
                            }
                        } ?: error("folder Download tidak bisa ditulis")
                        values.clear(); values.put(MediaStore.Downloads.IS_PENDING, 0)
                        contentResolver.update(uri!!, values, null, null)
                        resp?.close(); direct?.disconnect()
                        AppLog.add(applicationContext, "INFO", "unduh", job.accountId,
                            "unduhan selesai lewat exit akun ${job.label}")
                        cleanupLater()
                        hideDownloadBar(job.id)
                        notifyDownload(job, "Unduhan akun ${job.label} selesai",
                            "$name · Download/Muse Control · akun asal ${job.label}", 100)
                        break
                    }
                } finally { downloadSlots.release(); activeDownloadKeys.remove(dlKey) }
            }.onFailure { e ->
                activeDownloadKeys.remove(dlKey)
                // Loop19 unduh ulang aging: parsial dibuang di
                // bawah, mulai nol lewat gerbang sekarang;
                // bukan label batal, bukan resume lama.
                if (downloadRestartAfterCancel(
                        downloadRestart.remove(job.id),
                        downloadUiState == "membatalkan")) {
                    uri?.let { runCatching {
                        contentResolver.delete(it, null, null) } }
                    cleanupLater()
                    handler.post { startDownload(job) }
                    return@onFailure }
                uri?.let { runCatching { contentResolver.delete(it, null, null) } }
                cleanupLater()
                hideDownloadBar(job.id)
                val cancelled = cancel.get()
                AppLog.add(applicationContext, "WARN", "unduh", job.accountId,
                    "unduhan akun ${job.label} ${if (cancelled) "dibatalkan" else "gagal tertutup"}: ${e.javaClass.simpleName}")
                // Resume tidak lintas exit: coba lagi mulai nol, akun sama.
                val full = e.message?.contains("penyimpanan penuh") == true ||
                    (e is IOException && e.message?.contains("No space") == true)
                notifyDownload(job,
                    if (cancelled) "Unduhan akun ${job.label} dibatalkan"
                    else if (full) "Unduhan akun ${job.label} gagal: penyimpanan penuh"
                    else "Unduhan akun ${job.label} gagal",
                    if (full) "$rawName · file parsial dibuang · kosongkan ruang lalu coba lagi akun ${job.label}"
                    else "$rawName · tidak dialihkan ke internet biasa · coba lagi mulai dari awal akun ${job.label}",
                    retry = !cancelled)
            }
        }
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
        // Loop10: registrasi SW+cache situs lama dibersihkan
        // background saat logout/ganti identitas (tanpa isi
        // akun lama tampil sekilas, UI tidak diblokir).
        if (serviceWorkerCleanupOn(event)) {
            // Loop11: cleanup TERverifikasi (Promise selesai)
            // sebelum load baru; pending=skeleton Menyiapkan
            // sesi, timeout 8dtk=kunci sebab manusia, tanpa
            // polling, isi akun lama tidak kilas.
            status.text = sessionPreparingLabel(accountLabel)
            status.contentDescription = status.text
            swCleanupPending = true; swCleanupJsDone = false
            val gen = ++swCleanupGen
            handler.postDelayed({
                if (swCleanupGen == gen && swCleanupPending &&
                        swCleanupGate(true, false, true) == "kunci") {
                    // Timeout fail-open: pending dibersihkan,
                    // sesi tidak terkunci selamanya.
                    swCleanupPending = false
                    sessionCookiePending = false
                    AppLog.add(applicationContext, "WARN", "sesi",
                        accountId, "cleanup sesi timeout, fail-open: $event")
                } }, 8_000)
            val js = "(async()=>{try{" +
                "if(navigator.serviceWorker){const rs=await " +
                "navigator.serviceWorker.getRegistrations();" +
                "await Promise.all(rs.map(r=>r.unregister()));}" +
                "if(window.caches){const ks=await caches.keys();" +
                "await Promise.all(ks.map(k=>caches.delete(k)));}" +
                "return 'bersih'}catch(e){return 'gagal'}})()"
            val w = web
            // WebView sudah tidak ada bukan bukti bersih:
            // registrasi lama tetap di profil akun ini, sesi
            // baru tetap tertahan sampai terverifikasi.
            if (w == null) {
                status.text = sessionNotReadyLabel(accountLabel)
                status.contentDescription = status.text
            } else runCatching { w.evaluateJavascript(js) { v ->
                if (swCleanupGen == gen) {
                    if (v?.contains("bersih") == true &&
                            swCleanupGate(true, true, false) == "buka") {
                        swCleanupJsDone = true
                        if (!sessionCookiePending)
                            swCleanupPending = false
                        AppLog.add(applicationContext, "INFO", "sesi",
                            accountId, "service worker bersih terverifikasi: $event")
                    } else {
                        status.text = sessionNotReadyLabel(accountLabel)
                        status.contentDescription = status.text } } } }
                .onFailure {
                    if (swCleanupGen == gen) {
                        status.text = sessionNotReadyLabel(accountLabel)
                        status.contentDescription = status.text } }
            AppLog.add(applicationContext, "INFO", "sesi", accountId,
                "service worker dibersihkan: $event")
        }
        if (!identityChangeInvalidates(event)) return
        identityValid = false
        handler.removeCallbacks(approve)
        // Loop18 logout/ganti identitas: antre retry lama
        // dibuang, download berpesan, latar diam.
        if (pendingRetryChannels.isNotEmpty()) {
            val staleMsg = if ("download" in pendingRetryChannels)
                dispatchStaleLabel("download", accountLabel) else ""
            pendingRetryChannels.clear(); pendingRetrySince.clear()
            if (staleMsg.isNotBlank()) {
                status.text = staleMsg
                status.contentDescription = staleMsg
                status.announceForAccessibility(staleMsg) } }
        // Draf identitas lama tidak diwariskan ke sesi berikut.
        runCatching { File(filesDir, "draft_$accountId").delete() }
        pendingDraft = ""; pendingDraftChat = ""; pendingDraftAt = 0L
        draftUndoKind = ""; draftUndoText = ""; draftUndoChat = ""
        draftChipBar?.visibility = android.view.View.GONE
        if (event in setOf("logout", "hapus-akun")) {
            // Gerbang dikunci + generasi naik tepat saat logout:
            // worker lama, antre, dan unduhan jalan tidak lagi
            // lolos cek akun+generasi+gerbang saat dispatch.
            exitGateState = exitGateNext(exitGateState, "gagal")
            exitGateGeneration++; lastExit = null
            downloadRestart.clear()
            downloadCancel.values.forEach { it.set(true) }
            runCatching { File(filesDir,
                "cookies_$accountId").delete() }
            web?.let { runCatching { it.clearCache(true) }
                runCatching { it.clearHistory() }
                runCatching { it.clearFormData() } }
            runCatching { WebStorage.getInstance().deleteAllData() }
            // Cookie dibersihkan terverifikasi: sesi baru hanya
            // siap sesudah callback ini + worker bersih.
            sessionCookiePending = true
            val gen = swCleanupGen
            runCatching {
                CookieManager.getInstance().removeAllCookies { ok ->
                    sessionCookiePending = false
                    CookieManager.getInstance().flush()
                    if (ok == true && swCleanupJsDone &&
                            swCleanupGen == gen)
                        swCleanupPending = false
                    else if (ok != true) {
                        status.text =
                            sessionNotReadyLabel(accountLabel)
                        status.contentDescription = status.text } }
            }.onFailure {
                sessionCookiePending = false
                status.text = sessionNotReadyLabel(accountLabel)
                status.contentDescription = status.text }
        }
        Avatars.delete(applicationContext, accountId)
        QuotaCache.delete(applicationContext, accountId)
        File(filesDir, "webstate_$accountId").delete()
        File(filesDir, "webpos_$accountId").delete()
        runCatching { exitCacheFile(accountId).delete() }
        runCatching { File(filesDir,
            "renderer_alive_$accountId").delete() }
        stopBusyWatch(false)
        Slots.bumpAccountGeneration(applicationContext, accountId)
        runCatching { File(filesDir, "busy_cycle_$accountId").delete() }
        synchronized(notifyLock) { busyCycleActive = false }
        AppLog.add(applicationContext, "INFO", "sesi", accountId,
            "cache identitas diinvalidasi: $event")
    }
    private fun report(value: String) {
        if (value == lastStatus) return
        val prev = lastStatus
        lastStatus = value
        Events.add(this, accountId, "status", value)
        // Flap status (Mati sesaat saat loading -> Hidup) BUKAN login
        // ulang: invalidasi SW/cache di sini bikin halaman reload
        // berulang. Invalidasi hanya logout beneran (onPageFinished).
    }

    private fun checkStatus(w: WebView) {
        val url = w.url ?: return
        lastHost = Uri.parse(url).host?.lowercase() ?: ""
        // Host asing/error = Belum dicek, bukan Mati; checkpoint/
        // captcha hanya host terkait login; Mati hanya bukti
        // DOM host Muse di bawah.
        when (statusHostVerdict(lastHost, url, mainFrameError)) {
            "Captcha" -> {
                report("Captcha"); hideLoading()
                status.text = checkpointHelpText(accountLabel)
                status.contentDescription =
                    checkpointHelpText(accountLabel)
            }
            "Belum dicek" -> report("Belum dicek")
            else -> w.evaluateJavascript(STATUS_JS) {
                val value = it.trim('"').takeIf { s -> s == "Mati" || s == "Hidup" } ?: "Belum dicek"
                report(value)
                if (value != "Mati") { captureAvatar(w); captureQuota(w) }
            }
        }
    }

    // The site changes pages without reloading, so check repeatedly while visible.
    private val watch = object : Runnable {
        override fun run() {
            // Evict minta flush dulu sebelum proses dimatikan.
            runCatching { val f = File(filesDir, "flush_request_$accountId")
                if (f.exists()) { f.delete()
                    CookieManager.getInstance().flush()
                    web?.let { saveWebState(it) } } }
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

    private fun captureAvatar(w: WebView, backgroundWatch: Boolean = false): Boolean {
        if (gateHeld("avatar")) return false
        if (!backgroundWatch && !prefetchOk(avatarForceRefresh)) return false
        val now = System.currentTimeMillis()
        val delay = probeDelayMs(pageReadyAt, now, avatarForceRefresh)
        if (delay > 0) {
            handler.removeCallbacks(avatarRetry)
            handler.postDelayed(avatarRetry, delay); return false
        }
        lastHost = Uri.parse(w.url ?: "").host?.lowercase() ?: lastHost
        if (!onMuse(w.url)) return false
        // Sinkron state: belum ada avatar/refresh eksplisit = capture;
        // selain itu probe state ringan berkala terbatas selama slot
        // terbuka (15 dtk, maks 40x). State sama tidak capture/log.
        val hasCache = Avatars.hasValid(applicationContext, accountId)
        val probe = (hasCache || backgroundWatch) && !avatarForceRefresh
        if (probe && !backgroundWatch && !avatarProbeAllowed(avatarProbes, lastAvatarProbeAt, now)) return false
        if (!probe && !backgroundWatch && !avatarForceRefresh &&
            Avatars.recentlyChecked(applicationContext, accountId) &&
            now - lastAvatarAt < 3_600_000) return false
        if (!probe && avatarTries >= 20) {
            if (now - lastAvatarAt < 120_000) return false
            avatarTries = 0
            AppLog.add(applicationContext, "DEBUG", "avatar", accountId, "avatar retry ronde baru")
        }
        val minGap = 8_000L
        if (!probe && now - lastAvatarAt < minGap) {
            handler.removeCallbacks(avatarRetry)
            handler.postDelayed(avatarRetry, minGap - (now - lastAvatarAt))
            return false
        }
        lastAvatarAt = now
        if (probe) { avatarProbes++; lastAvatarProbeAt = now } else avatarTries++
        if (!probe) AppLog.add(applicationContext, "DEBUG", "avatar", accountId,
            "avatar capture mulai percobaan $avatarTries")
        val started = runCatching {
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
        }.isSuccess
        if (!probe) {
            handler.removeCallbacks(avatarRetry)
            val delay = avatarRetryDelayMs(avatarFailStreak)
            if (delay > 0) handler.postDelayed(avatarRetry, delay)
        }
        return started
    }

    private var lastQuotaAt = 0L
    /** Quota dari Settings/Usage akun ini sendiri; tanpa navigasi paksa. */
    private fun captureQuota(w: WebView, force: Boolean = false) {
        if (gateHeld("kuota")) return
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
                "quota belum terbaca: host-salah")
            return
        }
        lastQuotaAt = now
        val quotaGen = exitGateGeneration
        val quotaKey = exitGateSingleFlightKey(accountId, quotaGen)
        runCatching {
            w.evaluateJavascript(QUOTA_JS) { raw ->
                // Loop8: hasil kuota generasi basi dibuang.
                if (!retryGatePermit("kuota", quotaKey,
                        exitGateSingleFlightKey(accountId,
                            exitGateGeneration),
                        gateAllows("kuota", quotaGen))) return@evaluateJavascript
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


    // Notifikasi selesai per akun: siklus sibuk teramati,
    // sekali notif per siklus, watch latar khusus saat sibuk.
    private val notifyLock = Any()
    @Volatile private var busyCycleActive = false
    @Volatile private var busySinceElapsed = 0L
    @Volatile private var doneNotifiedCycle = false
    @Volatile private var busyWatchActive = false
    @Volatile private var busyWatchUntilElapsed = 0L
    private var lastDoneNotifyElapsed = 0L
    private var busyWatchFailStreak = 0
    private var busyWatchUnchangedStreak = 0
    private var busyWatchLastState = ""
    private fun notifyDoneEnabled(): Boolean =
        runCatching { File(filesDir, "notify_done_on").readText()
            .trim() != "0" }.getOrDefault(true)
    private fun notifyPermissionGranted(): Boolean =
        Build.VERSION.SDK_INT < 33 ||
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED
    private val busyWatch = object : Runnable {
        override fun run() {
            val w = web
            val state = Avatars.lastState(applicationContext, accountId)
            if (w == null || resumed || !notifyDoneEnabled() ||
                !notifyPermissionGranted() ||
                !avatarBusyState(state) ||
                android.os.SystemClock.elapsedRealtime() >
                    busyWatchUntilElapsed) {
                busyWatchActive = false
                // Halaman tidak dibekukan: cache agresif, balik
                // tanpa refresh. Timer watch saja yang berhenti.
                return
            }
            val started = captureAvatar(w, backgroundWatch = true)
            if (!started) busyWatchFailStreak++ else {
                busyWatchFailStreak = 0
                if (state == busyWatchLastState)
                    busyWatchUnchangedStreak++
                else { busyWatchUnchangedStreak = 0
                    busyWatchLastState = state.orEmpty() }
            }
            if (busyWatchShouldStop(busyWatchFailStreak,
                    busyWatchUnchangedStreak)) {
                busyWatchActive = false
                AppLog.add(applicationContext, "INFO", "notif",
                    accountId, "watch selesai berhenti: probe " +
                        "gagal/tanpa perubahan beruntun")
                return
            }
            handler.postDelayed(this, 15_000L)
        }
    }
    private fun startBusyWatch() {
        // Izin ditolak: jangan watch, jangan nagging.
        if (resumed || web == null || !notifyDoneEnabled() ||
            !notifyPermissionGranted()) return
        val state = Avatars.lastState(applicationContext, accountId)
        if (!avatarBusyState(state)) return
        if (busyWatchActive) return
        busyWatchActive = true
        busyWatchFailStreak = 0; busyWatchUnchangedStreak = 0
        busyWatchLastState = state.orEmpty()
        busyWatchUntilElapsed =
            android.os.SystemClock.elapsedRealtime() + 60L * 60_000L
        handler.removeCallbacks(busyWatch)
        handler.postDelayed(busyWatch, 15_000L)
        AppLog.add(applicationContext, "INFO", "notif", accountId,
            "watch selesai latar mulai akun $accountLabel")
    }
    private fun stopBusyWatch(pauseWeb: Boolean) {
        handler.removeCallbacks(busyWatch)
        busyWatchActive = false
        // pauseWeb sengaja tidak membekukan WebView (cache
        // agresif); media sudah dipause selektif di onPause.
    }
    private fun busyCycleFile() = File(filesDir, "busy_cycle_$accountId")
    private fun readBusyCycle(): List<Long>? = runCatching {
        busyCycleParse(busyCycleFile().readText()) }.getOrNull()
    /** true = terkirim/kalah klaim (siklus tutup), false =
     *  tertahan cooldown, dijadwal ulang sekali. */
    private fun notifyDone(cycleId: Long): Boolean {
        if (resumed || !notifyDoneEnabled() ||
            !notifyPermissionGranted()) return true
        val nowE = android.os.SystemClock.elapsedRealtime()
        val cdFile = File(filesDir, "notify_cooldown_" +
            identityKeyForLog(notifyCooldownKey(accountId, "selesai")))
        val cd = runCatching { cdFile.readText().split("|")
            .mapNotNull { it.toLongOrNull() } }.getOrDefault(emptyList())
        if (!notifyCooldownOkPersisted(cd.getOrNull(0) ?: 0L,
                cd.getOrNull(1) ?: 0L, System.currentTimeMillis(), nowE)) {
            // Siklus sah kedua <60dtk tidak tertelan: jadwal
            // ulang sekali sesudah cooldown lewat.
            val remain = 60_000L - (nowE - (cd.getOrNull(1) ?: nowE))
            handler.postDelayed({
                if (!resumed && notifyDone(cycleId))
                    runCatching { busyCycleFile().delete() }
            }, remain.coerceIn(1_000L, 61_000L))
            return false
        }
        // Klaim atomik akun+siklus lintas proses: file klaim
        // createNewFile, yang kalah diam.
        val claim = File(filesDir, "notify_claim_${accountId}_$cycleId")
        val won = runCatching { claim.createNewFile() }
            .getOrDefault(false)
        if (!won) return true
        lastDoneNotifyElapsed = nowE
        runCatching { cdFile.writeText(
            System.currentTimeMillis().toString() + "|" + nowE) }
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("selesai",
            "Selesai", NotificationManager.IMPORTANCE_DEFAULT))
        val open = Intent(this, MainActivity::class.java)
            .setData(android.net.Uri.parse(
                "musecontrol://selesai/$accountId"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_CLEAR_TOP or
                Intent.FLAG_ACTIVITY_SINGLE_TOP)
            .putExtra("reopenAccountId", accountId)
            .putExtra("reopenGeneration",
                Slots.accountGeneration(this, accountId))
        val pi = PendingIntent.getActivity(this,
            doneNotifyId(accountId), open,
            PendingIntent.FLAG_UPDATE_CURRENT or
                PendingIntent.FLAG_IMMUTABLE)
        val b = NotificationCompat.Builder(this, "selesai")
            .setSmallIcon(android.R.drawable.stat_notify_chat)
            .setContentTitle("$accountLabel selesai")
            .setContentText("Ketuk buat buka akun $accountLabel")
            .setContentIntent(pi).setAutoCancel(true)
            .setVisibility(NotificationCompat.VISIBILITY_SECRET)
            .setPublicVersion(NotificationCompat.Builder(this, "selesai")
                .setSmallIcon(android.R.drawable.stat_notify_chat)
                .setContentTitle("Muse Control")
                .setContentText("Ada akun selesai").build())
        runCatching { nm.notify(doneNotifyTag(accountId),
            doneNotifyId(accountId), b.build()) }
        AppLog.add(applicationContext, "INFO", "notif", accountId,
            "notifikasi selesai akun $accountLabel")
        return true
    }
    /** Satu pintu transisi state avatar buat notif selesai;
     *  jalur ganda (bridge/save) tidak dobel karena siklus +
     *  alreadyNotified dikunci di sini. */
    private fun onAvatarStateChanged(prev: String?, next: String?) {
        if (next == null || next !in AVATAR_STATES) return
        var fireCycle: Long? = null
        synchronized(notifyLock) {
            val now = android.os.SystemClock.elapsedRealtime()
            when {
                avatarBusyState(next) -> {
                    val saved = readBusyCycle()
                    if (saved == null) {
                        val cycleId = System.currentTimeMillis()
                        busyCycleActive = true
                        busySinceElapsed = now
                        doneNotifiedCycle = false
                        runCatching { busyCycleFile().writeText(
                            busyCycleText(cycleId, now,
                                System.currentTimeMillis())) }
                    } else {
                        busyCycleActive = true
                        busySinceElapsed = saved[1]
                    }
                    // Sibuk mulai sesudah onPause: watcher tunggal
                    // dimulai dari sini juga.
                    if (!resumed) handler.post { startBusyWatch() }
                }
                avatarDoneState(next) -> {
                    val saved = readBusyCycle()
                    val busyMs = when {
                        saved != null && now >= saved[1] -> now - saved[1]
                        busyCycleActive -> now - busySinceElapsed
                        else -> 0L
                    }
                    val fire = doneNotifyDecision(
                        if (saved != null || busyCycleActive) "working"
                        else prev,
                        next, resumed, notifyDoneEnabled(),
                        notifyPermissionGranted(), busyMs,
                        doneNotifiedCycle)
                    if (fire) {
                        doneNotifiedCycle = true
                        fireCycle = saved?.get(0)
                            ?: System.currentTimeMillis()
                    } else if (saved != null && resumed) {
                        runCatching { busyCycleFile().delete() }
                    }
                    busyCycleActive = false
                }
            }
        }
        if (avatarDoneState(next) && !resumed) stopBusyWatch(true)
        fireCycle?.let { cycle ->
            if (notifyDone(cycle))
                runCatching { busyCycleFile().delete() }
        }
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
            onAvatarStateChanged(last, cleanState)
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
                    onAvatarStateChanged(avatarPendingPrevState, state)
                    if (state != avatarPendingPrevState) AppLog.add(
                        applicationContext, "INFO", "avatar", accountId, "avatar-state-$state")
                    AppLog.add(applicationContext, "DEBUG", "avatar", accountId, "avatar tersimpan")
                } else AppLog.add(applicationContext, "WARN", "avatar", accountId, "avatar gagal: data")
            }.onFailure {
                AppLog.add(applicationContext, "WARN", "avatar", accountId,
                    "avatar gagal: bridge-" + it.javaClass.simpleName)
            }
        }

        private fun isDisallowedAvatarHost(rawHost: String): Boolean {
            val h = rawHost.lowercase().removePrefix("[").removeSuffix("]")
            if (h.isEmpty() || h == "localhost" || h.endsWith(".local") || h.endsWith(".internal")) return true
            if (h == "::1" || h.startsWith("fe80:") || h.startsWith("fc") || h.startsWith("fd")) return true
            val m = Regex("""^(\d{1,3})\.(\d{1,3})\.(\d{1,3})\.(\d{1,3})$""").matchEntire(h)
            if (m != null) {
                val a = m.groupValues[1].toIntOrNull() ?: return true
                val b = m.groupValues[2].toIntOrNull() ?: return true
                if (a == 0 || a == 10 || a == 127) return true
                if (a == 169 && b == 254) return true
                if (a == 172 && b in 16..31) return true
                if (a == 192 && b == 168) return true
                if (a == 100 && b in 64..127) return true
            }
            return false
        }

        @JavascriptInterface fun saveUrl(url: String) {
            runCatching {
                if (!onMuseCached()) return
                val uri = Uri.parse(url)
                val host = uri.host?.lowercase() ?: return
                // Hanya https publik; tolak loopback/IP privat; unduh lewat proxy akun.
                if (uri.scheme != "https" || isDisallowedAvatarHost(host)) {
                    AppLog.add(applicationContext, "WARN", "avatar", accountId, "avatar gagal: url-ditolak")
                    return
                }
                if (gateHeld("avatar")) {
                    AppLog.add(applicationContext, "WARN", "avatar", accountId, "avatar gagal: gerbang-exit-tertutup")
                    return
                }
                val avatarGen = exitGateGeneration
                val avatarKey = exitGateSingleFlightKey(accountId, avatarGen)
                thread {
                    val ok = runCatching {
                        // Loop8: cek ulang izin saat dispatch;
                        // gerbang terkunci/pindah akun = batal.
                        if (!retryGatePermit("avatar", avatarKey,
                                exitGateSingleFlightKey(accountId,
                                    exitGateGeneration),
                                gateAllows("avatar", avatarGen)))
                            error("gerbang-tertutup")
                        val hdrs = CookieManager.getInstance().getCookie(url)
                            ?.let { mapOf("Cookie" to it) } ?: emptyMap()
                        val resp = if (account.type == "none") null
                            else forwarder!!.httpsOpen(url, hdrs, 15000)
                        var directConn: HttpURLConnection? = null
                        val stream = if (resp != null) {
                            require(resp.status in 200..299) { "HTTP ${resp.status}" }
                            resp.body
                        } else {
                            val c = (URL(url).openConnection() as HttpURLConnection).also { directConn = it }
                            c.instanceFollowRedirects = false
                            c.connectTimeout = 15000; c.readTimeout = 15000
                            hdrs.forEach { (k, v) -> c.setRequestProperty(k, v) }
                            require(c.responseCode in 200..299) { "HTTP ${c.responseCode}" }
                            c.inputStream
                        }
                        val bytes = try { stream.use { input ->
                            val buf = java.io.ByteArrayOutputStream()
                            val chunk = ByteArray(64 * 1024)
                            while (true) { val n = input.read(chunk)
                                if (n < 0) break
                                require(buf.size() + n <= 4 * 1024 * 1024) {
                                    "avatar terlalu besar" }
                                buf.write(chunk, 0, n) }
                            buf.toByteArray() } }
                        finally {
                            resp?.close()
                            runCatching { directConn?.disconnect() }
                        }
                        run {
                            // Loop8: hasil lama tidak menimpa akun baru.
                            if (!retryGatePermit("avatar", avatarKey,
                                    exitGateSingleFlightKey(accountId,
                                        exitGateGeneration),
                                    gateAllows("avatar", avatarGen)))
                                error("hasil-basi")
                            Avatars.saveBytes(applicationContext, accountId, bytes,
                                Avatars.pendingStateOf(accountId))
                        }
                    }.getOrDefault(false)
                    handler.post {
                        if (ok) {
                            avatarTries = 0; avatarFailStreak = 0; avatarFailKey = ""
                            val state = Avatars.lastState(applicationContext, accountId)
                            onAvatarStateChanged(avatarPendingPrevState, state)
                            if (state != avatarPendingPrevState) AppLog.add(
                                applicationContext, "INFO", "avatar", accountId,
                                "avatar-state-$state")
                        }
                        AppLog.add(applicationContext, if (ok) "DEBUG" else "WARN", "avatar", accountId, if (ok) "avatar tersimpan" else "avatar gagal: unduh")
                    }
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

    /** DeepSeek: cocokkan taskId persis, jangan appTasks[0]. */
    private fun excludeTaskFromRecents() {
        runCatching {
            val am = getSystemService(ACTIVITY_SERVICE) as ActivityManager
            am.appTasks.forEach { appTask ->
                if (appTask.taskInfo.taskId == taskId)
                    appTask.setExcludeFromRecents(true)
            }
        }
    }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        // Patch DeepSeek: HyperOS mengabaikan exclude manifest,
        // paksa runtime berulang (onCreate/post/onResume/onPause).
        excludeTaskFromRecents()
        window.decorView.post { excludeTaskFromRecents() }
        cleanupLater()
        openStartedAt = System.currentTimeMillis()
        val requested = Account.from(JSONObject(intent.getStringExtra("account")!!))
        // Read the stored account, so a task restored from Recents never uses an outdated proxy.
        val stored = runCatching { Store(this).load().firstOrNull { it.id == requested.id } }.getOrNull()
        if (stored == null) { finish(); return }
        // Exit efektif (mode bersama meng-override per akun).
        val a = SharedExit.effective(this, stored)
        unlockMode = intent.getBooleanExtra("unlock", false)
        usageMode = intent.getBooleanExtra("usage", false)
        avatarForceRefresh = intent.getBooleanExtra("refreshAvatar", false)
        accountId = a.id
        accountLabel = a.label; AppLog.noteLabel(a.label)
        slotIndex = intent.getIntExtra("slotIndex", -1)
        slotGeneration = intent.getIntExtra("slotGeneration", 0)
        // Privasi Recents saja, screenshot/record user TIDAK
        // diblokir (FLAG_SECURE lama bikin slot hitam total di
        // screen record). API 33+ thumbnail Recents dimatikan;
        // di bawah itu tidak ada jaminan thumbnail — disebut
        // jujur di log, bukan pura-pura aman.
        if (Build.VERSION.SDK_INT >= 33) {
            runCatching { setRecentsScreenshotEnabled(false) }
            AppLog.add(this, "INFO", "slot", a.id,
                "privasi Recents: thumbnail dimatikan (API ${Build.VERSION.SDK_INT}), " +
                "screenshot/record user tetap bisa")
        } else AppLog.add(this, "WARN", "slot", a.id,
            "privasi Recents: API ${Build.VERSION.SDK_INT} < 33, thumbnail Recents " +
            "tidak bisa dimatikan (fallback jujur), screenshot/record user tetap bisa")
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
        // Sekali per proses saja: activity dibuat ulang di proses slot yang
        // sama (keluar-masuk) memanggil lagi = IllegalStateException dan
        // finish() (bug login/refresh berulang). Akun sama = lanjut;
        // akun beda di proses sama = bunuh proses slot, mulai bersih.
        when (dataSuffixDecision(suffixAccountId, a.id)) {
            "pasang" -> runCatching {
                WebView.setDataDirectorySuffix("acc_" + a.id)
                suffixAccountId = a.id
            }.onFailure {
                AppLog.add(this, "ERROR", "slot", a.id,
                    "direktori data gagal: ${it.javaClass.simpleName}")
                finish(); return }
            "sudah" -> Unit
            else -> {
                AppLog.add(this, "WARN", "slot", a.id,
                    "proses slot bekas akun lain, restart proses")
                android.os.Process.killProcess(android.os.Process.myPid())
                return }
        }
        AppLog.add(this, "DEBUG", "slot", a.id, "proses slot siap")
        swClientFailed = !installSwClientClosed(a)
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
        mediaIndicator = TextView(this).apply { visibility = android.view.View.GONE
            setPadding(8, 4, 8, 4); textSize = 13f; typeface = Typeface.DEFAULT_BOLD
            setTextColor(materialYouColor(this@SlotActivity, "primary"))
            accessibilityLiveRegion = android.view.View.ACCESSIBILITY_LIVE_REGION_POLITE }
        bar.addView(mediaIndicator)
        bar.addView(Button(this, null, android.R.attr.borderlessButtonStyle).apply {
            text = "↻"; minHeight = (48 * resources.displayMetrics.density).toInt(); minWidth = (48 * resources.displayMetrics.density).toInt(); setTextColor(materialYouColor(this@SlotActivity, "primary")); textSize = 18f
            contentDescription = "Muat ulang halaman"
            setOnClickListener { tick()
                AppLog.add(this@SlotActivity, "INFO", "halaman", accountId,
                    "refresh-alasan: manual")
                if (swCleanupPending) {
                    status.text = sessionNotReadyLabel(accountLabel)
                    status.contentDescription = status.text
                } else if (!gateHeld("load")) web?.reload() }
        })
        root.addView(bar)
        disconnectBannerView = TextView(this).apply {
            visibility = android.view.View.GONE
            // Loop9 banner view fokusabel sendiri (48dp),
            // muncul tidak mencuri fokus TalkBack.
            isFocusable = true
            importantForAccessibility =
                android.view.View.IMPORTANT_FOR_ACCESSIBILITY_YES
            minHeight = (48 * resources.displayMetrics.density).toInt()
            setPadding(16, 10, 16, 10); textSize = 13f
            accessibilityLiveRegion = android.view.View.ACCESSIBILITY_LIVE_REGION_POLITE
            setBackgroundColor(materialYouColor(this@SlotActivity, "surface"))
            setTextColor(materialYouColor(this@SlotActivity, "onSurface")) }
        root.addView(disconnectBannerView)
        // Loop4: bar picker (progress+batal 48dp) dan chip draft
        // (sisip/ganti/buang/urungkan 48dp), sembunyi saat kosong.
        val d4 = resources.displayMetrics.density
        pickerBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
            visibility = android.view.View.GONE
            setPadding(16, 4, 8, 4)
            setBackgroundColor(materialYouColor(this@SlotActivity, "surface")) }
        pickerText = TextView(this).apply { textSize = 13f
            accessibilityLiveRegion =
                android.view.View.ACCESSIBILITY_LIVE_REGION_POLITE
            setTextColor(materialYouColor(this@SlotActivity, "onSurface")) }
        pickerBar?.addView(pickerText, LinearLayout.LayoutParams(0, -2, 1f))
        pickerBar?.addView(Button(this).apply { text = "Batalkan salin"
            contentDescription = "Batalkan salin file untuk akun ${a.label}"
            minHeight = (48 * d4).toInt()
            setOnClickListener { tick(); pickerCancel.set(true) } })
        root.addView(pickerBar)
        // Loop19 bar unduhan in-app: satu slot aksi lebar kunci
        // label terpanjang, Batalkan slot sekunder, 48dp,
        // fokus tetap (view sama, label/semantics saja berubah,
        // update tidak pernah requestFocus/mencuri fokus).
        downloadBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
            visibility = android.view.View.GONE
            setPadding(16, 4, 8, 4)
            setBackgroundColor(materialYouColor(
                this@SlotActivity, "surface")) }
        downloadBarText = TextView(this).apply { textSize = 13f
            maxLines = 2
            setTextColor(materialYouColor(
                this@SlotActivity, "onSurface")) }
        downloadBar?.addView(downloadBarText,
            LinearLayout.LayoutParams(0, -2, 1f))
        downloadPauseBtn = Button(this).apply {
            text = downloadPauseButtonWidthLabel()
            minHeight = (48 * d4).toInt()
            minWidth = (176 * d4).toInt()
            maxLines = 1
            setOnClickListener { tick(); onDownloadPauseTap() } }
        downloadBar?.addView(downloadPauseBtn)
        downloadCancelBtn = Button(this).apply {
            text = "Batalkan"
            contentDescription = "Batalkan unduhan"
            minHeight = (48 * d4).toInt()
            maxLines = 1
            setOnClickListener { tick(); onDownloadCancelTap() } }
        downloadBar?.addView(downloadCancelBtn)
        root.addView(downloadBar)
        draftChipBar = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = android.view.View.GONE
            setPadding(16, 8, 16, 8)
            setBackgroundColor(materialYouColor(this@SlotActivity, "surface")) }
        draftChipText = TextView(this).apply { textSize = 13f
            accessibilityLiveRegion =
                android.view.View.ACCESSIBILITY_LIVE_REGION_POLITE
            setTextColor(materialYouColor(this@SlotActivity, "onSurface")) }
        draftChipBar?.addView(draftChipText)
        val draftActions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL }
        listOf("Sisipkan" to "sisip", "Ganti" to "ganti",
                "Buang" to "buang").forEach { (label, mode) ->
            draftActions.addView(Button(this).apply { text = label
                contentDescription = when (mode) {
                    "sisip" -> "Sisipkan draf"
                    "ganti" -> "Ganti isi dengan draf"
                    else -> "Buang draf" }
                minHeight = (48 * d4).toInt()
                setOnClickListener { tick(); applyDraftChip(mode) } }) }
        draftUndoButton = Button(this).apply { text = "Urungkan"
            contentDescription = "Urungkan draf"
            minHeight = (48 * d4).toInt()
            visibility = android.view.View.GONE
            setOnClickListener { tick(); undoDraftChip() } }
        draftActions.addView(draftUndoButton)
        draftChipBar?.addView(draftActions)
        root.addView(draftChipBar)
        setContentView(root)
        if (swClientFailed) {
            status.text = "Diblokir: jalur internet akun ini " +
                "tidak bisa diamankan di HP ini"
            status.contentDescription = status.text
            return
        }
        if (a.type == "none") {
            if (unlockMode) { unlockStart(); if (!a.strict) load(a) }
            else if (a.strict) blockExit("akun ini belum punya jalur internet khusus") else load(a)
            return
        }
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE) ||
            !WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            AppLog.add(this, "ERROR", "proxy", a.id, "WebView tidak mendukung proxy aman, halaman diblokir")
            status.text = "Diblokir: HP ini tidak mendukung jalur internet aman untuk akun ini"
            status.contentDescription = status.text
            return
        }
        connect(a, useExitCache = true)
    }

    private var slotIndex = -1
    private var slotGeneration = 0
    private lateinit var account: Account
    private var disconnectBannerView: TextView? = null
    // Loop4 gerbang exit nyata: satu pintu load/avatar/kuota/
    // download, terikat akun+generasi slot. Gagal/ganti/renderer
    // crash mengunci lagi; respons generasi basi dibuang.
    @Volatile private var exitGateState = "terkunci"
    @Volatile private var exitGateGeneration = 0
    @Volatile private var exitGateAccountId = ""
    @Volatile private var exitGateTimedOutGen = -1
    private val exitCheckInFlight = AtomicBoolean(false)
    // Loop5: umur verifikasi hanya label status, bukan izin.
    @Volatile private var exitVerifiedAtMs = 0L
    private var lastRetryAnnounce: String? = null
    // Loop9: kanal retry tertahan gerbang (dedupe set, label
    // statis) + download aktif per akun+sebab+generasi.
    private val pendingRetryChannels =
        java.util.Collections.synchronizedSet(mutableSetOf<String>())
    // Loop10: umur antre per kanal buat prioritas+aging nyata.
    private val pendingRetrySince =
        java.util.concurrent.ConcurrentHashMap<String, Long>()
    @Volatile private var pendingConnectedAnnounce = false
    @Volatile private var connectedAnnouncedGen = -1
    @Volatile private var identityValid = true
    // Loop19 token bounded: key -> waktu klaim monotonik,
    // dibersihkan saat klaim berikut (tanpa timer).
    private val announceClaimedKeys =
        java.util.Collections.synchronizedMap(
            mutableMapOf<String, Long>())
    @Volatile private var anchorRestored = false
    // Loop11 SW cleanup terverifikasi sebelum load baru.
    @Volatile private var swCleanupPending = false
    @Volatile private var swCleanupGen = 0
    @Volatile private var swCleanupJsDone = false
    @Volatile private var sessionCookiePending = false
    @Volatile private var swClientFailed = false
    private val activeDownloadKeys =
        java.util.Collections.synchronizedSet(mutableSetOf<String>())
    private var cachedPageTitle = ""
    private var cachedPageTitleAt = 0L
    private var lastRetryAnnounceAt = 0L
    private fun announceConnectedAfterFocus(timedOut: Boolean) {
        // Loop18 klaim token atomik kejadian+akun+generasi:
        // callback fokus vs timeout, pemenang saja bicara.
        val tokenKey = announceTokenKey("terhubung", accountId,
            exitGateGeneration)
        synchronized(announceClaimedKeys) {
            val nowMs = android.os.SystemClock.elapsedRealtime()
            val pruned = announceTokenPrune(
                announceClaimedKeys.toMap(), nowMs)
            announceClaimedKeys.clear()
            announceClaimedKeys.putAll(pruned)
            if (!announceTokenClaim(
                    tokenKey in announceClaimedKeys)) return
            announceClaimedKeys[tokenKey] = nowMs }
        if (!pendingConnectedAnnounce) return
        val msg = connectedAnnounceAfterFocus(accountLabel,
            focusLanded = !timedOut, timedOut = timedOut,
            restored = anchorRestored,
            alreadyAnnounced =
                connectedAnnouncedGen == exitGateGeneration)
            ?: return
        pendingConnectedAnnounce = false
        connectedAnnouncedGen = exitGateGeneration
        lastRetryAnnounce = msg
        lastRetryAnnounceAt = System.currentTimeMillis()
        status.contentDescription = msg
        status.announceForAccessibility(msg)
    }
    private fun announceRetryOnce(outcome: String) {
        // Loop10: berhasil diumumkan sesudah fokus jangkar/judul
        // mendarat (onPageFinished), batas 3dtk polite sekali.
        if (outcome == "berhasil") {
            pendingConnectedAnnounce = true
            anchorRestored = false
            handler.postDelayed(
                { announceConnectedAfterFocus(timedOut = true) },
                3_000)
            return
        }
        val msg = retryAnnounceAfter(accountLabel, outcome) ?: return
        val now = System.currentTimeMillis()
        if (!retryAnnounceShouldSend(lastRetryAnnounce, msg,
                now - lastRetryAnnounceAt)) return
        lastRetryAnnounce = msg; lastRetryAnnounceAt = now
        status.contentDescription = msg
        if (outcome == "gagal") {
            status.isFocusable = true; status.requestFocus() }
        status.announceForAccessibility(msg)
    }
    private fun gateAllows(path: String,
                           gen: Int = exitGateGeneration): Boolean {
        if (!::account.isInitialized) return false
        return exitGatePathAllowed(path,
            account.type != "none" || account.strict, exitGateState,
            forwarder != null && forwarder?.blocked != true,
            lastExit != null, exitGateAccountId == accountId,
            gen == exitGateGeneration)
    }
    /** true = ditahan gerbang. Avatar/kuota latar diam (cukup
     *  log), load/download bicara sebab manusia tanpa IP/proxy. */
    private fun gateHeld(path: String,
                         gen: Int = exitGateGeneration): Boolean {
        if (gateAllows(path, gen)) return false
        AppLog.add(applicationContext, "WARN", "proxy", accountId,
            "$path ditahan gerbang exit akun $accountLabel " +
            "(keadaan $exitGateState), nol fallback IP asli")
        if (path in listOf("avatar", "kuota", "download")) {
            pendingRetryChannels.add(path)
            pendingRetrySince.putIfAbsent(path,
                System.currentTimeMillis()) }
        if (!exitGatePathSilent(path)) {
            val queue = retryQueueLabel(accountLabel,
                pendingRetryChannels.toList())
            val label = exitGateSkeletonLabel(accountLabel,
                exitGateState) +
                if (queue.isBlank()) "" else " $queue"
            status.text = label
            status.contentDescription = label
        }
        return true
    }
    /** Loop10 dispatch antre prioritas lintas kanal: urutan
     *  retryQueueOrder (download>kuota>avatar+aging), izin
     *  akun+generasi+gate dicek ulang saat dispatch. Kanal
     *  avatar/kuota tanpa WebView tetap antre sampai halaman
     *  selesai; download jalan dari job tersimpan akun ini. */
    private fun dispatchPendingRetry() {
        if (pendingRetryChannels.isEmpty()) return
        val now = System.currentTimeMillis()
        // Loop13 urutan dari antre bersama (dedupe+cap3+
        // aging), dispatch tetap di slot pemilik item.
        val order = sharedQueueOrder(pendingRetryChannels.map {
            Triple(accountId, it,
                now - (pendingRetrySince[it] ?: now)) })
            .map { it.second }
        for (channel in order) {
            // Generasi dibaca ulang tepat saat dispatch kanal
            // ini, bukan sekali saat antre mulai diproses.
            val gen = exitGateGeneration
            val key = exitGateSingleFlightKey(accountId, gen)
            // Loop18 satu titik keputusan dispatch: antre
            // basi (akun/generasi/logout=gerbang terkunci)
            // dibuang di sini, bukan dijalankan.
            if (!dispatchQueueItemAllowed(accountId, accountId,
                    gen == exitGateGeneration, identityValid)) {
                pendingRetryChannels.remove(channel)
                pendingRetrySince.remove(channel)
                val staleMsg = dispatchStaleLabel(channel,
                    accountLabel)
                if (staleMsg.isNotBlank()) {
                    status.text = staleMsg
                    status.contentDescription = staleMsg
                    status.announceForAccessibility(staleMsg) }
                continue }
            if (!retryDispatchPermit(channel, key,
                    exitGateSingleFlightKey(accountId,
                        exitGateGeneration),
                    gateAllows(channel, gen),
                    channel in pendingRetryChannels) ||
                !sharedQueueDispatchPermit(accountId, gen,
                    accountId, exitGateGeneration,
                    gateAllows(channel, gen),
                    channel in pendingRetryChannels,
                    pendingRetryChannels.size)) continue
            val w = web
            when (channel) {
                "download" -> {
                    val jobs = downloadJobs.values.filter {
                        it.accountId == accountId }
                    if (jobs.isEmpty()) {
                        pendingRetryChannels.remove(channel)
                        pendingRetrySince.remove(channel)
                    } else {
                        pendingRetryChannels.remove(channel)
                        pendingRetrySince.remove(channel)
                        jobs.forEach { startDownload(it) } } }
                "kuota" -> if (w != null) {
                    pendingRetryChannels.remove(channel)
                    pendingRetrySince.remove(channel)
                    captureQuota(w) }
                "avatar" -> if (w != null) {
                    pendingRetryChannels.remove(channel)
                    pendingRetrySince.remove(channel)
                    captureAvatar(w) }
            }
        }
        if (order.isNotEmpty()) AppLog.add(applicationContext,
            "INFO", "proxy", accountId,
            "antre retry dispatch urutan ${order.joinToString(",")} akun $accountLabel")
    }
    /** Loop10 batal antre eksplisit: yang menunggu dibatalkan
     *  beneran (bukan label disembunyikan), disebut sekali. */
    private fun cancelPendingRetryQueue() {
        if (pendingRetryChannels.isEmpty()) return
        pendingRetryChannels.clear(); pendingRetrySince.clear()
        val msg = retryQueueCancelLabel(accountLabel)
        status.text = msg; status.contentDescription = msg
        status.announceForAccessibility(msg)
        AppLog.add(applicationContext, "INFO", "proxy", accountId, msg)
    }
    // Loop4 picker progress/cancel + chip draft sisip/ganti/buang.
    private val pickerCancel = AtomicBoolean(false)
    @Volatile private var pickerDoneFiles = 0
    private var pickerBar: LinearLayout? = null
    private var pickerText: TextView? = null
    private var draftChipBar: LinearLayout? = null
    private var draftChipText: TextView? = null
    private var draftUndoButton: Button? = null
    private var pendingDraft = ""
    private var pendingDraftChat = ""
    private var pendingDraftAt = 0L
    private var draftUndoKind = ""
    private var draftUndoText = ""
    private var draftUndoChat = ""
    private var draftUndoAt = 0L
    private var rendererCrashes = 0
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
            handler.postDelayed(this, 1000L)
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
            text = if (isEnabled) "Coba lagi koneksi" else "Coba lagi koneksi habis"
        }
        retry?.apply {
            isEnabled = loadingRetryAllowed(exitRetryAttempts)
            text = if (isEnabled) "Coba lagi koneksi" else "Coba lagi koneksi habis"
        }
        // Batal/tunda: fokus balik pemicu, tanpa pengumuman ekstra.
        if (retryFocusAfter("batal") == "pemicu")
            (retry ?: loadingRetry)?.requestFocus()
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
    @Volatile private var loadingStartedAt = 0L
    @Volatile private var loadingFinished = true
    @Volatile private var pageLoading = false
    // Error main-frame terakhir: onPageFinished/checkStatus
    // menghormatinya sampai navigasi berikutnya mulai.
    @Volatile private var mainFrameError = false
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

    /** Banner putus per akun ini saja; akun lain tidak ikut. */
    private var lastDisconnectMsg: String? = null
    private fun showDisconnect(kind: String) {
        val msg = disconnectBanner(accountLabel, kind, lastStatusLine())
        if (!disconnectBannerChanged(lastDisconnectMsg, msg) &&
            disconnectBannerView?.visibility == android.view.View.VISIBLE) return
        lastDisconnectMsg = msg
        disconnectBannerView?.apply { text = msg; contentDescription = msg
            visibility = android.view.View.VISIBLE }
        status.text = msg; status.contentDescription = msg
    }
    private fun hideDisconnect() {
        lastDisconnectMsg = null
        disconnectBannerView?.visibility = android.view.View.GONE
    }
    /** Finder composer terverifikasi: hanya textarea /
     *  contenteditable terlihat, tidak disabled/readonly,
     *  bukan field login/search/email/code, tidak di form
     *  ber-password, dan (hint composer ATAU satu-satunya
     *  kandidat terlihat di URL chat). activeElement body/
     *  div halaman TIDAK pernah diambil (dump halaman). */
    private val composerFinderJs =
        "(function(){var els=document.querySelectorAll(" +
        "'textarea,[contenteditable=\"true\"]," +
        "[contenteditable=\"plaintext-only\"]');" +
        "var ok=[];for(var i=0;i<els.length;i++){var e=els[i];" +
        "if(e.disabled||e.readOnly)continue;" +
        "var r=e.getBoundingClientRect();" +
        "if(r.width<80||r.height<16)continue;" +
        "var st=getComputedStyle(e);" +
        "if(st.display=='none'||st.visibility=='hidden')continue;" +
        "var lab=((e.placeholder||'')+' '+" +
        "(e.getAttribute('aria-label')||'')+' '+(e.name||'')+' '+" +
        "(e.id||'')+' '+(e.getAttribute('data-testid')||''))" +
        ".toLowerCase();" +
        "if(/password|e-?mail|search|log ?in|sign ?in|otp|username|verification code/.test(lab))continue;" +
        "var f=e.closest?e.closest('form'):null;" +
        "if(f&&f.querySelector('input[type=password]'))continue;" +
        "e.__mcHint=/message|chat|prompt|ask|type|write|reply|pesan|ketik|composer/.test(lab);" +
        "ok.push(e)}" +
        "var act=document.activeElement;" +
        "for(var j=0;j<ok.length;j++)if(ok[j]===act&&(ok[j].__mcHint||ok.length==1))return ok[j];" +
        "for(var k=0;k<ok.length;k++)if(ok[k].__mcHint)return ok[k];" +
        "return ok.length==1?ok[0]:null})()"
    /** Ketikan composer disimpan per akun (file app privat),
     *  hanya URL chat; login/auth/error dilewati total. */
    private fun captureDraft(w: WebView) {
        if (!draftChatUrl(w.url)) return
        runCatching { w.evaluateJavascript(
            "(function(){var c=$composerFinderJs;" +
            "if(!c)return'';var t=('value' in c?c.value:c.innerText)||'';" +
            "return t.slice(-$DRAFT_CAP)})()") { v ->
            val text = runCatching { org.json.JSONTokener(v).nextValue() as? String }
                .getOrNull().orEmpty()
            if (text.isNotBlank() && draftChatUrl(w.url)) {
                val capped = draftCapped(text)
                val f = File(filesDir, "draft_$accountId")
                val chatKey = w.url.orEmpty().substringBefore('?')
                val bound = "v4\t$accountId\t${System.currentTimeMillis()}\t$chatKey\n$capped"
                Thread { runCatching { f.writeText(bound) } }.start()
            }
        } }
    }
    private fun restoreDraft(w: WebView) {
        // Restore hanya URL chat; di auth/error draf utuh
        // menunggu, tidak disisipkan ke field login.
        if (!draftChatUrl(w.url)) return
        val f = File(filesDir, "draft_$accountId")
        if (!f.exists()) return
        val raw = runCatching { f.readText() }.getOrDefault("")
        if (raw.isBlank()) return
        if (draftContaminated(raw)) {
            // Draf lama tercemar dibersihkan sekali, tidak
            // dipulihkan/ditampilkan berulang.
            runCatching { f.delete() }
            AppLog.add(applicationContext, "INFO", "halaman",
                accountId, "draf lama tercemar dibersihkan")
            return
        }
        var text = raw; var savedAt = 0L
        if (raw.startsWith("v3\t") || raw.startsWith("v4\t")) {
            val head = raw.substringBefore('\n').split("\t", limit = 4)
            text = raw.substringAfter('\n', "")
            savedAt = head.getOrNull(2)?.toLongOrNull() ?: 0L
            val chatKey = w.url.orEmpty().substringBefore('?')
            if (!draftBoundOk(head.getOrNull(1).orEmpty(), accountId,
                    head.getOrNull(3).orEmpty(), chatKey)) {
                status.text = "$accountLabel | Draf tersimpan untuk " +
                    "percakapan lain, ketikan baru tidak ditimpa"
                status.contentDescription = status.text
                return
            }
        }
        if (text.isBlank()) return
        val quoted = org.json.JSONObject.quote(text)
        val jam = if (savedAt > 0) java.text.SimpleDateFormat(
            "HH:mm", java.util.Locale.US).format(java.util.Date(savedAt))
            else "sebelumnya"
        runCatching { w.evaluateJavascript(
            "(function(){var c=$composerFinderJs;" +
            "if(!c)return'none';var cur=c.value||c.innerText||'';" +
            "if(cur.trim())return'isi';" +
            "if('value' in c){c.value=$quoted}else{c.innerText=$quoted}" +
            "c.dispatchEvent(new Event('input',{bubbles:true}));return'kosong'})()") { v ->
            if (v.contains("isi")) {
                // Composer berisi: chip konteks+aksi, ketikan baru
                // tidak ditimpa diam-diam, isi draf tidak dibacakan.
                pendingDraft = text
                pendingDraftChat = w.url.orEmpty().substringBefore('?')
                pendingDraftAt = savedAt
                draftChipText?.text = draftChipLabel(accountLabel, jam)
                draftChipText?.contentDescription = draftChipText?.text
                draftUndoButton?.visibility = android.view.View.GONE
                draftChipBar?.visibility = android.view.View.VISIBLE
                status.text = "$accountLabel | Draf tersedia, ketikanmu utuh"
                status.contentDescription =
                    "Draf tersedia di akun $accountLabel"
            } else if (v.contains("kosong")) {
                status.text = "$accountLabel | Draf dipulihkan $jam"
                status.contentDescription =
                    "Draf sebelumnya pulih di akun $accountLabel"
            }
        } }
    }

    /** Chip draft loop4: sisip di kursor / ganti / buang, semua
     *  bisa diurungkan 10 detik hanya di akun+chat yang sama.
     *  Isi draf tidak pernah diumumkan. */
    private fun applyDraftChip(mode: String) {
        val w = web ?: return
        val chatKey = w.url.orEmpty().substringBefore('?')
        if (pendingDraft.isBlank() ||
            !draftBoundOk(accountId, accountId, pendingDraftChat, chatKey)) {
            draftChipBar?.visibility = android.view.View.GONE; return }
        if (mode == "buang") {
            draftUndoKind = "buang"; draftUndoText = pendingDraft
            draftUndoChat = pendingDraftChat
            draftUndoAt = System.currentTimeMillis()
            File(filesDir, "draft_$accountId").delete()
            pendingDraft = ""
            draftChipText?.text = "Draf dibuang"
            draftUndoButton?.visibility = android.view.View.VISIBLE
            status.contentDescription = "Draf dibuang"
            status.announceForAccessibility("Draf dibuang")
            handler.postDelayed({
                if (draftUndoKind == "buang")
                    draftChipBar?.visibility = android.view.View.GONE
            }, 10_000)
            return
        }
        val draftText = pendingDraft
        pendingDraft = "" // ketuk kedua tidak menyisipkan ganda
        val quoted = org.json.JSONObject.quote(draftText)
        val js = if (mode == "ganti")
            "(function(){var c=$composerFinderJs;" +
            "if(!c)return'';var cur=c.value||c.innerText||'';" +
            "if('value' in c){c.value=$quoted}else{c.innerText=$quoted}" +
            "c.dispatchEvent(new Event('input',{bubbles:true}));c.focus();" +
            "try{var e=(c.value||c.innerText||'').length;c.setSelectionRange(e,e)}catch(x){}return cur})()"
        else
            "(function(){var c=$composerFinderJs;" +
            "if(!c)return'';var cur=c.value||c.innerText||'';" +
            "var at=(typeof c.selectionStart=='number')?c.selectionStart:cur.length;" +
            "var d=$quoted;var next=cur.slice(0,at)+d+cur.slice(at);" +
            "if('value' in c){c.value=next}else{c.innerText=next}" +
            "c.dispatchEvent(new Event('input',{bubbles:true}));c.focus();" +
            "try{c.setSelectionRange(at+d.length,at+d.length)}catch(x){}return cur})()"
        runCatching { w.evaluateJavascript(js) { v ->
            val prev = runCatching {
                org.json.JSONTokener(v).nextValue() as? String }
                .getOrNull().orEmpty()
            draftUndoKind = mode; draftUndoText = prev
            draftUndoChat = chatKey
            draftUndoAt = System.currentTimeMillis()
            File(filesDir, "draft_$accountId").delete()
            val msg = if (mode == "ganti") "Isi diganti draf"
                else "Draf disisipkan"
            draftChipText?.text = msg
            // Sisip ikut urungkan sama seperti ganti (10dtk).
            draftUndoButton?.visibility = android.view.View.VISIBLE
            draftChipBar?.visibility = android.view.View.VISIBLE
            status.contentDescription = msg
            status.announceForAccessibility(msg)
            handler.postDelayed({
                if (draftUndoKind == mode)
                    draftChipBar?.visibility = android.view.View.GONE
            }, 10_000)
        } }
    }
    private fun undoDraftChip() {
        val w = web ?: return
        val chatKey = w.url.orEmpty().substringBefore('?')
        val age = System.currentTimeMillis() - draftUndoAt
        if (!draftUndoOk(accountId, accountId, draftUndoChat,
                chatKey, age)) {
            draftChipBar?.visibility = android.view.View.GONE
            status.text = "$accountLabel | Urungkan kedaluwarsa"
            return }
        if (draftUndoKind == "buang") {
            pendingDraft = draftUndoText
            pendingDraftChat = draftUndoChat
            val bound = "v4\t$accountId\t${System.currentTimeMillis()}" +
                "\t$draftUndoChat\n$draftUndoText"
            Thread { runCatching {
                File(filesDir, "draft_$accountId").writeText(bound) } }
                .start()
            draftChipText?.text = draftChipLabel(accountLabel, "sebelumnya")
            draftUndoButton?.visibility = android.view.View.GONE
            status.announceForAccessibility("Draf dikembalikan")
        } else if (draftUndoKind == "ganti" || draftUndoKind == "sisip") {
            val quoted = org.json.JSONObject.quote(draftUndoText)
            runCatching { w.evaluateJavascript(
                "(function(){var c=$composerFinderJs;" +
                "if(!c)return;if('value' in c){c.value=$quoted}" +
                "else{c.innerText=$quoted}" +
                "c.dispatchEvent(new Event('input',{bubbles:true}));c.focus()})()",
                null) }
            draftChipBar?.visibility = android.view.View.GONE
            status.announceForAccessibility("Isi sebelumnya dikembalikan")
        }
        draftUndoKind = ""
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
                    text = "Coba lagi koneksi"
                    contentDescription = "Coba lagi koneksi akun $accountLabel"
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
                                "Login ulang dulu" else "Coba lagi koneksi habis"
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
                                isEnabled = true; text = "Coba lagi koneksi"
                            } else {
                                isEnabled = false
                                text = "Coba lagi koneksi habis"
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


    private fun proxyHash(a: Account): String =
        // Ikat konfigurasi penuh + akun + salt instalasi;
        // yang disimpan cuma hash, token/cookie nol di file.
        java.security.MessageDigest.getInstance("SHA-256")
            .digest(listOf(AppLog.identitySalt(applicationContext),
                a.id, a.type, a.host, a.port.toString(),
                a.user, a.pass, a.path, a.backup,
                a.strict.toString())
                .let { lengthPrefixed(it) }.toByteArray())
            .joinToString("") { "%02x".format(it) }
    private fun exitCacheFile(id: String) =
        File(filesDir, "exit_verified_$id")
    private fun networkHash(): String = runCatching {
        val cm = getSystemService(android.net.ConnectivityManager::class.java)
        val net = cm.activeNetwork
        val caps = net?.let { cm.getNetworkCapabilities(it) }
        val lp = net?.let { cm.getLinkProperties(it) }
        val raw = listOf(
            caps?.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI).toString(),
            caps?.hasTransport(android.net.NetworkCapabilities.TRANSPORT_CELLULAR).toString(),
            caps?.hasTransport(android.net.NetworkCapabilities.TRANSPORT_VPN).toString(),
            lp?.interfaceName.orEmpty(),
            lp?.dnsServers?.joinToString(",") { it.hostAddress.orEmpty() }.orEmpty()
        )
        java.security.MessageDigest.getInstance("SHA-256")
            .digest(lengthPrefixed(listOf(
                AppLog.identitySalt(applicationContext)) + raw)
                .toByteArray()).joinToString("") { "%02x".format(it) }
    }.getOrDefault("")
    private fun appVersionCode(): Int = runCatching {
        @Suppress("DEPRECATION")
        packageManager.getPackageInfo(packageName, 0).versionCode
    }.getOrDefault(0)
    private fun saveExitCache(a: Account, exit: String,
                              route: String = "utama") {
        runCatching { exitCacheFile(a.id).writeText(
            System.currentTimeMillis().toString() + "\n" +
            android.os.SystemClock.elapsedRealtime().toString() +
            "\n" + proxyHash(a) + "\n" + exit + "\n" +
            networkHash() + "\n" + appVersionCode() + "\n" + route) }
    }
    /** Cache verifikasi exit 15 menit: lewati probe, load tetap
     *  lewat forwarder fail-closed. Strict tidak pakai cache. */
    private fun tryExitCache(a: Account, f: Forwarder): Boolean {
        if (a.strict || f.blocked) return false
        val lines = runCatching {
            exitCacheFile(a.id).readLines() }.getOrNull() ?: return false
        val ts = lines.getOrNull(0)?.toLongOrNull() ?: return false
        val elapsed = lines.getOrNull(1)?.toLongOrNull()
            ?: return false
        val hash = lines.getOrNull(2).orEmpty()
        val exit = lines.getOrNull(3).orEmpty()
        val now = System.currentTimeMillis()
        if (exit.isBlank() || !exitCacheValid(ts, now, hash,
                proxyHash(a), elapsed,
                android.os.SystemClock.elapsedRealtime()) ||
            !exitCacheContextOk(lines.getOrNull(4).orEmpty(),
                networkHash(),
                lines.getOrNull(5)?.toIntOrNull() ?: 0,
                appVersionCode()) ||
            !exitCacheRouteOk(lines.getOrNull(6).orEmpty(),
                if (f.onBackup) "cadangan" else "utama"))
            return false
        lastExit = exit; exitVerifiedAtMs = ts
        exitGateState = exitGateNext(exitGateState, "lolos")
        hideDisconnect()
        val routeLabel = if (lines.getOrNull(6) == "cadangan")
            "jalur cadangan" else "jalur utama"
        status.text = "${a.label} | jalur internet: " +
            exit.removeSuffix(" (cadangan)") + " · " + routeLabel +
            " · " + exitCacheAgeLabel(now - ts) +
            " (data tersimpan)"
        status.contentDescription = status.text
        Events.add(this, a.id, "exit", exit)
        AppLog.add(this, "INFO", "proxy", a.id,
            "data jalur tersimpan dipakai, " + exitCacheAgeLabel(now - ts) +
            ", load tetap lewat forwarder fail-closed")
        if (web == null) load(a)
        dispatchPendingRetry(); unlockStart()
        return true
    }

    /** SW client dipasang awal proses slot, default tertutup:
     *  fetch service worker lama ditahan 503 sampai gerbang
     *  jalur terbuka, bukan menunggu load pertama. */
    private fun installSwClientClosed(a: Account): Boolean {
        if (a.type == "none" && !a.strict) return true
        return runCatching {
            ServiceWorkerController.getInstance()
                .setServiceWorkerClient(object : ServiceWorkerClient() {
                    override fun shouldInterceptRequest(
                        request: WebResourceRequest): WebResourceResponse? =
                        if (gateAllows("service-worker")) null
                        else WebResourceResponse("text/plain",
                            "utf-8", 503, "jalur belum terverifikasi",
                            emptyMap(),
                            java.io.ByteArrayInputStream(ByteArray(0)))
                })
        }.onFailure {
            AppLog.add(this, "ERROR", "sesi", a.id,
                "penjaga worker gagal dipasang, halaman diblokir")
        }.isSuccess
    }
    private fun connect(a: Account, useExitCache: Boolean = false) {
        identityValid = true
        handler.removeCallbacks(approve)
        handler.postDelayed(approve, 5000)
        // Generasi baru tiap verifikasi: respons lama dibuang,
        // semua jalur menunggu pintu yang sama (single-flight).
        exitGateGeneration++
        exitGateAccountId = a.id
        exitGateState = exitGateNext("terkunci", "mulai")
        lastExit = null
        showSkeleton(true)
        retry?.let { root.removeView(it) }
        retry = null
        retryStop?.let { root.removeView(it) }
        retryStop = null
        retryDefer?.let { root.removeView(it) }
        retryDefer = null
        status.text = skeletonGateWaitLabel(a.label)
        status.contentDescription = status.text
        showLoading("Memeriksa jalur internet akun ini…")
        val f = Forwarder(a,
            {
                AppLog.add(applicationContext, "WARN", "proxy", a.id, "koneksi lewat proxy gagal: $it")
                if (resumed && (a.strict || unlockPhase != 0))
                    runOnUiThread { probeExit() }
            },
            { n ->
                AppLog.add(applicationContext, "WARN", "proxy", a.id,
                    "exit pindah ke proxy " + if (n == 1) "cadangan" else "utama")
                // Rute berubah tidak diam: label rute nyata tampil
                // dan exit diperiksa ulang; callback forwarder
                // lama/akun lain dibuang.
                runOnUiThread {
                    val current = forwarder
                    if (current != null && a.id == accountId &&
                            (web != null ||
                                exitGateState == "terbuka")) {
                        status.text = "${a.label} | jalur " +
                            (if (n == 1) "cadangan" else "utama") +
                            ", memeriksa ulang…"
                        status.contentDescription = status.text
                        check(a, current) } }
            })
        val oldForwarder = forwarder
        forwarder = f
        f.start()
        AppLog.add(this, "DEBUG", "proxy", a.id, "mengecek proxy " + proxySummary(a) + ", WebView slot ini lewat forwarder lokal akun ini")
        val config = ProxyConfig.Builder().addProxyRule("http://127.0.0.1:${f.port}").build()
        val connectGen = exitGateGeneration
        ProxyController.getInstance().setProxyOverride(
            config, mainExecutor) {
            // Override baru sudah terpasang: forwarder lama
            // ditutup/diblokir sekarang (sebelum ini WebView
            // masih menunjuk port lama, jangan diputus duluan).
            if (oldForwarder != null && oldForwarder !== f &&
                    oldForwarder !== forwarder)
                oldForwarder.close()
            // Callback override lama dibuang: tidak membuka
            // gerbang forwarder/generasi baru.
            if (!isDestroyed && f === forwarder &&
                    connectGen == exitGateGeneration &&
                    a.id == accountId) {
                if (!(useExitCache && tryExitCache(a, f)))
                    check(a, f)
            }
        }
    }

    /** Strict mode: two failed probes in a row block the page. */
    private fun probeExit() {
        if (!resumed) return // background bukan bukti exit mati
        val f = forwarder ?: return
        if (f.blocked || !probing.compareAndSet(false, true)) return
        thread {
            val dead = !f.healthy() && !f.healthy()
            probing.set(false)
            if (dead) runOnUiThread { if (f === forwarder && !f.blocked) blockExit("jalur internet tidak bisa dipakai") }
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
        exitGateState = exitGateNext(exitGateState, "gagal")
        exitGateGeneration++
        // Ketikan/state disimpan sebelum WebView dihancurkan.
        web?.let { captureDraft(it); saveWebState(it) }
        showDisconnect("exit")
        root.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
        forwarder?.block()
        handler.removeCallbacks(watch)
        handler.removeCallbacks(approve)
        handler.removeCallbacks(health)
        handler.removeCallbacks(avatarRetry)
        handler.removeCallbacks(unlockPoll)
        if (unlockPhase != 0) unlockFinish("proxy-gagal")
        hideLoading()
        // blockExit TIDAK destroy WebView: sesi/halaman tetap,
        // cuma disembunyikan + loading berhenti. Retry connect
        // pakai WebView yang sama, tanpa login/refresh ulang.
        web?.let { captureDraft(it); saveWebState(it); it.stopLoading() }
        CookieManager.getInstance().flush()
        webWrap?.visibility = android.view.View.GONE
        runCatching { exitCacheFile(accountId).delete() }
        AppLog.add(this, "ERROR", "proxy", accountId, "exit diblokir: $reason")
        Events.add(this, accountId, "exit", "diblokir")
        status.text = "$accountLabel | Diblokir: $reason"
        status.contentDescription = status.text
        // Hitam jangan diam: skeleton nama akun + sebab + coba
        // lagi/kembali (showRetry), bukan layar kosong.
        showSkeleton(true)
        if (account.type != "none") showRetry()
        // TalkBack: gagal final fokus judul, anti-flap gabungan.
        announceRetryOnce("gagal")
    }

    private fun showRetry() {
        if (retry != null) return
        // Retry exit berbatas + backoff hitung mundur, bukan ketuk
        // beruntun tanpa batas; Berhenti selalu bisa, akun lain
        // tidak terkunci.
        retry = Button(this).apply {
            text = if (loadingRetryAllowed(exitRetryAttempts))
                "Coba lagi koneksi" else "Coba lagi koneksi habis"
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
                    text = "Coba lagi koneksi habis"; isEnabled = false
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
        // Loop6 single-flight: verifikasi paralel tidak menumpuk;
        // retry manual/backoff tetap lewat pintu yang sama.
        if (!exitGateRetryShouldStart(exitCheckInFlight.get(),
                attempt)) return
        if (!exitCheckInFlight.compareAndSet(false, true)) {
            // Loop16 satu verifikasi per slot jalan, yang lain
            // label menunggu giliran (bukan exit bermasalah).
            status.text = exitVerifyWaitLabel(a.label)
            status.contentDescription = status.text
            return }
        status.text = exitVerifyRunningLabel(a.label)
        status.contentDescription = status.text
        val gateGen = exitGateGeneration
        val gateKey = exitGateSingleFlightKey(a.id, gateGen)
        val port = f.port
        // Loop17 probe hanya lewat proxy (DNS jarak jauh);
        // port tidak valid = blokir, jangan resolve lokal.
        if (exitProbeDnsMode(port > 0) !=
                "dns-jarak-jauh-lewat-proxy") {
            // Loop19 CAS terminal: pemenang saja melepas.
            exitCheckInFlight.compareAndSet(true, false)
            status.text = exitVerifyWaitLabel(a.label)
            status.contentDescription = status.text
            return }
        thread {
            val result = runCatching {
                // Satu jalur upstream sama WebView, tanpa listener
                // loopback 407 yang tidak dijawab HttpURLConnection.
                val r = f.httpsOpen(IP_CHECK, timeoutMs = exitGateTimeoutMs())
                try {
                    require(r.status in 200..299) { "HTTP ${r.status}" }
                    val o = JSONObject(r.body.bufferedReader().readText())
                    o.getString("country") + " / " + o.optString("city")
                } finally { r.close() }
            }
            runOnUiThread {
                // Loop19 permit CAS terminal eksplisit:
                // transisi pertama menang (sukses/gagal/
                // timeout/batal/basi), yang kalah tidak
                // melepas lagi/tidak mengubah state.
                val permitStage = when {
                    isDestroyed -> "destroy"
                    gateGen != exitGateGeneration ||
                        a.id != accountId -> "generasi-basi"
                    result.exceptionOrNull()?.javaClass
                        ?.simpleName ==
                        "SocketTimeoutException" -> "timeout"
                    result.isSuccess -> "sukses"
                    else -> "gagal" }
                if (exitVerifyPermitCasWon("jalan", permitStage))
                    exitCheckInFlight.compareAndSet(true, false)
                if (isDestroyed || f !== forwarder || f.blocked ||
                    gateGen != exitGateGeneration ||
                    a.id != accountId ||
                    !exitGateResultForKey(gateKey,
                        exitGateSingleFlightKey(accountId,
                            exitGateGeneration)))
                    return@runOnUiThread
                // Loop6: sukses terlambat sesudah timeout generasi
                // ini dibuang, gerbang tidak terbuka belakangan.
                if (result.isSuccess && !exitGateLateResultOpensGate(
                        gateGen == exitGateGeneration,
                        exitGateTimedOutGen == gateGen)) {
                    AppLog.add(this, "WARN", "proxy", a.id,
                        "sukses exit terlambat sesudah timeout " +
                        "dibuang, gerbang tetap terkunci")
                    return@runOnUiThread
                }
                if (result.exceptionOrNull()?.javaClass?.simpleName ==
                        "SocketTimeoutException")
                    exitGateTimedOutGen = gateGen
                result.exceptionOrNull()?.let { e ->
                    val cls = e.javaClass.simpleName
                    if (proxyRetryable(cls, e.message) && attempt < 2) {
                        AppLog.add(this, "WARN", "proxy", a.id,
                            "cek exit: ${proxyErrorLabel(cls, e.message)}, coba lagi ${attempt + 1}/2")
                        exitRetryAttempts = attempt + 1
                        status.text = exitGateStatusLabel(a.label,
                            exitGateState, timedOut = false,
                            flapping = true)
                        status.contentDescription = status.text
                        startRetryCountdown(retryBackoffMs(attempt)) {
                            if (f === forwarder && !f.blocked)
                                check(a, f, attempt + 1)
                        }
                        return@runOnUiThread
                    }
                    AppLog.add(this, "ERROR", "proxy", a.id, "cek exit: ${proxyErrorLabel(cls, e.message)}")
                }
                val exit = result.getOrNull()?.let { if (f.onBackup) "$it (cadangan)" else it }
                lastExit = exit
                if (exit != null) { exitVerifiedAtMs =
                    System.currentTimeMillis()
                    saveExitCache(a, exit,
                        if (f.onBackup) "cadangan" else "utama") }
                exitGateState = exitGateNext(exitGateState,
                    if (exit != null) "lolos" else "gagal")
                if (exit != null && exitRetryAttempts > 0)
                    announceRetryOnce("berhasil")
                if (exit == null && unlockMode) { unlockStart(); return@runOnUiThread }
                if (exit == null && a.strict) { blockExit("pemeriksaan jalur internet gagal"); return@runOnUiThread }
                Events.add(this, a.id, "exit", exit ?: "proxy gagal")
                if (exit == null) { showDisconnect(disconnectKind(networkUp(), true, false)); showSkeleton(true); if (web == null) showRetry()
                    // Timeout != exit mati: label kedaluwarsa jujur.
                    if (exitGateTimedOutGen == gateGen) {
                        status.text = exitGateStatusLabel(a.label,
                            exitGateState, timedOut = true,
                            flapping = false)
                        status.contentDescription = status.text } }
                else { hideDisconnect(); status.text = "${a.label} | jalur internet: $exit · " + exitGateVerifiedAgeLabel(System.currentTimeMillis() - exitVerifiedAtMs); if (web == null) load(a); dispatchPendingRetry(); unlockStart() }
            }
        }
    }

    /** Lepas WebView tuntas: parent, client, JS interface,
     *  download listener, baru destroy. web=null bila itu dia. */
    private fun destroyWebView(view: WebView) {
        runCatching { view.stopLoading() }
        runCatching { (view.parent as? android.view.ViewGroup)
            ?.removeView(view) }
        runCatching { view.webViewClient = WebViewClient() }
        runCatching { view.webChromeClient = WebChromeClient() }
        runCatching { view.removeJavascriptInterface("McAvatar") }
        runCatching { view.setDownloadListener(null) }
        if (web === view) web = null
        avatarBridge = null
        runCatching { view.destroy() }
    }

    private fun load(a: Account) {
        // Pintu load: proxy/strict belum TERBUKA = skeleton
        // sebab+retry, tidak ada loadUrl/preconnect bocor.
        if (a.type != "none" && gateHeld("load")) {
            showSkeleton(true); showRetry(); return }
        // Loop11 load baru tertutup sampai SW/cache lama
        // terverifikasi bersih (gagal/timeout tetap kunci).
        if (swCleanupPending) {
            status.text = sessionPreparingLabel(accountLabel)
            status.contentDescription = status.text
            showSkeleton(true); showRetry(); return }
        showSkeleton(false)
        // WebView lama (kalau ada) dihancurkan dulu: dua WebView
        // hidup di satu slot = polling/client lama nyangkut.
        web?.let { old ->
            handler.removeCallbacks(watch)
            handler.removeCallbacks(approve)
            handler.removeCallbacks(health)
            handler.removeCallbacks(avatarRetry)
            handler.removeCallbacks(unlockPoll)
            webWrap?.let { root.removeView(it) }
            webWrap = null; loadingOverlay = null
            loadingText = null; loadingActions = null
            destroyWebView(old)
        }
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
        // penting dan tidak waived (renderer slot hidup tidak
        // dibunuh saat tersembunyi), pre-raster 1 WebView/slot.
        w.settings.javaScriptEnabled = true
        w.settings.domStorageEnabled = true
        @Suppress("DEPRECATION") w.settings.databaseEnabled = true
        w.settings.cacheMode = WebSettings.LOAD_DEFAULT
        w.settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
        w.settings.allowFileAccess = false
        w.settings.allowContentAccess = false
        @Suppress("DEPRECATION")
        w.settings.allowFileAccessFromFileURLs = false
        @Suppress("DEPRECATION")
        w.settings.allowUniversalAccessFromFileURLs = false
        w.settings.mediaPlaybackRequiresUserGesture = false
        w.settings.setSupportZoom(true)
        w.settings.builtInZoomControls = true
        w.settings.displayZoomControls = false
        w.settings.textZoom = 100
        runCatching { w.setRendererPriorityPolicy(
            WebView.RENDERER_PRIORITY_IMPORTANT, false) }
        if (WebViewFeature.isFeatureSupported(WebViewFeature.OFF_SCREEN_PRERASTER))
            runCatching { WebSettingsCompat.setOffscreenPreRaster(w.settings, true) }
        if (a.type == "none") {
            if (WebViewFeature.isFeatureSupported(WebViewFeature.SAFE_BROWSING_ENABLE))
                runCatching { WebSettingsCompat.setSafeBrowsingEnabled(w.settings, true) }
        } else {
            // Safe Browsing lookup tidak lewat proxy akun: matikan di akun
            // proxy biar tidak bypass/bocor; mixed-never + fail-closed tetap.
            w.settings.safeBrowsingEnabled = false
            // WebRTC UDP langsung bisa bocor IP asli di luar proxy:
            // paksa relay-only (TURN) + buang kandidat host/srflx/prflx.
            // Tanpa relay call gagal jujur, bukan bocor diam-diam.
            WebViewCompat.addDocumentStartJavaScript(w, """
                (() => { const Orig = window.RTCPeerConnection || window.webkitRTCPeerConnection;
                if (!Orig || Orig.__mcRelayOnly) return;
                function RelayOnly(cfg, ...rest) {
                  const c = Object.assign({}, cfg || {}, {iceTransportPolicy:'relay'});
                  const pc = new Orig(c, ...rest);
                  const add = pc.addIceCandidate.bind(pc);
                  pc.addIceCandidate = cand => {
                    const s = cand && (cand.candidate || '');
                    if (s && !/ typ relay( |$)/.test(s)) return Promise.resolve();
                    return add(cand); };
                  return pc; }
                RelayOnly.prototype = Orig.prototype;
                Object.defineProperty(RelayOnly, '__mcRelayOnly', {value:true});
                for (const k of ['RTCPeerConnection','webkitRTCPeerConnection'])
                  try { Object.defineProperty(window, k, {value:RelayOnly, configurable:true}); } catch(e) {}
                })();
            """.trimIndent(), setOf("*"))
            // Timezone perangkat jangan lawan exit: akun proxy tampil UTC.
            WebViewCompat.addDocumentStartJavaScript(w, """
                (() => { try {
                  const orig = Intl.DateTimeFormat.prototype.resolvedOptions;
                  Intl.DateTimeFormat.prototype.resolvedOptions = function() {
                    const o = orig.call(this); o.timeZone = 'UTC'; return o; };
                  Date.prototype.getTimezoneOffset = () => 0;
                } catch(e) {} })();
            """.trimIndent(), setOf("*"))
        }
        // SW client sudah dipasang awal proses (tertutup).
        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(w, true)
        w.settings.setGeolocationEnabled(false)
        // Autofill per-app bisa menempel kredensial akun lain ke
        // slot ini: matikan autofill WebView slot, login manual
        // per akun tetap jalan.
        w.importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
        w.webChromeClient = object : WebChromeClient() {
            override fun onPermissionRequest(request: PermissionRequest) {
                if (!museOrigin(request.origin?.toString())) {
                    AppLog.add(applicationContext, "WARN", "izin", accountId,
                        "permintaan mic/kamera origin bukan muse.ai ditolak")
                    request.deny(); return
                }
                val wanted = request.resources.filter {
                    it == PermissionRequest.RESOURCE_AUDIO_CAPTURE ||
                    it == PermissionRequest.RESOURCE_VIDEO_CAPTURE }.toTypedArray()
                if (wanted.isEmpty()) { request.deny(); return }
                // Dialog antre satu-satu, tidak saling menimpa/menolak.
                permQueue.addLast(PendingPerm(request, wanted, accountId, accountLabel, mediaEpoch))
                processPermQueue()
            }
            override fun onPermissionRequestCanceled(request: PermissionRequest) {
                permQueue.removeAll { it.request === request }
                if (activePerm?.request === request) finishPermDialog()
            }
            override fun onGeolocationPermissionsShowPrompt(
                origin: String, callback: GeolocationPermissions.Callback) {
                // Geolokasi tolak default, semua origin.
                callback.invoke(origin, false, false)
            }
            override fun onShowFileChooser(view: WebView,
                callback: ValueCallback<Array<Uri>>,
                params: FileChooserParams): Boolean {
                if (filePathCallback != null) {
                    Toast.makeText(this@SlotActivity,
                        "Pilih file untuk akun $fileCallbackAccountLabel masih terbuka",
                        Toast.LENGTH_SHORT).show()
                    callback.onReceiveValue(null); return true
                }
                filePathCallback = callback
                fileCallbackAccountId = accountId; fileCallbackAccountLabel = accountLabel
                val intent = runCatching { params.createIntent() }.getOrNull()
                    ?: Intent(Intent.ACTION_GET_CONTENT).apply {
                        type = "*/*"; addCategory(Intent.CATEGORY_OPENABLE) }
                intent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
                expectExternal("file-picker")
                return runCatching {
                    startActivityForResult(Intent.createChooser(intent,
                        "Pilih file untuk akun $accountLabel"), 4102); true
                }.getOrElse {
                    externalReturned("file-picker-gagal-buka")
                    AppLog.add(applicationContext, "ERROR", "upload", accountId,
                        "file picker gagal dibuka akun $accountLabel (sebab putus: picker-gagal-buka)")
                    filePathCallback = null; fileCallbackAccountId = ""
                    callback.onReceiveValue(null); false }
            }
        }
        w.setDownloadListener { url, userAgent, contentDisposition, mimeType, _ ->
            startDownload(DownloadJob((System.nanoTime() and 0x3fffffff).toInt(),
                url, userAgent, contentDisposition, mimeType, accountId, a.label))
        }
        w.webViewClient = object : WebViewClient() {
            @Deprecated("deep link guard")
            override fun shouldOverrideUrlLoading(view: WebView, url: String): Boolean {
                val u = Uri.parse(url)
                // https tetap di dalam slot (lewat exit akun ini).
                if (u.scheme == "https" || u.scheme == "http" ||
                    u.scheme == "about" || u.scheme == "data" ||
                    u.scheme == "blob") return false
                // Deep link skema lain keluar isolasi (app eksternal,
                // IP/jaringan asli): ditahan, konfirmasi berlabel akun.
                AppLog.add(applicationContext, "WARN", "halaman", accountId,
                    "deep link keluar isolasi ditahan untuk akun $accountLabel: skema ${u.scheme}")
                AlertDialog.Builder(this@SlotActivity)
                    .setTitle("Keluar dari akun $accountLabel?")
                    .setMessage("Tautan ini membuka app di luar Muse Control " +
                        "(${u.scheme}). Di luar, exit akun $accountLabel tidak " +
                        "berlaku dan jaringan asli HP yang dipakai.")
                    .setPositiveButton("Buka di luar") { _, _ ->
                        expectExternal("deep-link-luar")
                        runCatching { startActivity(Intent(Intent.ACTION_VIEW, u)) }
                            .onFailure { Toast.makeText(this@SlotActivity,
                                "Tidak ada app untuk tautan ini",
                                Toast.LENGTH_SHORT).show() }
                    }
                    .setNegativeButton("Tetap di sini", null)
                    .show()
                return true
            }
            override fun onReceivedHttpAuthRequest(view: WebView,
                    handler: HttpAuthHandler, host: String, realm: String) {
                // Hanya tantangan forwarder lokal slot ini yang
                // dijawab; host/realm lain dibatalkan, kredensial
                // acak forwarder tidak bocor ke situs/proxy lain.
                val f = forwarder
                if (f != null && !f.blocked &&
                        proxyAuthAnswerAllowed(host, realm, f.port))
                    handler.proceed(f.authUser, f.authPass)
                else handler.cancel()
            }
            override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                // Subresource gagal (gambar/script) bukan sesi putus:
                // jangan sentuh halaman/chat yang sedang jalan.
                if (!request.isForMainFrame) return
                pageLoading = false; mainFrameError = true
                val cause = webErrorCause(error.errorCode)
                AppLog.add(applicationContext, "ERROR", "halaman", accountId,
                    "halaman utama gagal dimuat akun $accountLabel: $cause " +
                    "(kode ${error.errorCode}), sesi/cookie tidak disentuh, " +
                    "tidak dimuat ulang otomatis")
                saveWebState(view)
                val kind = disconnectKind(networkUp(), account.type != "none",
                    lastExit != null, 0, lastStatus.ifEmpty { null })
                loadingCause = when (kind) {
                    "offline" -> "jaringan-mati"; "exit" -> "exit-gagal"
                    "sesi" -> "sesi-kedaluwarsa"; else -> "belum-pasti" }
                showDisconnect(kind)
                showLoading("$accountLabel | Halaman gagal dimuat ($cause). " +
                    "Coba lagi koneksi atau kembali; ketikan utuh.")
                loadingActions?.visibility = android.view.View.VISIBLE
                loadingRetry?.visibility = android.view.View.VISIBLE
                loadingCancel?.visibility = android.view.View.VISIBLE
            }
            override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, response: WebResourceResponse) {
                if (request.isForMainFrame) {
                    AppLog.add(applicationContext, "WARN", "sesi", accountId, "HTTP ${response.statusCode}")
                    val kind = disconnectKind(networkUp(), account.type != "none",
                        lastExit != null, response.statusCode,
                        lastStatus.ifEmpty { null })
                    if (kind == "sesi" || kind == "server" || kind == "ditolak") {
                        showDisconnect(kind)
                        showLoading(disconnectBanner(accountLabel, kind, lastStatusLine()))
                        loadingActions?.visibility = android.view.View.VISIBLE
                        loadingRetry?.visibility = android.view.View.VISIBLE
                        loadingCancel?.visibility = android.view.View.VISIBLE
                        loadingLogin?.visibility =
                            if (kind == "sesi") android.view.View.VISIBLE
                            else android.view.View.GONE
                    }
                }
            }
            override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                rendererCrashes++
                runCatching { File(filesDir,
                    "renderer_alive_$accountId").delete() }
                exitGateState = exitGateNext(exitGateState, "renderer-crash")
                exitGateGeneration++
                AppLog.add(applicationContext, "WARN", "slot", accountId,
                    "HW accel ${hwAccelMode(rendererCrashes)} (crash renderer $rendererCrashes), tidak dimatikan global")
                // Renderer mati: JANGAN captureDraft/saveWebState
                // dari view ini, state bagus terakhir (pause/
                // pageFinished) yang dipakai buat pulih.
                AppLog.add(applicationContext, "ERROR", "slot", accountId,
                    "renderer WebView mati akun $accountLabel " +
                    "(sebab putus: ${if (detail.didCrash()) "renderer-crash" else "renderer-dibunuh-sistem"}), " +
                    "buat ulang dari state tersimpan, sesi/cookie tidak disentuh" +
                    if (filePathCallback != null || uploadPreparing)
                        ", picker/upload yang jalan dibatalkan jujur" else "")
                // Callback picker milik renderer lama tidak akan
                // pernah dijawab halaman baru: tutup jujur sekali.
                filePathCallback?.let { runCatching { it.onReceiveValue(null) } }
                filePathCallback = null; fileCallbackAccountId = ""
                uploadPreparing = false
                // Buat ulang WebView akun ini saja; slot lain tidak disentuh.
                if (!rendererRecreateAllowed(rendererCrashes)) {
                    handler.post {
                        // Berhenti total: polling lepas, WebView
                        // mati dihancurkan, web=null biar watch/
                        // approve tidak menyentuh view mati.
                        handler.removeCallbacks(watch)
                        handler.removeCallbacks(approve)
                        handler.removeCallbacks(health)
                        handler.removeCallbacks(avatarRetry)
                        handler.removeCallbacks(unlockPoll)
                        handler.removeCallbacks(usageNav)
                        webWrap?.let { root.removeView(it) }
                        webWrap = null; loadingOverlay = null
                        loadingText = null; loadingActions = null
                        destroyWebView(view)
                        status.text = "$accountLabel | Halaman berhenti berulang, tidak dimuat ulang otomatis. Kembali ke daftar lalu buka lagi."
                        status.contentDescription = status.text
                        showDisconnect("belum-pasti")
                    }
                    return true
                }
                handler.post {
                    webWrap?.let { root.removeView(it) }
                    webWrap = null; loadingOverlay = null; loadingText = null; loadingActions = null
                    destroyWebView(view)
                    status.text = "$accountLabel | Halaman berhenti, memuat ulang…"
                    status.contentDescription = status.text
                    // Gerbang terkunci lagi: verifikasi ulang dulu,
                    // bukan load langsung lewat jalur belum terbukti.
                    if (account.type != "none") connect(account)
                    else load(account)
                }
                return true
            }
            override fun onPageStarted(view: WebView, url: String, favicon: android.graphics.Bitmap?) {
                pageLoading = true; mainFrameError = false
                lastHost = Uri.parse(url).host?.lowercase() ?: lastHost
                showLoading("Memuat halaman ${a.label}…")
            }
            override fun onPageFinished(view: WebView, url: String) {
                pageLoading = false
                // Halaman error main-frame: jangan hideDisconnect,
                // jangan marker hidup, jangan jadwal kuota/avatar.
                if (mainFrameError) {
                    report("Belum dicek")
                    return
                }
                // Logout/ganti exit: instance WebView lama dihancurkan,
                // jangan tampilkan sesi/akun lama berkedip.
                if (isLogoutPath(url)) {
                    // Path logout persis saja: log + report Mati,
                    // TANPA invalidate cookie/WebStorage/destroy
                    // (substring false-positive dulu menghapus sesi).
                    AppLog.add(applicationContext, "INFO", "sesi", accountId,
                        "logout path persis terdeteksi")
                    CookieManager.getInstance().flush()
                    report("Mati")
                    // Polling berhenti, tapi batas waktu cleanup
                    // sesi tetap hidup; WebView disembunyikan
                    // (bukan langsung dihancurkan) supaya
                    // pembersihan worker/cookie bisa terverifikasi.
                    handler.removeCallbacks(watch)
                    handler.removeCallbacks(approve)
                    handler.removeCallbacks(health)
                    handler.removeCallbacks(avatarRetry)
                    handler.removeCallbacks(unlockPoll)
                    stopBusyWatch(false)
                    // Overlay loading + halaman sesi lama turun:
                    // jangan tampil berkedip di belakang status.
                    hideLoading(); hideDisconnect()
                    webWrap?.visibility = android.view.View.GONE
                    status.text = "$accountLabel | Logout, buka lagi dari daftar"
                    status.contentDescription = status.text
                    return
                }
                // First paint selesai: overlay turun, halaman interaktif.
                hideLoading(); hideDisconnect()
                runCatching { File(filesDir,
                    "renderer_alive_$accountId").writeText(
                    rendererMarkerText(slotIndex, accountId,
                        slotGeneration, android.os.Process.myPid(),
                        android.os.SystemClock.elapsedRealtime(),
                        processTokenFromStat(runCatching {
                            File("/proc/self/stat").readText() }
                            .getOrNull()) ?: "")) }
                // Loop9 judul cache dari event navigasi saja
                // (tanpa polling JS), label bawa umur.
                cachedPageTitle = view.title.orEmpty()
                cachedPageTitleAt = System.currentTimeMillis()
                view.contentDescription = titleCacheLabel(
                    accountLabel, cachedPageTitle, 0)
                restoreDraft(view)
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
                CookieManager.getInstance().flush()
                restoreSemanticAnchor(view, url)
                dispatchPendingRetry()
                lastHost = Uri.parse(url).host?.lowercase() ?: ""
                // Host only: paths and queries can carry tokens.
                AppLog.add(applicationContext, "DEBUG", "halaman", accountId, "selesai dimuat: ${Uri.parse(url).host}")
                if (onMuse(url)) handler.postDelayed({ if (web === view) { captureAvatar(view) } }, 8500)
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
        val preconnectGen = exitGateGeneration
        if (a.type != "none" && gateAllows("preconnect", preconnectGen))
            forwarder?.let { f -> thread {
            // Loop9: gerbang tutup sebelum socket = batal,
            // preconnect/DNS tidak jalan sebelum TERBUKA.
            if (!gateAllows("preconnect", preconnectGen))
                return@thread
            runCatching {
                java.net.Socket("127.0.0.1", f.port).use { sock ->
                    sock.soTimeout = 8000
                    sock.getOutputStream().write(
                        ("CONNECT muse.ai:443 HTTP/1.1\r\nHost: muse.ai:443\r\n" +
                            f.proxyAuthorizationHeader() + "\r\n")
                            .toByteArray())
                    sock.getInputStream().read(ByteArray(256))
                }
                AppLog.add(applicationContext, "DEBUG", "proxy", a.id,
                    "preconnect muse.ai lewat proxy ok")
            }
        } }
        // Load/restore menunggu cookie impor benar-benar
        // terpasang (callback setCookie), bukan balapan loadUrl.
        applyCookies(a.id) {
            if (isDestroyed || web !== w) return@applyCookies
            lastHost = Uri.parse(HOME).host?.lowercase() ?: ""
            // Renderer/proses mati sebelumnya: pulihkan state+scroll+URL akun
            // ini dari simpanan; gagal = HOME. Alasan load selalu dilog.
            val hadState = File(filesDir, "webstate_${a.id}").exists()
            val restored = restoreWebState(w)
            AppLog.add(this, "INFO", "halaman", a.id,
                "refresh-alasan: " + if (restored) "pulihkan-state"
                else if (hadState) "proses-mati-pulih-gagal-cold" else "cold-pertama" +
                " routing=exit-sendiri")
            if (!restored) w.loadUrl(HOME)
            handler.removeCallbacks(approve)
            handler.postDelayed(approve, 5000)
            handler.removeCallbacks(watch)
            handler.postDelayed(watch, 6000)
            handler.removeCallbacks(health)
            if (a.strict || unlockPhase != 0) handler.postDelayed(health, 30000)
        }
    }

    private fun applyCookies(id: String, done: () -> Unit) {
        val f = File(filesDir, "cookies_$id")
        if (!f.exists()) { done(); return }
        val parsed = runCatching {
            val arr = org.json.JSONArray(Store(this).openText(f.readText()))
            List(arr.length()) { val c = arr.getJSONArray(it)
                c.getString(0) to c.getString(1) }
        }.getOrNull()
        if (parsed == null) {
            // File TIDAK dihapus saat gagal: impor bisa dicoba
            // lagi buka berikutnya, bukan hilang diam-diam.
            Events.add(this, id, "cookie",
                "Gagal menerapkan cookie, file impor disimpan buat coba lagi")
            done(); return
        }
        if (parsed.isEmpty()) {
            f.delete(); Events.add(this, id, "cookie", "0 cookie diterapkan")
            done(); return
        }
        val cm = CookieManager.getInstance()
        val remaining = java.util.concurrent.atomic.AtomicInteger(parsed.size)
        val failed = java.util.concurrent.atomic.AtomicBoolean(false)
        val finished = java.util.concurrent.atomic.AtomicBoolean(false)
        fun finish() {
            if (!finished.compareAndSet(false, true)) return
            cm.flush()
            if (failed.get()) {
                Events.add(this, id, "cookie",
                    "Sebagian cookie gagal diterapkan, file impor disimpan buat coba lagi")
            } else {
                // Hapus hanya sesudah semua callback sukses.
                f.delete()
                Events.add(this, id, "cookie",
                    "${parsed.size} cookie diterapkan")
            }
            handler.post { done() }
        }
        // Callback cookie macet tidak boleh menggantung load.
        handler.postDelayed({ if (remaining.get() > 0) failed.set(true); finish() }, 3_000)
        parsed.forEach { (url, value) ->
            runCatching {
                cm.setCookie(url, value) { ok ->
                    if (ok != true) failed.set(true)
                    if (remaining.decrementAndGet() == 0) finish()
                }
            }.onFailure {
                failed.set(true)
                if (remaining.decrementAndGet() == 0) finish()
            }
        }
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
        cancelPendingRetryQueue()
        clearClipboardOnSwitch()
        cancelRetryCountdown()
        setTaskTitle(accountLabel)
        val intent = Intent(this, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (prevAccountId.isNotBlank() && prevAccountId != accountId)
            intent.putExtra("reopenAccountId", prevAccountId)
        startActivity(intent)
    }
    /** Clipboard dibersihkan pas pindah akun: teks salinan akun
     *  ini tidak kebawa tertempel di akun lain. */
    private fun clearClipboardOnSwitch() {
        runCatching { getSystemService(ClipboardManager::class.java)
            .setPrimaryClip(ClipData.newPlainText("", "")) }
    }
    private fun home() {
        clearClipboardOnSwitch()
        // Indikator pindah akun: mic/kamera akun ini disebut sebelum
        // pergi, lalu berhenti di background (onStop) — tidak diam-diam
        // nempel ke akun tujuan.
        if (grantedMedia.isNotEmpty()) Toast.makeText(this,
            "${permLabel(grantedMedia.toTypedArray())} akun $accountLabel berhenti saat pindah akun",
            Toast.LENGTH_SHORT).show()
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
    /** Tulis file tmp sefolder lalu rename atomik; gagal =
     *  file lama utuh, tmp dibersihkan. */
    private fun writeAtomic(target: File, bytes: ByteArray) {
        val tmp = File(target.parentFile,
            target.name + ".tmp-" + android.os.Process.myPid())
        try {
            tmp.writeBytes(bytes)
            if (!tmp.renameTo(target)) {
                // Rename lintas state aneh: salin lalu hapus tmp,
                // tetap jangan timpa sebagian dari stream.
                target.writeBytes(tmp.readBytes()); tmp.delete()
            }
        } catch (e: Exception) {
            runCatching { tmp.delete() }; throw e
        }
    }
    /** Simpan state/scroll/URL per akun (file di data app, tanpa isi
     *  halaman/cookie): renderer mati tidak mulai dari nol. */
    private fun saveWebState(w: WebView) {
        // State auth/error/loading jangan menimpa state chat
        // bagus: dipulihkan nanti = refresh login berulang.
        if (!webStateRestoreAllowed(w.url, pageLoading)) return
        captureDraft(w)
        runCatching {
            val bundle = Bundle()
            w.saveState(bundle)
            val out = java.io.ByteArrayOutputStream()
            android.os.Parcel.obtain().apply {
                bundle.writeToParcel(this, 0)
                out.write(marshall()); recycle()
            }
            // Tulis tmp + rename: proses mati di tengah tulis
            // tidak meninggalkan webstate/webpos setengah.
            writeAtomic(File(filesDir, "webstate_$accountId"),
                out.toByteArray())
            // Loop9 webpos terikat akun+chat (url tanpa query).
            writeAtomic(File(filesDir, "webpos_$accountId"),
                listOf(w.url ?: "", w.scrollX, w.scrollY,
                    accountId,
                    (w.url ?: "").substringBefore('?'))
                    .joinToString("\n").toByteArray())
        }
        // Loop10 snapshot jangkar semantik sekali saat simpan
        // (pause/destroy), tanpa polling: peran+hash nama saja,
        // isi pesan tidak disimpan.
        val anchorAccount = accountId
        val anchorChat = (w.url ?: "").substringBefore('?')
        val anchorGen = exitGateGeneration
        runCatching { w.evaluateJavascript(
            "(function(){var e=document.activeElement;if(!e||e===document.body)return '';" +
            "var r=e.getAttribute('role')||e.tagName.toLowerCase();" +
            "var n=e.getAttribute('aria-label')||'';var h=5381;" +
            "for(var i=0;i<n.length;i++)h=((h*33)^n.charCodeAt(i))>>>0;" +
            "return r+'|'+h;})()") { raw ->
            val parts = (raw ?: "").trim('"').split("|")
            if (parts.size == 2 && parts[0].isNotBlank() &&
                    parts[1].isNotBlank() &&
                    anchorAccount == accountId)
                runCatching { writeAtomic(File(filesDir,
                    "webanchor_$accountId"), listOf(
                    anchorAccount, anchorChat, anchorGen.toString(),
                    parts[0].take(40), parts[1].take(20))
                    .joinToString("\n").toByteArray()) }
        } }
    }
    /** Loop10 pulihkan jangkar semantik akun+chat+generasi sama
     *  + halaman stabil; gagal/ragu fallback judul status.
     *  Fokus mendarat dulu, baru umumkan tersambung sekali. */
    private fun restoreSemanticAnchor(w: WebView, url: String) {
        val f = File(filesDir, "webanchor_$accountId")
        val lines = runCatching { if (f.exists()) f.readLines()
            else emptyList() }.getOrDefault(emptyList())
        val chat = url.substringBefore('?')
        val decision = semanticAnchorRestore(accountId, chat,
            exitGateGeneration, lines.getOrNull(0).orEmpty(),
            lines.getOrNull(1).orEmpty(),
            lines.getOrNull(2)?.toIntOrNull() ?: -1,
            lines.getOrNull(3).orEmpty(),
            lines.getOrNull(4).orEmpty(), pageStable = true)
        if (decision != "jangkar") {
            anchorRestored = false
            if (pendingConnectedAnnounce) {
                status.isFocusable = true; status.requestFocus()
                announceConnectedAfterFocus(timedOut = false) }
            return
        }
        val role = lines[3].replace("'", "")
        val hash = lines[4].replace("'", "")
        runCatching { w.evaluateJavascript(
            "(function(){var els=document.querySelectorAll('[role]');" +
            "for(var i=0;i<els.length;i++){var e=els[i];" +
            "if(e.getAttribute('role')!=='$role')continue;" +
            "var n=e.getAttribute('aria-label')||'';var h=5381;" +
            "for(var j=0;j<n.length;j++)h=((h*33)^n.charCodeAt(j))>>>0;" +
            "if(String(h)==='$hash'){e.focus();return 1;}}return 0;})()")
        { raw ->
            anchorRestored = (raw ?: "").trim() == "1"
            if (pendingConnectedAnnounce) {
                if (!anchorRestored) {
                    status.isFocusable = true; status.requestFocus() }
                announceConnectedAfterFocus(timedOut = false) }
        } }
    }
    private fun restoreWebState(w: WebView): Boolean {
        val stateFile = File(filesDir, "webstate_$accountId")
        val posFile = File(filesDir, "webpos_$accountId")
        if (!stateFile.exists()) return false
        val savedUrl = runCatching {
            if (posFile.exists()) posFile.readLines().getOrNull(0)
            else null }.getOrNull()
        if (!webStateRestoreAllowed(savedUrl, pageLoading)) {
            // State tersimpan auth/error/loading/tak terverifikasi:
            // buang, cold HOME sekali, jangan refresh pulihkan.
            stateFile.delete(); posFile.delete()
            AppLog.add(applicationContext, "WARN", "halaman", accountId,
                "webstate bukan chat/loading dibuang, cold")
            return false
        }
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
                // Loop9 scroll pulih hanya akun+chat sama;
                // ragu/format lama = judul, tanpa lompat acak.
                val chatKey = url.substringBefore('?')
                if (webViewPositionRestore(accountId, chatKey,
                        pos.getOrNull(3).orEmpty(),
                        pos.getOrNull(4).orEmpty(), true) ==
                        "pulihkan")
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
        // Exit dibaca ulang dari store+mode bersama: ganti proxy/
        // exit bersama saat slot hidup tidak boleh diam-diam
        // lanjut lewat exit lama.
        val storedNow = runCatching {
            Store(this).load().firstOrNull { it.id == accountId }
        }.getOrNull()
        if (storedNow != null) {
            val effectiveNow = SharedExit.effective(this, storedNow)
            if (exitConfigKey(effectiveNow) != exitConfigKey(account)) {
                AppLog.add(this, "WARN", "proxy", accountId,
                    "konfigurasi exit berubah, slot disambung ulang fail-closed")
                web?.let { captureDraft(it); saveWebState(it); it.stopLoading() }
                CookieManager.getInstance().flush()
                forwarder?.close(); forwarder = null
                webWrap?.let { root.removeView(it) }
                webWrap = null; loadingOverlay = null
                loadingText = null; loadingActions = null
                runCatching { web?.destroy() }; web = null
                account = effectiveNow; accountLabel = effectiveNow.label
                AppLog.noteLabel(effectiveNow.label)
                setTaskTitle(accountLabel)
                exitGateGeneration++; lastExit = null
                if (effectiveNow.type == "none") {
                    if (effectiveNow.strict)
                        blockExit("akun ini belum punya jalur internet khusus")
                    else load(effectiveNow)
                } else connect(effectiveNow)
                openStartedAt = System.currentTimeMillis()
                return
            }
            // Label saja berubah: ikut tanpa reload.
            if (effectiveNow.label != accountLabel) {
                account = effectiveNow; accountLabel = effectiveNow.label
                AppLog.noteLabel(effectiveNow.label)
                setTaskTitle(accountLabel)
            }
        }
        // Buka lagi sesudah logout: halaman disembunyikan tadi,
        // tampilkan lagi + muat HOME (sesi baru login dari sini).
        if (web != null && webWrap?.visibility == android.view.View.GONE) {
            webWrap?.visibility = android.view.View.VISIBLE
            if (!gateHeld("load")) web?.loadUrl(HOME)
            handler.removeCallbacks(watch); handler.postDelayed(watch, 3000)
            handler.removeCallbacks(approve); handler.postDelayed(approve, 5000)
        }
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
            web?.let { captureAvatar(it); Unit }
        }
        if (intent.getBooleanExtra("unlock", false) && unlockPhase == 0 && !unlockFinalDone) {
            unlockMode = true; unlockStart()
        }
    }
    override fun onStop() {
        // SPA tak trigger onPageFinished: flush cookie di sini
        // biar kill proses tak bawa sesi belum tersimpan.
        runCatching { CookieManager.getInstance().flush() }
        // Picker/izin/pengaturan eksternal bukan background: call,
        // chat, dan upload tidak dibunuh karenanya.
        if (expectingExternal) {
            AppLog.add(this, "INFO", "slot", accountId,
                "onStop karena $externalReason akun $accountLabel, " +
                "media/chat/upload dibiarkan jalan")
        } else {
            // Background beneran: yang berhenti cuma mic/kamera
            // call. WebView/chat/upload TIDAK dihancurkan/dimuat
            // ulang di sini; sesi tetap, balik tinggal lanjut.
            stopMediaForBackground(); cleanupLater()
        }
        super.onStop()
    }
    override fun onResume() {
        super.onResume(); excludeTaskFromRecents()
        resumed = true; refreshMediaPermissions()
        stopBusyWatch(false)
        runCatching { getSystemService(NotificationManager::class.java)
            .cancel(doneNotifyTag(accountId), doneNotifyId(accountId)) }
        // Balik foreground/picker: halaman yang sama dilanjut,
        // TIDAK reload/connect ulang (cache-hit). Sebab putus
        // kalau ada tercatat di log upload/halaman/slot.
        // Pengaturan/deep link tidak punya hasil callback: resume
        // ini tanda baliknya, tanda keluar dilepas di sini biar
        // background beneran sesudahnya tetap menghentikan call.
        if (externalReason == "pengaturan-izin" ||
            externalReason == "deep-link-luar") externalReturned(externalReason)
        AppLog.add(this, "DEBUG", "slot", accountId,
            "resume akun $accountLabel tanpa muat ulang" +
            if (expectingExternal) " (masih menunggu $externalReason)" else "")
        updateMediaIndicator() // rute suara bisa berubah di luar
        // Countdown latar: sisa monotonik dihitung ulang; lewat
        // waktu = jalan sekarang, belum = tick visual lanjut.
        if (retryPending != null) {
            if (retryCountdownRemaining(retryCountdownUntil,
                    android.os.SystemClock.elapsedRealtime()) <= 0L)
                runRetryNow()
            else handler.post(retryCountdownTick)
        }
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
        if (slotTrimShouldFinish(level, resumed,
                unlockPhase != 0, busyWatchActive)) {
            AppLog.add(this, "WARN", "slot", accountId,
                "Ditangguhkan memori kritis (trim $level), sesi tetap")
            handler.removeCallbacksAndMessages(null)
            web?.let { it.stopLoading(); it.onPause(); it.destroy() }; web = null
            finish()
        }
    }
    override fun onPause() {
        runCatching { CookieManager.getInstance().flush() }
        excludeTaskFromRecents()
        resumed = false
        if (expectingExternal) {
            // Keluar sebentar ke picker/dialog izin/pengaturan:
            // jangan bekukan WebView, jangan tahan dial forwarder,
            // jangan pause media — itu yang memutus chat/upload/
            // call padahal user cuma pilih file. State tetap
            // disimpan buat jaga-jaga proses mati.
            // Polling/probe tetap ditahan (health probe yang gagal
            // di tengah picker tidak boleh blockExit menghancurkan
            // WebView); yang dibiarkan hidup cuma halaman/koneksi.
            handler.removeCallbacks(unlockPoll); handler.removeCallbacks(avatarRetry)
            handler.removeCallbacks(usageNav); handler.removeCallbacks(health)
            handler.removeCallbacks(watch)
            handler.removeCallbacks(busyWatch); busyWatchActive = false
            web?.let { saveWebState(it) }
            CookieManager.getInstance().flush(); super.onPause(); return
        }
        // Dial TIDAK ditahan di background: menahan dial bikin halaman
        // gagal koneksi lalu blockExit menghancurkan WebView (bug
        // keluar app = login/refresh lagi). Sesi/chat tetap hidup.
        web?.let { saveWebState(it) }
        // Poll halaman berhenti, tapi deadline-check TIDAK dimatikan dan state
        // disimpan: hasil final tetap tercatat walau user pindah app/slot.
        unlockSave(); scheduleUnlockDeadline()
        handler.removeCallbacks(unlockPoll); handler.removeCallbacks(avatarRetry); handler.removeCallbacks(usageNav)
        handler.removeCallbacks(health); handler.removeCallbacks(watch)
        // Auto-approve tetap poll di latar (interval renggang).
        // Background: polling berat berhenti, media pause, tapi
        // halaman slot hidup TIDAK dibekukan (cache agresif +
        // deteksi selesai). Watch avatar khusus jalan kalau sibuk.
        web?.evaluateJavascript(
            "document.querySelectorAll('video,audio').forEach(m=>m.pause())", null)
        startBusyWatch()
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
        stopBusyWatch(false)
        runCatching { File(filesDir,
            "renderer_alive_$accountId").delete() }
        runCatching { File(filesDir, "busy_$accountId").delete() }
        cancelRetryCountdown()
        // Slot ditutup user/sistem di tengah cek: finalisasi sekarang,
        // jangan tinggalkan kartu "jalan" dan antrian bulk macet.
        if (unlockPhase != 0 && !unlockFinalDone) unlockFinish("belum-jelas")
        // Semua callback handler + forwarder berhenti di sini:
        // tidak ada polling/dial nyangkut sesudah activity mati.
        handler.removeCallbacksAndMessages(null)
        forwarder?.close(); forwarder = null
        filePathCallback?.let { runCatching { it.onReceiveValue(null) } }
        filePathCallback = null; fileCallbackAccountId = ""
        runCatching { CookieManager.getInstance().flush() }
        web?.let { saveWebState(it); destroyWebView(it) }
        web = null
        webWrap?.let { runCatching { root.removeView(it) } }
        webWrap = null
        downloadReceiver?.let { runCatching { unregisterReceiver(it) } }
        super.onDestroy()
    }
}

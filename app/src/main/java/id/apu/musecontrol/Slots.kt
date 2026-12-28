package id.apu.musecontrol

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.os.Process

/** Process slots (24), least recently used one is recycled. */
object Slots {
    private val classes = listOf(Slot0::class.java, Slot1::class.java, Slot2::class.java,
        Slot3::class.java, Slot4::class.java, Slot5::class.java, Slot6::class.java,
        Slot7::class.java, Slot8::class.java, Slot9::class.java, Slot10::class.java,
        Slot11::class.java, Slot12::class.java, Slot13::class.java, Slot14::class.java,
        Slot15::class.java, Slot16::class.java, Slot17::class.java, Slot18::class.java,
        Slot19::class.java, Slot20::class.java, Slot21::class.java, Slot22::class.java,
        Slot23::class.java)
    private val used = LinkedHashMap<Int, String>(16, 0.75f, true)
    private val lock = Any()
    private var clean = false
    private var pssCacheMb = 0L
    private var pssCacheAt = 0L
    private var cacheHits = 0
    private var cacheMisses = 0
    private var openSequence = 0
    @Volatile private var pssMeasuredFlag = false
    fun pssMeasured(): Boolean = pssMeasuredFlag
    private var lastColdOpenAt = 0L
    private var queuedCold = 0
    private data class PendingOpen(val task: Runnable, val at: Long)
    private val pendingOpens = mutableListOf<PendingOpen>()
    private var powerSaveWasApplied = false
    private var powerSaveOffSince = 0L
    private var bootAtElapsed = 0L
    // Cap stabil loop10: tujuan cap + sejak kapan tidak berubah,
    // dan cap terakhir yang diizinkan (naik menunggu stabil).
    private var capDesired = -1
    private var capDesiredSince = 0L
    private var capAllowed = -1

    /** State cap bersih tiap boot proses utama: slot lama tidak
     *  dikenal, PSS/hit-rate/hysteresis/queue sesi lalu tidak
     *  mewarisi cap boot ini. Pilihan slider di disk tetap. */
    private fun cleanBootIfNeeded(context: Context) {
        synchronized(lock) {
            if (clean) return
            kill(context, ":slot")
            used.clear(); pssCacheMb = 0L; pssCacheAt = 0L
            pssMeasuredFlag = false; cacheHits = 0; cacheMisses = 0
            openSequence = 0; lastColdOpenAt = 0L; queuedCold = 0
            pendingOpens.clear(); powerSaveWasApplied = false
            powerSaveOffSince = 0L
            capDesired = -1; capDesiredSince = 0L; capAllowed = -1
            bootAtElapsed = android.os.SystemClock.elapsedRealtime()
            clean = true
        }
    }
    private fun kill(context: Context, suffix: String) {
        val am = context.getSystemService(ActivityManager::class.java)
        am.runningAppProcesses?.filter { it.processName.contains(suffix) }?.forEach { Process.killProcess(it.pid) }
    }

    /** Stops the slot of one account so it starts fresh next time. */
    fun reset(context: Context, id: String) {
        Avatars.cancelPending(context, id, "hapus-akun")
        cleanBootIfNeeded(context)
        val slot = used.entries.firstOrNull { Account.from(org.json.JSONObject(it.value)).id == id }?.key ?: return
        kill(context, ":slot$slot")
        used.remove(slot)
        AppLog.add(context, "INFO", "slot", id, "slot $slot dihentikan")
    }

    /** Kills one account's slot but keeps the assignment, so the next open restarts that same task. */
    fun stop(context: Context, id: String) {
        Avatars.cancelPending(context, id, "ganti-exit")
        cleanBootIfNeeded(context)
        val slot = used.entries.firstOrNull { Account.from(org.json.JSONObject(it.value)).id == id }?.key ?: return
        kill(context, ":slot$slot")
        AppLog.add(context, "INFO", "slot", id, "slot $slot dihentikan")
    }

    /** Jumlah akun terdaftar terakhir (ditulis MainActivity), buat max
     *  slider dinamis. Minimal 6. */
    fun accountCount(context: Context): Int = runCatching {
        java.io.File(context.filesDir, "webview_cache_accounts").readText()
            .trim().toInt()
    }.getOrDefault(SLOT_CACHE_MIN_MAX)
    fun noteAccountCount(context: Context, count: Int) {
        runCatching { java.io.File(context.filesDir, "webview_cache_accounts")
            .writeText(count.toString()) }
    }
    /** Setting slider WebView hidup: langkah 1, default 3, persisten,
     *  di-clamp ke max dinamis jumlah akun (minimal 6). */
    fun totalMemGb(context: Context): Double = runCatching {
        val mi = ActivityManager.MemoryInfo()
        context.getSystemService(ActivityManager::class.java)
            .getMemoryInfo(mi)
        mi.totalMem / 1073741824.0
    }.getOrDefault(0.0)
    fun availMb(context: Context): Long = runCatching {
        val mi = ActivityManager.MemoryInfo()
        context.getSystemService(ActivityManager::class.java).getMemoryInfo(mi)
        mi.availMem / 1048576L
    }.getOrDefault(0L)
    /** PSS total proses slot hidup (MB), 0 = belum terukur.
     *  Diukur jarang (maks 1x/60 dtk), sisanya cache. */
    fun totalPssMb(context: Context): Long {
        val now = android.os.SystemClock.elapsedRealtime()
        synchronized(lock) {
            if (!pssMeasureDue(pssCacheAt, now)) return pssCacheMb
        }
        val measured = measurePssMb(context)
        if (measured > 0) pssMeasuredFlag = true
        synchronized(lock) { pssCacheMb = measured; pssCacheAt = now }
        return measured
    }
    private fun measurePssMb(context: Context): Long = runCatching {
        val am = context.getSystemService(ActivityManager::class.java)
        val pids = am.runningAppProcesses
            ?.filter { it.processName.contains(":slot") }
            ?.map { it.pid }?.toIntArray() ?: return@runCatching 0L
        if (pids.isEmpty()) 0L else am.getProcessMemoryInfo(pids)
            .sumOf { it.totalPss.toLong() } / 1024L
    }.getOrDefault(0L)
    fun pssPerSlotMb(context: Context): Long {
        val n = synchronized(lock) { used.size }
        val total = totalPssMb(context)
        return if (n > 0 && total > 0) total / n else 0L
    }
    fun powerSave(context: Context): Boolean = runCatching {
        context.getSystemService(android.os.PowerManager::class.java)
            .isPowerSaveMode }.getOrDefault(false)
    /** Pilihan slider user apa adanya di file, tidak ditimpa cap
     *  otomatis hemat baterai/RAM. */
    fun storedMax(context: Context): Int =
        (runCatching {
            java.io.File(context.filesDir, "webview_cache_max").readText()
        }.getOrNull()?.trim()?.toIntOrNull() ?: SLOT_CACHE_DEFAULT)
            .coerceAtLeast(SLOT_CACHE_MIN)
    fun effectiveMax(context: Context, accountCount: Int): Int {
        cleanBootIfNeeded(context)
        // Hysteresis hemat baterai: cap naik balik hanya sesudah
        // hemat baterai mati stabil, flap tidak naik-turunkan slot.
        val ps = powerSave(context)
        val now = android.os.SystemClock.elapsedRealtime()
        if (ps) { powerSaveWasApplied = true; powerSaveOffSince = 0L }
        else if (powerSaveWasApplied && powerSaveOffSince == 0L)
            powerSaveOffSince = now
        val offFor = if (powerSaveOffSince > 0L) now - powerSaveOffSince
            else Long.MAX_VALUE
        val desired = powerSaveCapHysteresis(
            slotCacheEffectiveMaxPss(accountCount, totalMemGb(context),
                availMb(context), pssPerSlotMb(context), pssMeasuredFlag),
            ps, powerSaveWasApplied, offFor)
        if (!ps && offFor >= POWER_SAVE_HYSTERESIS_MS)
            powerSaveWasApplied = false
        // Kriteria stabil terukur: cap naik hanya sesudah tujuan
        // cap tidak berubah beberapa detik DAN margin PSS untuk
        // load Hidup sekarang positif. Cap turun seketika.
        // Slider tersimpan tidak ditimpa; ini rem izin saja.
        synchronized(lock) {
            if (desired != capDesired) {
                capDesired = desired; capDesiredSince = now
            }
            val margin = pssMarginMb(availMb(context), used.size,
                pssPerSlotMb(context))
            capAllowed = stableCapAllowed(capAllowed, desired,
                now - capDesiredSince, margin)
            return capAllowed
        }
    }
    /** Cap Hidup yang diizinkan sekarang: pilihan slider di-clamp
     *  cap RAM/PSS/hemat baterai, lalu rem cold start bertahap.
     *  Slider/pin tetap baca maxAlive (pilihan user), rem ini cuma
     *  buat eviksi saat buka akun sesudah boot. */
    fun coldAllowed(context: Context, accountCount: Int): Int {
        cleanBootIfNeeded(context)
        val cap = maxAlive(context, accountCount)
        val done = synchronized(lock) { cacheMisses }
        val age = if (bootAtElapsed > 0L)
            android.os.SystemClock.elapsedRealtime() - bootAtElapsed
            else Long.MAX_VALUE
        return coldStartCap(cap, done, age)
    }
    fun maxAlive(context: Context, accountCount: Int = accountCount(context)): Int =
        (runCatching {
            java.io.File(context.filesDir, "webview_cache_max").readText()
        }.getOrNull()?.trim()?.toIntOrNull() ?: SLOT_CACHE_DEFAULT)
            .coerceIn(SLOT_CACHE_MIN, effectiveMax(context, accountCount))
    /** Pin favorit + cek-video jalan tidak pernah jadi korban LRU. */
    private fun protectedIds(context: Context, order: List<String>): Set<String> {
        val pinned = runCatching { Store(context).load()
            .filter { it.pinned }.map { it.id }.toSet() }.getOrDefault(emptySet())
        return order.filter { it in pinned ||
            UnlockStateStore.load(context, it) != null }.toSet()
    }
    fun aliveIds(): List<String> =
        used.values.map { Account.from(org.json.JSONObject(it)).id }
    /** Slider turun: tangguhkan LRU berlebih. Proses/WebView dimatikan
     *  beneran, cookie/sesi di disk tetap, BUKAN logout diam-diam. */
    fun suspendExcess(context: Context, newMax: Int,
                      openedId: String? = null) = synchronized(lock) {
        val order = aliveIds()
        val opened = openedId ?: order.maxByOrNull { Recent.at(context, it) }
        val protected = protectedIds(context, order)
        for (id in slotSuspendOrder(order, opened, protected, newMax)) {
            val slot = used.entries.firstOrNull {
                Account.from(org.json.JSONObject(it.value)).id == id }?.key ?: continue
            kill(context, ":slot$slot"); used.remove(slot)
            AppLog.add(context, "INFO", "slot", id,
                "Ditangguhkan (slider turun), sesi tetap, bukan logout")
        }
    }

    /** Memori rendah: usir cache dari paling lama tidak dipakai sampai
     *  sisa 1 (paling baru) + akun cek-video jalan dilindungi. */
    fun trim(context: Context, level: Int) = synchronized(lock) {
        if (level < android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW) return@synchronized
        val order = used.values.map { Account.from(org.json.JSONObject(it)).id }
        val opened = order.maxByOrNull { Recent.at(context, it) }
        val protected = protectedIds(context, order)
        for (evictId in slotSuspendOrder(order, opened, protected, 1)) {
            val slot = used.entries.firstOrNull {
                Account.from(org.json.JSONObject(it.value)).id == evictId }?.key ?: continue
            kill(context, ":slot$slot"); used.remove(slot)
            AppLog.add(context, "WARN", "slot", evictId,
                "Ditangguhkan memori rendah (trim $level), sesi tetap")
        }
    }

    /** App ditutup: semua slot cache dimatikan, tidak ada WebView nyangkut. */
    fun clearAll(context: Context) {
        kill(context, ":slot"); used.clear(); clean = true
    }

    fun open(context: Context, a: Account, unlock: Boolean = false, usage: Boolean = false,
             refreshAvatar: Boolean = false, userTap: Boolean = true) =
        synchronized(lock) {
            openLocked(context, a, unlock, usage, refreshAvatar, userTap)
        }
    private fun openLocked(context: Context, a: Account, unlock: Boolean,
                           usage: Boolean, refreshAvatar: Boolean,
                           userTap: Boolean) {
        // After a main-process restart the slot contents are unknown, so reset them all.
        cleanBootIfNeeded(context)
        val data = a.copy(quota = "", reset = "", group = "", pinned = false).json().toString()
        val same = used.entries.firstOrNull { Account.from(org.json.JSONObject(it.value)).id == a.id }
        var slot = same?.key
        val reuse = same?.value == data
        if (slot == null) slot = classes.indices.firstOrNull { it !in used } ?: used.keys.first()
        if (!reuse) {
            val evicted = used[slot]?.let { Account.from(org.json.JSONObject(it)).id }
            if (evicted != null) AppLog.add(context, "INFO", "slot", evicted, "slot $slot didaur ulang")
            kill(context, ":slot$slot")
        }
        if (reuse) cacheHits++ else cacheMisses++
        openSequence++
        // Suffix metrik hit-rate disampling, bukan tiap buka.
        AppLog.add(context, "INFO", "slot", a.id, "buka slot $slot " +
            (if (reuse) "(cache-hit, tanpa reload)" else "(cold)") +
            if (metricSampleDue(openSequence))
                " · " + evictionHitRateLabel(cacheHits, cacheMisses)
            else "")
        // Sentuh LRU: akun yang baru dibuka jadi paling baru.
        used.remove(slot); used[slot] = data
        // Cache hidup sesuai slider dinamis: usir LRU lain (proses slot-nya dimatikan,
        // data/cookie per akun di disk tetap, buka lagi = cold). Akun yang
        // cek videonya jalan dilindungi, tidak diusir di tengah jalan.
        val order = used.values.map { Account.from(org.json.JSONObject(it)).id }
        val protected = protectedIds(context, order)
        // Cold start konservatif: cap naik bertahap sesudah boot,
        // inti cap PSS/trim/logout/invalidate-exit tidak dibuang.
        val maxAlive = coldAllowed(context, accountCount(context))
        for (evictId in slotEvictIds(order, a.id, protected, maxAlive)) {
            val evictSlot = used.entries.firstOrNull {
                Account.from(org.json.JSONObject(it.value)).id == evictId }?.key ?: continue
            kill(context, ":slot$evictSlot"); used.remove(evictSlot)
            AppLog.add(context, "INFO", "slot", evictId,
                "Ditangguhkan LRU (maks $maxAlive Hidup), sesi tetap")
        }
        // Akun sebelumnya (paling baru dibuka selain tujuan) buat
        // Batal pindah kembali utuh, bukan cuma ke daftar.
        val prev = runCatching { Store(context).load()
            .filter { it.id != a.id && Recent.at(context, it.id) > 0 }
            .maxByOrNull { Recent.at(context, it.id) } }.getOrNull()
        val intent = Intent(context, classes[slot]).putExtra("account", Account(a.id, a.label).json().toString())
            .putExtra("unlock", unlock).putExtra("usage", usage)
            .putExtra("refreshAvatar", refreshAvatar)
            .putExtra("prevAccountId", prev?.id ?: "")
            .putExtra("prevAccountLabel", prev?.label ?: "")
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (!reuse) intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK)
        // Stagger cold beruntun anti stampede proses/proxy/cache;
        // cache-hit langsung. Panas/baterai kualitatif ikut log.
        val nowOpen = android.os.SystemClock.elapsedRealtime()
        // Tap user prioritas pertama: batalkan stagger antrian yang
        // belum jalan, buka tujuan sekarang juga.
        if (userTap && pendingOpens.isNotEmpty()) {
            // Tap prioritas pertama; antre lama (aging) tidak
            // dibatalkan biar tidak kelaparan, jalan sesudah tap.
            val nowTap = android.os.SystemClock.elapsedRealtime()
            val young = pendingOpens.filter {
                tapCancelsQueued(nowTap - it.at) }
            young.forEach {
                Handler(Looper.getMainLooper()).removeCallbacks(it.task) }
            pendingOpens.removeAll(young)
            if (pendingOpens.isEmpty()) queuedCold = 0
            AppLog.add(context, "INFO", "slot", a.id,
                "tap user prioritas pertama, antre muda dibatalkan, " +
                    "antre lama tetap jalan")
        }
        val delay = if (reuse) 0L else staggerDelayForTap(userTap,
            nowOpen - lastColdOpenAt, queuedCold)
        if (!reuse && !userTap) {
            queuedCold = if (nowOpen - lastColdOpenAt >= 2_000L) 1
                else queuedCold + 1
            lastColdOpenAt = nowOpen
            val thermal = runCatching {
                context.getSystemService(android.os.PowerManager::class.java)
                    .currentThermalStatus }.getOrDefault(-1)
            AppLog.add(context, "INFO", "slot", a.id,
                "stagger cold ${delay}ms · " + thermalLabel(thermal) +
                " · " + batteryQualitative(used.size))
        }
        if (delay <= 0L) context.startActivity(intent)
        else {
            lateinit var task: Runnable
            val queuedAt = android.os.SystemClock.elapsedRealtime()
            task = Runnable {
                synchronized(lock) {
                    pendingOpens.removeAll { it.task === task } }
                // Aging lewat TTL: tugas basi dibuang, jangan buka
                // akun lama mengagetkan user.
                if (openTaskExpired(
                        android.os.SystemClock.elapsedRealtime() - queuedAt))
                    AppLog.add(context, "WARN", "slot", a.id,
                        "antre buka lewat TTL dibuang")
                else context.startActivity(intent)
            }
            pendingOpens += PendingOpen(task, queuedAt)
            Handler(Looper.getMainLooper()).postDelayed(task, delay)
        }
    }
}

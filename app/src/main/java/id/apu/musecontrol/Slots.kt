package id.apu.musecontrol

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.os.Process
import org.json.JSONObject
import java.io.File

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
    // Satu Handler: removeCallbacks hanya cocok target Handler
    // yang sama, Handler fresh tiap panggil = batal gagal.
    private val mainHandler = Handler(Looper.getMainLooper())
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
    private data class PendingOpen(val task: Runnable, val at: Long,
        val accountId: String, val generation: Int)
    private val pendingOpens = mutableListOf<PendingOpen>()
    private var powerSaveWasApplied = false
    private var powerSaveOffSince = 0L
    private var bootAtElapsed = 0L
    // Cap stabil loop10: tujuan cap + sejak kapan tidak berubah,
    // dan cap terakhir yang diizinkan (naik menunggu stabil).
    private var capDesired = -1
    private var capDesiredSince = 0L
    private var capAllowed = -1
    // Generasi assignment per slot: naik tiap slot ganti akun/
    // konfigurasi, marker renderer + antre buka terikat ini.
    private val generations = mutableMapOf<Int, Int>()
    // Kill evict tertunda per slot: bisa dibatalkan kalau slot
    // dibuka lagi sebelum 900ms lewat (pemilik baru/lama sama).
    private val pendingEvictKills = mutableMapOf<Int, Runnable>()
    private fun cancelPendingEvictKill(slot: Int) {
        pendingEvictKills.remove(slot)?.let {
            mainHandler.removeCallbacks(it) }
    }
    private var lastTrimEvictElapsed = 0L
    private var persistCounter = 0
    /** Generasi persisten per akun buat validasi tap notifikasi:
     *  naik saat logout/ganti exit/hapus, notif basi ditolak. */
    fun accountGeneration(context: Context, id: String): Int =
        runCatching { File(context.filesDir, "account_gen_$id")
            .readText().trim().toInt() }.getOrDefault(0)
    fun bumpAccountGeneration(context: Context, id: String) {
        runCatching { File(context.filesDir, "account_gen_$id")
            .writeText((accountGeneration(context, id) + 1).toString()) }
    }
    private fun cancelPendingFor(accountId: String? = null) {
        val victims = pendingOpens.filter {
            accountId == null || it.accountId == accountId }
        victims.forEach {
            mainHandler.removeCallbacks(it.task) }
        pendingOpens.removeAll(victims)
        if (pendingOpens.isEmpty()) queuedCold = 0
    }

    /** Proses utama restart: assignment slot persisten dipulihkan,
     *  slot yang prosesnya masih hidup TIDAK dibunuh (cache-hit),
     *  yang mati dibuang. File hanya slot->id akun, tanpa proxy/
     *  token; data akun dibangun ulang dari Store terenkripsi. */
    private fun assignmentFile(context: Context) =
        File(context.filesDir, "slot_assignments.json")
    @Volatile private var appCtx: Context? = null
    /** Sidik konfigurasi akun+exit (hash bersalt instalasi):
     *  assignment hanya pulih bila konfigurasi sama persis;
     *  ganti exit/proxy saat proses utama mati = slot lama
     *  tidak dianggap cache-hit. Nilai proxy tidak disimpan. */
    private fun fingerprint(context: Context, a: Account): String =
        java.security.MessageDigest.getInstance("SHA-256")
            .digest(lengthPrefixed(listOf(
                AppLog.identitySalt(context), a.id,
                exitConfigKey(a))).toByteArray())
            .joinToString("") { "%02x".format(it) }
    private fun persistAssignments(context: Context) {
        // Satu transaksi: tulis tmp lalu rename, file tidak
        // setengah jadi kalau proses mati di tengah.
        runCatching {
            val obj = JSONObject()
            for ((slot, data) in used.entries.sortedBy { it.key }) {
                val a = Account.from(JSONObject(data))
                obj.put(slot.toString(), JSONObject()
                    .put("id", a.id)
                    .put("gen", generations[slot] ?: 0)
                    .put("fp", fingerprint(context, a)))
            }
            val text = obj.toString()
            // Reconcile/persist tanpa beda = nol tulis: file
            // (dan mtime-nya) tidak disentuh sama sekali.
            val existing = runCatching {
                assignmentFile(context).takeIf { it.exists() }
                    ?.readText() }.getOrNull()
            if (!assignmentPersistNeeded(existing, text))
                return@runCatching
            val tmp = File(context.filesDir,
                "slot_assignments.json.${Process.myPid()}." +
                    "${Thread.currentThread().id}.${persistCounter++}.tmp")
            tmp.writeText(text)
            if (!tmp.renameTo(assignmentFile(context))) {
                assignmentFile(context).writeText(text)
                tmp.delete()
            }
        }
    }
    private fun purgeAccountFiles(context: Context, id: String) {
        bumpAccountGeneration(context, id)
        runCatching { File(context.filesDir,
            "exit_verified_$id").delete() }
        runCatching { File(context.filesDir,
            "renderer_alive_$id").delete() }
    }
    private fun cleanBootIfNeeded(context: Context) {
        synchronized(lock) {
            if (clean) return
            used.clear(); pssCacheMb = 0L; pssCacheAt = 0L
            pssMeasuredFlag = false; cacheHits = 0; cacheMisses = 0
            openSequence = 0; lastColdOpenAt = 0L; queuedCold = 0
            pendingOpens.clear(); powerSaveWasApplied = false
            powerSaveOffSince = 0L
            capDesired = -1; capDesiredSince = 0L; capAllowed = -1
            generations.clear()
            bootAtElapsed = android.os.SystemClock.elapsedRealtime()
            // Reconcile pakai exit efektif: ganti mode/exit
            // bersama saat proses utama mati = fp beda = slot
            // lama tidak pulih sebagai cache-hit.
            // Data akun tak terbaca BUKAN akun kosong: jangan
            // bunuh slot hidup / timpa assignment. Sesi tetap,
            // reconcile dilewati boot ini.
            if (runCatching { Store(context).unreadable() }
                    .getOrDefault(false)) {
                AppLog.add(context, "WARN", "slot", "",
                    "data akun tak terbaca, slot hidup dibiarkan")
                appCtx = context.applicationContext
                clean = true; return
            }
            val accounts = runCatching { Store(context).load() }
                .getOrDefault(emptyList())
                .map { SharedExit.effective(context, it) }
            appCtx = context.applicationContext
            // Format: slot -> {id, fp}. Format lama (id polos
            // tanpa fp) tidak dipercaya: fp kosong = tidak pulih.
            val savedFp = mutableMapOf<Int, String>()
            val savedGen = mutableMapOf<Int, Int>()
            val saved = runCatching {
                val f = assignmentFile(context)
                if (!f.exists()) emptyMap() else {
                    val obj = JSONObject(f.readText())
                    obj.keys().asSequence().mapNotNull { k ->
                        val slot = k.toIntOrNull()
                            ?: return@mapNotNull null
                        val v = obj.opt(k)
                        if (v is JSONObject) {
                            savedFp[slot] = v.optString("fp")
                            savedGen[slot] = v.optInt("gen", 0)
                            slot to v.optString("id")
                        } else slot to obj.optString(k)
                    }.toMap()
                }
            }.getOrElse {
                // File korup: mulai kosong berlabel, bukan crash,
                // sesi/cookie akun tidak disentuh.
                AppLog.add(context, "WARN", "slot", "",
                    "data akun siap rusak, mulai kosong, sesi tetap")
                assignmentFile(context).delete(); emptyMap() }
            val am = context.getSystemService(ActivityManager::class.java)
            val aliveSlots = am.runningAppProcesses.orEmpty()
                .mapNotNull { proc ->
                    Regex(":slot(\\d+)$").find(proc.processName)
                        ?.groupValues?.get(1)?.toIntOrNull() }.toSet()
            val fpOk = saved.filter { (slot, id) ->
                val a = accounts.firstOrNull { it.id == id }
                a != null && savedFp[slot].orEmpty().isNotEmpty() &&
                    savedFp[slot] == fingerprint(context, a) &&
                    markerAlive(context, slot, id, savedGen[slot] ?: 0)
            }
            val kept = reconcileSlotAssignments(fpOk, aliveSlots,
                accounts.map { it.id }.toSet())
            // Slot hidup yang tidak lolos (akun terhapus/ganti
            // exit/renderer mati/format lama) dimatikan: halaman
            // lama tidak boleh tampil sebagai cache-hit.
            for (slot in aliveSlots - kept.keys)
                kill(context, ":slot$slot")
            for ((slot, id) in kept.entries.sortedBy { it.key }) {
                val a = accounts.first { it.id == id }
                generations[slot] = savedGen[slot] ?: 0
                used[slot] = a.copy(quota = "", reset = "",
                    group = "", pinned = false).json().toString()
            }
            persistAssignments(context)
            if (kept.isNotEmpty()) AppLog.add(context, "INFO",
                "slot", "", "cache pulih ${kept.size} slot hidup")
            clean = true
        }
    }
    private fun aliveSlotProcesses(context: Context): Set<Int> =
        context.getSystemService(ActivityManager::class.java)
            .runningAppProcesses.orEmpty().mapNotNull { proc ->
                Regex(":slot(\\d+)$").find(proc.processName)
                    ?.groupValues?.get(1)?.toIntOrNull() }.toSet()
    /** Evict: minta slot flush cookie/state dulu (file marker
     *  dipoll watch SlotActivity), baru kill tertunda. */
    private fun evictKill(context: Context, slot: Int, id: String,
                          generation: Int) {
        runCatching { File(context.filesDir, "flush_request_$id")
            .writeText(System.currentTimeMillis().toString()) }
        cancelPendingEvictKill(slot)
        lateinit var task: Runnable
        task = Runnable {
            synchronized(lock) {
                if (pendingEvictKills[slot] === task)
                    pendingEvictKills.remove(slot)
                // Slot sudah ganti pemilik/generasi selama 900ms:
                // kill basi batal, pemilik baru tidak ikut mati.
                // Assignment kosong = evict memang melepas slot.
                val cur = used[slot]?.let {
                    Account.from(JSONObject(it)).id }
                if (cur == null ||
                        (cur == id &&
                            (generations[slot] ?: 0) == generation))
                    kill(context, ":slot$slot")
            }
        }
        pendingEvictKills[slot] = task
        mainHandler.postDelayed(task, 900)
    }
    private fun kill(context: Context, suffix: String) {
        val am = context.getSystemService(ActivityManager::class.java)
        // ":slot" = semua slot; selain itu endsWith persis
        // (":slot1" tidak boleh kena :slot10-19).
        am.runningAppProcesses?.filter {
            if (suffix == ":slot")
                Regex(":slot\\d+$").containsMatchIn(it.processName)
            else it.processName.endsWith(suffix)
        }?.forEach { Process.killProcess(it.pid) }
    }

    /** Stops the slot of one account so it starts fresh next time. */
    fun reset(context: Context, id: String,
              purgeProfile: Boolean = false) = synchronized(lock) {
        cancelPendingFor(id)
        Avatars.cancelPending(context, id, "hapus-akun")
        cleanBootIfNeeded(context)
        purgeAccountFiles(context, id)
        val slot = used.entries.firstOrNull { Account.from(org.json.JSONObject(it.value)).id == id }?.key
        if (slot != null) { cancelPendingEvictKill(slot)
            kill(context, ":slot$slot")
            used.remove(slot); generations.remove(slot) }
        // Hapus akun: profil WebView/draf/cache upload akun ini
        // ikut dibuang, tapi sesudah proses slot benar-benar
        // mati (file profil tidak dihapus di bawah proses hidup).
        if (purgeProfile) scheduleProfilePurge(context, id, slot)
        persistAssignments(context)
        AppLog.add(context, "INFO", "slot", id,
            "slot ${slot ?: -1} dihentikan, assignment dibuang")
    }

    private fun scheduleProfilePurge(context: Context, id: String,
                                     slot: Int?, tries: Int = 0) {
        mainHandler.postDelayed({
            val alive = slot != null &&
                slot in aliveSlotProcesses(context)
            if (alive && tries < 10) {
                scheduleProfilePurge(context, id, slot, tries + 1)
                return@postDelayed
            }
            if (alive) return@postDelayed // jangan hapus di bawah proses hidup
            val base = context.filesDir.parentFile
            runCatching { base?.let {
                File(it, "app_webview_acc_$id").deleteRecursively() } }
            runCatching { base?.let {
                File(it, "app_webview/acc_$id").deleteRecursively() } }
            runCatching { File(context.filesDir, "draft_$id").delete() }
            runCatching { File(context.cacheDir,
                "upload_clean/$id").deleteRecursively() }
        }, 1000)
    }

    /** Kills one account's slot but keeps the assignment, so the next open restarts that same task. */
    fun stop(context: Context, id: String) = synchronized(lock) {
        cancelPendingFor(id)
        Avatars.cancelPending(context, id, "ganti-exit")
        cleanBootIfNeeded(context)
        // Ganti exit: cache verifikasi + penanda renderer lama
        // hangus; assignment tetap (fp baru ditulis saat buka).
        purgeAccountFiles(context, id)
        val slot = used.entries.firstOrNull { Account.from(org.json.JSONObject(it.value)).id == id }?.key
            ?: return@synchronized
        cancelPendingEvictKill(slot)
        kill(context, ":slot$slot"); persistAssignments(context)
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
    /** Setting slider WebView hidup: langkah 1, default 6, persisten,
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
    /** Batas slider UI: jumlah akun (min tampil 6), maks proses. */
    fun effectiveMax(context: Context, accountCount: Int): Int =
        minOf(slotCacheSliderMax(accountCount), SLOT_PROCESS_MAX)
    /** Cap Hidup yang diizinkan sekarang: pilihan slider di-clamp
     *  cap RAM/PSS/hemat baterai, lalu rem cold start bertahap.
     *  Slider/pin tetap baca maxAlive (pilihan user), rem ini cuma
     *  buat eviksi saat buka akun sesudah boot. */
    fun coldAllowed(context: Context, accountCount: Int): Int =
        maxAlive(context, accountCount)
    fun maxAlive(context: Context, accountCount: Int = accountCount(context)): Int =
        aggressiveCacheMax(storedMax(context), accountCount)
    /** Pin favorit + cek-video jalan tidak pernah jadi korban LRU. */
    private fun protectedIds(context: Context, order: List<String>): Set<String> {
        val pinned = runCatching { Store(context).load()
            .filter { it.pinned }.map { it.id }.toSet() }.getOrDefault(emptySet())
        // Draf composer belum terkirim juga dilindungi eviksi.
        // Jumlah protected tidak dibatasi, umurnya dibatasi:
        // busy basi (slot mati di tengah call/upload) dan
        // unlock lewat deadline tidak melindungi selamanya.
        val nowMs = System.currentTimeMillis()
        return order.filter { id -> id in pinned ||
            (UnlockStateStore.load(context, id)
                ?.let { it.deadline > nowMs } == true) ||
            runCatching { val f = File(context.filesDir,
                    "draft_$id")
                f.length() > 0L && protectedMarkerFresh(
                    "draft", f.lastModified(), nowMs)
                }.getOrDefault(false) ||
            runCatching { val f = File(context.filesDir,
                    "busy_$id")
                val fresh = f.exists() && protectedMarkerFresh(
                    "busy", f.lastModified(), nowMs)
                if (f.exists() && !fresh) f.delete()
                fresh }.getOrDefault(false) }.toSet()
    }
    /** Hidup = assignment ada + renderer halaman terbukti
     *  selesai dimuat (penanda dari SlotActivity), bukan
     *  proses saja. Tanpa konteks (belum boot) = assignment. */
    fun aliveIds(): List<String> {
        val ctx = appCtx ?: return used.values.map {
            Account.from(org.json.JSONObject(it)).id }
        return used.entries.filter { (slot, data) ->
            markerAlive(ctx, slot,
                Account.from(org.json.JSONObject(data)).id,
                generations[slot] ?: 0)
        }.map { Account.from(org.json.JSONObject(it.value)).id }
    }
    /** Marker hidup hanya bila PID di marker = PID proses slot
     *  itu sekarang DAN token prosesnya (starttime /proc) sama
     *  bila marker membawanya (zombie/PID reuse tidak
     *  over-claim), elapsed marker tidak dari sebelum reboot. */
    private fun markerAlive(context: Context, slot: Int,
                            id: String, generation: Int): Boolean {
        val content = runCatching { File(context.filesDir,
            "renderer_alive_$id").readText() }.getOrNull()
        val am = context.getSystemService(ActivityManager::class.java)
        val pid = am.runningAppProcesses.orEmpty().firstOrNull {
            it.processName.endsWith(":slot$slot") }?.pid
        val token = pid?.let { runCatching {
            processTokenFromStat(
                File("/proc/$it/stat").readText()) }.getOrNull() }
        return rendererMarkerAlive(content, slot, id, generation,
            pid, token, android.os.SystemClock.elapsedRealtime())
    }
    /** Slider turun: tangguhkan LRU berlebih. Proses/WebView dimatikan
     *  beneran, cookie/sesi di disk tetap, BUKAN logout diam-diam. */
    fun suspendExcess(context: Context, newMax: Int,
                      openedId: String? = null) = synchronized(lock) {
        // Basis sama trim(): semua assignment, bukan marker-alive
        // saja; assignment tanpa marker tetap makan slot.
        val order = used.values.map {
            Account.from(JSONObject(it)).id }
        val opened = openedId ?: order.maxByOrNull { Recent.at(context, it) }
        val protected = protectedIds(context, order)
        for (id in slotEvictIdsProtected(order, opened ?: "", protected, newMax)) {
            val slot = used.entries.firstOrNull {
                Account.from(org.json.JSONObject(it.value)).id == id }?.key ?: continue
            cancelPendingFor(id)
            evictKill(context, slot, id, generations[slot] ?: 0)
            used.remove(slot); generations.remove(slot)
            purgeAccountFiles(context, id)
            AppLog.add(context, "INFO", "slot", id,
                "Ditangguhkan (slider turun), sesi tetap, bukan logout")
        }
        persistAssignments(context)
    }

    /** Hanya TRIM_MEMORY_COMPLETE (80) menurunkan cache ke 1.
     *  UI_HIDDEN/BACKGROUND/MODERATE/RUNNING_* tidak mengusir. */
    fun trim(context: Context, level: Int) = synchronized(lock) {
        val order = used.values.map { Account.from(org.json.JSONObject(it)).id }
        val target = trimEvictTarget(level, order.size, maxAlive(context))
        if (target >= order.size) return@synchronized
        val nowTrim = android.os.SystemClock.elapsedRealtime()
        if (!trimEvictAllowed(level, lastTrimEvictElapsed, nowTrim))
            return@synchronized
        lastTrimEvictElapsed = nowTrim
        val opened = order.maxByOrNull { Recent.at(context, it) }
        val protected = protectedIds(context, order)
        for (evictId in slotEvictIdsProtected(order, opened ?: "", protected, target)) {
            val slot = used.entries.firstOrNull {
                Account.from(org.json.JSONObject(it.value)).id == evictId }?.key ?: continue
            cancelPendingFor(evictId)
            evictKill(context, slot, evictId,
                generations[slot] ?: 0); used.remove(slot)
            generations.remove(slot)
            purgeAccountFiles(context, evictId)
            AppLog.add(context, "WARN", "slot", evictId,
                "Ditangguhkan memori (trim $level, sisa $target), sesi tetap")
        }
        persistAssignments(context)
    }

    /** App ditutup: semua slot cache dimatikan, tidak ada WebView nyangkut. */
    fun clearAll(context: Context) = synchronized(lock) {
        // Ganti exit: assignment DIPERTAHANKAN (slot tetap milik
        // akunnya), generasi naik biar marker lama invalid, slot
        // diminta flush cookie/state dulu baru kill tertunda.
        // Wipe assignment = cold+login ulang percuma.
        cancelPendingFor(null)
        for ((slot, data) in used.entries.toList()) {
            val id = Account.from(org.json.JSONObject(data)).id
            generations[slot] = (generations[slot] ?: 0) + 1
            purgeAccountFiles(context, id)
            evictKill(context, slot, id, generations[slot] ?: 0)
        }
        persistAssignments(context)
    }

    fun open(context: Context, a: Account, unlock: Boolean = false, usage: Boolean = false,
             refreshAvatar: Boolean = false, userTap: Boolean = true) =
        synchronized(lock) {
            openLocked(context, a, unlock, usage, refreshAvatar, userTap)
        }
    private fun openLocked(context: Context, a: Account, unlock: Boolean,
                           usage: Boolean, refreshAvatar: Boolean,
                           userTap: Boolean) {
        // Proses utama restart: pulihkan assignment slot yang masih hidup.
        cleanBootIfNeeded(context)
        val a = SharedExit.effective(context, a)
        val data = a.copy(quota = "", reset = "", group = "", pinned = false).json().toString()
        // Prune assignment mati: proses slot sudah tidak hidup
        // = assignment dibuang, tidak dianggap cache-hit.
        val aliveProcs = aliveSlotProcesses(context)
        val deadSlots = used.keys.filter { it !in aliveProcs }
        deadSlots.forEach { used.remove(it); generations.remove(it) }
        if (deadSlots.isNotEmpty()) persistAssignments(context)
        val same = used.entries.firstOrNull { Account.from(org.json.JSONObject(it.value)).id == a.id }
        var slot = same?.key
        // Reuse wajib proses hidup.
        // Reuse banding terstruktur, bukan raw JSON string
        // (urutan field/default beda = cold percuma).
        val sameAccount = same?.let {
            runCatching { Account.from(org.json.JSONObject(it.value)) }
                .getOrNull() }
        val reuse = sameAccount != null && sameAccount.id == a.id &&
            sameAccount.label == a.label &&
            exitConfigKey(sameAccount) == exitConfigKey(a) &&
            slot != null && slot in aliveProcs
        if (slot == null) slot = classes.indices.firstOrNull { it !in used } ?: used.keys.first()
        // Slot dibuka (lagi) sekarang: kill evict tertunda buat
        // slot ini batal, jangan bunuh pemilik yang baru buka.
        cancelPendingEvictKill(slot)
        if (!reuse) {
            val evicted = used[slot]?.let { Account.from(org.json.JSONObject(it)).id }
            if (evicted != null) AppLog.add(context, "INFO", "slot", evicted, "slot $slot didaur ulang")
            generations[slot] = (generations[slot] ?: 0) + 1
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
        // Cache agresif: slider menang, eviksi LRU hanya di atas slider.
        val maxAlive = coldAllowed(context, accountCount(context))
        for (evictId in slotEvictIdsProtected(order, a.id, protected, maxAlive)) {
            val evictSlot = used.entries.firstOrNull {
                Account.from(org.json.JSONObject(it.value)).id == evictId }?.key ?: continue
            cancelPendingFor(evictId)
            evictKill(context, evictSlot, evictId,
                generations[evictSlot] ?: 0); used.remove(evictSlot)
            generations.remove(evictSlot)
            purgeAccountFiles(context, evictId)
            AppLog.add(context, "INFO", "slot", evictId,
                "Ditangguhkan LRU (maks $maxAlive Hidup), sesi tetap")
        }
        persistAssignments(context)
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
            .putExtra("slotIndex", slot)
            .putExtra("slotGeneration", generations[slot] ?: 0)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS)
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
                mainHandler.removeCallbacks(it.task) }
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
                val stillValid = synchronized(lock) {
                    pendingOpenStillValid(
                        runCatching { Store(context).load()
                            .any { it.id == a.id } }.getOrDefault(false),
                        (generations[slot] ?: 0) ==
                            (intent.getIntExtra("slotGeneration", 0)),
                        openTaskExpired(
                            android.os.SystemClock.elapsedRealtime() -
                                queuedAt)) }
                if (!stillValid)
                    AppLog.add(context, "WARN", "slot", a.id,
                        "antre buka basi dibuang (akun/generasi berubah)")
                else context.startActivity(intent)
            }
            pendingOpens += PendingOpen(task, queuedAt, a.id, generations[slot] ?: 0)
            mainHandler.postDelayed(task, delay)
        }
    }
}

package id.apu.musecontrol

import android.content.Context

/** Parse ipinfo JSON tanpa org.json (logika murni, bisa unit test). */
fun parseExitJson(text: String): String? {
    val country = Regex("\"country\"\\s*:\\s*\"([A-Z]{2})\"").find(text)?.groupValues?.get(1) ?: return null
    val city = Regex("\"city\"\\s*:\\s*\"([^\"]*)\"").find(text)?.groupValues?.get(1)?.trim().orEmpty()
    return if (city.isEmpty()) country else "$country / $city"
}

data class HealthSummary(
    val alive: Int, val dead: Int, val captcha: Int, val unchecked: Int,
    val lowestQuotaLeft: Int?, val lowestQuotaLabel: String?,
    val lastUnlockLabel: String?, val lastUnlockAt: String?,
) {
    /** Ringkasan header maks 2 baris: status, lalu kuota/cek terakhir. */
    fun compactLine(): String = listOfNotNull(
        "Online $alive · Offline $dead · Captcha $captcha" +
            if (unchecked > 0) " · Belum dicek $unchecked" else "",
        listOfNotNull(
            lowestQuotaLeft?.let { "Kuota terendah sisa $it%" +
                (lowestQuotaLabel?.let { l -> " ($l)" } ?: "") },
            lastUnlockLabel?.let { "Cek video: $it" },
        ).joinToString(" · ").takeIf { it.isNotEmpty() },
    ).joinToString("\n")

    fun line(): String = listOfNotNull(
        "Online $alive · Offline $dead · Captcha $captcha" +
            if (unchecked > 0) " · Belum dicek $unchecked" else "",
        lowestQuotaLeft?.let { "Kuota terendah sisa $it%" +
            (lowestQuotaLabel?.let { l -> " ($l)" } ?: "") },
        lastUnlockLabel?.let { "Cek video terakhir: $it" +
            (lastUnlockAt?.let { t -> " · $t" } ?: "") },
    ).joinToString("\n")
}

/** Ringkasan kesehatan header dari status/quota/hasil cek yang sudah ada. */
fun healthSummary(
    labels: List<String>,
    statuses: List<String?>,
    quotaLeft: List<Int?>,
    unlockEvents: List<Pair<String, String>>, // (waktu, kode) urut lama->baru
): HealthSummary {
    val lowest = quotaLeft.withIndex().filter { it.value != null }
        .minByOrNull { it.value!! }
    val last = unlockEvents.lastOrNull()
    return HealthSummary(
        alive = statuses.count { it == "Hidup" },
        dead = statuses.count { it == "Mati" },
        captcha = statuses.count { it == "Captcha" },
        unchecked = statuses.count { it != "Hidup" && it != "Mati" && it != "Captcha" },
        lowestQuotaLeft = lowest?.value,
        lowestQuotaLabel = lowest?.let { labels.getOrNull(it.index) },
        lastUnlockLabel = last?.let { unlockLabel(it.second).removePrefix("Cek video: ") },
        lastUnlockAt = last?.first,
    )
}

/** Guard dobel-tap: true bila tap boleh jalan (jeda minimum per kunci). */
fun tapAllowed(lastAt: Long, now: Long, minGapMs: Long = 900L): Boolean =
    now - lastAt >= minGapMs

/** State UI daftar yang persisten sesudah app ditutup/proses mati. */
data class UiListState(
    val query: String = "", val filter: String = "Semua",
    val statusFilter: String? = null, val byRecent: Boolean = false,
) {
    fun encode(): String = listOf(query, filter, statusFilter ?: "", if (byRecent) "1" else "0")
        .joinToString("\t") { it.replace("\t", " ").replace("\n", " ") }
    companion object {
        fun decode(raw: String?): UiListState {
            val p = raw?.split("\t") ?: return UiListState()
            val filter = p.getOrNull(1)?.takeIf { it in listOf("Semua", "Utama", "Farm", "Bebas") } ?: "Semua"
            val status = p.getOrNull(2)?.takeIf {
                it in listOf("Hidup", "Mati", "Captcha", "Belum dicek") }
            return UiListState(p.getOrNull(0).orEmpty().take(80), filter, status,
                p.getOrNull(3) == "1")
        }
    }
}

object UiPrefs {
    private fun prefs(c: Context) = c.getSharedPreferences("ui_list", Context.MODE_PRIVATE)
    fun load(c: Context): UiListState = UiListState.decode(prefs(c).getString("state", null))
    fun save(c: Context, s: UiListState) {
        prefs(c).edit().putString("state", s.encode()).apply()
    }
    fun loadSettingsOpen(c: Context): Set<String> =
        SettingsSections.decode(prefs(c).getString("settings_open", null))
    fun saveSettingsOpen(c: Context, open: Set<String>) {
        prefs(c).edit().putString("settings_open", SettingsSections.encode(open)).apply()
    }
    /** Tanda banner auto-approve yang sudah ditutup user (persisten).
     *  Akun auto-approve baru berubah tanda -> banner tampil lagi. */
    fun loadAutoBannerDismissed(c: Context): String =
        prefs(c).getString("auto_banner_dismissed", "") ?: ""
    fun saveAutoBannerDismissed(c: Context, signature: String) {
        prefs(c).edit().putString("auto_banner_dismissed", signature).apply()
    }
    /** Density daftar DeepSeek: false=Nyaman, true=Padat. */
    fun loadPadat(c: Context): Boolean = prefs(c).getBoolean("density_padat", false)
    fun savePadat(c: Context, padat: Boolean) {
        prefs(c).edit().putBoolean("density_padat", padat).apply()
    }
}

/** Accordion page Pengaturan: SATU section terbuka, buka satu tutup
 *  yang lain. Logika murni, bisa unit test. Default keamanan terbuka;
 *  state persisten = section terakhir dibuka; raw kosong = semua
 *  ditutup sengaja, tetap dihormati. State lama multi-open dimigrasi
 *  ke section valid pertama. */
object SettingsSections {
    val ids = listOf("keamanan", "bersama", "backup", "update", "privasi")
    val defaultOpen: Set<String> = setOf(ids.first())
    fun decode(raw: String?): Set<String> =
        if (raw == null) defaultOpen
        else raw.split(",").map { it.trim() }.firstOrNull { it in ids }
            ?.let { setOf(it) } ?: emptySet()
    fun encode(open: Set<String>): String =
        ids.firstOrNull { it in open } ?: ""
    fun toggle(open: Set<String>, id: String): Set<String> =
        if (id !in ids) open else if (id in open) emptySet() else setOf(id)
    /** Error di satu section: section itu yang dibuka (accordion). */
    fun openForError(id: String): Set<String> =
        if (id in ids) setOf(id) else defaultOpen
}

/** Hitungan layout anti-scroll HP (dp, logika murni buat unit test).
 *  Chrome idle: padding luar 8 + header 56 + gap 6 + filter 48 = 118.
 *  Banner masalah 40 (+gap) -> 164. Kartu min 88, gap antar kartu 8.
 *  Layar 740dp: 6 kartu utuh; 800dp: 7; font 1.3 kartu ±104 -> 5. */
object AntiScrollLayout {
    const val HEADER_DP = 56
    const val FILTER_DP = 48
    const val BANNER_IDLE_DP = 0
    const val BANNER_PROBLEM_DP = 40
    const val GAP_DP = 6
    const val OUTER_PAD_DP = 8
    const val CARD_DP = 88
    const val CARD_FONT13_DP = 104
    const val CARD_GAP_DP = 8
    const val TOUCH_DP = 48
    fun chromeDp(bannerProblem: Boolean): Int = OUTER_PAD_DP + HEADER_DP +
        GAP_DP + FILTER_DP +
        if (bannerProblem) GAP_DP + BANNER_PROBLEM_DP else BANNER_IDLE_DP
    fun cardDp(fontScale: Float): Int =
        if (fontScale <= 1.05f) CARD_DP else CARD_FONT13_DP
    fun visibleCards(screenDp: Int, bannerProblem: Boolean = false,
                     fontScale: Float = 1f): Int {
        val room = screenDp - chromeDp(bannerProblem) + CARD_GAP_DP
        return (room / (cardDp(fontScale) + CARD_GAP_DP)).coerceAtLeast(0)
    }
    /** Lebar kolom teks kartu di layar sempit: total - padding luar 24
     *  - padding kartu 24 - avatar 44 - Buka 64 - overflow 48 - gap 24. */
    fun cardTextWidthDp(screenWidthDp: Int): Int =
        screenWidthDp - 24 - 24 - 44 - 64 - 48 - 24
}

/** Tes proxy per akun: cek exit saja, tanpa login/kirim apa pun. Blocking. */
object PathTest {
    fun run(c: Context, stored: Account): String {
        val a = SharedExit.effective(c, stored)
        if (pathTestRoute(a.type, a.strict) != "proxy") {
            // Loop12: direct tidak dijalankan, tidak dicatat
            // sebagai bukti exit, nol request IP asli.
            AppLog.add(c, "WARN", "proxy", a.id,
                "tes jalur langsung ditahan, bukan bukti exit akun")
            return if (a.strict)
                "Tes proxy ${a.label}: ditolak, tanpa proxy mode ketat"
            else pathTestSummaryLabel(a.label, "tidak-dijalankan")
        }
        // Proxied: hanya lewat Forwarder akun itu (fail-closed, tidak direct).
        val f = Forwarder(a)
        return try {
            // Jawab 407 hanya forwarder tes ini (host+port persis),
            // authenticator sebelumnya dipulihkan sesudahnya.
            java.net.Authenticator.setDefault(object : java.net.Authenticator() {
                override fun getPasswordAuthentication():
                        java.net.PasswordAuthentication? =
                    if (requestingHost == "127.0.0.1" &&
                            requestingPort == f.port &&
                            requestorType == RequestorType.PROXY)
                        java.net.PasswordAuthentication(
                            f.authUser, f.authPass.toCharArray())
                    else null
            })
            f.start()
            val exit = runCatching {
                val proxy = java.net.Proxy(java.net.Proxy.Type.HTTP,
                    java.net.InetSocketAddress("127.0.0.1", f.port))
                val conn = java.net.URL("https://ipinfo.io/json").openConnection(proxy)
                conn.connectTimeout = 30000; conn.readTimeout = 30000
                parseExitJson(conn.getInputStream().bufferedReader().readText())
            }.getOrNull()?.let { if (f.onBackup) "$it (cadangan)" else it }
            finish(c, a, exit)
        } finally {
            java.net.Authenticator.setDefault(null)
            f.close()
        }
    }

    private fun finish(c: Context, a: Account, exit: String?): String {
        Events.add(c, a.id, "exit", exit ?: "proxy gagal")
        // Loop11 log rute teredaksi: exit/IP/host tidak masuk log.
        AppLog.add(c, if (exit == null) "ERROR" else "INFO", "proxy", a.id,
            routeLogLabel("tes proxy", exit != null))
        // Loop13 ringkasan tanpa IP/rute/exit (exit tetap di
        // Events kartu, bukan di ringkasan salin/TalkBack).
        return pathTestSummaryLabel(a.label,
            if (exit == null) "gagal" else "lolos")
    }
}

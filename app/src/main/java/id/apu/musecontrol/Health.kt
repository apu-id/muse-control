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
    fun line(): String = listOfNotNull(
        "Hidup $alive · Mati $dead · Captcha $captcha" +
            if (unchecked > 0) " · Belum dicek $unchecked" else "",
        lowestQuotaLeft?.let { "Quota terendah sisa $it%" +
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
            val status = p.getOrNull(2)?.takeIf { it in listOf("Hidup", "Mati", "Captcha") }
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
}

/** Tes jalur per akun: cek exit saja, tanpa login/kirim apa pun. Blocking. */
object PathTest {
    fun run(c: Context, a: Account): String {
        if (a.type == "none") {
            if (a.strict) {
                Events.add(c, a.id, "exit", "diblokir")
                AppLog.add(c, "WARN", "proxy", a.id, "tes jalur ditolak: tanpa proxy mode ketat")
                return "Tes jalur ${a.label}: ditolak, tanpa proxy mode ketat"
            }
            val exit = runCatching {
                val conn = java.net.URL("https://ipinfo.io/json").openConnection()
                conn.connectTimeout = 15000; conn.readTimeout = 15000
                parseExitJson(conn.getInputStream().bufferedReader().readText())
            }.getOrNull()
            return finish(c, a, exit?.let { "$it (tanpa proxy)" })
        }
        // Proxied: hanya lewat Forwarder akun itu (fail-closed, tidak direct).
        val f = Forwarder(a)
        return try {
            f.start()
            val exit = runCatching {
                val proxy = java.net.Proxy(java.net.Proxy.Type.HTTP,
                    java.net.InetSocketAddress("127.0.0.1", f.port))
                val conn = java.net.URL("https://ipinfo.io/json").openConnection(proxy)
                conn.connectTimeout = 30000; conn.readTimeout = 30000
                parseExitJson(conn.getInputStream().bufferedReader().readText())
            }.getOrNull()?.let { if (f.onBackup) "$it (cadangan)" else it }
            finish(c, a, exit)
        } finally { f.close() }
    }

    private fun finish(c: Context, a: Account, exit: String?): String {
        Events.add(c, a.id, "exit", exit ?: "proxy gagal")
        AppLog.add(c, if (exit == null) "ERROR" else "INFO", "proxy", a.id,
            if (exit == null) "tes jalur gagal" else "tes jalur exit $exit")
        return if (exit == null) "Tes jalur ${a.label}: proxy gagal, tidak fallback direct"
            else "Tes jalur ${a.label}: exit $exit"
    }
}

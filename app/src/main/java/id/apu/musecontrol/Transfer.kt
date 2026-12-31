package id.apu.musecontrol

import android.content.Context
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject

/**
 * Ekspor/impor terenkripsi passphrase (Vault). Format 2 membawa, selain
 * akun+proxy (di dalam file terenkripsi saja): cache quota, hasil cek
 * video terakhir, dan file avatar per akun. TIDAK membawa cookie, sesi
 * login, atau token di luar enkripsi passphrase; impor tidak menyentuh
 * folder sesi/cookie yang sudah ada di HP.
 * Format lama (array akun polos) tetap bisa diimpor.
 */
object Transfer {
    const val FORMAT = 2
    private val AVATAR_EXTS = listOf("mp4", "mov", "webm", "gif", "webp", "apng", "jpg", "bin", "png")
    private val UNLOCK_CODES = setOf("bisa", "locked-403", "perlu-login", "captcha",
        "exit-bukan-resmi", "tanpa-proxy", "proxy-gagal", "composer-tidak-ada",
        "kirim-gagal", "belum-jelas", "dibatalkan")

    fun avatarExtAllowed(ext: String): Boolean = ext.lowercase() in AVATAR_EXTS
    fun unlockCodeAllowed(code: String): Boolean = code in UNLOCK_CODES

    fun build(c: Context, accounts: List<Account>): ByteArray {
        val extras = JSONObject()
        val events = Events.read(c)
        for (a in accounts) {
            val e = JSONObject()
            QuotaCache.load(c, a.id)?.let { q ->
                e.put("quota", JSONObject().put("percentUsed", q.percentUsed)
                    .put("reset", q.reset).put("tier", q.tier).put("checkedAt", q.checkedAt)
                    .put("additional", q.additional))
            }
            val reason = QuotaCache.reason(c, a.id)
            if (reason != "belum-buka-usage") e.put("quotaReason", reason)
            events.lastOrNull { it[1] == a.id && it[2] == "unlock" && unlockCodeAllowed(it[3]) }
                ?.let { e.put("unlock", JSONObject().put("code", it[3]).put("at", it[0])) }
            Avatars.currentFile(c, a.id)?.let { f ->
                if (f.length() in 1..4_000_000) e.put("avatar", JSONObject()
                    .put("ext", f.extension.lowercase())
                    .put("state", Avatars.lastState(c, a.id))
                    .put("b64", Base64.encodeToString(f.readBytes(), Base64.NO_WRAP)))
            }
            if (e.length() > 0) extras.put(a.id, e)
        }
        return JSONObject().put("format", FORMAT)
            .put("accounts", JSONArray(accounts.map { it.json() }))
            .put("extras", extras).toString().toByteArray()
    }

    data class Parsed(val accounts: List<Account>, val extras: JSONObject?)

    fun parse(bytes: ByteArray): Parsed {
        val text = String(bytes).trim()
        if (text.startsWith("[")) { // format lama: array akun polos
            val arr = JSONArray(text)
            return Parsed(
                List(arr.length()) { Account.from(arr.getJSONObject(it)) }
                    .filter { safeAccountKey(it.id) },
                null
            )
        }
        val root = JSONObject(text)
        require(root.optInt("format") == FORMAT) { "format ekspor tidak dikenal" }
        val arr = root.getJSONArray("accounts")
        return Parsed(
            List(arr.length()) { Account.from(arr.getJSONObject(it)) }
                .filter { safeAccountKey(it.id) },
            root.optJSONObject("extras")
        )
    }

    /**
     * Terapkan quota/hasil cek/avatar buat akun yang diimpor. Sesi login dan
     * cookie tidak disentuh sama sekali. Balik ringkasan hitungan.
     */
    fun applyExtras(c: Context, parsed: Parsed): String {
        val extras = parsed.extras ?: return ""
        var quota = 0; var unlock = 0; var avatar = 0
        val events = Events.read(c)
        for (a in parsed.accounts) {
            val e = extras.optJSONObject(a.id) ?: continue
            e.optJSONObject("quota")?.let { q ->
                // Persen di luar 0..100 = data impor rusak: kuota
                // ditolak, bukan di-coerce jadi angka karangan.
                validPercentUsed(q.optInt("percentUsed", -1))?.let { pct ->
                    QuotaCache.save(c, a.id, QuotaInfo(
                        pct,
                        q.optString("reset").take(48), q.optString("tier").take(24),
                        q.optLong("checkedAt"), q.optString("additional").take(64))); quota++
                }
            } ?: e.optString("quotaReason").takeIf { it.isNotEmpty() }?.let {
                QuotaCache.saveReason(c, a.id, it)
            }
            e.optJSONObject("unlock")?.let { u ->
                val code = u.optString("code"); val at = u.optString("at")
                val last = events.lastOrNull { it[1] == a.id && it[2] == "unlock" }
                if (unlockCodeAllowed(code) && !(last?.get(3) == code && last[0] == at)) {
                    Events.add(c, a.id, "unlock", code,
                        at.takeIf { it.matches(Regex("\\d{2}-\\d{2} \\d{2}:\\d{2}")) })
                    unlock++
                }
            }
            e.optJSONObject("avatar")?.let { av ->
                val ext = av.optString("ext").lowercase()
                val bytes = runCatching {
                    Base64.decode(av.optString("b64"), Base64.NO_WRAP)
                }.getOrNull()
                // saveBytes memvalidasi magic bytes + ukuran dan menolak
                // downgrade format bergerak yang sudah ada.
                val state = av.optString("state", "idle")
                    .takeIf { it in AVATAR_STATES } ?: "idle"
                if (avatarExtAllowed(ext) && bytes != null && bytes.size in 1..4_000_000 &&
                    Avatars.saveBytes(c, a.id, bytes, state)) avatar++
            }
        }
        val parts = listOfNotNull(
            if (quota > 0) "quota $quota" else null,
            if (unlock > 0) "hasil cek $unlock" else null,
            if (avatar > 0) "avatar $avatar" else null)
        return if (parts.isEmpty()) "" else " (${parts.joinToString(", ")})"
    }
}

package id.apu.musecontrol

import android.content.Context
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Quota per akun dari halaman Settings/Usage muse.ai, dibaca di WebView
 * akun itu sendiri (proxy akun yang sama). Cookie/token tidak keluar app,
 * tidak ada navigasi paksa: capture hanya saat user membuka Settings/Usage
 * atau dialog usage tampil. Token tidak dikarang, hanya persen/reset/tier
 * yang terbaca labelnya.
 */
data class QuotaInfo(
    val percentUsed: Int,
    val reset: String = "",
    val tier: String = "",
    val checkedAt: Long = 0L,
    val additional: String = "",
    val checkedElapsed: Long = 0L,
) {
    val percentLeft: Int get() = (100 - percentUsed).coerceIn(0, 100)
    /** Satu baris ringkas buat kartu padat; label() penuh tetap ada
     *  di semantics/detail, tidak ada info yang dibuang diam-diam. */
    // Kartu sempit: persen saja yang wajib muat, reset/token penuh
    // tetap di label()/semantics. "Kuota sisa 81% · reset..." kepotong
    // ellipsis di screenshot 0.7.0.0.5, persennya yang hilang.
    fun shortLabel(): String = "Kuota $percentLeft%"
    fun label(): String {
        val time = if (checkedAt > 0)
            SimpleDateFormat("MM-dd HH:mm", Locale.US).format(Date(checkedAt)) else ""
        return listOfNotNull(
            "Kuota terpakai $percentUsed% · sisa $percentLeft%",
            reset.takeIf { it.isNotEmpty() }?.let { "reset ${normalizeQuotaReset(it)}" },
            additional.takeIf { it.isNotEmpty() },
            tier.takeIf { it.isNotEmpty() }?.let { "paket ${normalizeQuotaTier(it)}" },
            time.takeIf { it.isNotEmpty() }?.let { "dicek $it (" +
                cacheAgeLabel("quota", checkedAt,
                    System.currentTimeMillis()) + ")" },
        ).joinToString(" · ")
    }
}

object QuotaCache {
    // Kunci file = hash identitas akun utuh: id yang beda tanda baca
    // tidak bisa ketukar cache (dulu safe() membuang karakter).
    // File lama quota_<id> tetap dibaca sebagai migrasi, simpan baru
    // selalu kunci hash.
    private fun key(id: String): String =
        java.security.MessageDigest.getInstance("SHA-256")
            .digest(id.toByteArray()).joinToString("") { "%02x".format(it) }
            .take(32)
    private fun file(c: Context, id: String) = File(c.filesDir, "quota_${key(id)}")
    private fun legacyFile(c: Context, id: String) =
        File(c.filesDir, "quota_${id.filter { it.isLetterOrDigit() || it == '-' || it == '_' }}")
    private fun statusFile(c: Context, id: String) = File(c.filesDir, "quota_status_${key(id)}")
    private fun legacyStatusFile(c: Context, id: String) =
        File(c.filesDir, "quota_status_${id.filter { it.isLetterOrDigit() || it == '-' || it == '_' }}")

    fun save(c: Context, id: String, q: QuotaInfo) {
        runCatching {
            file(c, id).writeText(listOf(
                q.percentUsed.toString(), q.reset.replace("\n", " "),
                q.tier.replace("\n", " "), q.checkedAt.toString(),
                q.additional.replace("\n", " "),
                // Elapsed hanya dicap kalau wall masih segar;
                // kuota impor lama tidak jadi segar palsu.
                (if (q.checkedElapsed > 0) q.checkedElapsed
                 else if (kotlin.math.abs(System.currentTimeMillis() -
                         q.checkedAt) < 300_000L)
                     android.os.SystemClock.elapsedRealtime()
                 else 0L)
                    .toString()).joinToString("\n"))
            statusFile(c, id).delete()
        }
    }
    fun load(c: Context, id: String): QuotaInfo? {
        if (!safeAccountKey(id)) return null
        val f = file(c, id).takeIf { it.isFile } ?: legacyFile(c, id)
        return runCatching {
            val v = f.readLines()
            // Format lama baris kurang / checkedAt rusak: migrasi
            // toleran, umur tidak diketahui bukan crash/angka karangan.
            QuotaInfo(validPercentUsed(v[0].trim().toInt())
                    ?: return@runCatching null,
                v.getOrElse(1) { "" }, v.getOrElse(2) { "" },
                quotaLegacyCheckedAt(v.getOrNull(3)),
                v.getOrElse(4) { "" },
                v.getOrNull(5)?.trim()?.toLongOrNull()
                    ?.takeIf { it > 0 } ?: 0L)
        }.getOrNull()
    }
    fun saveReason(c: Context, id: String, reason: String) {
        // Kegagalan ter-cache TTL pendek (baris 2 = waktu simpan):
        // alasan lama tidak nempel sesudah keadaan berubah.
        runCatching { statusFile(c, id).writeText(
            reason.filter { it.isLetterOrDigit() || it == '-' }.take(40) +
                "\n" + System.currentTimeMillis() + "\n" +
                android.os.SystemClock.elapsedRealtime()) }
    }
    fun reason(c: Context, id: String): String {
        val f = statusFile(c, id).takeIf { it.isFile } ?: legacyStatusFile(c, id)
        val lines = runCatching { f.readLines() }.getOrDefault(emptyList())
        val code = lines.getOrNull(0)?.trim().orEmpty()
        if (code.isEmpty()) return "belum-buka-usage"
        // Format lama tanpa timestamp: umur dari mtime file.
        val savedAt = lines.getOrNull(1)?.trim()?.toLongOrNull()
            ?: runCatching { f.lastModified() }.getOrDefault(0L)
        val savedElapsed = lines.getOrNull(2)?.trim()?.toLongOrNull()
            ?: 0L
        return if (failureCacheFreshMonotonic(savedAt,
                System.currentTimeMillis(), savedElapsed,
                android.os.SystemClock.elapsedRealtime()))
            code else "belum-buka-usage"
    }
    fun delete(c: Context, id: String) {
        runCatching { file(c, id).delete(); statusFile(c, id).delete()
            legacyFile(c, id).delete(); legacyStatusFile(c, id).delete() }
    }
}

/** Parser label quota EN/ID. Persen acak tanpa label usage tidak dihitung. */
fun parseQuotaText(raw: String): QuotaInfo? {
    val text = raw.replace(Regex("\\s+"), " ").trim()
    if (text.isEmpty()) return null
    val lower = text.lowercase()
    if (!Regex("usage|quota|kuota|penggunaan|limit|batas").containsMatchIn(lower)) return null
    fun pct(v: String?): Int? = v?.toIntOrNull()?.takeIf { it in 0..100 }
    val used = pct(Regex("(\\d{1,3})\\s*%\\s*(used|terpakai|digunakan)")
        .find(lower)?.groupValues?.get(1))
        ?: pct(Regex("(?:usage|quota|kuota|penggunaan|limit|batas)[^%]{0,40}?(\\d{1,3})\\s*%")
            .find(lower)?.groupValues?.get(1))
    val left = pct(Regex("(\\d{1,3})\\s*%\\s*(remaining|left|sisa|tersisa)")
        .find(lower)?.groupValues?.get(1))
        ?: pct(Regex("(?:remaining|left|sisa|tersisa)[^%]{0,30}?(\\d{1,3})\\s*%")
            .find(lower)?.groupValues?.get(1))
    // sisa/remaining dicek duluan: pola label-dulu bisa salah ambil persen sisa
    val percentUsed = left?.let { 100 - it } ?: used ?: return null
    val resetRaw = Regex(
        "(?:resets?(?:\\s+at|\\s+on)?|reset\\s+(?:pada|di|tanggal)?|berakhir(?:\\s+pada)?|renews?(?:\\s+on)?)\\s*[:\\-]?\\s*([^|•·]{3,64})",
        RegexOption.IGNORE_CASE).find(text)?.groupValues?.get(1)?.trim() ?: ""
    // Potong ekor Inggris sesudah tanggal (Additional tokens/Plan/dll),
    // jangan sampai nyeret ke label kuota.
    val reset = resetRaw.split(Regex(
        "\\b(Additional tokens|Token tambahan|Plan|Tier|Paket|Subscription|Langganan)\\b",
        RegexOption.IGNORE_CASE))[0].trim().trimEnd('.', ',', ';').take(48)
    val additional = when {
        Regex("additional tokens|token tambahan", RegexOption.IGNORE_CASE).containsMatchIn(text) ->
            if (Regex("never expires|tidak (pernah )?kedaluwarsa|tanpa kedaluwarsa",
                    RegexOption.IGNORE_CASE).containsMatchIn(text))
                "token tambahan tidak kedaluwarsa" else "ada token tambahan"
        else -> ""
    }
    val tier = Regex(
        "(?:plan|tier|paket|langganan|subscription)\\s*[:\\-]?\\s*(Free|Pro|Plus|Team|Enterprise|Gratis)",
        RegexOption.IGNORE_CASE).find(text)?.groupValues?.get(1)
        ?.replaceFirstChar { it.uppercase() } ?: ""
    return QuotaInfo(percentUsed, reset, tier, additional = additional)
}

/** Teks sekitar label usage saja (maks 800 char), bukan isi chat. */
val QUOTA_JS = """
(()=>{try{
const path=(location.pathname||'').toLowerCase();
const onUsage=/settings|usage|quota|billing|subscription|plan/.test(path);
const label=/(usage|quota|kuota|penggunaan)/i;
const roots=onUsage?[document.body]:
  [...document.querySelectorAll('[role=dialog],[role=menu],nav,aside,header')];
let best='';
for(const r of roots){if(!r)continue;
  const t=(r.innerText||'').replace(/\s+/g,' ');
  if(!label.test(t)||!/\d{1,3}\s*%/.test(t))continue;
  const i=t.search(label);
  const snip=t.slice(Math.max(0,i-160),i+640);
  if(snip.length>best.length)best=snip;
}
if(best)return JSON.stringify({ok:1,text:best.slice(0,800)});
return JSON.stringify({ok:0,reason:onUsage?'label-tidak-ketemu':'belum-buka-usage'});
}catch(e){return JSON.stringify({ok:0,reason:'js-error'})}})()
""".trimIndent()

/**
 * Navigasi Settings -> Usage atas tap user (tombol Buka Usage).
 * Klik elemen berlabel settings/pengaturan, lalu usage/kuota bila tampil.
 * Balik kode: usage-terbuka / klik-usage / klik-settings / settings-tidak-ketemu.
 */
val USAGE_NAV_JS = """
(()=>{try{
const els=[...document.querySelectorAll('button,a,[role=button],[role=menuitem],[role=tab],[aria-label]')]
  .filter(e=>e.getClientRects().length);
const name=e=>((e.getAttribute('aria-label')||'')+' '+(e.getAttribute('title')||'')+' '+(e.innerText||'')).trim().toLowerCase();
const href=e=>(e.getAttribute&&e.getAttribute('href')||'').toLowerCase();
const path=(location.pathname||'').toLowerCase();
const usage=els.find(e=>/usage|quota/.test(href(e)))
  ||els.find(e=>/^(usage|kuota|penggunaan|quota)$/.test(name(e)))
  ||els.find(e=>/\b(usage|kuota|penggunaan)\b/.test(name(e))&&name(e).length<40);
if(usage&&!/usage|quota/.test(path)){usage.click();return 'klik-usage';}
if(/settings|usage|quota|billing|plan/.test(path))return usage?'usage-terbuka':'di-settings';
const settings=els.find(e=>/settings|pengaturan/.test(href(e)))
  ||els.find(e=>/^(settings|pengaturan)$/.test(name(e)))
  ||els.find(e=>/\b(settings|pengaturan)\b/.test(name(e))&&name(e).length<40);
if(settings){settings.click();return 'klik-settings';}
// Fallback: menu profil/avatar dulu, Settings biasanya di dalamnya.
const profile=els.find(e=>/profile|profil|account|akun|avatar|menu/.test(name(e))&&name(e).length<40);
if(profile){profile.click();return 'klik-profil';}
return 'settings-tidak-ketemu';
}catch(e){return 'js-error'}})()
""".trimIndent()


/** Reset kuota bahasa Indonesia penuh: "Jan 4" -> "4 Jan", "May 5, 2026"
 *  -> "5 Mei 2026", kata Inggris at/on dibuang. Murni buat test. */
fun normalizeQuotaReset(raw: String): String {
    var t = raw.replace(",", " ").replace(Regex("\\s+"), " ").trim()
        .replace(Regex("^(at|on|pada|di|tanggal)\\s+", RegexOption.IGNORE_CASE), "")
    val months = mapOf("january" to "Jan", "jan" to "Jan", "february" to "Feb",
        "feb" to "Feb", "march" to "Mar", "mar" to "Mar", "april" to "Apr",
        "apr" to "Apr", "may" to "Mei", "mei" to "Mei", "june" to "Jun",
        "jun" to "Jun", "july" to "Jul", "jul" to "Jul", "august" to "Agu",
        "aug" to "Agu", "september" to "Sep", "sep" to "Sep", "october" to "Okt",
        "oct" to "Okt", "november" to "Nov", "nov" to "Nov", "december" to "Des",
        "dec" to "Des")
    // "Jan 4 2026" / "4 Jan 2026" -> "4 Jan 2026"
    Regex("^([A-Za-z]+)\\.?\\s+(\\d{1,2})(\\s+\\d{4})?(.*)$").matchEntire(t)?.let { m ->
        months[m.groupValues[1].lowercase()]?.let { mon ->
            t = m.groupValues[2] + " " + mon + m.groupValues[3] + m.groupValues[4]
        }
    }
    for ((en, id) in months) t = t.replace(
        Regex("\\b$en\\b\\.?", RegexOption.IGNORE_CASE), id)
    return t.replace(Regex("\\s+"), " ").trim()
}

fun normalizeQuotaTier(raw: String): String = when (raw.trim().lowercase()) {
    "free", "gratis" -> "Gratis"
    else -> raw.trim().replaceFirstChar { it.uppercase() }
}

/** Alasan quota belum terbaca dalam bahasa manusia; kode internal
 *  (belum-buka-usage dll) tidak pernah tampil ke user. Murni buat test. */
fun quotaReasonLabel(code: String): String = when {
    code == "belum-buka-usage" || code.isEmpty() -> "halaman Usage belum dibuka"
    code == "label-tidak-ketemu" -> "label kuota tidak ketemu di halaman Usage"
    code == "persen-tidak-ketemu" -> "persen kuota tidak ketemu di halaman Usage"
    code.startsWith("host-salah") -> "halaman Usage belum terbuka di akun ini"
    code == "settings-tidak-ketemu" -> "tombol Settings tidak ketemu, buka Settings manual lalu Usage"
    else -> "belum berhasil dibaca"
}

package id.apu.musecontrol

import android.content.Context
import java.io.File

/** Negara resmi Muse (kode ipinfo). Exit di luar ini: flow berhenti, tidak kirim apa pun. */
val OFFICIAL_EXITS = setOf("US", "CA", "JP", "SG", "MX", "AU", "GB")
fun officialExit(exit: String?): Boolean =
    exit?.trim()?.take(2)?.uppercase() in OFFICIAL_EXITS

/** Bulk kecil serial: maks 3 akun per run, antrian di file biar selamat dari ganti proses slot. */
object UnlockQueue {
    const val MAX = 3
    private fun file(c: Context) = File(c.filesDir, "unlock_queue")
    fun set(c: Context, ids: List<String>): List<String> {
        val q = ids.distinct().take(MAX)
        if (q.isEmpty()) file(c).delete() else file(c).writeText(q.joinToString("\n"))
        return q
    }
    fun peek(c: Context): String? =
        runCatching { file(c).readLines().firstOrNull { it.isNotBlank() } }.getOrNull()
    fun ids(c: Context): List<String> =
        runCatching { file(c).readLines().filter { it.isNotBlank() } }.getOrDefault(emptyList())
    /** Umur file antrian; pop/set menulis ulang, jadi antrian hidup umurnya muda. */
    fun ageMs(c: Context): Long =
        file(c).takeIf { it.isFile }?.let { System.currentTimeMillis() - it.lastModified() } ?: 0L
    fun pop(c: Context, id: String) {
        val rest = runCatching { file(c).readLines() }.getOrDefault(emptyList())
            .filter { it.isNotBlank() && it != id }
        if (rest.isEmpty()) file(c).delete() else file(c).writeText(rest.joinToString("\n"))
    }
    fun clear(c: Context) { file(c).delete() }
}

/**
 * State cek video persisten per akun: fase/deadline/penanda terkirim saja,
 * tanpa isi chat/token. Pause, pindah slot, atau proses mati tidak boleh
 * menghilangkan hasil final dan tidak boleh memicu kirim ulang.
 */
data class UnlockState(val phase: Int, val deadline: Long, val sentAt: Long,
                       val tries: Int, val sawBusy: Boolean)
object UnlockStateStore {
    private fun file(c: Context, id: String) =
        File(c.filesDir, "unlock_state_" + id.filter { it.isLetterOrDigit() || it == '-' || it == '_' })
    fun save(c: Context, id: String, s: UnlockState) {
        runCatching { file(c, id).writeText(
            listOf(s.phase, s.deadline, s.sentAt, s.tries, if (s.sawBusy) 1 else 0)
                .joinToString("\n")) }
    }
    fun load(c: Context, id: String): UnlockState? = runCatching {
        val v = file(c, id).readLines()
        UnlockState(v[0].toInt(), v[1].toLong(), v[2].toLong(), v[3].toInt(), v[4] == "1")
            .takeIf { it.phase in 1..4 && it.deadline > 0 }
    }.getOrNull()
    fun clear(c: Context, id: String) { runCatching { file(c, id).delete() } }
    /** Akun dengan state kedaluwarsa (buat finalisasi dari Main sesudah proses mati). */
    fun expired(c: Context): List<String> =
        (c.filesDir.listFiles { f -> f.name.startsWith("unlock_state_") } ?: emptyArray())
            .mapNotNull { f ->
                val id = f.name.removePrefix("unlock_state_")
                load(c, id)?.takeIf { System.currentTimeMillis() > it.deadline }?.let { id }
            }
}

/** Antrian macet: tua dan belum ada hasil final (pop saat final). Murni buat test. */
fun staleQueueIds(ids: List<String>, ageMs: Long): List<String> =
    if (ageMs > 15 * 60_000L) ids.distinct() else emptyList()

/** Label hasil per akun buat kartu. Kode saja, isi chat tidak pernah disimpan/di-log. */
fun unlockLabel(code: String): String = when (code) {
    "bisa" -> "Video bisa"
    "locked-403" -> "Masih locked (403)"
    "perlu-login" -> "Cek video: perlu login"
    "captcha" -> "Cek video: captcha"
    "exit-bukan-resmi" -> "Cek video: exit bukan negara resmi"
    "tanpa-proxy" -> "Cek video: tanpa proxy, berhenti"
    "proxy-gagal" -> "Cek video: proxy gagal"
    "composer-tidak-ada" -> "Cek video: kolom chat tidak ketemu"
    "kirim-gagal" -> "Cek video: kirim gagal"
    "belum-jelas" -> "Belum diketahui"
    "jalan" -> "Cek video jalan…"
    "dibatalkan" -> "Cek video dibatalkan"
    else -> "Cek video: $code"
}

const val UNLOCK_PHRASE = "Good news—I've unlocked your video restriction feature."
const val UNLOCK_TEST = "Buat video pendek 3 detik: kucing oren melambaikan kaki ke kamera."

/**
 * Isi composer + kirim sekali. Balik kode: terkirim / composer-tidak-ada / tombol-tidak-ada / js-error.
 * Teks pesan masuk lewat JSON string dari Kotlin, tidak di-log.
 */
fun unlockSendJs(textJson: String): String = """
(()=>{try{
const seen=s=>[...document.querySelectorAll(s)].filter(e=>e.getClientRects().length&&!e.disabled);
const box=seen('textarea,[contenteditable=true],[role=textbox]').pop();
if(!box)return 'composer-tidak-ada';
box.focus();
if(box.tagName==='TEXTAREA'||box.tagName==='INPUT'){
  const proto=box.tagName==='TEXTAREA'?HTMLTextAreaElement.prototype:HTMLInputElement.prototype;
  Object.getOwnPropertyDescriptor(proto,'value').set.call(box,$textJson);
}else{
  document.execCommand('selectAll',false,null);
  document.execCommand('insertText',false,$textJson);
}
box.dispatchEvent(new InputEvent('input',{bubbles:true,inputType:'insertText'}));
box.dispatchEvent(new Event('change',{bubbles:true}));
return 'terisi';
}catch(e){return 'js-error'}})()
"""

/** Klik tombol kirim sesudah composer terisi. Dipisah biar React sempat render tombol aktif. */
val UNLOCK_CLICK_JS = """
(()=>{try{
const btns=[...document.querySelectorAll('button,[role=button]')].filter(e=>e.getClientRects().length&&!e.disabled);
const name=e=>((e.getAttribute('aria-label')||'')+' '+(e.innerText||'')).trim().toLowerCase();
const b=btns.find(e=>/^(send|kirim|submit)$/.test(name(e)))||btns.find(e=>/\b(send|kirim)\b/.test(name(e)));
if(!b)return 'tombol-tidak-ada';
b.click();return 'terkirim';
}catch(e){return 'js-error'}})()
"""

/**
 * Deteksi hasil tanpa mengambil isi chat: balik kode saja.
 * bisa = ada elemen video baru; locked-403 = teks penolakan region/403;
 * sibuk = masih generate (tombol stop); siap = composer bebas; login/captcha dari status.
 */
val UNLOCK_RESULT_JS = """
(()=>{try{
const t=(document.body?document.body.innerText:'').toLowerCase();
const base=window.__mcBase||{v:0,l:false};
const locked=/video_not_available|video generation isn't available|video generation is not available|isn't available in your country|not available in your country|tidak tersedia di negara/.test(t);
if(locked&&!base.l)return 'locked-403';
const vids=[...document.querySelectorAll('video')].filter(e=>e.getClientRects().length);
if(vids.length>base.v)return 'bisa';
const btns=[...document.querySelectorAll('button,[role=button]')].filter(e=>e.getClientRects().length);
const name=e=>((e.getAttribute('aria-label')||'')+' '+(e.innerText||'')).trim().toLowerCase();
if(btns.some(e=>/^(stop|berhenti|stop generating)$/.test(name(e))))return 'sibuk';
const box=[...document.querySelectorAll('textarea,[contenteditable=true],[role=textbox]')]
  .filter(e=>e.getClientRects().length&&!e.disabled).pop();
return box?'siap':'composer-tidak-ada';
}catch(e){return 'js-error'}})()
"""

/** Baseline sebelum tes: video/teks locked lama di chat tidak dihitung hasil baru. */
val UNLOCK_BASELINE_JS = """
(()=>{try{window.__mcBase={v:document.querySelectorAll('video').length,
l:/video_not_available|isn't available in your country|not available in your country/i.test(document.body?document.body.innerText:'')};
return 'ok'}catch(e){return 'js-error'}})()
"""

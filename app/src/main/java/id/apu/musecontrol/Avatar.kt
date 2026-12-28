package id.apu.musecontrol

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.drawable.AnimatedImageDrawable
import android.util.Base64
import java.io.File
import java.io.FileOutputStream

/**
 * Avatar lokal per akun PER STATE resmi Muse (idle/connecting/waking/
 * working/waiting_for_subagents/making_something/milestone_level_up):
 * file avatar_<id>_<state>.<ext>, state terakhir
 * terdeteksi di avatar_<id>.state, kartu tampil state itu. File lama
 * avatar_<id>.<ext> = fallback idle. Adaptif format asli: byte dipertahankan.
 * GIF/WebP-ANIM/APNG -> AnimatedImageDrawable bergerak di kartu.
 * MP4/MOV/WebM -> video loop bisu di kartu. Statis (PNG/JPEG/WebP/dll)
 * -> byte asli disimpan + thumbnail PNG 128px fallback.
 * Format dideteksi magic bytes, bukan asumsi ekstensi/URL.
 */
object Avatars {
    private val exts = listOf("gif", "webp", "apng", "mp4", "mov", "webm", "png", "jpg", "bin")
    private fun base(context: Context, accountId: String, state: String?) =
        if (state == null) "avatar_$accountId" else "avatar_${accountId}_$state"
    fun file(context: Context, accountId: String, state: String? = null) =
        File(context.filesDir, base(context, accountId, state) + ".png")
    private fun originalFiles(context: Context, accountId: String, state: String?) =
        exts.map { File(context.filesDir, base(context, accountId, state) + ".$it") }
    private fun checkFile(context: Context, accountId: String) =
        File(context.filesDir, "avatar_$accountId.animcheck")
    private fun stateFile(context: Context, accountId: String) =
        File(context.filesDir, "avatar_$accountId.state")
    private fun prevStateFile(context: Context, accountId: String) =
        File(context.filesDir, "avatar_$accountId.prevstate")

    /** State terakhir terdeteksi. waking/connecting/milestone sesaat: sesudah
     *  10 dtk tanpa deteksi baru balik ke state stabil sebelumnya. */
    fun lastState(context: Context, accountId: String): String {
        val f = stateFile(context, accountId)
        val state = runCatching { f.readText().trim() }.getOrDefault("")
        if (state !in AVATAR_STATES) return "idle"
        if (avatarStateTransient(state) &&
            System.currentTimeMillis() - f.lastModified() > 10_000) {
            val prev = runCatching { prevStateFile(context, accountId).readText().trim() }
                .getOrDefault("")
            return if (prev in AVATAR_STATES &&
                !avatarStateTransient(prev)) prev else "idle"
        }
        return state
    }
    fun setLastState(context: Context, accountId: String, state: String) {
        if (state !in AVATAR_STATES) return
        val current = lastState(context, accountId)
        if (avatarStateTransient(state) && !avatarStateTransient(current))
            runCatching { prevStateFile(context, accountId).writeText(current) }
        runCatching { stateFile(context, accountId).writeText(state) }
    }
    // Urutan tampil: state terakhir, lalu idle, lalu file lama tanpa state.
    private fun displayStates(context: Context, accountId: String): List<String?> =
        listOf(lastState(context, accountId), "idle", null).distinct()

    fun load(context: Context, accountId: String): Bitmap? {
        for (state in displayStates(context, accountId)) {
            val f = file(context, accountId, state)
            if (f.isFile && f.length() > 0)
                runCatching { BitmapFactory.decodeFile(f.absolutePath) }
                    .getOrNull()?.let { return it }
        }
        return null
    }

    fun recentlyChecked(context: Context, accountId: String): Boolean {
        val f = checkFile(context, accountId)
        if (!f.isFile || System.currentTimeMillis() - f.lastModified() >= 86_400_000)
            return false
        return true
    }

    /** Cache valid state apa pun (termasuk file lama). */
    fun hasValid(context: Context, accountId: String): Boolean =
        load(context, accountId) != null || hasMoving(context, accountId)
    fun hasStateCache(context: Context, accountId: String, state: String): Boolean {
        val thumb = file(context, accountId, state)
        return (thumb.isFile && thumb.length() > 0) ||
            originalFiles(context, accountId, state)
                .any { it.isFile && it.length() > 0 } ||
            (state == "idle" && hasValid(context, accountId))
    }
    private fun srcHashFile(context: Context, accountId: String, state: String) =
        File(context.filesDir, "avatar_${accountId}_$state.srchash")
    fun srcHash(context: Context, accountId: String, state: String): String =
        runCatching { srcHashFile(context, accountId, state).readText().trim() }
            .getOrDefault("")
    private val pendingHash = mutableMapOf<String, String>()
    private val pendingStates = mutableMapOf<String, String>()
    fun pendingSrcHash(accountId: String, hash: String) {
        pendingHash[accountId] = hash.filter { it.isLetterOrDigit() }.take(32)
    }
    fun pendingState(accountId: String, state: String) {
        if (state in AVATAR_STATES)
            pendingStates[accountId] = state
    }
    fun pendingStateOf(accountId: String): String =
        pendingStates[accountId] ?: "idle"

    fun loadAnimated(context: Context, accountId: String): AnimatedImageDrawable? {
        for (state in displayStates(context, accountId)) {
            val f = listOf("gif", "webp", "apng")
                .map { File(context.filesDir, base(context, accountId, state) + ".$it") }
                .firstOrNull { it.isFile && it.length() > 0 } ?: continue
            runCatching {
                val d = ImageDecoder.decodeDrawable(ImageDecoder.createSource(f))
                (d as? AnimatedImageDrawable)?.apply {
                    repeatCount = AnimatedImageDrawable.REPEAT_INFINITE
                }
            }.getOrNull()?.let { return it }
        }
        return null
    }

    fun videoFile(context: Context, accountId: String): File? {
        for (state in displayStates(context, accountId)) {
            listOf("mp4", "mov", "webm")
                .map { File(context.filesDir, base(context, accountId, state) + ".$it") }
                .firstOrNull { it.isFile && it.length() > 0 }?.let { return it }
        }
        return null
    }
    /** File avatar state terakhir buat ekspor (bergerak diutamakan). */
    fun currentFile(context: Context, accountId: String): File? {
        val state = lastState(context, accountId)
        return listOf("mp4", "mov", "webm", "gif", "webp", "apng", "jpg", "bin", "png")
            .map { File(context.filesDir, base(context, accountId, state) + ".$it") }
            .firstOrNull { it.isFile && it.length() > 0 }
            ?: listOf("mp4", "mov", "webm", "gif", "webp", "apng", "jpg", "bin", "png")
                .map { File(context.filesDir, "avatar_$accountId.$it") }
                .firstOrNull { it.isFile && it.length() > 0 }
    }

    /** "gif-animasi"/"webp-animasi"/"apng"/"mp4-video"/"webm-video"/"png-statis"/... */
    fun formatOf(bytes: ByteArray): String {
        fun ascii(from: Int, len: Int) =
            if (bytes.size >= from + len) String(bytes, from, len, Charsets.US_ASCII) else ""
        fun contains(tag: String, limit: Int = 8192): Boolean {
            val needle = tag.toByteArray(Charsets.US_ASCII)
            val end = minOf(bytes.size - needle.size, limit)
            if (end < 0) return false
            for (i in 0..end) if (needle.indices.all { bytes[i + it] == needle[it] }) return true
            return false
        }
        return when {
            ascii(0, 6) == "GIF87a" || ascii(0, 6) == "GIF89a" -> "gif-animasi"
            ascii(0, 4) == "RIFF" && ascii(8, 4) == "WEBP" ->
                if (contains("ANIM")) "webp-animasi" else "webp-statis"
            bytes.size > 8 && bytes[0] == 0x89.toByte() && ascii(1, 3) == "PNG" ->
                if (contains("acTL")) "apng" else "png-statis"
            ascii(4, 4) == "ftyp" -> when (ascii(8, 4).trim()) {
                "qt" -> "mov-video"; else -> "mp4-video"
            }
            bytes.size > 4 && bytes[0] == 0x1A.toByte() && bytes[1] == 0x45.toByte() &&
                bytes[2] == 0xDF.toByte() && bytes[3] == 0xA3.toByte() -> "webm-video"
            bytes.size > 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte() -> "jpeg-statis"
            else -> "lainnya"
        }
    }

    fun saveDataUrl(context: Context, accountId: String, dataUrl: String,
                    state: String = "idle"): Boolean {
        if (!dataUrl.startsWith("data:") || dataUrl.length > 5_600_000) return false
        val raw = dataUrl.substringAfter("base64,", "")
        if (raw.isEmpty()) return false
        val bytes = runCatching { Base64.decode(raw, Base64.DEFAULT) }.getOrNull() ?: return false
        return saveBytes(context, accountId, bytes, state)
    }

    /** Format bergerak: video atau animasi valid. Murni buat test. */
    fun isMoving(format: String, validAnimated: Boolean): Boolean =
        format.endsWith("-video") || validAnimated
    fun keepExistingMoving(existingMoving: Boolean, newMoving: Boolean): Boolean =
        existingMoving && !newMoving
    fun hasMoving(context: Context, accountId: String, state: String? = null): Boolean =
        // File bergerak apa pun yang ada di disk dilindungi, walau decode
        // sesaat gagal: kandidat statis tidak boleh menimpa mp4/webp-animasi.
        listOf("mp4", "mov", "webm", "gif", "apng").any {
            File(context.filesDir, base(context, accountId, state) + ".$it")
                .let { f -> f.isFile && f.length() > 0 }
        } || (state == null && loadAnimated(context, accountId) != null)

    fun saveBytes(context: Context, accountId: String, bytes: ByteArray,
                  state: String = "idle"): Boolean {
        if (state !in AVATAR_STATES) return false
        if (bytes.isEmpty() || bytes.size > 4_000_000) return false
        val format = formatOf(bytes)
        val video = format.endsWith("-video")
        val animated = format.endsWith("animasi") || format == "apng"
        val validAnimated = animated && runCatching {
            ImageDecoder.decodeDrawable(
                ImageDecoder.createSource(java.nio.ByteBuffer.wrap(bytes))
            ) is AnimatedImageDrawable
        }.getOrDefault(false)
        // Thumbnail statis: frame pertama gambar, atau frame video.
        val thumb: Bitmap? = if (video) runCatching {
            val r = android.media.MediaMetadataRetriever()
            r.setDataSource(object : android.media.MediaDataSource() {
                override fun readAt(pos: Long, buf: ByteArray, off: Int, size: Int): Int {
                    if (pos >= bytes.size) return -1
                    val n = minOf(size, bytes.size - pos.toInt())
                    System.arraycopy(bytes, pos.toInt(), buf, off, n); return n
                }
                override fun getSize() = bytes.size.toLong()
                override fun close() {}
            })
            val b = r.getFrameAtTime(0); r.release(); b
        }.getOrNull() else BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        if (thumb == null) return false
        // Jangan downgrade: avatar video/animasi yang sudah ada dipertahankan,
        // kandidat statis (poster/frame) tidak menimpanya. Kandidat bergerak
        // baru tetap boleh mengganti.
        if (keepExistingMoving(hasMoving(context, accountId, state), isMoving(format, validAnimated))) {
            runCatching { checkFile(context, accountId)
                .setLastModified(System.currentTimeMillis()) }
            AppLog.add(context, "DEBUG", "avatar", accountId,
                "avatar statis ditolak, format bergerak dipertahankan")
            setLastState(context, accountId, state)
            return true
        }
        val side = minOf(thumb.width, thumb.height)
        if (side < 16) return false
        val cropped = Bitmap.createBitmap(thumb, (thumb.width - side) / 2, (thumb.height - side) / 2, side, side)
        val scaled = Bitmap.createScaledBitmap(cropped, 128, 128, true)
        val tmp = File(context.filesDir, base(context, accountId, state) + ".tmp")
        var ok = runCatching {
            FileOutputStream(tmp).use { scaled.compress(Bitmap.CompressFormat.PNG, 100, it) }
            val target = file(context, accountId, state)
            if (target.exists()) target.delete()
            tmp.renameTo(target)
        }.getOrDefault(false)
        if (!ok) { tmp.delete(); return false }
        // Byte asli sesuai format (png statis cukup thumbnail-nya sendiri).
        originalFiles(context, accountId, state)
            .filter { it.name != file(context, accountId, state).name }
            .forEach { it.delete() }
        val ext = when {
            validAnimated -> when (format) {
                "gif-animasi" -> "gif"; "webp-animasi" -> "webp"; else -> "apng" }
            video -> format.removeSuffix("-video")
            format == "jpeg-statis" -> "jpg"
            format == "webp-statis" -> "webp"
            format == "lainnya" -> "bin"
            else -> null
        }
        if (ext != null) {
            val origTmp = File(context.filesDir, base(context, accountId, state) + ".origtmp")
            ok = runCatching {
                origTmp.writeBytes(bytes)
                origTmp.renameTo(File(context.filesDir, base(context, accountId, state) + ".$ext"))
            }.getOrDefault(false)
            if (!ok) origTmp.delete()
        }
        runCatching { checkFile(context, accountId).writeText(format) }
        pendingHash.remove(accountId)?.let { h ->
            runCatching { srcHashFile(context, accountId, state).writeText(h) } }
        pendingStates.remove(accountId)
        setLastState(context, accountId, state)
        AppLog.add(context, "DEBUG", "avatar", accountId,
            "avatar format $format state $state tersimpan")
        return ok
    }

    fun delete(context: Context, accountId: String) {
        (AVATAR_STATES + listOf<String?>(null)).forEach { state ->
            originalFiles(context, accountId, state).forEach { it.delete() }
            if (state != null) srcHashFile(context, accountId, state).delete()
        }
        checkFile(context, accountId).delete()
        stateFile(context, accountId).delete()
        prevStateFile(context, accountId).delete()
        pendingHash.remove(accountId); pendingStates.remove(accountId)
    }
}

/**
 * Cari avatar: img/video/background-image/elemen profil. Byte asli via fetch
 * blob (animasi/video tidak ke-flatten canvas); fetch gagal (CORS) -> native
 * unduh URL lewat proxy akun. Kode balik sinkron tanpa URL masuk log.
 */
val AVATAR_JS = """
(()=>{
try{
if(typeof McAvatar==='undefined'||!McAvatar)return 'bridge-tidak-ada';
const fail=c=>{try{McAvatar.fail(c)}catch(e){}};
try{McAvatar.ping('mulai')}catch(e){return 'bridge-ping-'+(e&&e.name||'error')}
if(!/(^|\.)muse\.ai$/i.test(location.hostname)){const c='host-salah-'+location.hostname;fail(c);return c;}
const bad=/(logo|icon|sprite|emoji|favicon|banner|cover|background|placeholder)/i;
const good=/(avatar|profile|user|account|photo|picture|muse)/i;
const items=[];const counts={img:0,vid:0,bg:0,canvas:0,svg:0};
// Kumpulkan root termasuk shadow DOM (avatar bisa di dalam web component).
const roots=[document];
const walk=r=>{try{r.querySelectorAll('*').forEach(el=>{
  if(el.shadowRoot){roots.push(el.shadowRoot);walk(el.shadowRoot);}});}catch(e){}};
walk(document);
const q=sel=>roots.flatMap(r=>{try{return [...r.querySelectorAll(sel)]}catch(e){return []}});
const add=(src,el,bonus,kind)=>{if(!src)return;src=(''+src).trim();
 if(!src||src.startsWith('data:image/svg'))return;
 const r=el.getBoundingClientRect?el.getBoundingClientRect():{width:0,height:0,top:0,left:0,right:0};
 const w=r.width||el.naturalWidth||0,h=r.height||el.naturalHeight||0;
 if(w<12||h<12||w>240||h>240)return;
 const text=((el.alt||'')+' '+(el.title||'')+' '+(el.getAttribute&&el.getAttribute('aria-label')||'')+' '+(typeof el.className==='string'?el.className:'')+' '+src);
 // State resmi Muse (7): idle/connecting/waking/working/
 // waiting_for_subagents/making_something/milestone_level_up.
 const state=/(waking|wake[-_ ]?up)/i.test(text)?'waking'
  :/milestone/i.test(text)?'milestone_level_up'
  :/waiting[-_ ]?(for[-_ ]?)?subagents/i.test(text)?'waiting_for_subagents'
  :/making[-_ ]?something/i.test(text)?'making_something'
  :/working/i.test(text)?'working'
  :/connecting/i.test(text)?'connecting'
  :/(idle|resting|standby)/i.test(text)?'idle':null;
 let s=bonus||0;
 if(good.test(text))s+=50;
 if(/avatar|profile/i.test(text))s+=40;
 if(bad.test(text))s-=70;
 if(state)s+=30;
 if(state==='idle')s+=10;
 if(Math.abs(w-h)<12)s+=30;
 if(w>=20&&w<=110)s+=20;
 if(r.top>=0&&r.top<360)s+=15;
 if(r.left<380||r.right>innerWidth-380)s+=10;
 try{const st=getComputedStyle(el);
  if(parseFloat(st.borderRadius)>=Math.min(w,h)/3)s+=15;}catch(e){}
 counts[kind]=(counts[kind]||0)+1;
 items.push({src,s,state});};
q('img').forEach(img=>{
 add(img.currentSrc||img.src||img.getAttribute('data-src'),img,0,'img');
 const ss=img.getAttribute('srcset')||'';
 ss.split(',').forEach(p=>add(p.trim().split(/\s+/)[0],img,5,'img'));
 const par=img.closest&&img.closest('button,a,[role=button]');
 if(par)add(img.currentSrc||img.src,par,25,'img');
});
q('picture source').forEach(srcEl=>{
 const ss=srcEl.getAttribute('srcset')||'';
 ss.split(',').forEach(p=>add(p.trim().split(/\s+/)[0],srcEl.parentElement||srcEl,10,'img'));
});
q('video').forEach(v=>{
 add(v.currentSrc||v.src,v,20,'vid');
 v.querySelectorAll('source').forEach(x=>add(x.src,v,20,'vid'));
 if(v.poster)add(v.poster,v,15,'vid');
 const par=v.closest&&v.closest('button,a,[role=button]');
 if(par)add(v.currentSrc||v.src,par,25,'vid');
});
q('svg image').forEach(im=>{
 add(im.getAttribute('href')||im.getAttribute('xlink:href'),im.closest('svg')||im,10,'svg');
});
q('button,a,[role=button],[role=img],div,span').forEach(el=>{
 try{for(const pseudo of [null,'::before','::after']){
  const bg=getComputedStyle(el,pseudo).backgroundImage||'';
  const m=bg.match(/url\(["']?([^"')]+)["']?\)/);
  if(m)add(m[1],el,pseudo?5:10,'bg');
 }}catch(e){}
});
// Canvas avatar: hanya yang dekat label profil/avatar atau bentuk bulat.
let canvasData='';
q('canvas').forEach(cv=>{
 try{const r=cv.getBoundingClientRect();
  if(r.width<16||r.height<16||r.width>200||Math.abs(r.width-r.height)>14)return;
  const near=((cv.getAttribute('aria-label')||'')+' '+(cv.className||'')+' '+
    ((cv.closest('[aria-label]')||{}).getAttribute?cv.closest('[aria-label]').getAttribute('aria-label'):''));
  const round=parseFloat(getComputedStyle(cv).borderRadius)>=Math.min(r.width,r.height)/3;
  if(!good.test(near)&&!round)return;
  counts.canvas++;
  if(!canvasData)canvasData=cv.toDataURL('image/png');
 }catch(e){}
});
// Semua 7 state resmi ikut sinkron, termasuk waking (sesaat, balik
// state stabil sesudah 10 dtk). Mode 1 = probe state berkala: hanya
// kandidat berstate resmi yang dihitung; state sama + hash sama =
// tidak capture.
const mode=window.__mcAvatarMode||0;
const usable=items.filter(x=>mode!==1||x.state);
const sorted=usable.sort((a,b)=>b.s-a.s);
const pick=sorted.find(x=>x.s>15)||sorted.find(x=>x.s>0);
if(!pick&&mode===1)return 'state-tidak-dikenal';
if(pick){let h=5381;for(let i=0;i<pick.src.length;i++)h=((h*33)^pick.src.charCodeAt(i))>>>0;
 try{if(McAvatar.shouldSaveState(pick.state||'idle',''+h)===false)
   return 'state-sama-'+(pick.state||'idle');}catch(e){}}
if(!pick){
 if(canvasData){try{McAvatar.saveData(canvasData)}catch(e){fail('canvas-bridge')}
   return 'kandidat-canvas';}
 const code='kandidat-0-img'+counts.img+'-vid'+counts.vid+'-bg'+counts.bg+'-canvas'+counts.canvas;
 fail(code);return code;
}
const sendUrl=()=>{try{McAvatar.saveUrl(pick.src)}catch(e){fail('bridge-saveurl-'+(e&&e.name||'error'))}};
try{
  fetch(pick.src,{credentials:'include'}).then(r=>{if(!r.ok)throw new Error('http');return r.blob();})
  .then(b=>{
    if(b.size>4000000||!/^(image|video)\//.test(b.type||'')){sendUrl();return;}
    const rd=new FileReader();
    rd.onload=()=>{try{McAvatar.saveData(rd.result)}catch(e){sendUrl();}};
    rd.onerror=sendUrl;
    rd.readAsDataURL(b);
  }).catch(sendUrl);
}catch(e){sendUrl();}
return 'kandidat-'+items.length+'-skor-'+pick.s+'-state-'+(pick.state||'idle');
}catch(e){return 'js-error-'+(e&&e.name||'error');}
})()
""".trimIndent()

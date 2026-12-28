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
 * Avatar lokal per akun, adaptif format asli: byte dipertahankan apa adanya.
 * GIF/WebP-ANIM/APNG -> AnimatedImageDrawable bergerak di kartu.
 * MP4/MOV/WebM -> video loop bisu di kartu. Statis (PNG/JPEG/WebP/dll)
 * -> byte asli disimpan + thumbnail PNG 128px fallback.
 * Format dideteksi magic bytes, bukan asumsi ekstensi/URL.
 */
object Avatars {
    private val exts = listOf("gif", "webp", "apng", "mp4", "mov", "webm", "png", "jpg", "bin")
    fun file(context: Context, accountId: String) = File(context.filesDir, "avatar_$accountId.png")
    private fun originalFiles(context: Context, accountId: String) =
        exts.map { File(context.filesDir, "avatar_$accountId.$it") }
    private fun checkFile(context: Context, accountId: String) =
        File(context.filesDir, "avatar_$accountId.animcheck")

    fun load(context: Context, accountId: String): Bitmap? {
        val f = file(context, accountId)
        if (!f.isFile || f.length() == 0L) return null
        return runCatching { BitmapFactory.decodeFile(f.absolutePath) }.getOrNull()
    }

    fun recentlyChecked(context: Context, accountId: String): Boolean {
        val f = checkFile(context, accountId)
        return f.isFile && System.currentTimeMillis() - f.lastModified() < 86_400_000
    }

    fun loadAnimated(context: Context, accountId: String): AnimatedImageDrawable? {
        val f = listOf("gif", "webp", "apng")
            .map { File(context.filesDir, "avatar_$accountId.$it") }
            .firstOrNull { it.isFile && it.length() > 0 } ?: return null
        return runCatching {
            val d = ImageDecoder.decodeDrawable(ImageDecoder.createSource(f))
            (d as? AnimatedImageDrawable)?.apply {
                repeatCount = AnimatedImageDrawable.REPEAT_INFINITE
            }
        }.getOrNull()
    }

    fun videoFile(context: Context, accountId: String): File? =
        listOf("mp4", "mov", "webm")
            .map { File(context.filesDir, "avatar_$accountId.$it") }
            .firstOrNull { it.isFile && it.length() > 0 }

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

    fun saveDataUrl(context: Context, accountId: String, dataUrl: String): Boolean {
        if (!dataUrl.startsWith("data:") || dataUrl.length > 5_600_000) return false
        val raw = dataUrl.substringAfter("base64,", "")
        if (raw.isEmpty()) return false
        val bytes = runCatching { Base64.decode(raw, Base64.DEFAULT) }.getOrNull() ?: return false
        return saveBytes(context, accountId, bytes)
    }

    /** Format bergerak: video atau animasi valid. Murni buat test. */
    fun isMoving(format: String, validAnimated: Boolean): Boolean =
        format.endsWith("-video") || validAnimated
    fun keepExistingMoving(existingMoving: Boolean, newMoving: Boolean): Boolean =
        existingMoving && !newMoving
    fun hasMoving(context: Context, accountId: String): Boolean =
        // File bergerak apa pun yang ada di disk dilindungi, walau decode
        // sesaat gagal: kandidat statis tidak boleh menimpa mp4/webp-animasi.
        listOf("mp4", "mov", "webm", "gif", "apng").any {
            File(context.filesDir, "avatar_$accountId.$it").let { f -> f.isFile && f.length() > 0 }
        } || loadAnimated(context, accountId) != null

    fun saveBytes(context: Context, accountId: String, bytes: ByteArray): Boolean {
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
        if (keepExistingMoving(hasMoving(context, accountId), isMoving(format, validAnimated))) {
            runCatching { checkFile(context, accountId)
                .setLastModified(System.currentTimeMillis()) }
            AppLog.add(context, "DEBUG", "avatar", accountId,
                "avatar statis ditolak, format bergerak dipertahankan")
            return true
        }
        val side = minOf(thumb.width, thumb.height)
        if (side < 16) return false
        val cropped = Bitmap.createBitmap(thumb, (thumb.width - side) / 2, (thumb.height - side) / 2, side, side)
        val scaled = Bitmap.createScaledBitmap(cropped, 128, 128, true)
        val tmp = File(context.filesDir, "avatar_$accountId.tmp")
        var ok = runCatching {
            FileOutputStream(tmp).use { scaled.compress(Bitmap.CompressFormat.PNG, 100, it) }
            val target = file(context, accountId)
            if (target.exists()) target.delete()
            tmp.renameTo(target)
        }.getOrDefault(false)
        if (!ok) { tmp.delete(); return false }
        // Byte asli sesuai format (png statis cukup thumbnail-nya sendiri).
        originalFiles(context, accountId).filter { it.name != file(context, accountId).name }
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
            val origTmp = File(context.filesDir, "avatar_$accountId.origtmp")
            ok = runCatching {
                origTmp.writeBytes(bytes)
                origTmp.renameTo(File(context.filesDir, "avatar_$accountId.$ext"))
            }.getOrDefault(false)
            if (!ok) origTmp.delete()
        }
        runCatching { checkFile(context, accountId).writeText(format) }
        AppLog.add(context, "DEBUG", "avatar", accountId, "avatar format $format tersimpan")
        return ok
    }

    fun delete(context: Context, accountId: String) {
        originalFiles(context, accountId).forEach { it.delete() }
        checkFile(context, accountId).delete()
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
 const text=((el.alt||'')+' '+(el.getAttribute&&el.getAttribute('aria-label')||'')+' '+(typeof el.className==='string'?el.className:'')+' '+src);
 let s=bonus||0;
 if(good.test(text))s+=50;
 if(/avatar|profile/i.test(text))s+=40;
 if(bad.test(text))s-=70;
 if(Math.abs(w-h)<12)s+=30;
 if(w>=20&&w<=110)s+=20;
 if(r.top>=0&&r.top<360)s+=15;
 if(r.left<380||r.right>innerWidth-380)s+=10;
 try{const st=getComputedStyle(el);
  if(parseFloat(st.borderRadius)>=Math.min(w,h)/3)s+=15;}catch(e){}
 counts[kind]=(counts[kind]||0)+1;
 items.push({src,s});};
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
const sorted=items.sort((a,b)=>b.s-a.s);
const pick=sorted.find(x=>x.s>15)||sorted.find(x=>x.s>0);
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
return 'kandidat-'+items.length+'-skor-'+pick.s;
}catch(e){return 'js-error-'+(e&&e.name||'error');}
})()
""".trimIndent()

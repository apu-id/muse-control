package id.apu.musecontrol

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import java.io.File
import java.io.FileOutputStream

/** Avatar lokal per akun, diambil dari halaman akun yang sudah login. */
object Avatars {
    fun file(context: Context, accountId: String) = File(context.filesDir, "avatar_$accountId.png")

    fun load(context: Context, accountId: String): Bitmap? {
        val f = file(context, accountId)
        if (!f.isFile || f.length() == 0L) return null
        return runCatching { BitmapFactory.decodeFile(f.absolutePath) }.getOrNull()
    }

    fun saveDataUrl(context: Context, accountId: String, dataUrl: String): Boolean {
        if (!dataUrl.startsWith("data:image/") || dataUrl.length > 700_000) return false
        val raw = dataUrl.substringAfter("base64,", "")
        if (raw.isEmpty()) return false
        val bytes = runCatching { Base64.decode(raw, Base64.DEFAULT) }.getOrNull() ?: return false
        return saveBytes(context, accountId, bytes)
    }

    fun saveBytes(context: Context, accountId: String, bytes: ByteArray): Boolean {
        if (bytes.isEmpty() || bytes.size > 2_000_000) return false
        val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return false
        val side = minOf(decoded.width, decoded.height)
        if (side < 16) return false
        val cropped = Bitmap.createBitmap(decoded, (decoded.width - side) / 2, (decoded.height - side) / 2, side, side)
        val scaled = Bitmap.createScaledBitmap(cropped, 128, 128, true)
        val target = file(context, accountId)
        val tmp = File(context.filesDir, "avatar_$accountId.tmp")
        val ok = runCatching {
            FileOutputStream(tmp).use { scaled.compress(Bitmap.CompressFormat.PNG, 100, it) }
            if (target.exists()) target.delete()
            tmp.renameTo(target)
        }.getOrDefault(false)
        if (!ok) tmp.delete()
        return ok
    }

    fun delete(context: Context, accountId: String) { file(context, accountId).delete() }
}

/**
 * Cari gambar avatar di halaman Muse yang sedang login.
 * Skor dari alt/aria/src/ukuran/bentuk; kirim data URL hasil canvas,
 * kalau canvas taint/CORS, kirim URL-nya biar native unduh lewat proxy akun.
 */
val AVATAR_JS = """
(()=>{
if(!/(^|\.)muse\.ai$/i.test(location.hostname))return;
const bad=/(logo|icon|sprite|emoji|favicon|banner|cover|background)/i;
const good=/(avatar|profile|user|account|photo|picture|muse)/i;
const cands=[...document.querySelectorAll('img')].map(img=>{
  const r=img.getBoundingClientRect();
  const src=img.currentSrc||img.src||'';
  const text=((img.alt||'')+' '+(img.getAttribute('aria-label')||'')+' '+src);
  let s=0;
  if(good.test(text))s+=50;
  if(/avatar|profile/i.test(text))s+=40;
  if(bad.test(text))s-=60;
  if(r.width>=24&&r.width<=96&&Math.abs(r.width-r.height)<8)s+=30;
  if(r.top>=0&&r.top<220)s+=15;
  if(r.left<280||r.right>innerWidth-280)s+=10;
  const st=getComputedStyle(img);
  if(parseFloat(st.borderRadius)>=Math.min(r.width,r.height)/3)s+=15;
  if(!src||src.startsWith('data:image/svg'))s-=100;
  return {img,src,s};
}).filter(x=>x.s>20).sort((a,b)=>b.s-a.s);
const pick=cands[0]; if(!pick)return;
const sendUrl=()=>{try{McAvatar.saveUrl(pick.src)}catch(e){}};
try{
  const im=new Image(); im.crossOrigin='anonymous';
  im.onload=()=>{try{
    const side=Math.min(im.naturalWidth,im.naturalHeight);
    if(side<16){sendUrl();return;}
    const c=document.createElement('canvas'); c.width=128; c.height=128;
    c.getContext('2d').drawImage(im,(im.naturalWidth-side)/2,(im.naturalHeight-side)/2,side,side,0,0,128,128);
    McAvatar.saveData(c.toDataURL('image/png'));
  }catch(e){sendUrl();}};
  im.onerror=sendUrl;
  im.src=pick.src;
}catch(e){sendUrl();}
})()
""".trimIndent()

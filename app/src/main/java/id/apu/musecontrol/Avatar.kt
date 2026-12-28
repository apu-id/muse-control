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
 * Cari gambar avatar: img, srcset, background-image, elemen profil.
 * Nilai balik sinkron (kode aman, tanpa URL) dibaca callback evaluateJavascript,
 * jadi kegagalan bridge pun tetap kelihatan di log. URL tidak pernah masuk log.
 */
val AVATAR_JS = """
(()=>{
try{
if(typeof McAvatar==='undefined'||!McAvatar)return 'bridge-tidak-ada';
const fail=c=>{try{McAvatar.fail(c)}catch(e){}};
try{McAvatar.ping('mulai')}catch(e){return 'bridge-ping-'+(e&&e.name||'error')}
if(!/(^|\.)muse\.ai$/i.test(location.hostname)){fail('host');return 'host-salah';}
const bad=/(logo|icon|sprite|emoji|favicon|banner|cover|background|placeholder)/i;
const good=/(avatar|profile|user|account|photo|picture|muse)/i;
const items=[];
const add=(src,el,bonus)=>{if(!src)return;src=(''+src).trim();
 if(!src||src.startsWith('data:image/svg'))return;
 const r=el.getBoundingClientRect();
 if(r.width<16||r.height<16||r.width>200||r.height>200)return;
 const text=((el.alt||'')+' '+(el.getAttribute&&el.getAttribute('aria-label')||'')+' '+(typeof el.className==='string'?el.className:'')+' '+src);
 let s=bonus||0;
 if(good.test(text))s+=50;
 if(/avatar|profile/i.test(text))s+=40;
 if(bad.test(text))s-=70;
 if(Math.abs(r.width-r.height)<10)s+=30;
 if(r.width>=24&&r.width<=96)s+=20;
 if(r.top>=0&&r.top<320)s+=15;
 if(r.left<360||r.right>innerWidth-360)s+=10;
 try{const st=getComputedStyle(el);
  if(parseFloat(st.borderRadius)>=Math.min(r.width,r.height)/3)s+=15;}catch(e){}
 items.push({src,s});};
document.querySelectorAll('img').forEach(img=>{
 add(img.currentSrc||img.src,img,0);
 const ss=img.getAttribute('srcset')||'';
 ss.split(',').forEach(p=>add(p.trim().split(/\s+/)[0],img,5));
 const par=img.closest('button,a,[role=button]');
 if(par)add(img.currentSrc||img.src,par,25);
});
document.querySelectorAll('button,a,[role=button],[role=img],div,span').forEach(el=>{
 try{const bg=getComputedStyle(el).backgroundImage||'';
  const m=bg.match(/url\(["']?([^"')]+)["']?\)/);
  if(m)add(m[1],el,10);}catch(e){}
});
const sorted=items.sort((a,b)=>b.s-a.s);
const pick=sorted.find(x=>x.s>15)||sorted.find(x=>x.s>0);
if(!pick){fail('tidak-ada-kandidat-'+items.length);return 'kandidat-0-dari-'+items.length;}
const sendUrl=()=>{try{McAvatar.saveUrl(pick.src)}catch(e){fail('bridge-saveurl-'+(e&&e.name||'error'))}};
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
return 'kandidat-'+items.length+'-skor-'+pick.s;
}catch(e){return 'js-error-'+(e&&e.name||'error');}
})()
""".trimIndent()

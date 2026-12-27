package id.apu.musecontrol

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.webkit.CookieManager
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.webkit.ProxyConfig
import androidx.webkit.ProxyController
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import org.json.JSONObject
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.URL
import kotlin.concurrent.thread

private const val HOME = "https://muse.ai/"
private const val IP_CHECK = "https://ipinfo.io/json"

class Slot0 : SlotActivity()
class Slot1 : SlotActivity()
class Slot2 : SlotActivity()
class Slot3 : SlotActivity()
class Slot4 : SlotActivity()
class Slot5 : SlotActivity()

open class SlotActivity : Activity() {
    private var web: WebView? = null
    private lateinit var root: LinearLayout
    private lateinit var status: TextView

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val a = Account.from(JSONObject(intent.getStringExtra("account")!!))
        // Must run before any WebView or CookieManager use in this process.
        runCatching { WebView.setDataDirectorySuffix("acc_" + a.id) }.onFailure { finish(); return }
        root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; fitsSystemWindows = true }
        status = TextView(this).apply { text = a.label; setPadding(24, 8, 24, 8) }
        root.addView(Button(this).apply { text = "Daftar akun"; setOnClickListener { home() } })
        root.addView(status)
        setContentView(root)
        if (a.type == "none") { load(a); return }
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE) ||
            !WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            status.text = "Diblokir: WebView HP ini tidak mendukung proxy yang aman"
            return
        }
        status.text = "Mengecek proxy..."
        val f = Forwarder(a).apply { start() }
        val config = ProxyConfig.Builder().addProxyRule("http://127.0.0.1:${f.port}").build()
        ProxyController.getInstance().setProxyOverride(config, mainExecutor) { check(a, f.port) }
    }

    private fun check(a: Account, port: Int) {
        thread {
            val result = runCatching {
                val proxy = Proxy(Proxy.Type.HTTP, InetSocketAddress("127.0.0.1", port))
                val c = URL(IP_CHECK).openConnection(proxy)
                c.connectTimeout = 20000
                c.readTimeout = 20000
                val o = JSONObject(c.getInputStream().bufferedReader().readText())
                o.getString("country") + " / " + o.optString("city")
            }
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                val exit = result.getOrNull()
                if (exit == null) status.text = "Proxy mati: halaman tidak dimuat"
                else { status.text = "${a.label} | exit: $exit"; load(a) }
            }
        }
    }

    private fun load(a: Account) {
        val w = WebView(this)
        web = w
        w.settings.javaScriptEnabled = true
        w.settings.domStorageEnabled = true
        if (a.type != "none") {
            w.settings.safeBrowsingEnabled = false
            // WebRTC uses UDP, which would bypass the proxy.
            WebViewCompat.addDocumentStartJavaScript(w,
                "for(const k of ['RTCPeerConnection','webkitRTCPeerConnection'])" +
                "Object.defineProperty(window,k,{value:undefined,configurable:false});", setOf("*"))
        }
        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(w, true)
        w.webViewClient = WebViewClient()
        root.addView(w, LinearLayout.LayoutParams(-1, 0, 1f))
        w.loadUrl(HOME)
    }

    private fun home() = startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() { if (web?.canGoBack() == true) web?.goBack() else home() }
    override fun onResume() { super.onResume(); web?.onResume() }
    override fun onPause() { web?.onPause(); CookieManager.getInstance().flush(); super.onPause() }
}

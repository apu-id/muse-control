package id.apu.musecontrol

import android.util.Base64
import java.io.DataInputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.MessageDigest
import java.security.SecureRandom
import kotlin.concurrent.thread

const val FORWARDER_MAX_HANDLES = 64
const val FORWARDER_HEAD_TIMEOUT_MS = 10_000
const val FORWARDER_PIPE_IDLE_TIMEOUT_MS = 300_000

/** Utama + cadangan (kalau ada). Strict TIDAK membuang cadangan:
 *  cadangan tetap lewat proxy (fail-closed bila semua gagal,
 *  tidak pernah fallback internet langsung). Murni buat tes. */
fun forwarderProxies(a: Account): List<ProxySpec> = listOfNotNull(
    ProxySpec(a.type, a.host, a.port, a.user, a.pass, a.path),
    parseProxy(a.backup)?.takeIf { it.type != "none" })

/** Loopback CONNECT proxy that only ever dials the upstream proxy (fail-closed). */
class Forwarder(a: Account, private val onError: (String) -> Unit = {}, onSwitch: (Int) -> Unit = {}) {
    private val proxies = forwarderProxies(a)
    private val failover = Failover(proxies.size, onSwitch)
    val onBackup: Boolean get() = failover.active == 1
    @Volatile var blocked = false
        private set
    /** Background: dial/reconnect baru ditahan (hemat baterai/data),
     *  socket hidup tidak diputus; resume eksplisit membuka lagi. */
    @Volatile var backgroundPaused = false
    private val sockets = java.util.Collections.synchronizedSet(mutableSetOf<Socket>())
    private val activeHandles = java.util.concurrent.atomic.AtomicInteger(0)
    /** Kredensial acak per instance: app lain di HP yang menemukan
     *  port loopback ini tidak bisa memakai exit akun ini.
     *  Tidak disimpan persisten, tidak masuk log. */
    val authUser: String = "musecontrol"
    val authPass: String = ByteArray(24).also { SecureRandom().nextBytes(it) }
        .joinToString("") { "%02x".format(it) }
    val authRealm: String get() = proxyAuthRealm(port)
    fun proxyAuthorizationHeader(): String = "Proxy-Authorization: Basic " +
        java.util.Base64.getEncoder()
            .encodeToString("$authUser:$authPass".toByteArray()) + "\r\n"

    /** Probe sehat = tunnel benar-benar meneruskan DAN data balik terbaca:
     *  kirim HTTP GET polos ke ipinfo.io:80 lewat proxy, baca baris status
     *  respons. Dial saja tidak cukup (upstream mati di belakang WS yang
     *  hidup bisa terlihat sehat). Tanpa ubah protokol WsTunnel. Blocking. */
    fun healthy(): Boolean = probe(proxies[failover.active])

    /** Klien internal (cek exit/unduhan/avatar/tes jalur) TIDAK lewat
     *  listener loopback+407: HttpURLConnection Android tidak mengirim
     *  kredensial proxy dari Authenticator, jadi sejak auth .11 semua
     *  cek exit ditolak 407 lokal sebelum dial (server nol koneksi).
     *  Jalur ini dial upstream yang sama persis dengan WebView
     *  (failover+probe sama), TLS ke host tujuan di atas tunnel.
     *  Fail-closed: blocked/background = tolak, nol direct. */
    fun httpsOpen(url: String, headers: Map<String, String> = emptyMap(),
                  timeoutMs: Int = 30000): HttpsResponse {
        require(!blocked) { "forwarder diblokir" }
        require(backgroundDialAllowed(!backgroundPaused, false, false)) {
            "background: dial ditahan sampai resume" }
        val u = java.net.URL(url)
        require(u.protocol == "https") { "hanya https" }
        val host = u.host
        val port = if (u.port > 0) u.port else 443
        require(connectTargetAllowed(host, port)) {
            "target https privat/port bukan 443 ditolak" }
        val raw = failover.run({ n -> probe(proxies[n]) },
            { n -> dial(proxies[n], host, port) })
        sockets.add(raw)
        try {
            raw.soTimeout = timeoutMs
            require(!blocked && !backgroundPaused) { "background: dial ditahan sampai resume" }
            val tls = (javax.net.ssl.SSLSocketFactory.getDefault()
                as javax.net.ssl.SSLSocketFactory)
                .createSocket(raw, host, port, true) as javax.net.ssl.SSLSocket
            tls.soTimeout = timeoutMs
            tls.sslParameters = tls.sslParameters.apply {
                serverNames = listOf(javax.net.ssl.SNIHostName(host))
                endpointIdentificationAlgorithm = "HTTPS" }
            tls.startHandshake()
            require(!blocked && !backgroundPaused) { "background: dial ditahan sampai resume" }
            val path = (u.path.ifEmpty { "/" }) +
                (u.query?.let { "?$it" } ?: "")
            require(path.none { it <= ' ' || it == '\u007f' }) { "path tidak valid" }
            val authority = (if (':' in host) "[$host]" else host) +
                if (port == 443) "" else ":$port"
            val req = StringBuilder("GET $path HTTP/1.1\r\nHost: $authority\r\n" +
                "Connection: close\r\nAccept-Encoding: identity\r\n")
            headers.forEach { (k, v) ->
                require(k.matches(Regex("[A-Za-z0-9-]+")) &&
                    v.none { it == '\r' || it == '\n' })
                req.append("$k: $v\r\n") }
            req.append("\r\n")
            tls.getOutputStream().write(req.toString().toByteArray())
            tls.getOutputStream().flush()
            val input = java.io.BufferedInputStream(tls.getInputStream())
            var head = readHead(input)
            var status = head.substringBefore("\r\n").split(" ")
                .getOrNull(1)?.toIntOrNull()
                ?: throw java.io.IOException("respons https tidak valid")
            while (status in 100..199 && status != 101) {
                head = readHead(input)
                status = head.substringBefore("\r\n").split(" ")
                    .getOrNull(1)?.toIntOrNull()
                    ?: throw java.io.IOException("respons https tidak valid") }
            val map = head.lineSequence().drop(1).mapNotNull {
                val i = it.indexOf(':')
                if (i <= 0) null else it.substring(0, i).trim().lowercase() to
                    it.substring(i + 1).trim() }.toMap()
            val cl = map["content-length"]?.toLongOrNull()
            val body: InputStream = when {
                map["transfer-encoding"]?.contains("chunked", true) == true ->
                    ChunkedInputStream(input)
                cl != null -> BoundedInputStream(input, cl)
                else -> input }
            return HttpsResponse(status, map, body) {
                runCatching { tls.close() }; sockets.remove(raw) }
        } catch (e: Exception) {
            sockets.remove(raw); runCatching { raw.close() }; throw e
        }
    }

    private fun probe(p: ProxySpec): Boolean = runCatching {
        dial(p, "ipinfo.io", 80).use { s ->
            s.soTimeout = 8000
            s.getOutputStream().write(
                "GET /json HTTP/1.0\r\nHost: ipinfo.io\r\nConnection: close\r\n\r\n".toByteArray())
            s.getOutputStream().flush()
            val line = s.getInputStream().bufferedReader().readLine() ?: return@runCatching false
            probeResponseOk(line)
        }
    }.getOrDefault(false)

    /** Refuses every new request and cuts the existing ones. Cannot be undone. */
    fun block() {
        blocked = true
        synchronized(sockets) { sockets.toList() }.forEach { runCatching { it.close() } }
    }

    private val server = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
    val port: Int get() = server.localPort

    fun start() {
        thread(isDaemon = true) {
            while (!server.isClosed) {
                val client = runCatching { server.accept() }.getOrNull() ?: break
                thread(isDaemon = true) { handle(client) }
            }
        }
    }

    /** Tutup listener + semua socket (tes jalur sekali pakai). */
    fun close() {
        block()
        runCatching { server.close() }
    }

    private fun handle(client: Socket) {
        var up: Socket? = null
        // Cap konkuren: app lain/WebView nakal tidak bisa
        // menghabiskan thread+socket slot ini.
        if (activeHandles.incrementAndGet() > FORWARDER_MAX_HANDLES) {
            activeHandles.decrementAndGet()
            runCatching { client.getOutputStream().write(
                "HTTP/1.1 503 Too Many Connections\r\n\r\n".toByteArray()) }
            runCatching { client.close() }
            return
        }
        sockets.add(client)
        try {
            client.soTimeout = FORWARDER_HEAD_TIMEOUT_MS
            require(!blocked)
            require(backgroundDialAllowed(!backgroundPaused, false, false)) {
                "background: dial ditahan sampai resume" }
            val rawHead = readHead(client.getInputStream())
            // Tanpa/salah kredensial: 407, exit tidak disentuh.
            // Berlaku CONNECT maupun HTTP biasa.
            if (!proxyCredentialsMatch(
                    proxyAuthorizationValue(rawHead), authUser, authPass)) {
                client.getOutputStream().write(
                    ("HTTP/1.1 407 Proxy Authentication Required\r\n" +
                        "Proxy-Authenticate: Basic realm=\"$authRealm\"\r\n" +
                        "Proxy-Connection: close\r\n" +
                        "Content-Length: 0\r\n\r\n").toByteArray())
                runCatching { client.close() }
                return
            }
            val head = rawHead.substringBefore("\r\n").split(" ")
            // Plain HTTP is refused; only HTTPS tunnels are allowed.
            require(head[0] == "CONNECT")
            val host = head[1].substringBeforeLast(":").removePrefix("[").removeSuffix("]")
            val port = head[1].substringAfterLast(":").toInt()
            require(connectTargetAllowed(host, port)) {
                "CONNECT privat/port bukan 443 ditolak" }
            val s = failover.run(
                { n -> probe(proxies[n]) },
                { n -> dial(proxies[n], host, port) }).also { up = it; sockets.add(it) }
            require(!blocked)
            // Idle timeout pipa: koneksi gantung tidak hidup
            // selamanya; trafik/ping normal tidak kena.
            s.soTimeout = FORWARDER_PIPE_IDLE_TIMEOUT_MS
            client.soTimeout = FORWARDER_PIPE_IDLE_TIMEOUT_MS
            client.getOutputStream().write("HTTP/1.1 200 Connection established\r\n\r\n".toByteArray())
            thread(isDaemon = true) { pipe(s, client) }
            pipe(client, s)
        } catch (e: Exception) {
            // Log kelas exception saja: pesan bisa bawa host/token.
            onError(e.javaClass.simpleName)
            runCatching { client.getOutputStream().write("HTTP/1.1 502 Bad Gateway\r\n\r\n".toByteArray()) }
            runCatching { client.close() }
            runCatching { up?.close() }
        } finally {
            activeHandles.decrementAndGet()
            sockets.remove(client)
            up?.let { sockets.remove(it) }
        }
    }

    private fun dial(p: ProxySpec, host: String, port: Int): Socket {
        if (p.type == "ws" || p.type == "wss") return WsTunnel.connect(p, host, port)
        val s = Socket()
        try {
            s.connect(InetSocketAddress(p.host, p.port), 8000)
            s.soTimeout = 8000
            if (p.type == "socks5") socks(s, p, host, port)
            else http(s, p, if (':' in host) "[$host]:$port" else "$host:$port")
            return s
        } catch (e: Exception) {
            runCatching { s.close() }
            throw e
        }
    }

    private fun readHead(input: InputStream): String {
        val sb = StringBuilder()
        while (!sb.endsWith("\r\n\r\n")) {
            val b = input.read()
            require(b >= 0 && sb.length < 16384)
            sb.append(b.toChar())
        }
        return sb.toString()
    }

    private fun http(s: Socket, a: ProxySpec, target: String) {
        val auth = if (a.user.isEmpty()) "" else "Proxy-Authorization: Basic " +
            Base64.encodeToString("${a.user}:${a.pass}".toByteArray(), Base64.NO_WRAP) + "\r\n"
        s.getOutputStream().write("CONNECT $target HTTP/1.1\r\nHost: $target\r\n$auth\r\n".toByteArray())
        val st = readHead(s.getInputStream()).substringBefore("\r\n")
            .split(" ").getOrNull(1)
        require(st == "200") { "CONNECT upstream ditolak: HTTP $st" }
    }

    private fun socks(s: Socket, a: ProxySpec, host: String, port: Int) {
        val i = DataInputStream(s.getInputStream())
        val o: OutputStream = s.getOutputStream()
        val method = if (a.user.isEmpty()) 0 else 2
        o.write(byteArrayOf(5, 1, method.toByte()))
        require(i.readUnsignedByte() == 5 && i.readUnsignedByte() == method)
        if (method == 2) {
            val u = a.user.toByteArray()
            val p = a.pass.toByteArray()
            o.write(byteArrayOf(1, u.size.toByte()) + u + byteArrayOf(p.size.toByte()) + p)
            i.readUnsignedByte()
            require(i.readUnsignedByte() == 0)
        }
        // Send the host name so DNS resolves at the exit.
        val h = host.toByteArray()
        o.write(byteArrayOf(5, 1, 0, 3, h.size.toByte()) + h + byteArrayOf((port shr 8).toByte(), port.toByte()))
        require(i.readUnsignedByte() == 5 && i.readUnsignedByte() == 0)
        i.readUnsignedByte()
        val len = when (i.readUnsignedByte()) { 1 -> 4; 4 -> 16; else -> i.readUnsignedByte() }
        i.readFully(ByteArray(len + 2))
    }

    private fun pipe(from: Socket, to: Socket) {
        runCatching { from.getInputStream().copyTo(to.getOutputStream()) }
        runCatching { from.close() }
        runCatching { to.close() }
    }
}

class BoundedInputStream(private val input: InputStream,
                         private var remaining: Long) : InputStream() {
    override fun read(): Int {
        val b = ByteArray(1)
        return if (read(b, 0, 1) < 0) -1 else b[0].toInt() and 0xff }
    override fun read(buf: ByteArray, off: Int, len: Int): Int {
        if (remaining <= 0) return -1
        val n = input.read(buf, off, minOf(len.toLong(), remaining).toInt())
        if (n < 0) throw java.io.IOException("body terpotong")
        remaining -= n; return n }
}

class HttpsResponse(val status: Int, val headers: Map<String, String>,
                    val body: InputStream, private val onClose: () -> Unit) {
    fun header(name: String): String? = headers[name.lowercase()]
    fun close() = onClose()
}

/** Decoder transfer-encoding chunked minimal. */
class ChunkedInputStream(private val input: InputStream) : InputStream() {
    private var remaining = 0
    private var done = false
    private fun nextChunk(): Boolean {
        if (done) return false
        val line = StringBuilder()
        while (!line.endsWith("\r\n")) {
            val b = input.read()
            if (b < 0) throw java.io.IOException("chunk terpotong")
            line.append(b.toChar())
            require(line.length < 64) { "chunk tidak valid" }
        }
        remaining = line.toString().trim().substringBefore(';')
            .toIntOrNull(16)?.takeIf { it >= 0 }
            ?: throw java.io.IOException("chunk tidak valid")
        if (remaining == 0) { done = true; return false }
        return true
    }
    override fun read(): Int {
        val buf = ByteArray(1)
        return if (read(buf, 0, 1) < 0) -1 else buf[0].toInt() and 0xff
    }
    override fun read(buf: ByteArray, off: Int, len: Int): Int {
        if (len == 0) return 0
        if (remaining == 0 && !nextChunk()) return -1
        val n = input.read(buf, off, minOf(len, remaining))
        if (n < 0) throw java.io.IOException("chunk terpotong")
        remaining -= n
        if (remaining == 0) { // CRLF penutup chunk
            input.read(); input.read() }
        return n
    }
}

/** Baris status HTTP dari probe health. Murni buat unit test. */
fun probeResponseOk(statusLine: String): Boolean =
    Regex("^HTTP/1\\.[01] \\d{3}").containsMatchIn(statusLine.trim())

/** Realm mengikat tantangan auth ke port forwarder ini, karena
 *  onReceivedHttpAuthRequest hanya memberi host+realm (tanpa port). */
fun proxyAuthRealm(port: Int): String = "musecontrol-$port"

/** WebView hanya boleh menjawab tantangan dari forwarder lokal
 *  slot ini persis (host loopback + realm port yang sama);
 *  tantangan situs/proxy lain tidak dijawab kredensial ini. */
fun proxyAuthAnswerAllowed(host: String?, realm: String?, port: Int): Boolean =
    host == "127.0.0.1" && realm == proxyAuthRealm(port)

/** Nilai header Proxy-Authorization dari head request, atau null. */
fun proxyAuthorizationValue(head: String): String? =
    head.lineSequence().drop(1)
        .firstOrNull { it.startsWith("Proxy-Authorization:", ignoreCase = true) }
        ?.substringAfter(":")?.trim()?.ifEmpty { null }

/** Cek Basic base64 user:pass, perbandingan konstan-waktu. Murni. */
fun proxyCredentialsMatch(headerValue: String?, user: String, pass: String): Boolean {
    val v = headerValue?.trim() ?: return false
    if (!v.startsWith("Basic ", ignoreCase = true)) return false
    val decoded = runCatching {
        String(java.util.Base64.getDecoder().decode(v.substring(6).trim()))
    }.getOrNull() ?: return false
    return MessageDigest.isEqual(
        decoded.toByteArray(), "$user:$pass".toByteArray())
}

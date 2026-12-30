package id.apu.musecontrol

import android.util.Base64
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.security.MessageDigest
import java.security.SecureRandom
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

/**
 * Built-in WS proxy client (replaces the Termux bridge).
 * Protocol: GET <path>?k=<token> upgrade, first text frame = "host:port",
 * then binary frames carry raw TCP bytes both ways. Ping answered with pong.
 * Fail-closed: any error throws, caller never falls back to direct.
 */
object WsTunnel {
    private val rng = SecureRandom()
    fun connect(p: ProxySpec, host: String, port: Int): Socket {
        // ws polos ke publik = token+isi bocor tanpa TLS.
        require(p.type != "ws" || plainWsAllowed(p.host)) {
            "ws polos ke host publik ditolak, pakai wss" }
        require(connectTargetAllowed(host, port) || port == 80 && host == "ipinfo.io") {
            "target tunnel privat/port tidak diizinkan ditolak" }
        val raw = Socket()
        try {
            raw.connect(InetSocketAddress(p.host, p.port), 8000)
            raw.soTimeout = 8000
            val sock: Socket = if (p.type == "wss") {
                val ssl = (SSLSocketFactory.getDefault() as SSLSocketFactory)
                    .createSocket(raw, p.host, p.port, true) as SSLSocket
                ssl.sslParameters = ssl.sslParameters.apply {
                    serverNames = listOf(javax.net.ssl.SNIHostName(p.host))
                    endpointIdentificationAlgorithm = "HTTPS"
                }
                ssl.startHandshake(); ssl
            } else raw
            val wsPath = p.path.ifEmpty { "/" }
            require(wsPath.startsWith("/") && wsPath.none { it <= ' ' || it == '\u007f' }) { "ws path tidak valid" }
            val keyBytes = ByteArray(16).also { rng.nextBytes(it) }
            val key = Base64.encodeToString(keyBytes, Base64.NO_WRAP)
            val q = if (p.pass.isEmpty()) "" else "?k=" + percentEncode(p.pass)
            val hostHdr = if (p.port == 443 || p.port == 80) p.host else "${p.host}:${p.port}"
            sock.getOutputStream().write(
                ("GET $wsPath$q HTTP/1.1\r\nHost: $hostHdr\r\nUpgrade: websocket\r\n" +
                    "Connection: Upgrade\r\nSec-WebSocket-Key: $key\r\nSec-WebSocket-Version: 13\r\nUser-Agent: MuseControl\r\n\r\n").toByteArray())
            sock.getOutputStream().flush()
            val head = readHead(sock.getInputStream())
            val status = head.substringBefore("\r\n")
            val code = status.split(" ").getOrNull(1)
            require(code == "101") { "ws upgrade ditolak: " + (code ?: "?") }
            val accept = head.lineSequence().drop(1)
                .firstOrNull { it.startsWith("Sec-WebSocket-Accept:", ignoreCase = true) }
                ?.substringAfter(":")?.trim().orEmpty()
            val expectedAccept = Base64.encodeToString(
                MessageDigest.getInstance("SHA-1")
                    .digest((key + "258EAFA5-E914-47DA-95CA-C5AB0DC85B11").toByteArray(Charsets.US_ASCII)),
                Base64.NO_WRAP
            )
            require(MessageDigest.isEqual(accept.toByteArray(Charsets.US_ASCII), expectedAccept.toByteArray(Charsets.US_ASCII))) {
                "ws accept tidak cocok"
            }
            val ws = WsSocket(sock)
            ws.sendFrame(1, (if (':' in host) "[$host]:$port" else "$host:$port").toByteArray())
            sock.soTimeout = 0
            return ws
        } catch (e: Exception) {
            runCatching { raw.close() }
            throw e
        }
    }

    private fun readHead(input: InputStream): String {
        val sb = StringBuilder()
        while (!sb.endsWith("\r\n\r\n")) {
            val b = input.read()
            require(b >= 0 && sb.length < 16384) { "ws head" }
            sb.append(b.toChar())
        }
        return sb.toString()
    }
}

/** Socket facade whose streams are WS binary frames. */
class WsSocket(private val inner: Socket) : Socket() {
    private val rawIn = inner.getInputStream()
    private val rawOut = inner.getOutputStream()
    private val writeLock = Any()
    private val rng = SecureRandom()
    @Volatile private var closed = false

    fun sendFrame(op: Int, payload: ByteArray) {
        val mask = ByteArray(4).also { rng.nextBytes(it) }
        val head = ByteArrayOutputStream()
        head.write(0x80 or op)
        when {
            payload.size < 126 -> head.write(0x80 or payload.size)
            payload.size < 65536 -> { head.write(0x80 or 126); head.write(payload.size shr 8); head.write(payload.size) }
            else -> { head.write(0x80 or 127); for (i in 7 downTo 0) head.write((payload.size.toLong() shr (8 * i)).toInt()) }
        }
        head.write(mask)
        synchronized(writeLock) {
            rawOut.write(head.toByteArray())
            rawOut.write(ByteArray(payload.size) { (payload[it].toInt() xor mask[it % 4].toInt()).toByte() })
            rawOut.flush()
        }
    }

    private val input = object : InputStream() {
        private var buf = ByteArray(0); private var pos = 0
        override fun read(): Int {
            val one = ByteArray(1); val n = read(one, 0, 1)
            return if (n < 0) -1 else one[0].toInt() and 0xff
        }
        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (len == 0) return 0
            while (pos >= buf.size) {
                if (!nextFrame()) return -1
            }
            val n = minOf(len, buf.size - pos)
            System.arraycopy(buf, pos, b, off, n); pos += n; return n
        }
        private fun nextFrame(): Boolean {
            while (true) {
                val b0 = rawIn.read(); if (b0 < 0) return false
                val b1 = rawIn.read(); if (b1 < 0) return false
                val op = b0 and 0x0f; val masked = b1 and 0x80 != 0
                var size = (b1 and 0x7f).toLong()
                if (size == 126L) size = (readByte() shl 8 or readByte()).toLong()
                else if (size == 127L) { size = 0; repeat(8) { size = size shl 8 or readByte().toLong() } }
                require(size in 0..16_777_216) { "ws frame besar" }
                val mask = if (masked) readN(4) else null
                val payload = readN(size.toInt())
                if (mask != null) for (i in payload.indices) payload[i] = (payload[i].toInt() xor mask[i % 4].toInt()).toByte()
                when (op) {
                    1, 2, 0 -> if (payload.isNotEmpty()) { buf = payload; pos = 0; return true }
                    9 -> runCatching { sendFrame(10, payload) }
                    8 -> return false
                }
            }
        }
        private fun readByte(): Int { val v = rawIn.read(); require(v >= 0) { "ws eof" }; return v }
        private fun readN(n: Int): ByteArray {
            val out = ByteArray(n); var got = 0
            while (got < n) { val r = rawIn.read(out, got, n - got); require(r >= 0) { "ws eof" }; got += r }
            return out
        }
    }

    private val output = object : OutputStream() {
        override fun write(b: Int) = write(byteArrayOf(b.toByte()))
        override fun write(b: ByteArray, off: Int, len: Int) {
            var i = off; val end = off + len
            while (i < end) { val n = minOf(65536, end - i); sendFrame(2, b.copyOfRange(i, i + n)); i += n }
        }
        override fun flush() {}
        override fun close() = this@WsSocket.close()
    }

    // Socket() dasar tidak pernah connect; SSLSocketFactory.createSocket menolak
    // membungkus socket yang tidak connected, jadi ikuti socket di dalamnya.
    override fun isConnected(): Boolean = !closed && inner.isConnected
    override fun getInputStream(): InputStream = input
    override fun getOutputStream(): OutputStream = output
    override fun close() {
        if (closed) return; closed = true
        runCatching { sendFrame(8, ByteArray(0)) }
        runCatching { inner.close() }
    }
    override fun isClosed(): Boolean = closed || inner.isClosed
    override fun setSoTimeout(timeout: Int) { inner.soTimeout = timeout }
    override fun getSoTimeout(): Int = inner.soTimeout
}

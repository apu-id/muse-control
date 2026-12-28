package id.apu.musecontrol

import android.util.Base64
import java.io.DataInputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import kotlin.concurrent.thread

/** Loopback CONNECT proxy that only ever dials the upstream proxy (fail-closed). */
class Forwarder(private val a: Account, private val onError: (String) -> Unit = {}) {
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

    private fun handle(client: Socket) {
        var up: Socket? = null
        try {
            val head = readHead(client.getInputStream()).substringBefore("\r\n").split(" ")
            // Plain HTTP is refused; only HTTPS tunnels are allowed.
            require(head[0] == "CONNECT")
            val host = head[1].substringBeforeLast(":").removePrefix("[").removeSuffix("]")
            val port = head[1].substringAfterLast(":").toInt()
            val s = Socket().also { up = it }
            s.connect(InetSocketAddress(a.host, a.port), 15000)
            s.soTimeout = 15000
            if (a.type == "socks5") socks(s, host, port) else http(s, head[1])
            s.soTimeout = 0
            client.getOutputStream().write("HTTP/1.1 200 Connection established\r\n\r\n".toByteArray())
            thread(isDaemon = true) { pipe(s, client) }
            pipe(client, s)
        } catch (e: Exception) {
            onError(e.javaClass.simpleName)
            runCatching { client.getOutputStream().write("HTTP/1.1 502 Bad Gateway\r\n\r\n".toByteArray()) }
            runCatching { client.close() }
            runCatching { up?.close() }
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

    private fun http(s: Socket, target: String) {
        val auth = if (a.user.isEmpty()) "" else "Proxy-Authorization: Basic " +
            Base64.encodeToString("${a.user}:${a.pass}".toByteArray(), Base64.NO_WRAP) + "\r\n"
        s.getOutputStream().write("CONNECT $target HTTP/1.1\r\nHost: $target\r\n$auth\r\n".toByteArray())
        require(readHead(s.getInputStream()).substringBefore("\r\n").split(" ")[1] == "200")
    }

    private fun socks(s: Socket, host: String, port: Int) {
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

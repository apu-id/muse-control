package id.apu.musecontrol

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket

class WsSocketTest {
    @Test fun connectedMengikutiSocketDalam() {
        val lo = InetAddress.getByName("127.0.0.1")
        ServerSocket(0, 1, lo).use { server ->
            val ws = WsSocket(Socket(lo, server.localPort))
            assertTrue(ws.isConnected)
            ws.close()
            assertFalse(ws.isConnected)
        }
    }
}

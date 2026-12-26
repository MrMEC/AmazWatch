package dev.faceforge.core

import java.io.BufferedInputStream
import java.io.Closeable
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import kotlin.concurrent.thread

/**
 * Hands one watch face to the Zepp app on the same phone, so nothing has to be uploaded.
 *
 * Zepp turns `zpkd1://127.0.0.1:port/face.zpk` from a QR code into a normal web download. The server
 * listens on the loopback address only, which other devices cannot reach.
 */
class FaceServer(private val zpk: ByteArray, private val onEvent: (Event) -> Unit = {}) : Closeable {
    enum class Event {
        SENT,

        /** Something opened a secure (https) connection, which a phone-local server cannot answer. */
        WANTS_HTTPS,
    }

    private val socket = ServerSocket(0, 16, InetAddress.getByName(HOST))

    /** The text to put in the QR code. A new name each time, so Zepp cannot reuse an older download. */
    val installLink = "zpkd1://$HOST:${socket.localPort}/face-${System.currentTimeMillis()}.zpk"

    init {
        thread(name = "face-server", isDaemon = true) {
            while (!socket.isClosed) {
                val client = try { socket.accept() } catch (e: IOException) { break }
                thread(name = "face-server-client", isDaemon = true) {
                    try { client.use(::answer) } catch (e: IOException) { /* the other side hung up */ }
                }
            }
        }
    }

    private fun answer(client: Socket) {
        client.soTimeout = 10_000
        val input = BufferedInputStream(client.getInputStream())
        input.mark(1)
        if (input.read() == TLS_HANDSHAKE) { onEvent(Event.WANTS_HTTPS); return }
        input.reset()

        val head = StringBuilder()
        while (!head.endsWith("\r\n\r\n")) {
            val byte = input.read()
            if (byte < 0 || head.length > 16_384) return
            head.append(byte.toChar())
        }
        val (method, target) = head.lineSequence().first().split(' ').let { it[0] to it.getOrElse(1) { "" } }
        val known = target.substringBefore('?').endsWith(".zpk") // Zepp adds its own parameters
        val status = when {
            method != "GET" && method != "HEAD" -> "405 Method Not Allowed"
            !known -> "404 Not Found"
            else -> "200 OK"
        }
        val body = if (status.startsWith("200")) zpk else ByteArray(0)
        val out = client.getOutputStream()
        out.write(
            ("HTTP/1.1 $status\r\nContent-Type: application/zip\r\nContent-Length: ${body.size}\r\n" +
                "Cache-Control: no-store\r\nConnection: close\r\n\r\n").toByteArray(),
        )
        if (method == "GET") out.write(body)
        out.flush()
        if (method == "GET" && body.isNotEmpty()) onEvent(Event.SENT)
    }

    override fun close() = socket.close()

    private companion object {
        const val HOST = "127.0.0.1"
        const val TLS_HANDSHAKE = 0x16
    }
}

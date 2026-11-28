package com.nuvio.app.core.calium

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.MessageDigest
import java.util.Base64
import kotlin.concurrent.thread
import kotlinx.coroutines.CompletableDeferred

/**
 * Minimal one-shot WebSocket server for host tests. It performs the RFC 6455 handshake,
 * captures request headers, reads one masked client text frame and answers one text frame.
 */
class TestWebSocketServer : AutoCloseable {
    private val server = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))
    private val worker = thread(name = "calium-ws-test", isDaemon = true) { serve() }

    val port: Int get() = server.localPort
    val origin: String get() = "http://127.0.0.1:$port"

    val handshake = CompletableDeferred<Unit>()
    val helloWritten = CompletableDeferred<Unit>()

    @Volatile
    var cookie: String? = null
        private set

    @Volatile
    var authorization: String? = null
        private set

    @Volatile
    var requestOrigin: String? = null
        private set

    @Volatile
    var referer: String? = null
        private set

    @Volatile
    var path: String? = null
        private set

    @Volatile
    var failure: Throwable? = null
        private set

    private fun serve() {
        try {
            server.accept().use { socket -> handle(socket) }
        } catch (error: Throwable) {
            if (!server.isClosed) failure = error
        }
    }

    private fun handle(socket: Socket) {
        val input = BufferedInputStream(socket.getInputStream())
        val output = BufferedOutputStream(socket.getOutputStream())

        val requestLine = readLine(input)
        val parts = requestLine.split(' ')
        path = parts.getOrNull(1)
        val headers = linkedMapOf<String, String>()
        while (true) {
            val line = readLine(input)
            if (line.isEmpty()) break
            val index = line.indexOf(':')
            if (index > 0) headers[line.substring(0, index).trim().lowercase()] = line.substring(index + 1).trim()
        }
        cookie = headers["cookie"]
        authorization = headers["authorization"]
        requestOrigin = headers["origin"]
        referer = headers["referer"]

        val key = headers["sec-websocket-key"] ?: error("missing Sec-WebSocket-Key")
        val accept = Base64.getEncoder().encodeToString(
            MessageDigest.getInstance("SHA-1")
                .digest((key + "258EAFA5-E914-47DA-95CA-C5AB0DC85B11").toByteArray()),
        )
        output.write(
            (
                "HTTP/1.1 101 Switching Protocols\r\n" +
                    "Upgrade: websocket\r\n" +
                    "Connection: Upgrade\r\n" +
                    "Sec-WebSocket-Accept: $accept\r\n\r\n"
                ).toByteArray(),
        )
        output.flush()
        handshake.complete(Unit)

        writeServerTextFrame(output, """{"t":"hello","userId":"fixture-user"}""")
        helloWritten.complete(Unit)
    }

    private fun writeServerTextFrame(output: BufferedOutputStream, text: String) {
        val bytes = text.toByteArray()
        output.write(0x81)
        if (bytes.size < 126) {
            output.write(bytes.size)
        } else {
            output.write(126)
            output.write(bytes.size shr 8)
            output.write(bytes.size and 0xFF)
        }
        output.write(bytes)
        output.flush()
    }

    private fun readLine(input: BufferedInputStream): String {
        val buffer = StringBuilder()
        while (true) {
            val value = input.read()
            if (value == -1) break
            if (value == '\r'.code) {
                input.read()
                break
            }
            buffer.append(value.toChar())
        }
        return buffer.toString()
    }

    override fun close() {
        runCatching { server.close() }
        worker.interrupt()
    }
}

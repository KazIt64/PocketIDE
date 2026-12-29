package com.pocketcode.app.preview

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Pure Kotlin HTTP/1.1 + RFC 6455 WebSocket server for Live Preview.
 * Zero third-party dependencies; binds `127.0.0.1` by default (or `0.0.0.0` when LAN sharing is on).
 */
class PreviewServer(
    private val router: PreviewRouter,
    private val onClientMessage: (ClientMessage) -> Unit,
    private val onClientsChanged: (Int) -> Unit = {},
) {
    private val sessionId = UUID.randomUUID().toString().take(8)
    private val clients = CopyOnWriteArrayList<WsClient>()
    private val activeSockets = CopyOnWriteArrayList<Socket>()

    @Volatile private var serverSocket: ServerSocket? = null
    @Volatile private var scope: CoroutineScope? = null
    @Volatile private var acceptJob: Job? = null

    @Volatile var boundPort: Int = 0
        private set
    @Volatile var lanEnabled: Boolean = false
        private set
    val isRunning: Boolean get() = serverSocket?.isClosed == false

    /** Starts listening on [preferredPort] (probing up to +20 ports, else ephemeral). Returns actual port. */
    fun start(preferredPort: Int = 8080, bindLan: Boolean = false): Int {
        stop()
        val bindAddr = if (bindLan) InetAddress.getByName("0.0.0.0") else InetAddress.getByName("127.0.0.1")
        val ss = bindSocket(bindAddr, preferredPort)
        serverSocket = ss
        boundPort = ss.localPort
        lanEnabled = bindLan

        val newScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        scope = newScope
        acceptJob = newScope.launch {
            while (isActive && !ss.isClosed) {
                val sock = try {
                    ss.accept()
                } catch (_: IOException) {
                    break
                }
                activeSockets.add(sock)
                launch {
                    try {
                        handleConnection(sock)
                    } catch (_: Exception) {
                        // Connection closed by peer or server shutdown.
                    } finally {
                        activeSockets.remove(sock)
                        runCatching { sock.close() }
                    }
                }
            }
        }
        return boundPort
    }

    fun stop() {
        val ss = serverSocket
        serverSocket = null
        boundPort = 0
        lanEnabled = false
        runCatching { ss?.close() }
        for (client in clients) client.close()
        clients.clear()
        onClientsChanged(0)
        for (sock in activeSockets) runCatching { sock.close() }
        activeSockets.clear()
        acceptJob?.cancel()
        acceptJob = null
        scope?.cancel()
        scope = null
    }

    fun broadcast(text: String) {
        for (client in clients) {
            if (!client.sendText(text)) {
                clients.remove(client)
                client.close()
                onClientsChanged(clients.size)
            }
        }
    }

    fun connectedClientCount(): Int = clients.size

    private fun bindSocket(addr: InetAddress, preferredPort: Int): ServerSocket {
        val base = preferredPort.coerceIn(1024, 65500)
        for (p in base..(base + 20).coerceAtMost(65535)) {
            val s = ServerSocket()
            try {
                s.reuseAddress = true
                s.bind(InetSocketAddress(addr, p))
                return s
            } catch (_: IOException) {
                runCatching { s.close() }
            }
        }
        val fallback = ServerSocket()
        fallback.reuseAddress = true
        fallback.bind(InetSocketAddress(addr, 0))
        return fallback
    }

    private fun handleConnection(socket: Socket) {
        socket.soTimeout = 15_000
        val input = BufferedInputStream(socket.getInputStream())
        val output = socket.getOutputStream()

        val requestLine = readLineCrLf(input) ?: return
        val parts = requestLine.split(' ')
        if (parts.size < 2) return
        val method = parts[0].trim()
        val rawTarget = parts[1].trim()

        val headers = LinkedHashMap<String, String>()
        var headerCount = 0
        while (headerCount < 100) {
            val line = readLineCrLf(input) ?: return
            if (line.isEmpty()) break
            val colon = line.indexOf(':')
            if (colon > 0) {
                val key = line.substring(0, colon).trim()
                val value = line.substring(colon + 1).trim()
                headers[key] = value
            }
            headerCount++
        }

        val upgrade = headers.entries.firstOrNull { it.key.equals("Upgrade", ignoreCase = true) }?.value
        val pathOnly = rawTarget.substringBefore('?')
        if (method.equals("GET", ignoreCase = true) &&
            pathOnly == "/__preview/ws" &&
            upgrade.equals("websocket", ignoreCase = true)
        ) {
            handleWebSocket(socket, input, output, headers)
            return
        }

        val contentLength = headers.entries
            .firstOrNull { it.key.equals("Content-Length", ignoreCase = true) }
            ?.value?.trim()?.toIntOrNull()?.coerceIn(0, MAX_BODY_BYTES) ?: 0
        val body = if (contentLength > 0) readExact(input, contentLength) else ByteArray(0)

        val response = router.route(HttpRequest(method = method, rawTarget = rawTarget, headers = headers, body = body))
        writeHttpResponse(output, response)
    }

    private fun writeHttpResponse(out: OutputStream, response: HttpResponse) {
        val sb = StringBuilder()
        sb.append("HTTP/1.1 ").append(response.statusCode).append(' ').append(response.reason).append("\r\n")
        for ((k, v) in response.headers) {
            sb.append(k).append(": ").append(v).append("\r\n")
        }
        if (!response.headers.keys.any { it.equals("Connection", ignoreCase = true) }) {
            sb.append("Connection: close\r\n")
        }
        sb.append("\r\n")
        out.write(sb.toString().toByteArray(Charsets.ISO_8859_1))
        if (response.body.isNotEmpty()) {
            out.write(response.body)
        }
        out.flush()
    }

    private fun handleWebSocket(
        socket: Socket,
        input: BufferedInputStream,
        output: OutputStream,
        headers: Map<String, String>,
    ) {
        val wsKey = headers.entries.firstOrNull { it.key.equals("Sec-WebSocket-Key", ignoreCase = true) }?.value
            ?: return
        val accept = computeWebSocketAccept(wsKey)
        val handshake = buildString {
            append("HTTP/1.1 101 Switching Protocols\r\n")
            append("Upgrade: websocket\r\n")
            append("Connection: Upgrade\r\n")
            append("Sec-WebSocket-Accept: ").append(accept).append("\r\n\r\n")
        }
        output.write(handshake.toByteArray(Charsets.ISO_8859_1))
        output.flush()
        socket.soTimeout = 0

        val client = WsClient(socket, output)
        clients.add(client)
        onClientsChanged(clients.size)
        client.sendText(PreviewProtocol.encodeHello(sessionId))

        val dataIn = DataInputStream(input)
        try {
            while (!socket.isClosed) {
                val b0 = dataIn.read()
                if (b0 < 0) break
                val b1 = dataIn.read()
                if (b1 < 0) break
                val opcode = b0 and 0x0F
                val masked = (b1 and 0x80) != 0
                var payloadLen = (b1 and 0x7F).toLong()
                if (payloadLen == 126L) {
                    payloadLen = dataIn.readUnsignedShort().toLong()
                } else if (payloadLen == 127L) {
                    payloadLen = dataIn.readLong()
                }
                if (payloadLen < 0L || payloadLen > MAX_WS_FRAME_BYTES) break
                val mask = if (masked) ByteArray(4).also { dataIn.readFully(it) } else null
                val payload = ByteArray(payloadLen.toInt())
                if (payload.isNotEmpty()) {
                    dataIn.readFully(payload)
                    if (mask != null) {
                        for (i in payload.indices) {
                            payload[i] = (payload[i].toInt() xor mask[i % 4].toInt()).toByte()
                        }
                    }
                }
                when (opcode) {
                    0x1 -> { // Text frame
                        val text = payload.toString(Charsets.UTF_8)
                        PreviewProtocol.decodeClient(text)?.let(onClientMessage)
                    }
                    0x8 -> { // Close
                        client.sendFrame(0x8, ByteArray(0))
                        break
                    }
                    0x9 -> { // Ping -> Pong
                        client.sendFrame(0xA, payload)
                    }
                    0xA -> Unit // Pong
                }
            }
        } catch (_: IOException) {
            // Peer disconnected.
        } finally {
            clients.remove(client)
            client.close()
            onClientsChanged(clients.size)
        }
    }

    private class WsClient(
        private val socket: Socket,
        private val output: OutputStream,
    ) {
        private val writeLock = Any()

        fun sendText(text: String): Boolean = sendFrame(0x1, text.toByteArray(Charsets.UTF_8))

        fun sendFrame(opcode: Int, payload: ByteArray): Boolean = synchronized(writeLock) {
            if (socket.isClosed) return false
            try {
                val len = payload.size
                output.write(0x80 or (opcode and 0x0F))
                when {
                    len <= 125 -> output.write(len)
                    len <= 65535 -> {
                        output.write(126)
                        output.write((len ushr 8) and 0xFF)
                        output.write(len and 0xFF)
                    }
                    else -> {
                        output.write(127)
                        val l = len.toLong()
                        for (shift in 56 downTo 0 step 8) {
                            output.write(((l ushr shift) and 0xFF).toInt())
                        }
                    }
                }
                if (payload.isNotEmpty()) output.write(payload)
                output.flush()
                true
            } catch (_: IOException) {
                false
            }
        }

        fun close() {
            runCatching { socket.close() }
        }
    }

    companion object {
        private const val MAX_BODY_BYTES = 256 * 1024
        private const val MAX_WS_FRAME_BYTES = 1024 * 1024L
        private const val WS_GUID = "258EAFA5-E914-47DA-95CA-C5AB0DC85B11"

        internal fun computeWebSocketAccept(key: String): String {
            val sha1 = MessageDigest.getInstance("SHA-1")
                .digest((key.trim() + WS_GUID).toByteArray(Charsets.ISO_8859_1))
            return encodeBase64(sha1)
        }

        private const val B64 = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"

        private fun encodeBase64(data: ByteArray): String {
            val out = StringBuilder((data.size + 2) / 3 * 4)
            var i = 0
            while (i < data.size) {
                val b0 = data[i].toInt() and 0xFF
                val b1 = if (i + 1 < data.size) data[i + 1].toInt() and 0xFF else 0
                val b2 = if (i + 2 < data.size) data[i + 2].toInt() and 0xFF else 0
                out.append(B64[b0 ushr 2])
                out.append(B64[((b0 and 0x03) shl 4) or (b1 ushr 4)])
                out.append(if (i + 1 < data.size) B64[((b1 and 0x0F) shl 2) or (b2 ushr 6)] else '=')
                out.append(if (i + 2 < data.size) B64[b2 and 0x3F] else '=')
                i += 3
            }
            return out.toString()
        }

        private fun readLineCrLf(input: InputStream): String? {
            val out = ByteArrayOutputStream(128)
            var prev = -1
            while (out.size() < 8192) {
                val b = input.read()
                if (b == -1) return if (out.size() == 0) null else out.toString("ISO-8859-1")
                if (b == '\n'.code) {
                    val bytes = out.toByteArray()
                    val end = if (prev == '\r'.code && bytes.isNotEmpty()) bytes.size - 1 else bytes.size
                    return String(bytes, 0, end, Charsets.ISO_8859_1)
                }
                out.write(b)
                prev = b
            }
            return null
        }

        private fun readExact(input: InputStream, length: Int): ByteArray {
            val buf = ByteArray(length)
            var offset = 0
            while (offset < length) {
                val n = input.read(buf, offset, length - offset)
                if (n <= 0) break
                offset += n
            }
            return if (offset == length) buf else buf.copyOf(offset)
        }
    }
}

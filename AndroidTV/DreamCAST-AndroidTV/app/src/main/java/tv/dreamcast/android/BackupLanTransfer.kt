package tv.dreamcast.android

import java.io.BufferedInputStream
import java.io.IOException
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import java.util.Collections
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal class BackupLanTransfer(
    address: InetAddress,
    private val encryptedBackup: ByteArray?,
    private val onUpload: (ByteArray) -> Boolean
) : AutoCloseable {
    private val server = ServerSocket(0, 4, address)
    private val path = "/" + UUID.randomUUID().toString().replace("-", "")
    val url = "http://${address.hostAddress}:${server.localPort}$path"
    @Volatile private var activeSocket: Socket? = null

    suspend fun serve() = withContext(Dispatchers.IO) {
        while (!server.isClosed) {
            val socket = try {
                server.accept()
            } catch (error: SocketException) {
                if (server.isClosed) break else throw error
            }
            activeSocket = socket
            try {
                socket.use { client ->
                    if (!server.isClosed) {
                        client.soTimeout = 5_000
                        handle(client)
                    }
                }
            } catch (_: IOException) {
                // The browser may abandon a request.
            } finally {
                activeSocket = null
            }
        }
    }

    override fun close() {
        runCatching { server.close() }
        runCatching { activeSocket?.close() }
    }

    private fun handle(socket: Socket) {
        val input = BufferedInputStream(socket.getInputStream())
        val request = input.line().split(' ')
        if (request.size != 3) return
        val headers = mutableMapOf<String, String>()
        var size = 0
        while (true) {
            val header = input.line()
            if (header.isEmpty()) break
            size += header.length
            if (size > 8_192) return
            val parts = header.split(':', limit = 2)
            if (parts.size != 2 || headers.put(parts[0].lowercase(), parts[1].trim()) != null) return
        }
        if (headers["host"] != "${server.inetAddress.hostAddress}:${server.localPort}" ||
            "transfer-encoding" in headers
        ) return socket.text("400 Bad Request", "Invalid request.")
        when (request[0] to request[1]) {
            "GET" to path -> socket.respond("200 OK", "text/html; charset=utf-8", page.toByteArray())
            "GET" to "$path/download" -> {
                if (encryptedBackup == null) socket.text("404 Not Found", "Backup download is off.")
                else socket.respond("200 OK", "application/json", encryptedBackup, download = true)
            }
            "POST" to "$path/restore" -> {
                if (headers["x-dreamcast-transfer"] != "restore") return socket.text("403 Forbidden", "Use the transfer page.")
                val length = headers["content-length"]?.toIntOrNull() ?: 0
                if (length !in 1..maxPortableBackupBytes) return socket.text("413 Payload Too Large", "Invalid backup size.")
                val body = ByteArray(length)
                var offset = 0
                while (offset < body.size) {
                    val count = input.read(body, offset, body.size - offset)
                    if (count < 0) throw IOException("Incomplete upload")
                    offset += count
                }
                if (onUpload(body)) socket.text("202 Accepted", "Backup received. Confirm the restore on your TV.")
                else socket.text("409 Conflict", "A backup is already waiting for confirmation.")
            }
            else -> socket.text("404 Not Found", "Transfer page unavailable.")
        }
    }

    private fun BufferedInputStream.line(): String = buildString {
        while (length < 2_048) {
            val byte = read()
            if (byte < 0) throw IOException("Incomplete request")
            if (byte == '\n'.code) return@buildString
            if (byte != '\r'.code) append(byte.toChar())
        }
        throw IOException("Request header too long")
    }

    private fun Socket.text(status: String, message: String) =
        respond(status, "text/plain; charset=utf-8", message.toByteArray())

    private fun Socket.respond(status: String, type: String, data: ByteArray, download: Boolean = false) {
        val headers = buildString {
            append("HTTP/1.1 $status\r\nContent-Type: $type\r\nContent-Length: ${data.size}\r\n")
            append("Connection: close\r\nCache-Control: no-store\r\nReferrer-Policy: no-referrer\r\n")
            append("X-Content-Type-Options: nosniff\r\nX-Frame-Options: DENY\r\n")
            if (download) append("Content-Disposition: attachment; filename=\"dreamcast-tv-backup.json\"\r\n")
            append("\r\n")
        }
        getOutputStream().apply {
            write(headers.toByteArray(Charsets.US_ASCII))
            write(data)
            flush()
        }
    }

    private val page: String get() = """
        <!doctype html><html lang="en"><meta charset="utf-8">
        <meta name="viewport" content="width=device-width,initial-scale=1">
        <title>DreamCAST TV Backup</title>
        <style>body{font:17px system-ui;margin:32px auto;padding:0 16px;max-width:540px;color:#eaf2ff;background:#0b172a}a{color:#8bd4ff}button,input{margin:12px 0;font:inherit}section{padding:16px 0;border-top:1px solid #435878}</style>
        <h1>DreamCAST TV Backup</h1>
        ${if (encryptedBackup != null) """<section><a href="./${path.removePrefix("/")}/download">Download encrypted backup</a></section>""" else ""}
        <section><label for="file">Choose a DreamCAST backup</label><br>
        <input id="file" type="file" accept=".json,application/json"><br>
        <button id="send" type="button">Send to TV</button>
        <p id="status" role="status"></p></section>
        <script>
        const send = document.getElementById('send'), status = document.getElementById('status');
        send.onclick = async () => {
          const file = document.getElementById('file').files[0];
          if (!file) { status.textContent = 'Choose a backup file first.'; return; }
          send.disabled = true;
          try {
            const response = await fetch(location.pathname + '/restore', {
              method:'POST', headers:{'X-DreamCAST-Transfer':'restore'}, body:file
            });
            status.textContent = await response.text();
          } catch { status.textContent = 'Could not reach the TV. Check the local connection.'; }
          finally { send.disabled = false; }
        };
        </script></html>
    """.trimIndent()
}

internal fun privateBackupAddress(): Inet4Address? {
    return Collections.list(NetworkInterface.getNetworkInterfaces() ?: return null)
        .asSequence().filter { it.isUp && !it.isLoopback }
        .flatMap { Collections.list(it.inetAddresses).asSequence() }
        .filterIsInstance<Inet4Address>().firstOrNull { it.isSiteLocalAddress }
}

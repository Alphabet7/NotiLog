package com.prabhjot.quota.providers

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder

/**
 * The "desktop app" OAuth trick, on a phone: Claude, ChatGPT and Google all let their CLI clients
 * redirect to http://localhost:<port>/... after sign-in. We listen on that port on the phone itself,
 * so the browser tab's redirect lands here, and we read the authorization code from it.
 * Only loopback addresses are bound; nothing on the network can reach it.
 */
class LoopbackReceiver(val port: Int, private val path: String) {
    private val result = CompletableDeferred<Map<String, String>>()
    private val sockets = mutableListOf<ServerSocket>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** Opens the port. Throws if another app already holds it. */
    fun start(): LoopbackReceiver {
        for (host in listOf("127.0.0.1", "::1")) {
            val server = runCatching { ServerSocket(port, 8, InetAddress.getByName(host)) }.getOrNull() ?: continue
            server.reuseAddress = true
            sockets += server
            scope.launch { acceptLoop(server) }
        }
        if (sockets.isEmpty()) error("Port $port is busy. Close other sign-in tabs and try again.")
        return this
    }

    suspend fun await(timeoutMs: Long = 10 * 60_000L): Map<String, String> = try {
        withTimeout(timeoutMs) { result.await() }
    } finally {
        stop()
    }

    fun stop() {
        sockets.forEach { runCatching { it.close() } }
        sockets.clear()
        if (!result.isCompleted) result.cancel()
    }

    private fun acceptLoop(server: ServerSocket) {
        while (!server.isClosed) {
            val socket = runCatching { server.accept() }.getOrNull() ?: break
            runCatching { handle(socket) }
            runCatching { socket.close() }
        }
    }

    private fun handle(socket: Socket) {
        socket.soTimeout = 10_000
        val line = socket.getInputStream().bufferedReader().readLine() ?: return
        // "GET /auth/callback?code=...&state=... HTTP/1.1"
        val target = line.split(" ").getOrNull(1) ?: return
        val p = target.substringBefore('?')
        val out = socket.getOutputStream()
        if (p != path) {
            out.write("HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray())
            out.flush()
            return
        }
        val query = target.substringAfter('?', "")
        val params = query.split('&').filter { it.contains('=') }.associate {
            URLDecoder.decode(it.substringBefore('='), "UTF-8") to URLDecoder.decode(it.substringAfter('='), "UTF-8")
        }
        val ok = params.containsKey("code")
        val html = page(
            if (ok) "Signed in" else "Sign-in didn't finish",
            if (ok) "You can go back to Quota now." else (params["error_description"] ?: params["error"] ?: "No code was returned."),
        )
        val bytes = html.toByteArray()
        out.write(
            ("HTTP/1.1 200 OK\r\nContent-Type: text/html; charset=utf-8\r\nContent-Length: ${bytes.size}\r\n" +
                "Cache-Control: no-store\r\nConnection: close\r\n\r\n").toByteArray(),
        )
        out.write(bytes)
        out.flush()
        result.complete(params)
    }

    private fun page(title: String, text: String) = """
        <!doctype html><html><head><meta name="viewport" content="width=device-width,initial-scale=1">
        <title>$title</title><style>
        body{font-family:Georgia,serif;background:#FAF9F5;color:#1F1E1D;display:flex;min-height:90vh;
        align-items:center;justify-content:center;text-align:center;padding:24px}
        @media(prefers-color-scheme:dark){body{background:#1F1E1D;color:#ECEAE3}}
        a{display:inline-block;margin-top:24px;padding:14px 28px;border-radius:999px;background:#D97757;
        color:#fff;text-decoration:none;font-family:sans-serif;font-weight:600}
        </style></head><body><div><h1>$title</h1><p>$text</p>
        <a href="quota://signed-in">Back to Quota</a></div>
        <script>setTimeout(function(){location.href='quota://signed-in'},400)</script></body></html>
    """.trimIndent()
}

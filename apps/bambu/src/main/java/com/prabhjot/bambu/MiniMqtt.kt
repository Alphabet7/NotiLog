package com.prabhjot.bambu

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.DataInputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import javax.net.ssl.X509TrustManager

/**
 * Just enough MQTT 3.1.1 over TLS to talk to a Bambu printer: connect, subscribe, publish, ping,
 * receive. No third-party library, so nothing to break or bloat the APK.
 *
 * Bambu printers use a self-signed certificate, so normal CA validation can't work. Instead this
 * pins the printer's certificate the first time it connects (trust on first use): after that,
 * only that exact printer is accepted. [pin] is the stored SHA-256 fingerprint, null on first run.
 */
class MiniMqtt(
    private val host: String,
    private val port: Int,
    private val username: String,
    private val password: String,
    private val clientId: String,
    private val pin: String?,
    private val onPinned: (String) -> Unit,
) : Closeable {

    private var socket: SSLSocket? = null
    private lateinit var input: DataInputStream
    private lateinit var output: OutputStream
    private val writeLock = Any()

    class PinMismatch : CertificateException(
        "Printer certificate changed. If you replaced or reset the printer, use \"Forget printer\" and set it up again."
    )

    private inner class PinningTrustManager : X509TrustManager {
        override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) =
            throw CertificateException("Not a server")

        override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {
            val leaf = chain?.firstOrNull() ?: throw CertificateException("No certificate")
            val fp = MessageDigest.getInstance("SHA-256").digest(leaf.encoded).joinToString("") { "%02x".format(it) }
            if (pin == null) onPinned(fp) else if (pin != fp) throw PinMismatch()
        }

        override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
    }

    fun connect(keepAliveSec: Int = 60, timeoutMs: Int = 10_000) {
        val ctx = SSLContext.getInstance("TLS")
        ctx.init(null, arrayOf(PinningTrustManager()), SecureRandom())
        val raw = Socket()
        raw.connect(InetSocketAddress(host, port), timeoutMs)
        val s = ctx.socketFactory.createSocket(raw, host, port, true) as SSLSocket
        s.soTimeout = keepAliveSec * 1500 // no traffic for 1.5x keepalive = dead connection
        s.startHandshake()
        socket = s
        input = DataInputStream(BufferedInputStream(s.inputStream, 64 * 1024))
        output = BufferedOutputStream(s.outputStream)

        val body = ByteArrayOutputStream().apply {
            str("MQTT")
            write(4) // protocol level 3.1.1
            write(0b1100_0010) // username + password + clean session
            write(keepAliveSec shr 8)
            write(keepAliveSec and 0xFF)
            str(clientId)
            str(username)
            str(password)
        }
        send(0x10, body.toByteArray())
        val (type, reply) = readPacket()
        if (type shr 4 != 2 || reply.size < 2) throw IllegalStateException("Unexpected reply from printer")
        when (reply[1].toInt()) {
            0 -> Unit
            4, 5 -> throw IllegalStateException("Printer rejected the access code")
            else -> throw IllegalStateException("Printer refused the connection (code ${reply[1]})")
        }
    }

    fun subscribe(topic: String) {
        val body = ByteArrayOutputStream().apply {
            write(0); write(1) // packet id
            str(topic)
            write(0) // QoS 0
        }
        send(0x82, body.toByteArray())
    }

    fun publish(topic: String, payload: String) {
        val body = ByteArrayOutputStream().apply {
            str(topic)
            write(payload.toByteArray(Charsets.UTF_8))
        }
        send(0x30, body.toByteArray())
    }

    fun ping() = send(0xC0, ByteArray(0))

    /** Blocks, delivering every PUBLISH until the connection drops (then throws). */
    fun readLoop(onMessage: (topic: String, payload: ByteArray) -> Unit) {
        while (true) {
            val (header, body) = readPacket()
            if (header shr 4 != 3) continue // only care about PUBLISH
            val qos = (header shr 1) and 3
            val topicLen = ((body[0].toInt() and 0xFF) shl 8) or (body[1].toInt() and 0xFF)
            val topic = String(body, 2, topicLen, Charsets.UTF_8)
            var offset = 2 + topicLen
            if (qos > 0) offset += 2
            onMessage(topic, body.copyOfRange(offset, body.size))
        }
    }

    private fun readPacket(): Pair<Int, ByteArray> {
        val header = input.readUnsignedByte()
        var multiplier = 1
        var length = 0
        while (true) {
            val b = input.readUnsignedByte()
            length += (b and 0x7F) * multiplier
            if (b and 0x80 == 0) break
            multiplier *= 128
        }
        val body = ByteArray(length)
        input.readFully(body)
        return header to body
    }

    private fun send(header: Int, body: ByteArray) {
        synchronized(writeLock) {
            output.write(header)
            var len = body.size
            do {
                var digit = len % 128
                len /= 128
                if (len > 0) digit = digit or 0x80
                output.write(digit)
            } while (len > 0)
            output.write(body)
            output.flush()
        }
    }

    private fun ByteArrayOutputStream.str(s: String) {
        val bytes = s.toByteArray(Charsets.UTF_8)
        write(bytes.size shr 8)
        write(bytes.size and 0xFF)
        write(bytes)
    }

    override fun close() {
        try {
            socket?.close()
        } catch (_: Exception) {
        }
    }
}

package com.example.streamtv

import android.content.Context
import java.io.Closeable
import java.io.DataInputStream
import java.net.InetSocketAddress
import java.security.MessageDigest
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import javax.net.ssl.*
import kotlin.concurrent.thread

// This listener never accepts input on the streaming HTTPS port.
internal class PointerServer(private val service: PointerService) : Closeable {
    class Request(val code: String, val fingerprint: String) {
        val answer = CountDownLatch(1)
        @Volatile var allowed = false
    }

    private val prefs = service.getSharedPreferences("mouse-trust", Context.MODE_PRIVATE)
    @Volatile private var stopped = false
    @Volatile private var listener: SSLServerSocket? = null
    @Volatile private var current: SSLSocket? = null
    @Volatile private var pending: Request? = null

    fun start() = thread(name = "TV mouse", isDaemon = true) {
        try {
            val lan = ReceiverService.boundLan ?: return@thread
            val socket = context().serverSocketFactory.createServerSocket() as SSLServerSocket
            listener = socket
            socket.use {
                if (stopped) return@thread
                socket.reuseAddress = true
                socket.enabledProtocols = arrayOf("TLSv1.2")
                socket.needClientAuth = true
                socket.bind(InetSocketAddress(lan.address,8766))
                while (!stopped) {
                    val client = socket.accept() as SSLSocket
                    current = client
                    try {
                        client.use { if (!stopped && lan.accepts(it) && ReceiverNetwork.current(service) == lan) session(it) }
                    } catch (e: Exception) {
                        if (!stopped) android.util.Log.d("PCMouse", e.javaClass.simpleName)
                    } finally {
                        current = null
                        pending = null
                        service.finishSession(this)
                    }
                }
            }
        } catch (e: Exception) {
            if (!stopped) service.serverFailed(this, e)
        }
    }

    private fun session(client: SSLSocket) {
        client.soTimeout = 6000
        client.tcpNoDelay = true
        client.startHandshake()
        val peer = client.session.peerCertificates.first().encoded
        val own = client.session.localCertificates.first().encoded
        val id = hash(peer)
        val access = ControllerAccess.get(service)
        val grant = access.devices().firstOrNull { it.mouse == id } ?: return
        val out = client.outputStream
        fun status(n: Int) { out.write(n); out.flush() }
        if (!prefs.getBoolean(id, false)) {
            if (!ReceiverService.screenVisible) { status(2); return }
            val request = Request(hash(own + peer).take(10).chunked(5).joinToString(" "), id)
            pending = request
            status(1)
            service.requestApproval(this, request)
            if (!request.answer.await(60, TimeUnit.SECONDS) || !request.allowed || stopped) return
            pending = null
        }
        if (stopped) return
        status(0)
        val input = DataInputStream(client.inputStream)
        var start = android.os.SystemClock.elapsedRealtime()
        var count = 0
        while (!stopped) {
            val op = input.readUnsignedByte()
            val x = input.readUnsignedShort()
            val y = input.readUnsignedShort()
            if (!access.active(grant) || !prefs.getBoolean(id, false)) return
            if (op !in 0..5) return
            val now = android.os.SystemClock.elapsedRealtime()
            if (now - start >= 1000) { start = now; count = 0 }
            if (++count > 180) return
            if (op != 0) service.command(this, grant, op, x, y)
            else status(0)
        }
    }

    fun approve(request: Request) {
        if (stopped || pending !== request || !ReceiverService.screenVisible) return
        prefs.edit().putBoolean(request.fingerprint, true).apply()
        request.allowed = true
        request.answer.countDown()
    }

    override fun close() {
        stopped = true
        pending?.answer?.countDown()
        val client = current
        val socket = listener
        thread(isDaemon = true) {
            runCatching { socket?.close() }
            runCatching { client?.close() }
        }
    }

    private fun hash(data: ByteArray) = MessageDigest.getInstance("SHA-256")
        .digest(data).joinToString("") { "%02X".format(it) }

    private fun context(): SSLContext {
        val manager = serverKey("pc-pointer-server")
        val trust = object : X509TrustManager {
            override fun getAcceptedIssuers() = emptyArray<X509Certificate>()
            override fun checkServerTrusted(chain: Array<out X509Certificate>, authType: String) { throw CertificateException() }
            override fun checkClientTrusted(chain: Array<out X509Certificate>, authType: String) {
                val leaf = chain.firstOrNull() ?: throw CertificateException("Missing PC certificate")
                val id = hash(leaf.encoded)
                if (ControllerAccess.get(service).devices().none { it.mouse == id } ||
                    (!prefs.getBoolean(id, false) && !ReceiverService.screenVisible))
                    throw CertificateException("PC not approved")
            }
        }
        return SSLContext.getInstance("TLS").apply { init(arrayOf(manager), arrayOf(trust), null) }
    }
}

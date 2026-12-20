package com.example.streamtv

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.io.Closeable
import java.io.DataInputStream
import java.net.InetSocketAddress
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.MessageDigest
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import java.security.spec.ECGenParameterSpec
import java.util.Date
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import javax.net.ssl.*
import javax.security.auth.x500.X500Principal
import kotlin.concurrent.thread

// This listener never accepts input on the unauthenticated streaming HTTP port.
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
            val socket = context().serverSocketFactory.createServerSocket() as SSLServerSocket
            listener = socket
            socket.use {
                if (stopped) return@thread
                socket.reuseAddress = true
                socket.enabledProtocols = arrayOf("TLSv1.2")
                socket.needClientAuth = true
                socket.bind(InetSocketAddress(8766))
                while (!stopped) {
                    val client = socket.accept() as SSLSocket
                    current = client
                    try {
                        client.use { if (!stopped) session(it) }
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
            if (op !in 0..5) return
            val now = android.os.SystemClock.elapsedRealtime()
            if (now - start >= 1000) { start = now; count = 0 }
            if (++count > 180) return
            if (op != 0) service.command(this, op, x, y)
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
        val alias = "pc-pointer-server"
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        if (!store.containsAlias(alias)) {
            val spec = KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_SIGN)
                .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
                .setCertificateSubject(X500Principal("CN=Stream Controller TV"))
                .setCertificateNotAfter(Date(System.currentTimeMillis() + 315360000000L))
                .setDigests(KeyProperties.DIGEST_NONE, KeyProperties.DIGEST_SHA256, KeyProperties.DIGEST_SHA384)
                .build()
            KeyPairGenerator.getInstance("EC", "AndroidKeyStore").apply {
                initialize(spec)
                generateKeyPair()
            }
        }
        val key = store.getKey(alias, null) as java.security.PrivateKey
        val cert = store.getCertificate(alias) as X509Certificate
        val manager = object : X509KeyManager {
            override fun getClientAliases(t: String?, i: Array<out java.security.Principal>?) = null
            override fun chooseClientAlias(t: Array<out String>?, i: Array<out java.security.Principal>?, s: java.net.Socket?) = null
            override fun getServerAliases(t: String?, i: Array<out java.security.Principal>?) = if (t == "EC") arrayOf(alias) else null
            override fun chooseServerAlias(t: String?, i: Array<out java.security.Principal>?, s: java.net.Socket?) = if (t == "EC") alias else null
            override fun getPrivateKey(name: String?) = key
            override fun getCertificateChain(name: String?) = arrayOf(cert)
        }
        val trust = object : X509TrustManager {
            override fun getAcceptedIssuers() = emptyArray<X509Certificate>()
            override fun checkServerTrusted(chain: Array<out X509Certificate>, authType: String) { throw CertificateException() }
            override fun checkClientTrusted(chain: Array<out X509Certificate>, authType: String) {
                // TLS proves possession. Unknown clients require foreground confirmation before any input.
                if (chain.isEmpty() || (!prefs.getBoolean(hash(chain.first().encoded), false) &&
                        !ReceiverService.screenVisible)) throw CertificateException("PC not approved")
            }
        }
        return SSLContext.getInstance("TLS").apply { init(arrayOf(manager), arrayOf(trust), null) }
    }
}

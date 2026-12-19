package com.example.streamphone

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asExecutor
import androidx.core.content.edit
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.EOFException
import java.io.InputStream
import java.math.BigInteger
import java.net.InetSocketAddress
import java.net.Socket
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.MessageDigest
import java.security.Principal
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import java.security.interfaces.RSAPublicKey
import java.util.Date
import java.util.UUID
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import javax.net.ssl.X509KeyManager
import javax.net.ssl.X509TrustManager
import javax.security.auth.x500.X500Principal

private val identityLock = Any()

// The remote service uses a separate, mutually authenticated channel from stream playback.
internal class TvRemote(context: Context, private val tv: Tv) : Closeable {
    private val pins = context.getSharedPreferences("remotePins", Context.MODE_PRIVATE)
    val paired get() = pins.contains(tv.id)
    @Volatile private var socket: Socket? = null
    @Volatile private var closed = false
    private lateinit var local: X509Certificate
    private lateinit var peer: X509Certificate
    private lateinit var input: InputStream
    private val writeLock = Any()

    private val identityPreference = "identity:${tv.id}"
    private val tlsAlias = "stream-controller-remote-tls-v3"
    val legacyPairing get() = paired && pins.getString(identityPreference, null) != tlsAlias

    private fun identity(pairing: Boolean): X509KeyManager = synchronized(identityLock) {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        // Preserve existing credentials until the user confirms a new pairing for this TV.
        val alias = if (pairing) tlsAlias else when (pins.getString(identityPreference, null)) {
            tlsAlias -> tlsAlias
            "stream-controller-remote-tls-v2" -> "stream-controller-remote-tls-v2"
            "stream-controller-remote-tls" -> "stream-controller-remote-tls"
            else -> "stream-controller-remote"
        }
        if (!store.containsAlias(alias)) {
            if (!pairing) throw CertificateException("Missing remote identity")
            // The TV can distinguish controllers by certificate name. Never use a hardware ID.
            val suffix = UUID.randomUUID().toString().replace("-", "").take(12)
            val spec = KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_SIGN)
                .setKeySize(2048)
                .setCertificateSubject(X500Principal("CN=Stream Controller Android-$suffix"))
                .setCertificateSerialNumber(BigInteger("1$suffix", 16))
                .setCertificateNotAfter(Date(System.currentTimeMillis() + 315360000000L))
                // Conscrypt hashes the TLS handshake before asking Android Keystore to sign it.
                .setDigests(KeyProperties.DIGEST_NONE, "SHA-256", "SHA-384", "SHA-512")
                // Conscrypt can supply an already encoded RSA signature block. The key
                // remains sign-only and is never exported from Android Keystore.
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setSignaturePaddings(KeyProperties.SIGNATURE_PADDING_RSA_PKCS1,
                    KeyProperties.SIGNATURE_PADDING_RSA_PSS)
                .build()
            KeyPairGenerator.getInstance("RSA", "AndroidKeyStore").apply {
                initialize(spec)
                generateKeyPair()
            }
        }
        local = store.getCertificate(alias) as X509Certificate
        val key = store.getKey(alias, null) as java.security.PrivateKey
        object : X509KeyManager {
            override fun getClientAliases(type: String?, issuers: Array<out Principal>?) = arrayOf(alias)
            override fun chooseClientAlias(types: Array<out String>?, issuers: Array<out Principal>?, socket: Socket?) = alias
            override fun getServerAliases(type: String?, issuers: Array<out Principal>?) = null
            override fun chooseServerAlias(type: String?, issuers: Array<out Principal>?, socket: Socket?) = null
            override fun getPrivateKey(name: String?) = key
            override fun getCertificateChain(name: String?) = arrayOf(local)
        }
    }

    private fun connect(pairing: Boolean) {
        val pin = pins.getString(tv.id, null)
        val trust = object : X509TrustManager {
            override fun getAcceptedIssuers() = emptyArray<X509Certificate>()
            override fun checkClientTrusted(chain: Array<out X509Certificate>, authType: String) {
                throw CertificateException()
            }
            override fun checkServerTrusted(chain: Array<out X509Certificate>, authType: String) {
                peer = chain.first()
                // A new certificate must be confirmed by the TV code before use on port 6466.
                if (!pairing && pin != fingerprint()) throw CertificateException("Pair again")
            }
        }
        val tls = SSLContext.getInstance("TLS").apply {
            init(arrayOf(identity(pairing)), arrayOf(trust), null)
        }
        val client = tls.socketFactory.createSocket() as SSLSocket
        socket = client
        if (closed) { client.close(); throw EOFException() }
        client.soTimeout = 15000
        client.enabledProtocols = arrayOf("TLSv1.2")
        client.connect(InetSocketAddress(tv.host, if (pairing) 6467 else 6466), 6000)
        client.startHandshake()
        input = client.inputStream
    }

    private fun fingerprint() = Base64.encodeToString(
        MessageDigest.getInstance("SHA-256").digest(peer.encoded), Base64.NO_WRAP
    )

    private fun exchange(tag: Int, expected: Int, payload: ByteArray) {
        send(number(1, 2) + number(2, 200) + field(tag, payload))
        val response = fields(input.block())
        check(response[2] == 200 && expected in response)
    }

    fun beginPair() {
        connect(true)
        val clientName = local.subjectX500Principal.name.removePrefix("CN=")
        exchange(10, 11, text(1, "atvremote") + text(2, clientName))
        val format = field(1, number(1, 3) + number(2, 6))
        exchange(20, 20, format + number(3, 1))
        exchange(30, 31, format + number(2, 1))
    }

    fun confirm(code: String) {
        require(code.matches(Regex("[a-fA-F0-9]{6}")))
        val digest = MessageDigest.getInstance("SHA-256")
        fun BigInteger.unsigned() = toByteArray().let { if (it.first() == 0.toByte()) it.copyOfRange(1, it.size) else it }
        for (cert in listOf(local, peer)) {
            val key = cert.publicKey as RSAPublicKey
            digest.update(key.modulus.unsigned())
            digest.update(key.publicExponent.unsigned())
        }
        val proof = digest.digest(byteArrayOf(code.substring(2, 4).toInt(16).toByte(), code.takeLast(2).toInt(16).toByte()))
        require(proof[0] == code.take(2).toInt(16).toByte())
        exchange(40, 41, field(1, proof))
        if (!closed) pins.edit {
            putString(tv.id, fingerprint())
            putString(identityPreference, tlsAlias)
        }
        socket?.close()
    }

    fun listen(ready: () -> Unit) {
        connect(false)
        var features = 103 // ping, navigation, keyboard, power, volume
        while (!closed) {
            val msg = fields(input.block())
            when {
                1 in msg -> {
                    features = features and (fields(msg[1] as ByteArray)[1] as Int)
                    keyboardAvailable = (features and 4) != 0
                    val info = number(3, 1) + text(4, "1") + text(5, "atvremote") + text(6, "1.0.0")
                    send(field(1, number(1, features) + field(2, info)))
                }
                2 in msg -> send(field(2, number(1, features)))
                8 in msg -> send(field(9, number(1, fields(msg[8] as ByteArray)[1] as? Int ?: 0)))
                20 in msg -> updateEditor(20, msg[20] as ByteArray)
                21 in msg -> updateEditor(21, msg[21] as ByteArray)
                22 in msg -> updateEditor(22, msg[22] as ByteArray)
                40 in msg -> {
                    socket?.soTimeout = 60000
                    ready()
                }
                3 in msg -> error("TV rejected command")
            }
        }
    }

    @Volatile var keyboardAvailable = false
        private set
    private var editorId: Int? = null
    private var fieldId: Int? = null
    private var batch = 0 to 0
    @Volatile private var editor = 0 to 0

    // Retain only protocol counters, never the TV's text.
    private fun updateEditor(tag: Int, payload: ByteArray) {
        val data = fields(payload)
        fun counter(index: Int) = (data[index] as? ByteArray)?.let { fields(it)[1] as? Int }
        when (tag) {
            20 -> {
                batch = 0 to 0
                editorId = counter(1)?.takeIf { it != 0 }
                fieldId = counter(2)?.takeIf { it != 0 }
            }
            21 -> batch = (data[1] as? Int ?: 0) to (data[2] as? Int ?: 0)
            22 -> if (2 in data) fieldId = counter(2) ?: 0
        }
        editor = (editorId ?: batch.first) to (fieldId ?: batch.second)
    }

    fun typeText(value: String) {
        val (ime, target) = editor
        val selection = number(1, value.length) + number(2, value.length) + text(3, value)
        val insert = number(1, 1) + field(2, selection)
        send(field(21, number(1, ime) + number(2, target) + field(3, insert)))
    }

    fun press(key: Int) = send(field(10, number(1, key) + number(2, 3)))
    private fun send(bytes: ByteArray) = synchronized(writeLock) {
        check(!closed)
        checkNotNull(socket).getOutputStream().write(varint(bytes.size) + bytes)
    }

    @Synchronized
    override fun close() {
        if (closed) return
        closed = true
        val client = socket ?: return
        // TLS shutdown can write to the network. Compose disposes the screen on Main.
        Dispatchers.IO.asExecutor().execute {
            try {
                client.close()
            } catch (_: java.io.IOException) {
                // The TV may already have disconnected.
            }
        }
    }
}

// Only the small subset of protobuf fields used by Android TV Remote Service v2.
private fun varint(value: Int): ByteArray {
    var n = value
    val out = ByteArrayOutputStream()
    while (n < 0 || n >= 128) {
        out.write(n or 128)
        n = n ushr 7
    }
    out.write(n)
    return out.toByteArray()
}
private fun number(tag: Int, value: Int) = varint(tag * 8) + varint(value)
private fun field(tag: Int, data: ByteArray) = varint(tag * 8 + 2) + varint(data.size) + data
private fun text(tag: Int, s: String) = field(tag, s.toByteArray())
private fun InputStream.integer(): Int {
    var n = 0
    for (shift in 0..28 step 7) {
        val b = read()
        if (b < 0) throw EOFException()
        n = n or ((b and 127) shl shift)
        if (b < 128) return n
    }
    error("Invalid integer")
}
private fun InputStream.block(): ByteArray {
    val length = integer()
    require(length in 0..1048576)
    val buffer = ByteArray(length)
    var pos = 0
    while (pos < length) {
        val count = read(buffer, pos, length - pos)
        if (count <= 0) throw EOFException()
        pos += count
    }
    return buffer
}
private fun fields(bytes: ByteArray): Map<Int, Any> {
    val input = ByteArrayInputStream(bytes)
    val result = mutableMapOf<Int, Any>()
    while (input.available() > 0) {
        val tag = input.integer()
        when (tag and 7) {
            0 -> result[tag ushr 3] = input.integer()
            2 -> result[tag ushr 3] = input.block()
            1 -> require(input.skip(8) == 8L)
            5 -> require(input.skip(4) == 4L)
            else -> error("Unknown wire type")
        }
    }
    return result
}

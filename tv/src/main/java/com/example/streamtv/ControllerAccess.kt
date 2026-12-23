package com.example.streamtv

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.MessageDigest
import java.security.cert.X509Certificate
import java.security.spec.ECGenParameterSpec
import java.util.Date
import javax.net.ssl.*
import javax.security.auth.x500.X500Principal
import android.os.SystemClock
import android.os.Handler
import android.os.Looper
import java.security.SecureRandom
import org.json.JSONObject

internal fun serverKey(alias: String): X509KeyManager {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        if (!store.containsAlias(alias)) {
            val spec = KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_SIGN)
                .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
                .setCertificateSubject(X500Principal("CN=Stream Controller TV"))
                .setCertificateNotAfter(Date(System.currentTimeMillis() + 3153600000000L))
                .setDigests(KeyProperties.DIGEST_NONE, KeyProperties.DIGEST_SHA256, KeyProperties.DIGEST_SHA384)
                .build()
            KeyPairGenerator.getInstance("EC", "AndroidKeyStore").apply {
                initialize(spec)
                generateKeyPair()
            }
        }
        val key = store.getKey(alias, null) as java.security.PrivateKey
        val cert = store.getCertificate(alias) as X509Certificate
        return object : X509KeyManager {
            override fun getClientAliases(t: String?, i: Array<out java.security.Principal>?) = null
            override fun chooseClientAlias(t: Array<out String>?, i: Array<out java.security.Principal>?, s: java.net.Socket?) = null
            override fun getServerAliases(t: String?, i: Array<out java.security.Principal>?) = if (t == "EC") arrayOf(alias) else null
            override fun chooseServerAlias(t: String?, i: Array<out java.security.Principal>?, s: java.net.Socket?) = if (t == "EC") alias else null
            override fun getPrivateKey(name: String?) = key
            override fun getCertificateChain(name: String?) = arrayOf(cert)
        }
}

internal class ControllerAccess(context: Context) {
    private val prefs = context.getSharedPreferences("controllers", Context.MODE_PRIVATE)
    private val random = SecureRandom()
    private val main = Handler(Looper.getMainLooper())
    private var invitationUntil = 0L
    private var nextRequest = 0L
    private var pending: Challenge? = null
    private var fingerprint = ""
    data class Challenge(val name: String, val mouse: String, val ticket: String,
                         val code: String, val check: String, val deadline: Long, var attempts: Int = 3)
    data class Device(val key: String, val name: String, val mouse: String, val since: Long)

    var onChange: (() -> Unit)? = null
    private fun changed() { main.post { onChange?.invoke() } }
    private fun hash(bytes: ByteArray) = MessageDigest.getInstance("SHA-256")
        .digest(bytes).joinToString("") { "%02X".format(it) }
    private fun secret() = android.util.Base64.encodeToString(ByteArray(32).also(random::nextBytes),
        android.util.Base64.NO_WRAP or android.util.Base64.URL_SAFE or android.util.Base64.NO_PADDING)

    fun tls(): SSLServerSocketFactory {
        val key = serverKey("stream-receiver-v2")
        fingerprint = hash(key.getCertificateChain("stream-receiver-v2").first().encoded).take(8)
        return SSLContext.getInstance("TLS").apply { init(arrayOf(key), null, null) }.serverSocketFactory
    }

    @Synchronized fun devices() = prefs.all.map { (key, raw) ->
        val data = JSONObject(raw as String)
        Device(key, data.getString("name"), data.optString("mouse"), data.getLong("since"))
    }.sortedByDescending { it.since }

    @Synchronized fun remove(device: Device): Boolean {
        if (!prefs.edit().remove(device.key).commit()) return false
        changed()
        return true
    }

    fun active(device: Device) = prefs.contains(device.key)

    fun accepts(header: String?): Boolean {
        if (header == null || !header.startsWith("Bearer ") || header.length != 50) return false
        return prefs.contains(hash(header.substring(7).toByteArray()))
    }

    @Synchronized fun invite(): Boolean {
        val now = SystemClock.elapsedRealtime()
        if (!ReceiverService.screenVisible || !ReceiverService.running ||
            now < nextRequest || challenge() != null) return false
        invitationUntil = now + 120000L
        val deadline = invitationUntil
        changed()
        main.postDelayed({ synchronized(this) { if (invitationUntil == deadline) cancel() } }, 120000L)
        return true
    }

    @Synchronized fun waiting() = ReceiverService.screenVisible && ReceiverService.running &&
        SystemClock.elapsedRealtime() < invitationUntil

    @Synchronized fun challenge() = pending?.takeIf {
        ReceiverService.screenVisible && SystemClock.elapsedRealtime() < it.deadline
    }

    @Synchronized fun cancel() {
        invitationUntil = 0L
        pending = null
        changed()
    }

    @Synchronized fun begin(input: JSONObject): JSONObject {
        val now = SystemClock.elapsedRealtime()
        check(waiting()) { "Select Pair device on the TV first." }
        check(challenge() == null && now >= nextRequest) { "A pairing request is active. Cancel it on the TV or wait." }
        check(prefs.all.size < 100) { "Remove an unused device in TV settings." }
        val name = input.getString("name").filter { it.isLetterOrDigit() || it in " ._()-" }.trim().take(44)
        require(name.isNotBlank())
        val mouse = input.optString("mouse")
        require(mouse.isEmpty() || mouse.matches(Regex("[A-F0-9]{64}")))
        val ticket = secret()
        val item = Challenge(name, mouse, ticket, random.nextInt(1000000).toString().padStart(6,'0'),
            fingerprint, now + 120000)
        invitationUntil = 0L
        pending = item
        nextRequest = now + 5000
        changed()
        main.postDelayed({ synchronized(this) { if (pending === item) cancel() } }, 120000)
        return JSONObject().put("ok",true).put("ticket",ticket)
    }

    @Synchronized fun finish(input: JSONObject): JSONObject {
        val item = challenge()
        check(item != null && input.optString("ticket") == item.ticket) { "Code expired or cancelled. Request a new code." }
        if (!MessageDigest.isEqual(item.code.toByteArray(),input.optString("code").toByteArray())) {
            if (--item.attempts == 0) {
                nextRequest = SystemClock.elapsedRealtime() + 30000
                cancel()
                error("Too many attempts. Try again in 30 seconds.")
            }
            error("Incorrect code. "+item.attempts+" attempts left.")
        }
        val token = secret()
        val data = JSONObject().put("name",item.name).put("mouse",item.mouse).put("since",System.currentTimeMillis())
        check(prefs.edit().putString(hash(token.toByteArray()),data.toString()).commit()) { "Could not save device." }
        cancel()
        return JSONObject().put("ok",true).put("token",token)
    }

    companion object {
        @Volatile private var instance: ControllerAccess? = null
        @Synchronized fun get(ctx: Context) = instance ?: ControllerAccess(ctx.applicationContext).also { instance = it }
    }
}

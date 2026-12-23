package com.example.streamtv

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import java.net.InetAddress
import java.net.Socket

// Use the kernel's peer and local addresses, never forwarded HTTP headers.
internal object ReceiverNetwork {
    fun current(context: Context): Lan? = runCatching {
        val cm = context.getSystemService(ConnectivityManager::class.java)
        val network = cm.activeNetwork ?: return null
        val caps = cm.getNetworkCapabilities(network) ?: return null
        if (!caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN) ||
            !(caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
              caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET))) return null
        val link = cm.getLinkProperties(network)?.linkAddresses?.firstOrNull {
            it.address is java.net.Inet4Address && it.address.isSiteLocalAddress && it.prefixLength in 1..32
        } ?: return null
        Lan(network, link.address, link.prefixLength)
    }.getOrNull()

    data class Lan(val network: android.net.Network, val address: InetAddress, val prefix: Int) {
        fun accepts(socket: Socket): Boolean = socket.localAddress == address &&
            socket.inetAddress.isSiteLocalAddress && sameSubnet(address, socket.inetAddress, prefix)
    }

    internal fun sameSubnet(local: InetAddress, peer: InetAddress, prefix: Int): Boolean {
        if (peer.isAnyLocalAddress || peer.isLoopbackAddress || peer.isMulticastAddress) return false
        val a = local.address
        val b = peer.address
        if (a.size != b.size || prefix !in 1..(a.size * 8)) return false
        for (i in a.indices) {
            val bits = (prefix - 8 * i).coerceIn(0, 8)
            if (bits == 0) break
            val mask = (0xff shl (8 - bits)) and 0xff
            if (((a[i].toInt() xor b[i].toInt()) and mask) != 0) return false
        }
        return true
    }
}

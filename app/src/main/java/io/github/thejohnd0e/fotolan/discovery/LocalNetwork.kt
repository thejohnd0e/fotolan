package io.github.thejohnd0e.fotolan.discovery

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import java.net.Inet4Address
import java.net.InetAddress
import java.net.Socket

/** The home network: the device's own IPv4 address on it, and the network to send the search through. */
class LocalLan(val address: InetAddress, val network: Network?)

/**
 * A VPN that does not let apps bypass it makes binding a socket to the LAN fail.
 * Then the search goes the usual way: such a VPN still sends LAN addresses past its tunnel when it
 * excludes the local network ("Bypass LAN"), and without that the LAN cannot be reached anyway.
 */
private fun canBind(network: Network): Boolean =
    runCatching { Socket().use { network.bindSocket(it) } }.isSuccess

/**
 * The Wi-Fi or Ethernet network the device is on, or null on mobile data or without a network.
 *
 * A VPN (WireGuard, a proxy client...) is the app's default network while it runs, with an address of its own
 * tunnel, so the default network is not asked: the LAN under it is found among all networks, and the
 * search is sent through it, past the VPN, where the VPN allows that.
 */
@Suppress("DEPRECATION") // allNetworks: the callback API would make this asynchronous for one look
fun localLan(context: Context): LocalLan? {
    val connectivity = context.getSystemService(ConnectivityManager::class.java) ?: return null
    val active = connectivity.activeNetwork
    val networks = connectivity.allNetworks.sortedByDescending { it == active }
    for (network in networks) {
        val capabilities = connectivity.getNetworkCapabilities(network) ?: continue
        if (capabilities.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) continue
        val lan = capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
            capabilities.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
        if (!lan) continue
        val address = connectivity.getLinkProperties(network)?.linkAddresses
            ?.map { it.address }
            ?.firstOrNull { it is Inet4Address && !it.isLoopbackAddress && !it.isLinkLocalAddress }
            ?: continue
        return LocalLan(address, network.takeIf(::canBind))
    }
    return null
}

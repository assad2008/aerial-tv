package app.orchard.tv.system

import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkAddress
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Build
import androidx.core.content.getSystemService
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress

/** The chosen network with its properties, from the same selection PhoneServer uses for its address. */
class LanPick(
    val network: Network,
    val caps: NetworkCapabilities?,
    val link: LinkProperties,
    val ipv4: Inet4Address,
    val ipv4Link: LinkAddress?,
    val isCurrent: Boolean,
)

/**
 * Picks the reachable local physical network: a non-VPN Wi-Fi or Ethernet network that carries a
 * usable IPv4 address, preferring the default network, then any other physical network. VPN
 * tunnels, loopback, link-local, 0.0.0.0 and proxy benchmark addresses (198.18.0.0/15) are not a
 * home LAN address and never chosen. Shared by [PhoneServer.lanAddress] and Device Information so
 * both read the same network instead of stitching two interfaces together.
 */
object LanNetwork {
    fun isUsableIpv4(address: InetAddress?): Boolean {
        if (address !is Inet4Address) return false
        if (address.isLoopbackAddress || address.isLinkLocalAddress || address.isAnyLocalAddress) return false
        val b = address.address
        // 198.18.0.0/15: the range proxy apps put their tunnel in, never a home network.
        if ((b[0].toInt() and 0xff) == 198 && (b[1].toInt() and 0xfe) == 18) return false
        return true
    }

    fun isUsableIpv6(address: InetAddress?): Boolean =
        address is Inet6Address && !address.isLoopbackAddress && !address.isLinkLocalAddress && !address.isAnyLocalAddress

    private fun isPhysical(caps: NetworkCapabilities?): Boolean =
        caps != null && !caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) &&
            (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) || caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET))

    fun pick(context: Context): LanPick? {
        val cm = context.getSystemService<ConnectivityManager>() ?: return null
        val current = cm.currentNetwork()
        val networks = runCatching { cm.allNetworks.toList() }.getOrDefault(emptyList())
        val candidates = networks.mapNotNull { n ->
            val caps = runCatching { cm.getNetworkCapabilities(n) }.getOrNull() ?: return@mapNotNull null
            if (!isPhysical(caps)) return@mapNotNull null
            val link = runCatching { cm.getLinkProperties(n) }.getOrNull() ?: return@mapNotNull null
            Triple(n, caps, link)
        }.sortedByDescending { it.first == current }
        // The default network itself may be physical while missing from allNetworks on old firmwares.
        val withCurrent = if (candidates.none { it.first == current }) {
            val caps = runCatching { cm.getNetworkCapabilities(current) }.getOrNull()
            val link = current?.let { runCatching { cm.getLinkProperties(it) }.getOrNull() }
            if (current != null && isPhysical(caps) && link != null) candidates + Triple(current, caps, link) else candidates
        } else candidates
        for ((network, caps, link) in withCurrent) {
            val addr = link.linkAddresses.firstOrNull { isUsableIpv4(it.address) } ?: continue
            val v4 = addr.address as Inet4Address
            return LanPick(network, caps, link, v4, addr, network == current)
        }
        return null
    }

    /** The LAN IPv4 address for the phone page, unchanged in behaviour from PhoneServer's old picker. */
    fun primaryIpv4(context: Context): String? = pick(context)?.ipv4?.hostAddress
}

package com.metrolist.shared.deviceconnect

import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface

internal actual fun getLocalIpV4Addresses(): List<String> = deviceConnectLanIpv4Addresses().mapNotNull { it.hostAddress }

fun getAvailableSyncEndpoints(port: Int = 8765): List<String> =
    deviceConnectLanIpv4Addresses()
        .mapNotNull { it.hostAddress }
        .sortedByDescending(::isTailscaleIpv4Host)
        .map { "http://$it:$port" }

internal fun isTailscaleIpv4Host(host: String): Boolean {
    val parts = host.split('.')
    if (parts.size != 4) return false
    val first = parts[0].toIntOrNull() ?: return false
    val second = parts[1].toIntOrNull() ?: return false
    return first == 100 && second in 64..127
}

internal fun isTailscaleAddress(address: InetAddress): Boolean {
    val bytes = address.address
    if (bytes.size == 4) {
        val first = bytes[0].toInt() and 0xFF
        val second = bytes[1].toInt() and 0xFF
        return first == 100 && second in 64..127
    }
    if (bytes.size == 16) {
        return (bytes[0].toInt() and 0xFF) == 0xfd &&
            (bytes[1].toInt() and 0xFF) == 0x7a &&
            (bytes[2].toInt() and 0xFF) == 0x11 &&
            (bytes[3].toInt() and 0xFF) == 0x5c &&
            (bytes[4].toInt() and 0xFF) == 0xa1 &&
            (bytes[5].toInt() and 0xFF) == 0xe0
    }
    return false
}

internal fun isDeviceConnectLanIpv4(address: Inet4Address): Boolean =
    !address.isLoopbackAddress && !address.isLinkLocalAddress &&
        (address.isSiteLocalAddress || isDeviceConnectLanHost(address.hostAddress.orEmpty()))

internal fun deviceConnectLanIpv4Addresses(): List<Inet4Address> = deviceConnectLanAddresses().filterIsInstance<Inet4Address>()

internal fun isDeviceConnectLanAddress(address: InetAddress): Boolean =
    !address.isLoopbackAddress && !address.isMulticastAddress && isDeviceConnectLanHost(address.hostAddress.orEmpty())

internal fun isTailscaleIpv4(address: InetAddress): Boolean {
    val ipv4 = address as? Inet4Address ?: return false
    val b = ipv4.address
    if (b.size != 4) return false
    val first = b[0].toInt() and 0xFF
    val second = b[1].toInt() and 0xFF
    // Tailscale CGNAT range: 100.64.0.0/10
    return first == 100 && second in 64..127
}

internal fun isTailscaleInterface(
    name: String,
    displayName: String = name,
): Boolean {
    val normalized = name.lowercase()
    val display = displayName.lowercase()
    return normalized.startsWith("tailscale") || display.contains("tailscale")
}

internal fun isTailscaleNetworkInterface(iface: NetworkInterface): Boolean {
    if (isTailscaleInterface(iface.name, iface.displayName.orEmpty())) return true
    val normalized = iface.name.lowercase()
    if (!normalized.startsWith("tun") && !normalized.startsWith("utun")) return false
    return runCatching {
        iface.inetAddresses.toList().any(::isTailscaleIpv4)
    }.getOrDefault(false)
}

internal fun deviceConnectLanAddresses(): List<InetAddress> =
    runCatching {
        deviceConnectLanInterfaces()
            .flatMap { it.inetAddresses.toList() }
            .filter(::isDeviceConnectLanAddress)
            .distinct()
            .sortedBy { it.hostAddress }
    }.getOrDefault(emptyList())

internal fun deviceConnectLanInterfaces(): List<NetworkInterface> =
    runCatching {
        NetworkInterface
            .getNetworkInterfaces()
            .toList()
            .filter {
                runCatching {
                    val isTailscale =
                        isTailscaleInterface(it.name, it.displayName.orEmpty()) ||
                            it.inetAddresses.toList().any(::isTailscaleAddress)
                    it.isUp &&
                        !it.isLoopback &&
                        !it.isVirtual &&
                        (!it.isPointToPoint || isTailscale) &&
                        (it.supportsMulticast() || isTailscale) &&
                        (isTailscale || isDeviceConnectLanInterfaceName(it.name, it.displayName.orEmpty()))
                }.getOrDefault(false)
            }
    }.getOrDefault(emptyList())

internal fun isDeviceConnectLanInterfaceName(
    name: String,
    displayName: String = name,
): Boolean {
    if (isTailscaleInterface(name, displayName)) return true
    val normalized = name.lowercase()
    return listOf("br-", "docker", "veth", "tun", "utun", "tap", "ppp", "vpn", "wg", "awdl", "llw", "anpi", "bridge")
        .none(normalized::startsWith) &&
        !Regex("^ap\\d").containsMatchIn(normalized) &&
        listOf("virtual", "vethernet", "hyper-v", "bluetooth", "wi-fi direct", "hosted network")
            .none { it in normalized || it in displayName.lowercase() }
}

internal fun isDeviceConnectAllowedClientAddress(value: String?): Boolean {
    val host = value?.substringBefore('%') ?: return false
    if (host.isEmpty() || host.any { !it.isDigit() && it !in ".:abcdefABCDEF" }) return false
    val address = runCatching { InetAddress.getByName(host) }.getOrNull() ?: return false
    val bytes = address.address
    val isUniqueLocalIpv6 = bytes.size == 16 && bytes.isNotEmpty() && bytes[0].toInt() and 0xfe == 0xfc
    return address.isLoopbackAddress || address.isLinkLocalAddress || address.isSiteLocalAddress || isUniqueLocalIpv6 ||
        isDeviceConnectLanHost(address.hostAddress.orEmpty())
}

package com.photocast.shared.security

import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.net.NetworkInterface

/**
 * Validation stricte des adresses du réseau local.
 * Refuse toute adresse publique (Internet).
 */
object LocalNetworkValidator {

  fun isLocalAddress(address: InetAddress, allowLoopback: Boolean = false): Boolean {
    if (address.isLoopbackAddress) return allowLoopback
    if (address.isAnyLocalAddress || address.isMulticastAddress) return false
    if (address.isSiteLocalAddress || address.isLinkLocalAddress) return true

    return when (address) {
      is Inet4Address -> {
        val b = address.address
        val first = b[0].toInt() and 0xFF
        val second = b[1].toInt() and 0xFF
        // RFC1918 : 10/8, 172.16/12, 192.168/16 + link-local 169.254/16
        (first == 10) ||
          (first == 172 && second in 16..31) ||
          (first == 192 && second == 168) ||
          (first == 169 && second == 254)
      }
      is Inet6Address -> {
        val b = address.address
        val first = b[0].toInt() and 0xFF
        // ULA fc00::/7 ou link-local fe80::/10
        (first and 0xFE) == 0xFC || (first == 0xFE && (b[1].toInt() and 0xC0) == 0x80)
      }
      else -> false
    }
  }

  /**
   * Parse une saisie utilisateur de type "192.168.1.42" ou "192.168.1.42:8443".
   */
  fun parseHostAndPort(input: String, defaultPort: Int): Pair<String, Int>? {
    val trimmed = input.trim()
    if (trimmed.isEmpty()) return null

    val hostPart: String
    val portPart: Int
    val lastColon = trimmed.lastIndexOf(':')
    if (lastColon > 0 && trimmed.indexOf(':') == lastColon) {
      hostPart = trimmed.substring(0, lastColon).trim()
      portPart = trimmed.substring(lastColon + 1).trim().toIntOrNull() ?: return null
      if (portPart !in 1..65535) return null
    } else {
      hostPart = trimmed
      portPart = defaultPort
    }

    val numericIpv4 = Regex("^(\\d{1,3})\\.(\\d{1,3})\\.(\\d{1,3})\\.(\\d{1,3})$")
    val match = numericIpv4.matchEntire(hostPart) ?: return null
    val octets = match.groupValues.drop(1).map { it.toIntOrNull() ?: return null }
    if (octets.any { it !in 0..255 }) return null

    val addr = InetAddress.getByName(hostPart)
    if (!isLocalAddress(addr, allowLoopback = false)) return null
    return hostPart to portPart
  }

  /**
   * Retourne la première adresse IPv4 locale active (hors loopback/interface virtuelle).
   */
  fun findLocalIpv4Address(): String? {
    return runCatching {
      val interfaces = NetworkInterface.getNetworkInterfaces() ?: return null
      val candidates = mutableListOf<String>()
      while (interfaces.hasMoreElements()) {
        val iface = interfaces.nextElement()
        if (!iface.isUp || iface.isLoopback || iface.isVirtual) continue
        val addrs = iface.inetAddresses
        while (addrs.hasMoreElements()) {
          val addr = addrs.nextElement()
          if (addr is Inet4Address && isLocalAddress(addr, allowLoopback = false)) {
            val host = addr.hostAddress ?: continue
            if (iface.name.startsWith("wlan") || iface.name.startsWith("eth")) {
              return host
            }
            candidates.add(host)
          }
        }
      }
      candidates.firstOrNull()
    }.getOrNull()
  }

  /**
   * Normalise une adresse IP retournée par un socket Java dual-stack :
   * - supprime le préfixe IPv4-mapped IPv6 (ex. "::ffff:192.168.1.42" -> "192.168.1.42"),
   * - supprime l'identifiant d'interface IPv6 ("%wlan0"),
   * - supprime d'éventuels crochets "[...]".
   */
  fun normalizeIpHost(rawHost: String): String {
    var host = rawHost.trim()
    if (host.startsWith("[") && host.endsWith("]")) {
      host = host.substring(1, host.length - 1)
    }
    val pctIndex = host.indexOf('%')
    if (pctIndex >= 0) {
      host = host.substring(0, pctIndex)
    }
    if (host.startsWith("::ffff:", ignoreCase = true)) {
      val ipv4 = host.substring(7)
      if (ipv4.contains('.')) {
        return ipv4
      }
    }
    return host
  }

  /**
   * Formate une adresse IP pour une URL HTTP/HTTPS/WS (encadre une IPv6 nue par [...]).
   */
  fun formatUrlHost(rawHost: String): String {
    val normalized = normalizeIpHost(rawHost)
    return if (normalized.contains(':') && !normalized.startsWith("[")) {
      "[$normalized]"
    } else {
      normalized
    }
  }
}

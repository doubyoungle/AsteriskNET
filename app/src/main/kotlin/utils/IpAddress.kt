// Copyright 2026, AsteriskNET contributors
// SPDX-License-Identifier: GPL-3.0

package utils

private val Ipv6HextetRegex = Regex("[0-9A-Fa-f]{1,4}")

/** Strict dotted-quad validation: four decimal octets, no leading zeros. */
internal fun isIpv4Address(address: String): Boolean {
    val octets = address.split(".")
    return octets.size == 4 && octets.all { octet ->
        octet.isNotEmpty() &&
            octet.all(Char::isDigit) &&
            (octet == "0" || !octet.startsWith('0')) &&
            octet.toIntOrNull()?.let { it in 0..255 } == true
    }
}

/** Accepts compressed, uncompressed, zone-scoped and IPv4-embedded IPv6 addresses. */
internal fun isIpv6Address(address: String): Boolean {
    if (address.isBlank()) return false
    val zoneSeparator = address.indexOf('%')
    val withoutZone = if (zoneSeparator >= 0) {
        if (
            zoneSeparator == 0 ||
            zoneSeparator == address.lastIndex ||
            address.indexOf('%', zoneSeparator + 1) >= 0
        ) {
            return false
        }
        address.substring(0, zoneSeparator)
    } else {
        address
    }
    val normalized = if ('.' in withoutZone) {
        val separator = withoutZone.lastIndexOf(':')
        if (separator < 0 || !isIpv4Address(withoutZone.substring(separator + 1))) return false
        withoutZone.substring(0, separator + 1) + "0:0"
    } else {
        withoutZone
    }

    val compressedParts = normalized.split("::")
    if (compressedParts.size > 2) return false

    if (compressedParts.size == 1) {
        return parseIpv6Hextets(normalized)?.size == 8
    }

    val left = parseIpv6Hextets(compressedParts[0]) ?: return false
    val right = parseIpv6Hextets(compressedParts[1]) ?: return false
    return left.size + right.size < 8
}

private fun parseIpv6Hextets(section: String): List<String>? {
    if (section.isEmpty()) return emptyList()
    val hextets = section.split(":")
    if (hextets.any { it.isEmpty() || !Ipv6HextetRegex.matches(it) }) {
        return null
    }
    return hextets
}

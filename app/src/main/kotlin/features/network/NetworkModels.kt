// Copyright 2026, AsteriskNET contributors
// SPDX-License-Identifier: GPL-3.0

package features.network

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import utils.isIpv4Address
import utils.isIpv6Address

internal enum class AddressFamily {
    Ipv4,
    Ipv6,
}

internal enum class NetworkTransport {
    None,
    Wifi,
    Cellular,
    Ethernet,
    Bluetooth,
    Vpn,
    Other,
}

internal data class LocalNetworkSnapshot(
    val transport: NetworkTransport = NetworkTransport.None,
    val networkAvailable: Boolean = false,
    val internetValidated: Boolean = false,
    val interfaceName: String = "",
    val ipv4Addresses: List<String> = emptyList(),
    val ipv6Addresses: List<String> = emptyList(),
    val gateways: List<String> = emptyList(),
    val dnsServers: List<String> = emptyList(),
    val updatedAtMillis: Long = 0L,
)

internal enum class ProbeTarget {
    General,
    Cloudflare,
}

internal data class PublicProbeEndpoint(
    val family: AddressFamily,
    val target: ProbeTarget = ProbeTarget.General,
    val url: String,
    val host: String,
)

internal enum class PublicProbeError {
    Timeout,
    Network,
    InvalidResponse,
    Unavailable,
}

internal sealed interface PublicProbeAttempt {
    data class Success(
        val address: String,
        val durationMillis: Long,
        val country: String = "",
        val countryCode: String = "",
        val region: String = "",
        val city: String = "",
        val isp: String = "",
        val asn: String = "",
        val colo: String = "",
        val warp: String = "",
    ) : PublicProbeAttempt

    data class Failure(
        val error: PublicProbeError,
        val message: String,
    ) : PublicProbeAttempt
}

internal data class PublicAddressProbeResult(
    val address: String = "",
    val durationMillis: Long? = null,
    val error: PublicProbeError? = null,
    val errorMessage: String = "",
    val country: String = "",
    val countryCode: String = "",
    val region: String = "",
    val city: String = "",
    val isp: String = "",
    val asn: String = "",
    val colo: String = "",
    val warp: String = "",
) {
    fun locationSummary(coloLabel: String): String {
        val parts = mutableListOf<String>()
        if (country.isNotBlank()) parts += country
        val regionAndCity = listOf(region, city)
            .filter { it.isNotBlank() && !it.equals(country, ignoreCase = true) }
            .distinct()
            .joinToString(" ")
        if (regionAndCity.isNotBlank()) parts += regionAndCity
        if (colo.isNotBlank()) {
            parts += coloLabel
        }
        return parts.joinToString(" · ")
    }
}

internal data class PublicNetworkProbeState(
    val ipv4: PublicAddressProbeResult = PublicAddressProbeResult(),
    val ipv6: PublicAddressProbeResult = PublicAddressProbeResult(),
    val cloudflareIpv4: PublicAddressProbeResult = PublicAddressProbeResult(),
    val cloudflareIpv6: PublicAddressProbeResult = PublicAddressProbeResult(),
    val refreshingFamilies: List<AddressFamily> = emptyList(),
) {
    val refreshing: Boolean
        get() = refreshingFamilies.isNotEmpty()

    fun result(family: AddressFamily, target: ProbeTarget): PublicAddressProbeResult = when (family) {
        AddressFamily.Ipv4 -> if (target == ProbeTarget.General) ipv4 else cloudflareIpv4
        AddressFamily.Ipv6 -> if (target == ProbeTarget.General) ipv6 else cloudflareIpv6
    }
}

internal data class ParsedPublicProbeAddress(
    val address: String,
    val country: String = "",
    val countryCode: String = "",
    val region: String = "",
    val city: String = "",
    val isp: String = "",
    val colo: String = "",
    val warp: String = "",
    val asn: String = "",
)

internal fun countryCodeToEmoji(countryCode: String?): String {
    if (countryCode == null || countryCode.length != 2) return ""
    val code = countryCode.uppercase()
    if (!code.all { it in 'A'..'Z' }) return ""
    val firstChar = Character.codePointAt(code, 0) - 0x41 + 0x1F1E6
    val secondChar = Character.codePointAt(code, 1) - 0x41 + 0x1F1E6
    return String(Character.toChars(firstChar)) + String(Character.toChars(secondChar))
}

internal sealed interface PublicProbeParseOutcome {
    data class Success(val parsed: ParsedPublicProbeAddress) : PublicProbeParseOutcome
    data object FamilyUnavailable : PublicProbeParseOutcome
    data object Invalid : PublicProbeParseOutcome
}

/**
 * Parses the three response shapes the bundled endpoints can return:
 * Cloudflare `cdn-cgi/trace` key/value text, GeoJS-style JSON, and plain text.
 */
internal fun parsePublicProbeOutcome(
    body: String,
    family: AddressFamily,
    target: ProbeTarget = ProbeTarget.General,
): PublicProbeParseOutcome {
    val trimmed = body.trim()
    if (trimmed.isEmpty()) return PublicProbeParseOutcome.Invalid

    // 1. Cloudflare cdn-cgi/trace (key=value lines).
    if (trimmed.contains("fl=") || trimmed.contains("colo=") || target == ProbeTarget.Cloudflare) {
        val lines = trimmed.lineSequence().map(String::trim).filter { it.contains('=') }
        val map = lines.associate { line ->
            val key = line.substringBefore('=').trim()
            val value = line.substringAfter('=').trim()
            key to value
        }
        val rawIp = map["ip"]
        if (rawIp != null) {
            if (family.matches(rawIp)) {
                return PublicProbeParseOutcome.Success(
                    ParsedPublicProbeAddress(
                        address = rawIp,
                        countryCode = map["loc"].orEmpty(),
                        colo = map["colo"].orEmpty(),
                        warp = map["warp"].orEmpty(),
                    ),
                )
            }
            if (family.otherMatches(rawIp)) {
                return PublicProbeParseOutcome.FamilyUnavailable
            }
        }
    }

    // 2. JSON (GeoJS / ipinfo / ipify).
    if (trimmed.startsWith('{')) {
        return runCatching {
            val json = NetworkProbeJson.parseToJsonElement(trimmed).jsonObject
            val rawAddress = PublicAddressJsonKeys.firstNotNullOfOrNull { key ->
                json[key]?.jsonPrimitive?.contentOrNull?.trim()?.takeIf(String::isNotEmpty)
            } ?: return@runCatching PublicProbeParseOutcome.Invalid

            if (!family.matches(rawAddress)) {
                if (family.otherMatches(rawAddress)) {
                    return@runCatching PublicProbeParseOutcome.FamilyUnavailable
                }
                return@runCatching PublicProbeParseOutcome.Invalid
            }

            val country = json["country"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            val countryCode = (json["country_code"] ?: json["countryCode"])
                ?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            val region = (json["region"] ?: json["region_name"])?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            val city = json["city"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            val isp = (json["organization_name"] ?: json["organization"] ?: json["isp"] ?: json["org"])
                ?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            val asn = (json["asn"] as? JsonPrimitive)?.contentOrNull?.toUIntOrNull()
                ?.let { "AS$it" }.orEmpty()

            PublicProbeParseOutcome.Success(
                ParsedPublicProbeAddress(
                    address = rawAddress,
                    country = country,
                    countryCode = countryCode,
                    region = region,
                    city = city,
                    isp = isp,
                    asn = asn,
                ),
            )
        }.getOrDefault(PublicProbeParseOutcome.Invalid)
    }

    // 3. Plain text single address.
    val rawAddress = trimmed.lineSequence().map(String::trim).firstOrNull(String::isNotEmpty)
        ?: return PublicProbeParseOutcome.Invalid
    if (family.matches(rawAddress)) {
        return PublicProbeParseOutcome.Success(ParsedPublicProbeAddress(address = rawAddress))
    }
    if (family.otherMatches(rawAddress)) {
        return PublicProbeParseOutcome.FamilyUnavailable
    }
    return PublicProbeParseOutcome.Invalid
}

private fun AddressFamily.matches(address: String): Boolean = when (this) {
    AddressFamily.Ipv4 -> isIpv4Address(address)
    AddressFamily.Ipv6 -> isIpv6Address(address)
}

private fun AddressFamily.otherMatches(address: String): Boolean = when (this) {
    AddressFamily.Ipv4 -> isIpv6Address(address)
    AddressFamily.Ipv6 -> isIpv4Address(address)
}

internal data class PublicProbeBatch(
    val ipv4: PublicProbeAttempt,
    val ipv6: PublicProbeAttempt,
    val cloudflareIpv4: PublicProbeAttempt,
    val cloudflareIpv6: PublicProbeAttempt,
)

internal data class FamilyProbeBatch(
    val general: PublicProbeAttempt,
    val cloudflare: PublicProbeAttempt,
)

internal fun applyPublicProbeAttempts(batch: PublicProbeBatch): PublicNetworkProbeState =
    PublicNetworkProbeState(
        ipv4 = batch.ipv4.toResult(),
        ipv6 = batch.ipv6.toResult(),
        cloudflareIpv4 = batch.cloudflareIpv4.toResult(),
        cloudflareIpv6 = batch.cloudflareIpv6.toResult(),
    )

internal fun applyPublicProbeAttempt(
    previous: PublicNetworkProbeState,
    family: AddressFamily,
    batch: FamilyProbeBatch,
): PublicNetworkProbeState = when (family) {
    AddressFamily.Ipv4 -> previous.copy(
        ipv4 = batch.general.toResult(),
        cloudflareIpv4 = batch.cloudflare.toResult(),
        refreshingFamilies = emptyList(),
    )

    AddressFamily.Ipv6 -> previous.copy(
        ipv6 = batch.general.toResult(),
        cloudflareIpv6 = batch.cloudflare.toResult(),
        refreshingFamilies = emptyList(),
    )
}

internal fun PublicProbeAttempt.toResult(): PublicAddressProbeResult =
    when (this) {
        is PublicProbeAttempt.Success -> PublicAddressProbeResult(
            address = address,
            durationMillis = durationMillis,
            country = country,
            countryCode = countryCode,
            region = region,
            city = city,
            isp = isp,
            asn = asn,
            colo = colo,
            warp = warp,
        )

        is PublicProbeAttempt.Failure -> PublicAddressProbeResult(
            error = error,
            errorMessage = message,
        )
    }

internal val DefaultPublicProbeEndpoints = listOf(
    PublicProbeEndpoint(
        family = AddressFamily.Ipv4,
        target = ProbeTarget.General,
        url = "https://ipv4.geojs.io/v1/ip/geo.json",
        host = "ipv4.geojs.io",
    ),
    PublicProbeEndpoint(
        family = AddressFamily.Ipv6,
        target = ProbeTarget.General,
        url = "https://ipv6.geojs.io/v1/ip/geo.json",
        host = "ipv6.geojs.io",
    ),
    PublicProbeEndpoint(
        family = AddressFamily.Ipv4,
        target = ProbeTarget.Cloudflare,
        url = "https://ipv4.icanhazip.com/cdn-cgi/trace",
        host = "ipv4.icanhazip.com",
    ),
    PublicProbeEndpoint(
        family = AddressFamily.Ipv6,
        target = ProbeTarget.Cloudflare,
        url = "https://ipv6.icanhazip.com/cdn-cgi/trace",
        host = "ipv6.icanhazip.com",
    ),
)

private val NetworkProbeJson = Json { ignoreUnknownKeys = true }
private val PublicAddressJsonKeys = listOf("ip", "query", "address")

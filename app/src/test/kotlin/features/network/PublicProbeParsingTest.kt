// Copyright 2026, AsteriskNET contributors
// SPDX-License-Identifier: GPL-3.0

package features.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PublicProbeParsingTest {
    @Test
    fun parsesGeojsJson() {
        val body = """
            {
              "ip": "203.0.113.7",
              "country": "Japan",
              "country_code": "JP",
              "region": "Tokyo",
              "city": "Shinjuku",
              "organization_name": "Example ISP",
              "asn": 2516
            }
        """.trimIndent()

        val outcome = parsePublicProbeOutcome(body, AddressFamily.Ipv4)

        assertTrue(outcome is PublicProbeParseOutcome.Success)
        val parsed = (outcome as PublicProbeParseOutcome.Success).parsed
        assertEquals("203.0.113.7", parsed.address)
        assertEquals("Japan", parsed.country)
        assertEquals("JP", parsed.countryCode)
        assertEquals("Tokyo", parsed.region)
        assertEquals("Shinjuku", parsed.city)
        assertEquals("Example ISP", parsed.isp)
        assertEquals("AS2516", parsed.asn)
    }

    @Test
    fun parsesCloudflareTrace() {
        val body = """
            fl=1f2
            h=ipv4.icanhazip.com
            ip=198.51.100.9
            ts=1765000000.1
            visit_scheme=https
            colo=NRT
            loc=JP
            warp=on
        """.trimIndent()

        val outcome = parsePublicProbeOutcome(body, AddressFamily.Ipv4, ProbeTarget.Cloudflare)

        assertTrue(outcome is PublicProbeParseOutcome.Success)
        val parsed = (outcome as PublicProbeParseOutcome.Success).parsed
        assertEquals("198.51.100.9", parsed.address)
        assertEquals("JP", parsed.countryCode)
        assertEquals("NRT", parsed.colo)
        assertEquals("on", parsed.warp)
    }

    @Test
    fun parsesPlainTextAddress() {
        val outcome = parsePublicProbeOutcome("2001:db8::1\n", AddressFamily.Ipv6)

        assertTrue(outcome is PublicProbeParseOutcome.Success)
        assertEquals("2001:db8::1", (outcome as PublicProbeParseOutcome.Success).parsed.address)
    }

    @Test
    fun reportsFamilyUnavailableWhenEndpointAnswersWithOtherFamily() {
        val outcome = parsePublicProbeOutcome("203.0.113.7", AddressFamily.Ipv6)

        assertEquals(PublicProbeParseOutcome.FamilyUnavailable, outcome)
    }

    @Test
    fun reportsFamilyUnavailableForCloudflareTraceWithOtherFamily() {
        val body = "ip=203.0.113.7\nloc=JP\ncolo=NRT\n"

        val outcome = parsePublicProbeOutcome(body, AddressFamily.Ipv6, ProbeTarget.Cloudflare)

        assertEquals(PublicProbeParseOutcome.FamilyUnavailable, outcome)
    }

    @Test
    fun rejectsEmptyAndMalformedBodies() {
        assertEquals(
            PublicProbeParseOutcome.Invalid,
            parsePublicProbeOutcome("   ", AddressFamily.Ipv4),
        )
        assertEquals(
            PublicProbeParseOutcome.Invalid,
            parsePublicProbeOutcome("<html>blocked</html>", AddressFamily.Ipv4),
        )
        assertEquals(
            PublicProbeParseOutcome.Invalid,
            parsePublicProbeOutcome("""{"ip":"not-an-address"}""", AddressFamily.Ipv4),
        )
    }

    @Test
    fun locationSummaryJoinsNonBlankParts() {
        val result = PublicAddressProbeResult(
            address = "203.0.113.7",
            country = "Japan",
            countryCode = "JP",
            region = "Tokyo",
            city = "Tokyo",
            colo = "NRT",
        )

        assertEquals("Japan · Tokyo · Tokyo (NRT)", result.locationSummary("Tokyo (NRT)"))
    }

    @Test
    fun countryCodeToEmojiUsesRegionalIndicators() {
        assertEquals("\uD83C\uDDEF\uD83C\uDDF5", countryCodeToEmoji("jp"))
        assertEquals("", countryCodeToEmoji("J"))
        assertEquals("", countryCodeToEmoji("J1"))
        assertEquals("", countryCodeToEmoji(null))
    }
}

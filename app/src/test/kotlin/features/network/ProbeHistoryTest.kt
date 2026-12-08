// Copyright 2026, AsteriskNET contributors
// SPDX-License-Identifier: GPL-3.0

package features.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class ProbeHistoryTest {
    private fun entry(
        family: AddressFamily,
        address: String,
        observedAtMillis: Long = 1_000L,
    ) = ProbeHistoryEntry(
        observedAtMillis = observedAtMillis,
        family = family.name,
        source = ProbeTarget.General.name,
        address = address,
    )

    @Test
    fun appendsNewAddress() {
        val first = entry(AddressFamily.Ipv4, "203.0.113.7")

        assertEquals(listOf(first), appendProbeHistory(emptyList(), first))
    }

    @Test
    fun ignoresRepeatedAddressForSameFamily() {
        val entries = listOf(entry(AddressFamily.Ipv4, "203.0.113.7"))

        val result = appendProbeHistory(entries, entry(AddressFamily.Ipv4, "203.0.113.7", 2_000L))

        assertSame(entries, result)
    }

    @Test
    fun prependsChangedAddress() {
        val old = entry(AddressFamily.Ipv4, "203.0.113.7", 1_000L)
        val new = entry(AddressFamily.Ipv4, "198.51.100.9", 2_000L)

        val result = appendProbeHistory(listOf(old), new)

        assertEquals(listOf(new, old), result)
    }

    @Test
    fun keepsIndependentStreamPerFamily() {
        val ipv4 = entry(AddressFamily.Ipv4, "203.0.113.7", 1_000L)
        val ipv6 = entry(AddressFamily.Ipv6, "2001:db8::1", 2_000L)

        assertEquals(listOf(ipv6, ipv4), appendProbeHistory(listOf(ipv4), ipv6))
    }

    @Test
    fun ignoresBlankAddress() {
        val entries = listOf(entry(AddressFamily.Ipv4, "203.0.113.7"))

        val result = appendProbeHistory(entries, entry(AddressFamily.Ipv4, ""))

        assertSame(entries, result)
    }

    @Test
    fun capsStoredEntriesNewestFirst() {
        val entries = (1..4).map { index ->
            entry(AddressFamily.Ipv4, "203.0.113.$index", observedAtMillis = index.toLong())
        }
        val newest = entry(AddressFamily.Ipv4, "198.51.100.9", observedAtMillis = 99L)

        val result = appendProbeHistory(entries, newest, maxEntries = 3)

        assertEquals(3, result.size)
        assertEquals(newest, result.first())
    }
}

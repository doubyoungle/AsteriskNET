// Copyright 2026, AsteriskNET contributors
// SPDX-License-Identifier: GPL-3.0

package utils

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class IpAddressTest {
    @Test
    fun acceptsIpv4Addresses() {
        assertTrue(isIpv4Address("0.0.0.0"))
        assertTrue(isIpv4Address("192.168.1.1"))
        assertTrue(isIpv4Address("255.255.255.255"))
        assertTrue(isIpv4Address("203.0.113.7"))
    }

    @Test
    fun rejectsInvalidIpv4Addresses() {
        assertFalse(isIpv4Address(""))
        assertFalse(isIpv4Address("1.2.3"))
        assertFalse(isIpv4Address("1.2.3.4.5"))
        assertFalse(isIpv4Address("01.2.3.4"))
        assertFalse(isIpv4Address("256.1.1.1"))
        assertFalse(isIpv4Address("1.2.3.a"))
        assertFalse(isIpv4Address(" 1.2.3.4"))
    }

    @Test
    fun acceptsIpv6Addresses() {
        assertTrue(isIpv6Address("::1"))
        assertTrue(isIpv6Address("2001:db8::1"))
        assertTrue(isIpv6Address("2001:db8:0:0:0:0:2:1"))
        assertTrue(isIpv6Address("fe80::1%wlan0"))
        assertTrue(isIpv6Address("::ffff:192.0.2.1"))
        assertTrue(isIpv6Address("2001:db8::192.0.2.1"))
    }

    @Test
    fun rejectsInvalidIpv6Addresses() {
        assertFalse(isIpv6Address(""))
        assertFalse(isIpv6Address("2001:db8:::1"))
        assertFalse(isIpv6Address("2001:db8::1::2"))
        assertFalse(isIpv6Address("12345::1"))
        assertFalse(isIpv6Address("::1%"))
        assertFalse(isIpv6Address("%eth0"))
        assertFalse(isIpv6Address("1.2.3.4"))
        assertFalse(isIpv6Address("2001:db8::zz"))
    }
}

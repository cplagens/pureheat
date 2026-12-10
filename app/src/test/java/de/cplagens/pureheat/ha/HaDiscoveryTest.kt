/*
 * PureHeat – Copyright 2026 Christian Plagens
 * Licensed under the Apache License, Version 2.0 (see LICENSE.md).
 * SPDX-License-Identifier: Apache-2.0
 */
package de.cplagens.pureheat.ha

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HaDiscoveryTest {
    @Test
    fun prefersAnnouncedHttpsUrl() {
        val d = HaDiscovery.fromService(
            "Home", "192.168.1.5", 8123,
            mapOf(
                "location_name" to "My Home",
                "internal_url" to "http://192.168.1.5:8123",
                "external_url" to "https://ha.example.org/",
            ),
        )!!
        assertEquals("My Home", d.name)
        assertEquals("https://ha.example.org", d.url)
        assertTrue(d.announcedHttps)
    }

    @Test
    fun internalHttpsBeatsExternal() {
        val d = HaDiscovery.fromService(
            "Home", "h", 8123,
            mapOf("internal_url" to "https://ha.local:8443", "external_url" to "https://ha.example.org"),
        )!!
        assertEquals("https://ha.local:8443", d.url)
    }

    @Test
    fun httpOnlyFallsBackToHostAndPort() {
        val d = HaDiscovery.fromService("Home Assistant", "homeassistant.local.", 8123, mapOf("base_url" to "http://x:8123"))!!
        assertEquals("Home Assistant", d.name)
        assertEquals("https://homeassistant.local:8123", d.url)
        assertFalse(d.announcedHttps)
    }

    @Test
    fun ipv6AndDefaultPort() {
        assertEquals("https://[fe80::1]", HaDiscovery.fromService("x", "fe80::1%wlan0", 443, emptyMap())!!.url)
    }

    @Test
    fun noHostNoUrl() {
        assertNull(HaDiscovery.fromService("x", null, 8123, mapOf("internal_url" to "http://a")))
        assertNull(HaDiscovery.fromService("x", " ", 8123, mapOf("external_url" to "https://")))
    }

    @Test
    fun decodeAndMerge() {
        val txt = HaDiscovery.decodeTxt(mapOf("location_name" to "Haus".toByteArray(), "uuid" to null))
        assertEquals(mapOf("location_name" to "Haus"), txt)
        val a = HaDiscovered("A", "https://a", true)
        val list = HaDiscovery.merge(HaDiscovery.merge(emptyList(), a), a.copy(name = "dup"))
        assertEquals(listOf(a), list)
    }
}

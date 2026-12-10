/*
 * PureHeat – Copyright 2026 Christian Plagens
 * Licensed under the Apache License, Version 2.0 (see LICENSE.md).
 * SPDX-License-Identifier: Apache-2.0
 */
package de.cplagens.pureheat.ha

import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HaClientTest {

    @Test
    fun `url is normalised to an https base`() {
        assertEquals("https://ha.example.org/", HaClient.normalizeUrl(" ha.example.org ").toString())
        assertEquals("https://ha.example.org:8123/", HaClient.normalizeUrl("https://ha.example.org:8123/lovelace/0?x=1").toString())
        assertEquals("https://homeassistant.local/", HaClient.normalizeUrl("HTTPS://homeassistant.local").toString())
    }

    @Test
    fun `plain http and garbage are rejected`() {
        assertNull(HaClient.normalizeUrl("http://192.168.1.10:8123"))
        assertNull(HaClient.normalizeUrl(""))
        assertNull(HaClient.normalizeUrl("ftp://ha.example.org"))
        assertNull(HaClient.normalizeUrl("https://"))
    }

    @Test(expected = IllegalArgumentException::class)
    fun `client refuses http`() {
        HaClient("http://ha.example.org/".toHttpUrl(), "t")
    }

    @Test
    fun `only whitelisted services pass`() {
        HaClient.checkAllowed("climate", "set_temperature")
        HaClient.checkAllowed("homematicip_local", "get_schedule_profile")
        HaClient.checkAllowed("climate", "set_preset_mode") // only week_program_n, see HaWrites.presetMode
        val forbidden = listOf(
            "lock" to "unlock", "script" to "turn_on", "climate" to "turn_off", "homeassistant" to "restart",
            "homematicip_local" to "set_device_value", "homematicip_local" to "put_paramset",
        )
        for ((d, s) in forbidden) {
            val refused = runCatching { HaClient.checkAllowed(d, s) }.exceptionOrNull() is IllegalArgumentException
            assertEquals("$d.$s must be refused", true, refused)
        }
    }
}

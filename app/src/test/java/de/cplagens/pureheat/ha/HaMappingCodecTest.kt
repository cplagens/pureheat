/*
 * PureHeat – Copyright 2026 Christian Plagens
 * Licensed under the Apache License, Version 2.0 (see LICENSE.md).
 * SPDX-License-Identifier: Apache-2.0
 */
package de.cplagens.pureheat.ha

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HaMappingCodecTest {

    @Test
    fun `mapping survives a round trip`() {
        val mapping = HaMapping(
            rooms = listOf(
                HaRoom("000A1B2C3D4E5F:1", "Room A", circuits = listOf("001122334455AA:2", "001122334455AA:3")),
                HaRoom("000A1B2C3D4E60:1", "Room B"),
            ),
            outsideTemperature = "sensor.outside_temperature",
        )
        assertEquals(mapping, HaMappingCodec.decode(HaMappingCodec.encode(mapping)))
    }

    @Test
    fun `unknown keys and missing optionals are tolerated`() {
        val raw = """{"rooms":[{"climate":"X:1","label":"A","future":true}],"version":2}"""
        assertEquals(HaMapping(listOf(HaRoom("X:1", "A"))), HaMappingCodec.decode(raw))
    }

    @Test
    fun `missing, broken or empty mappings give null`() {
        assertNull(HaMappingCodec.decode(null))
        assertNull(HaMappingCodec.decode("{not json"))
        assertNull(HaMappingCodec.decode("""{"rooms":[{"label":"no climate"}]}"""))
        assertNull(HaMappingCodec.decode("""{"rooms":[]}"""))
    }
}

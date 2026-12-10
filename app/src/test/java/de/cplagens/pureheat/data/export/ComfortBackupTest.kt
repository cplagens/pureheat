/*
 * PureHeat – Copyright 2026 Christian Plagens
 * Licensed under the Apache License, Version 2.0 (see LICENSE.md).
 * SPDX-License-Identifier: Apache-2.0
 */
package de.cplagens.pureheat.data.export

import de.cplagens.pureheat.data.history.ComfortDayEntity
import de.cplagens.pureheat.data.history.ComfortWindowEntity
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ComfortBackupTest {
    private val days = listOf(
        ComfortDayEntity("r1", "MONDAY", 17.0),
        ComfortDayEntity("r1", "SUNDAY", 18.0),
        ComfortDayEntity("r2", "TUESDAY", 16.5),
    )
    private val windows = listOf(
        ComfortWindowEntity("r1", "MONDAY", 1080, 1380, 21.0),
        ComfortWindowEntity("r1", "MONDAY", 360, 480, 20.5),
        ComfortWindowEntity("r2", "TUESDAY", 420, 1320, 20.0),
    )
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    @Test
    fun roundTripThroughSettingsJson() {
        val backup = ComfortBackup.fromEntities(days, windows)
        val text = json.encodeToString(SettingsBackup.serializer(), SettingsBackup(comfort = backup))
        val parsed = json.decodeFromString(SettingsBackup.serializer(), text).comfort!!
        val (dayRows, windowRows) = ComfortBackup.toEntities(parsed)
        assertEquals(days.toSet(), dayRows.toSet())
        assertEquals(windows.toSet(), windowRows.toSet())
    }

    @Test
    fun oldExportWithoutComfortKeepsNull() {
        val parsed = json.decodeFromString(SettingsBackup.serializer(), """{"format":1,"roomOrder":["a"]}""")
        assertNull(parsed.comfort)
    }

    @Test
    fun invalidEntriesAreDropped() {
        val backup = mapOf(
            "r1" to mapOf(
                "MONDAY" to ComfortDayBackup(17.0, listOf(ComfortWindowBackup(600, 500, 21.0), ComfortWindowBackup(360, 480, 20.0))),
                "FUNDAY" to ComfortDayBackup(17.0),
                "FRIDAY" to ComfortDayBackup(),
            ),
            "" to mapOf("MONDAY" to ComfortDayBackup(17.0)),
        )
        val (dayRows, windowRows) = ComfortBackup.toEntities(backup)
        assertEquals(listOf(ComfortDayEntity("r1", "MONDAY", 17.0)), dayRows)
        assertEquals(listOf(ComfortWindowEntity("r1", "MONDAY", 360, 480, 20.0)), windowRows)
    }

    @Test
    fun noComfortGivesEmptyMap() {
        assertTrue(ComfortBackup.fromEntities(emptyList(), emptyList()).isEmpty())
    }
}

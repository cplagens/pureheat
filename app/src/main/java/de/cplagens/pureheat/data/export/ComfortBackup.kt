/*
 * PureHeat – Copyright 2026 Christian Plagens
 * Licensed under the Apache License, Version 2.0 (see LICENSE.md).
 * SPDX-License-Identifier: Apache-2.0
 */
package de.cplagens.pureheat.data.export

import de.cplagens.pureheat.data.comfort.ComfortDay
import de.cplagens.pureheat.data.comfort.ComfortRows
import de.cplagens.pureheat.data.comfort.ComfortWindow
import de.cplagens.pureheat.data.history.ComfortDayEntity
import de.cplagens.pureheat.data.history.ComfortWindowEntity
import de.cplagens.pureheat.hmip.Weekday
import kotlinx.serialization.Serializable

/** One comfort window in `settings.json` (minutes of the day, °C). */
@Serializable
data class ComfortWindowBackup(val start: Int = 0, val end: Int = 0, val temperature: Double = Double.NaN)

/** One comfort day in `settings.json`: setback temperature + windows. */
@Serializable
data class ComfortDayBackup(val ecoTemperature: Double = Double.NaN, val windows: List<ComfortWindowBackup> = emptyList())

/**
 * Step 6: comfort windows (`comfort_day` / `comfort_window`) ↔ the `comfort` map of
 * [SettingsBackup] (room id → weekday name → day). Pure Kotlin; both directions go through
 * [ComfortRows], so invalid windows and unknown weekdays are dropped like in the editor.
 */
object ComfortBackup {

    fun fromEntities(days: List<ComfortDayEntity>, windows: List<ComfortWindowEntity>): Map<String, Map<String, ComfortDayBackup>> {
        val windowsByRoom = windows.groupBy { it.roomId }
        return days.groupBy { it.roomId }.mapValues { (roomId, roomDays) ->
            ComfortRows.fromEntities(roomDays, windowsByRoom[roomId].orEmpty())
                .entries.associate { (weekday, day) ->
                    weekday.name to ComfortDayBackup(
                        day.ecoTemperature,
                        day.windows.map { ComfortWindowBackup(it.start, it.end, it.temperature) },
                    )
                }
        }.filterValues { it.isNotEmpty() }
    }

    fun toEntities(backup: Map<String, Map<String, ComfortDayBackup>>): Pair<List<ComfortDayEntity>, List<ComfortWindowEntity>> {
        val rows = backup.filterKeys { it.isNotBlank() }.map { (roomId, week) ->
            val days = week.mapNotNull { (name, day) ->
                val weekday = Weekday.entries.firstOrNull { it.name == name } ?: return@mapNotNull null
                if (!day.ecoTemperature.isFinite()) return@mapNotNull null
                weekday to ComfortDay(day.ecoTemperature, day.windows.map { ComfortWindow(it.start, it.end, it.temperature) })
            }.toMap()
            ComfortRows.toEntities(roomId, days)
        }
        return rows.flatMap { it.first } to rows.flatMap { it.second }
    }
}

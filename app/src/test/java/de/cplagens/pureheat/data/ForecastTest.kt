/*
 * PureHeat – Copyright 2026 Christian Plagens
 * Licensed under the Apache License, Version 2.0 (see LICENSE.md).
 * SPDX-License-Identifier: Apache-2.0
 */
package de.cplagens.pureheat.data

import de.cplagens.pureheat.hmip.GeoPoint
import de.cplagens.pureheat.hmip.HeatingStateParser
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ForecastTest {

    @Test
    fun parsesOpenMeteoHourly() {
        val body = """
            {"latitude":52.5,"longitude":13.4,"hourly_units":{"time":"unixtime","temperature_2m":"°C"},
             "hourly":{"time":[1793577600,1793581200,1793584800],"temperature_2m":[6.1,null,5.4],
                       "shortwave_radiation":[0.0,250.0]}}
        """.trimIndent()
        val hours = ForecastClient.parse(body)
        assertEquals(
            listOf(
                ForecastHour(1793577600_000L, 6.1, 0.0),
                ForecastHour(1793581200_000L, null, 250.0),
                ForecastHour(1793584800_000L, 5.4, null),
            ),
            hours,
        )
        assertEquals(listOf(1793577600_000L, 1793584800_000L), ForecastClient.forecastSamples(hours, 1).map { it.timestamp })
        // The radiation is the mean of the preceding hour, stored under that hour's start.
        val solar = ForecastClient.solarSamples(hours, 1)
        assertEquals(listOf(1793574000_000L to 0.0, 1793577600_000L to 250.0), solar.map { it.timestamp to it.radiation })
    }

    @Test
    fun pastDaysCloseTheGapSinceTheLastFetch() {
        val day = 24 * 3_600_000L
        assertEquals(ForecastClient.MAX_PAST_DAYS, ForecastClient.pastDaysFor(null, 100 * day))
        assertEquals(1, ForecastClient.pastDaysFor(100 * day - 6 * 3_600_000L, 100 * day))
        assertEquals(4, ForecastClient.pastDaysFor(97 * day, 100 * day))
        assertEquals(ForecastClient.MAX_PAST_DAYS, ForecastClient.pastDaysFor(0, 400 * day))
    }

    @Test
    fun missingHourlyGivesEmptyList() {
        assertEquals(emptyList<ForecastHour>(), ForecastClient.parse("""{"error":true,"reason":"x"}"""))
    }

    @Test
    fun locationIsRoundedToTwoDecimals() {
        assertEquals(GeoPoint(52.52, 13.41), GeoPoint.rounded(52.51834, 13.40621))
        assertNull(GeoPoint.rounded(0.0, 0.0))
        assertNull(GeoPoint.rounded(91.0, 13.0))
    }

    @Test
    fun parserReadsLocationStrings() {
        // Made-up coordinates; the cloud sends them as strings.
        val state = HeatingStateParser.parse(
            Json.parseToJsonElement(
                """{"home":{"location":{"city":"X","latitude":"52.51834","longitude":"13.40621"}},"devices":{},"groups":{}}""",
            ).jsonObject,
        )
        assertEquals(GeoPoint(52.52, 13.41), state.location)
    }
}

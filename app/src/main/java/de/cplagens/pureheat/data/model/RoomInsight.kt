/*
 * PureHeat – Copyright 2026 Christian Plagens
 * Licensed under the Apache License, Version 2.0 (see LICENSE.md).
 * SPDX-License-Identifier: Apache-2.0
 */
package de.cplagens.pureheat.data.model

import de.cplagens.pureheat.data.history.BathingDetector
import de.cplagens.pureheat.data.probe.ProbeScore
import de.cplagens.pureheat.data.room.RoomProperties

import de.cplagens.pureheat.data.history.HistoryAnalysis
import de.cplagens.pureheat.data.history.RoomSample
import de.cplagens.pureheat.data.history.WeatherSample
import de.cplagens.pureheat.data.history.WindowDetector
import de.cplagens.pureheat.data.history.WindowEvent

/** What the app has learned about one room, plus the inputs for its predictions. */
data class RoomInsight(
    val model: RoomModel,
    /** Setback/comfort temperature from the last 7 days of setpoints. */
    val levels: SetPointLevels?,
    /** Outside temperature used for the predictions: forecast mean of the next 12 h, else the last measurement. */
    val outside: Double?,
    /** True if [outside] comes from the forecast. */
    val outsideIsForecast: Boolean = false,
    /** Detected open-window times in the analysed history; excluded from the model. */
    val windowEvents: List<WindowEvent> = emptyList(),
    /** Adopted grey-box model (fitted over all data); null until the first weekly fit. */
    val greyBox: GreyBoxModel? = null,
    /** Probe-run scores of the last 14 days; null = no predictions yet. */
    val greyBoxScore: ProbeScore? = null,
    val physicsScore: ProbeScore? = null,
) {
    /** The model the app shows first ([ActiveModel.choose]). */
    val active: ActiveModel? get() = ActiveModel.choose(greyBox, model, greyBoxScore, physicsScore)

    /** Physics model: the setback period with the heating off, and how warm the room still is at its end. */
    val setback: SetbackPeriod?
        get() = if (levels == null || outside == null) null
        else SetbackPeriod.of(levels) { from, hours -> model.cooledAfter(from, hours, outside) }

    /** Physics model: back to comfort after the setback period, from where the room really is. */
    val heatUp: Prediction
        get() {
            val l = levels ?: return Prediction.Unknown
            val o = outside ?: return Prediction.Unknown
            val end = setback ?: return Prediction.Unknown
            return model.heatUp(end.endTemperature, l.comfort, o)
        }

    companion object {
        private const val LEVEL_WINDOW_MS = 7 * 24 * 3_600_000L

        /** [samples] and [weather] sorted by time; [samples] of all rooms. */
        fun forAllRooms(
            samples: List<RoomSample>,
            weather: List<WeatherSample>,
            now: Long,
            forecastOutside: Double? = null,
            /** What the user told about each room; rooms without windows get no window detection. */
            properties: Map<String, RoomProperties> = emptyMap(),
        ): Map<String, RoomInsight> {
            val outside = forecastOutside ?: weather.lastOrNull { it.outsideTemperature != null }?.outsideTemperature
            val outsideHumidity = WindowDetector.outsideHumidity(weather)
            return samples.groupBy { it.roomId }.mapValues { (id, s) ->
                val windows = if (properties[id]?.hasWindows == false) emptyList() else WindowDetector.detect(s, outsideHumidity)
                // An open window is not the room's normal heat loss, hot water not its heating: leave those times out.
                val clean = BathingDetector.withoutBathingTimes(WindowDetector.withoutWindowTimes(s, windows), BathingDetector.detect(s))
                RoomInsight(
                    model = RoomModelFitter.fit(HistoryAnalysis.phases(clean, weather)),
                    levels = SetPointLevels.from(s.filter { it.timestamp >= now - LEVEL_WINDOW_MS }),
                    outside = outside,
                    outsideIsForecast = forecastOutside != null,
                    windowEvents = windows,
                )
            }
        }
    }
}

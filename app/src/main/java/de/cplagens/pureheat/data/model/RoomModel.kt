/*
 * PureHeat – Copyright 2026 Christian Plagens
 * Licensed under the Apache License, Version 2.0 (see LICENSE.md).
 * SPDX-License-Identifier: Apache-2.0
 */
package de.cplagens.pureheat.data.model

import de.cplagens.pureheat.data.history.PhaseKind
import de.cplagens.pureheat.data.history.RoomSample
import de.cplagens.pureheat.data.history.ThermalPhase
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max

/**
 * First-order thermal model of one room (T = room, Tₐ = outside, times in hours):
 *
 * - valve closed: dT/dt = −k·(T − Tₐ)
 * - valve open:   dT/dt = P − k·(T − Tₐ), starting after a dead time d (screed)
 *
 * Learned from [ThermalPhase]s; pure Kotlin (no Android) so it can run on a Raspberry Pi later.
 */
data class RoomModel(
    /** Heat loss coefficient in 1/h, null until enough cooling phases were seen. */
    val k: Double?,
    /** Heating power in K/h, null until enough heating phases (and k) are known. */
    val power: Double?,
    /** Dead time between opening the valve and the room starting to warm up. */
    val deadTimeHours: Double?,
    val coolingPhases: Int,
    val heatingPhases: Int,
    /** Relative spread (IQR / median) of the k estimates; lower is more consistent. */
    val kSpread: Double?,
) {
    /** Enough observations to show predictions without a "lernt noch" caveat. */
    val confident: Boolean
        get() = k != null && power != null && coolingPhases >= MIN_PHASES && heatingPhases >= MIN_PHASES

    /**
     * Hours to heat from [from] to [to] at [outside], including the dead time.
     * [Prediction.Unreachable] if the heating can't overcome the heat loss at [to].
     */
    fun heatUp(from: Double, to: Double, outside: Double): Prediction {
        val k = k ?: return Prediction.Unknown
        val p = power ?: return Prediction.Unknown
        if (to <= from) return Prediction.Hours(0.0)
        val lossAtTarget = k * (to - outside)
        if (p <= lossAtTarget) return Prediction.Unreachable
        val hours = if (k < 1e-4) {
            (to - from) / p
        } else {
            ln((p - k * (from - outside)) / (p - lossAtTarget)) / k
        }
        return Prediction.Hours(hours + (deadTimeHours ?: 0.0))
    }

    /** Hours for the room to cool from [from] to [to] with the valve closed. */
    fun coolDown(from: Double, to: Double, outside: Double): Prediction {
        val k = k ?: return Prediction.Unknown
        if (to >= from) return Prediction.Hours(0.0)
        if (to <= outside) return Prediction.Unreachable
        return Prediction.Hours(ln((from - outside) / (to - outside)) / k)
    }

    /** Temperature after [hours] with the valve closed, starting at [from]; null without k. */
    fun cooledAfter(from: Double, hours: Double, outside: Double): Double? =
        k?.let { outside + (from - outside) * exp(-it * hours) }

    companion object {
        const val MIN_PHASES = 3
    }
}

sealed interface Prediction {
    data class Hours(val hours: Double) : Prediction
    /** Target can't be reached (too little heating power / below outside temperature). */
    data object Unreachable : Prediction
    /** Model doesn't know enough yet. */
    data object Unknown : Prediction
}

object RoomModelFitter {
    /** Cooling phases with a smaller indoor/outdoor difference are too noisy for k. */
    const val MIN_DELTA_T = 3.0

    /** Heating needs this long after the dead time to give a usable rate. */
    const val MIN_RESPONSE_HOURS = 0.75

    fun fit(phases: List<ThermalPhase>): RoomModel {
        val kEstimates = phases.filter { it.kind == PhaseKind.COOLING }.mapNotNull { p ->
            val out = p.meanOutside ?: return@mapNotNull null
            val delta = p.meanTemperature - out
            // A closed valve with rising temperature (towel radiator, sun, …) says nothing about loss.
            if (delta < MIN_DELTA_T || p.ratePerHour >= 0) return@mapNotNull null
            -p.ratePerHour / delta
        }
        val k = median(kEstimates)

        val heating = phases.filter { it.kind == PhaseKind.HEATING }
        val deadTimes = heating.mapNotNull { p -> p.responseStart?.let { (it - p.start) / 3_600_000.0 } }
        val pEstimates = if (k == null) emptyList() else heating.mapNotNull { p ->
            val out = p.meanOutside ?: return@mapNotNull null
            // Only the free heat-up: from the end of the dead time until the room nears its setpoint.
            val rs = p.responseStart ?: return@mapNotNull null
            val rsTemp = p.responseStartTemperature ?: return@mapNotNull null
            val he = p.heatUpEnd ?: return@mapNotNull null
            val heTemp = p.heatUpEndTemperature ?: return@mapNotNull null
            val hours = (he - rs) / 3_600_000.0
            if (hours < MIN_RESPONSE_HOURS) return@mapNotNull null
            val rate = (heTemp - rsTemp) / hours
            (rate + k * ((rsTemp + heTemp) / 2 - out)).takeIf { it > 0 }
        }

        return RoomModel(
            k = k,
            power = median(pEstimates),
            deadTimeHours = median(deadTimes),
            coolingPhases = kEstimates.size,
            heatingPhases = pEstimates.size,
            kSpread = spread(kEstimates),
        )
    }

    private fun median(xs: List<Double>): Double? {
        if (xs.isEmpty()) return null
        val s = xs.sorted()
        return if (s.size % 2 == 1) s[s.size / 2] else (s[s.size / 2 - 1] + s[s.size / 2]) / 2
    }

    private fun spread(xs: List<Double>): Double? {
        if (xs.size < 4) return null
        val s = xs.sorted()
        val q1 = s[s.size / 4]
        val q3 = s[(3 * s.size) / 4]
        val m = median(xs) ?: return null
        return if (m > 0) (q3 - q1) / m else null
    }
}

/**
 * Setback and comfort temperature of a room, derived from the recorded setpoints (so no
 * extra API calls for the profile): 10th and 90th percentile, which ignores short manual
 * changes. Null if there is no clear setback (difference < 1 K).
 *
 * The setback is not a temperature the room should reach: it switches the heating off (e.g. at
 * night with the bedroom window open) and is the floor below which it heats again so the night
 * doesn't get too cold – which is rarely reached (user 2026-12-09). [setbackHours] is the typical
 * length of one setback period, [setbackEndTemperature] the measured room temperature at its end
 * (the bedroom aired at night cools faster than the model, which leaves open windows out).
 */
data class SetPointLevels(
    val setback: Double,
    val comfort: Double,
    val setbackHours: Double? = null,
    /** Median measured temperature when the setback ends; null with fewer than [MIN_MEASURED_PERIODS]. */
    val setbackEndTemperature: Double? = null,
) {
    /** One complete setback period in the recorded data. */
    data class Period(val hours: Double, val endTemperature: Double?)

    companion object {
        /** Shorter dips (manual changes, short gaps in a profile) are not a setback period. */
        const val MIN_SETBACK_HOURS = 1.0
        /** Measured end temperature only from this many complete periods (about three nights). */
        const val MIN_MEASURED_PERIODS = 3
        private const val HOUR_MS = 3_600_000.0

        /** [samples] of one room, sorted by time. */
        fun from(samples: List<RoomSample>): SetPointLevels? {
            val sp = samples.mapNotNull { it.setPointTemperature }.sorted()
            if (sp.size < 8) return null
            val low = sp[(sp.size * 0.1).toInt()]
            val high = sp[((sp.size * 0.9).toInt()).coerceAtMost(sp.lastIndex)]
            if (high - low < 1.0) return null
            val periods = setbackPeriods(samples, low)
            val ends = periods.mapNotNull { it.endTemperature }
            return SetPointLevels(
                setback = low,
                comfort = high,
                setbackHours = median(periods.map { it.hours }),
                setbackEndTemperature = if (ends.size >= MIN_MEASURED_PERIODS) median(ends) else null,
            )
        }

        /**
         * The complete setback periods (setpoint within 0.5 K of [setback], at least [MIN_SETBACK_HOURS]);
         * periods cut off by the start or end of [samples] don't count. The end temperature is the
         * room temperature when the setpoint rises again.
         */
        fun setbackPeriods(samples: List<RoomSample>, setback: Double): List<Period> {
            val periods = mutableListOf<Period>()
            var runStart: Long? = null
            var wasLow: Boolean? = null
            for (sample in samples) {
                val low = (sample.setPointTemperature ?: continue) <= setback + 0.5
                if (low && wasLow == false) runStart = sample.timestamp
                if (!low && runStart != null) {
                    val hours = (sample.timestamp - runStart) / HOUR_MS
                    if (hours >= MIN_SETBACK_HOURS) periods += Period(hours, sample.actualTemperature)
                    runStart = null
                }
                wasLow = low
            }
            return periods
        }

        private fun median(xs: List<Double>): Double? {
            if (xs.isEmpty()) return null
            val s = xs.sorted()
            return if (s.size % 2 == 1) s[s.size / 2] else (s[s.size / 2 - 1] + s[s.size / 2]) / 2
        }
    }
}

/**
 * One setback period as it really goes: the heating is off for [hours] and the room cools from
 * comfort to [endTemperature] – the setback temperature only if the room actually gets that cold
 * (then the thermostat holds it). [measured]: the end temperature comes from the recorded
 * periods, not from the model.
 */
data class SetbackPeriod(val hours: Double, val endTemperature: Double, val measured: Boolean = false) {
    companion object {
        /**
         * The measured end temperature if there is one (it includes the aired nights the model leaves
         * out), else the model's: [cooledAfter] (from, hours) → temperature with the valve closed;
         * null if the model can't say.
         */
        fun of(levels: SetPointLevels, cooledAfter: (Double, Double) -> Double?): SetbackPeriod? {
            val hours = levels.setbackHours ?: return null
            levels.setbackEndTemperature?.let { return SetbackPeriod(hours, it, measured = true) }
            val end = cooledAfter(levels.comfort, hours) ?: return null
            return SetbackPeriod(hours, max(levels.setback, end).coerceAtMost(levels.comfort))
        }
    }
}

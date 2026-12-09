/*
 * PureHeat – Copyright 2026 Christian Plagens
 * Licensed under the Apache License, Version 2.0 (see LICENSE.md).
 * SPDX-License-Identifier: Apache-2.0
 */
package de.cplagens.pureheat.data.model

import de.cplagens.pureheat.data.probe.ProbeScore

/**
 * The model the room screens show first: the grey box in use (fitted over all data), else the
 * physics model once it is confident. The other one is only offered for comparison. Pure Kotlin.
 */
sealed interface ActiveModel {
    val isGreyBox: Boolean
    val params: SimParams

    /** Heat loss and heating power come from the data, not (only) from the starting values. */
    val measured: Boolean

    fun heatUp(from: Double, to: Double, outside: Double): Prediction
    fun cooledAfter(from: Double, hours: Double, outside: Double): Double?

    /** The setback period with this model: heating off, how warm the room still is at its end. */
    fun setback(levels: SetPointLevels, outside: Double): SetbackPeriod? =
        SetbackPeriod.of(levels) { from, hours -> cooledAfter(from, hours, outside) }

    /** Heat-up at the end of the setback period, from where the room really is (not from the setback temperature). */
    fun morningHeatUp(levels: SetPointLevels, outside: Double): Prediction =
        setback(levels, outside)?.let { heatUp(it.endTemperature, levels.comfort, outside) } ?: Prediction.Unknown

    data class Grey(val model: GreyBoxModel) : ActiveModel {
        override val isGreyBox = true
        override val params = SimParams.of(model)
        override val measured get() = model.kMeasured && model.powerMeasured

        override fun heatUp(from: Double, to: Double, outside: Double) = model.heatUp(from, to, outside)
        override fun cooledAfter(from: Double, hours: Double, outside: Double) = model.cooledAfter(from, hours, outside)
    }

    data class Physics(val model: RoomModel, override val params: SimParams) : ActiveModel {
        override val isGreyBox = false
        override val measured = true

        override fun heatUp(from: Double, to: Double, outside: Double) = model.heatUp(from, to, outside)
        override fun cooledAfter(from: Double, hours: Double, outside: Double) = model.cooledAfter(from, hours, outside)
    }

    companion object {
        /** Grey box first, unless the confident physics model is clearly better in the probe run. */
        fun choose(
            greyBox: GreyBoxModel?,
            physics: RoomModel,
            greyBoxScore: ProbeScore? = null,
            physicsScore: ProbeScore? = null,
        ): ActiveModel? {
            val phys = SimParams.of(physics)?.let { Physics(physics, it) }
            if (phys != null && physicsScore?.clearlyBetterThan(greyBoxScore) == true) return phys
            return greyBox?.let(::Grey) ?: phys
        }
    }
}

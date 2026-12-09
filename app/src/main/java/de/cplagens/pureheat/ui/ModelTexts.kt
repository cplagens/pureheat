/*
 * PureHeat – Copyright 2026 Christian Plagens
 * Licensed under the Apache License, Version 2.0 (see LICENSE.md).
 * SPDX-License-Identifier: Apache-2.0
 */
package de.cplagens.pureheat.ui

import android.content.Context
import de.cplagens.pureheat.R
import de.cplagens.pureheat.data.model.ActiveModel
import de.cplagens.pureheat.data.model.GreyBoxModel
import de.cplagens.pureheat.data.model.Prediction
import de.cplagens.pureheat.data.model.RoomInsight
import de.cplagens.pureheat.data.model.RoomModel
import de.cplagens.pureheat.data.model.SetPointLevels
import de.cplagens.pureheat.data.model.SetbackPeriod
import kotlin.math.roundToInt

/** Texts for model predictions, shared by the dashboard and the detail view. */
internal object ModelTexts {

    /**
     * One line for the room card, e.g. "15.0 → 24.0 °C in about 6 h 45 min · back to 15.0 °C in
     * about 16 h (at 7 °C outside)", or a "still learning" note; null if there is nothing to say.
     */
    fun summary(ctx: Context, insight: RoomInsight?): String? {
        insight ?: return null
        val m = insight.model
        if (!m.confident) {
            return ctx.getString(R.string.model_learning, m.heatingPhases, RoomModel.MIN_PHASES, m.coolingPhases, RoomModel.MIN_PHASES)
        }
        val levels = insight.levels ?: return ctx.getString(R.string.model_no_setback)
        val outside = insight.outside ?: return null
        return setbackLine(ctx, levels, outside, insight.outsideIsForecast, insight.setback, insight.heatUp)
    }

    /**
     * The setback only switches the heating off (user 2026-12-09): say how warm the room still is
     * at the end of the setback period and how long it then takes back to comfort.
     */
    private fun setbackLine(
        ctx: Context,
        levels: SetPointLevels,
        outside: Double,
        forecast: Boolean,
        period: SetbackPeriod?,
        heatUp: Prediction,
    ): String {
        period ?: return ctx.getString(R.string.model_setback_period_unknown, levels.setback)
        return ctx.getString(
            if (forecast) R.string.model_summary_night_forecast else R.string.model_summary_night,
            levels.setback,
            duration(ctx, period.hours),
            period.endTemperature,
            levels.comfort,
            phrase(ctx, heatUp, levels.comfort, outside),
            outside,
        )
    }

    /** Dashboard line from the model in use ([de.cplagens.pureheat.data.model.ActiveModel]): grey box first, else [summary]. */
    fun activeSummary(ctx: Context, insight: RoomInsight?): String? {
        val grey = insight?.greyBox?.takeIf { insight.active?.isGreyBox == true } ?: return summary(ctx, insight)
        if (insight.levels == null) return ctx.getString(R.string.model_no_setback)
        return greyBoxSummary(ctx, grey, insight)
    }

    /** Same line as [summary] with the grey-box model; no "still learning": it always has values. */
    fun greyBoxSummary(ctx: Context, model: GreyBoxModel, insight: RoomInsight): String? {
        val levels = insight.levels ?: return null
        val outside = insight.outside ?: return null
        val active = ActiveModel.Grey(model)
        return setbackLine(
            ctx, levels, outside, insight.outsideIsForecast,
            active.setback(levels, outside), active.morningHeatUp(levels, outside),
        )
    }

    /** "k: 0.031/h measured · P: 0.48 °C/h estimated · other sources: … · dead time: 2 h". */
    fun greyBoxParameters(ctx: Context, m: GreyBoxModel): String {
        val tag: (String, Boolean) -> String = { value, measured ->
            ctx.getString(if (measured) R.string.greybox_measured else R.string.greybox_estimated, value)
        }
        return ctx.getString(
            R.string.greybox_parameters,
            tag(ctx.getString(R.string.model_k, m.k), m.kMeasured),
            tag(ctx.getString(R.string.model_p, m.power), m.powerMeasured),
            tag(ctx.getString(R.string.greybox_gain, m.gain), m.gainMeasured),
            ctx.getString(R.string.duration_h, m.lagHours),
        )
    }

    /** "Sun: +0.30 °C/h at full sun (estimated)" (value per kW/m² = at ~1 kW/m²); null for versions fitted without sun. */
    fun greyBoxSolar(ctx: Context, m: GreyBoxModel): String? {
        if (m.prior.solarSd <= 0) return null
        val value = ctx.getString(R.string.greybox_solar_value, m.solar)
        val tagged = ctx.getString(
            if (m.solarMeasured) R.string.greybox_measured else R.string.greybox_estimated, value,
        )
        return ctx.getString(R.string.greybox_solar, tagged)
    }

    fun phrase(ctx: Context, p: Prediction, target: Double, outside: Double): String = when (p) {
        is Prediction.Hours -> ctx.getString(R.string.model_in_about, duration(ctx, p.hours))
        Prediction.Unreachable -> ctx.getString(R.string.model_unreachable, outside, target)
        Prediction.Unknown -> ctx.getString(R.string.model_unknown)
    }

    /** Rounded to 15 min: "45 min", "6 h", "6 h 45 min"; "over 24 h" beyond a day. */
    fun duration(ctx: Context, hours: Double): String {
        if (hours > 24) return ctx.getString(R.string.duration_over_day)
        val quarters = (hours * 4).roundToInt().coerceAtLeast(1)
        val h = quarters / 4
        val min = (quarters % 4) * 15
        return when {
            h == 0 -> ctx.getString(R.string.duration_min, min)
            min == 0 -> ctx.getString(R.string.duration_h, h)
            else -> ctx.getString(R.string.duration_h_min, h, min)
        }
    }
}

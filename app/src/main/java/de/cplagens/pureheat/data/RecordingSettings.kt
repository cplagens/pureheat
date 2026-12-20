/*
 * PureHeat – Copyright 2026 Christian Plagens
 * Licensed under the Apache License, Version 2.0 (see LICENSE.md).
 * SPDX-License-Identifier: Apache-2.0
 */
package de.cplagens.pureheat.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Background recording interval (minutes) while something is changing. Stable/night delays are
 * derived from it by [PollingPolicy]. Stored in SharedPreferences; default matches the original
 * fixed behaviour (15 min active).
 */
class RecordingSettings(context: Context) {
    private val prefs = context.getSharedPreferences("recording_settings", Context.MODE_PRIVATE)
    private val _activeMinutes = MutableStateFlow(load())
    val activeMinutes: StateFlow<Long> = _activeMinutes.asStateFlow()

    fun setActiveMinutes(minutes: Long) {
        val value = minutes.coerceIn(PollingPolicy.INTERVAL_OPTIONS.first(), PollingPolicy.INTERVAL_OPTIONS.last())
        prefs.edit().putLong(KEY_ACTIVE_MINUTES, value).apply()
        _activeMinutes.value = value
    }

    fun current(): Long = _activeMinutes.value

    private fun load(): Long {
        val stored = prefs.getLong(KEY_ACTIVE_MINUTES, PollingPolicy.DEFAULT_ACTIVE_MINUTES)
        return if (stored in PollingPolicy.INTERVAL_OPTIONS) stored else PollingPolicy.DEFAULT_ACTIVE_MINUTES
    }

    private companion object {
        const val KEY_ACTIVE_MINUTES = "active_minutes"
    }
}

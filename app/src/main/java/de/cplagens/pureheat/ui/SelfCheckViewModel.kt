/*
 * PureHeat – Copyright 2026 Christian Plagens
 * Licensed under the Apache License, Version 2.0 (see LICENSE.md).
 * SPDX-License-Identifier: Apache-2.0
 */
package de.cplagens.pureheat.ui

import android.app.Application
import android.os.PowerManager
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import de.cplagens.pureheat.PureHeatApp
import de.cplagens.pureheat.data.diagnosis.CheckItem
import de.cplagens.pureheat.hmip.HeatingState
import de.cplagens.pureheat.hmip.toUiText
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class SelfCheckUiState(
    val running: Boolean = false,
    val items: List<CheckItem>? = null,
    val checkedAt: Long? = null,
    val error: UiText? = null,
)

/** Runs the read-only self check on the last fetched state and the recorded history. */
class SelfCheckViewModel(app: Application) : AndroidViewModel(app) {
    private val repository = (app as PureHeatApp).repository

    private val _ui = MutableStateFlow(SelfCheckUiState())
    val ui: StateFlow<SelfCheckUiState> = _ui.asStateFlow()

    fun run(state: HeatingState) {
        if (_ui.value.running) return
        _ui.update { it.copy(running = true, error = null) }
        viewModelScope.launch {
            try {
                val now = System.currentTimeMillis()
                val items = repository.selfCheck(state, batteryOptimized(), now)
                _ui.update { it.copy(running = false, items = items, checkedAt = now) }
            } catch (e: Exception) {
                _ui.update { it.copy(running = false, error = e.toUiText()) }
            }
        }
    }

    private fun batteryOptimized(): Boolean? {
        val app = getApplication<Application>()
        val pm = app.getSystemService(PowerManager::class.java) ?: return null
        return !pm.isIgnoringBatteryOptimizations(app.packageName)
    }
}

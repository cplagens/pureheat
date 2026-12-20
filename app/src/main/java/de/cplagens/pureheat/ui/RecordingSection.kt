/*
 * PureHeat – Copyright 2026 Christian Plagens
 * Licensed under the Apache License, Version 2.0 (see LICENSE.md).
 * SPDX-License-Identifier: Apache-2.0
 */
package de.cplagens.pureheat.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.cplagens.pureheat.PureHeatApp
import de.cplagens.pureheat.R
import de.cplagens.pureheat.data.HistoryWorker
import de.cplagens.pureheat.data.PollingPolicy

/** Lets the user pick how often the background recording runs while something is changing. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RecordingSection() {
    val app = LocalContext.current.applicationContext as PureHeatApp
    val active by app.recordingSettings.activeMinutes.collectAsStateWithLifecycle()
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.recording_title), style = MaterialTheme.typography.titleMedium)
        Text(stringResource(R.string.recording_text), style = MaterialTheme.typography.bodyMedium)
        Text(stringResource(R.string.recording_interval), style = MaterialTheme.typography.labelLarge)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            PollingPolicy.INTERVAL_OPTIONS.forEach { minutes ->
                FilterChip(
                    selected = minutes == active,
                    onClick = {
                        app.recordingSettings.setActiveMinutes(minutes)
                        HistoryWorker.reschedule(app, minutes)
                    },
                    label = { Text(stringResource(R.string.recording_minutes, minutes.toInt())) },
                )
            }
        }
    }
}

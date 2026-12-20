/*
 * PureHeat – Copyright 2026 Christian Plagens
 * Licensed under the Apache License, Version 2.0 (see LICENSE.md).
 * SPDX-License-Identifier: Apache-2.0
 */
package de.cplagens.pureheat.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import de.cplagens.pureheat.R
import de.cplagens.pureheat.hmip.Fault
import de.cplagens.pureheat.hmip.FaultKind.Severity

/** Dedicated view for active heating/device problems. */
@Composable
fun ProblemsScreen(
    faults: List<Fault>,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var openFault by rememberSaveable { mutableStateOf<String?>(null) }
    openFault?.let { code ->
        faults.firstOrNull { "${it.deviceId}-${it.channelIndex}-${it.code}" == code }?.let {
            FaultDialog(it, onDismiss = { openFault = null })
        }
    }

    LazyColumn(
        modifier = modifier,
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onBack, contentPadding = PaddingValues(0.dp)) {
                    Text(stringResource(R.string.back_rooms))
                }
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.problems), style = MaterialTheme.typography.titleLarge)
            }
        }

        if (faults.isEmpty()) {
            item {
                Card(Modifier.fillMaxWidth()) {
                    Text(
                        stringResource(R.string.problems_none),
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(16.dp),
                    )
                }
            }
        } else {
            items(faults, key = { "${it.deviceId}-${it.channelIndex}-${it.code}" }) { fault ->
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = if (fault.kind.severity == Severity.ERROR)
                            MaterialTheme.colorScheme.errorContainer
                        else
                            MaterialTheme.colorScheme.surfaceVariant,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(16.dp),
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(fault.place(), style = MaterialTheme.typography.titleSmall)
                            Text(
                                stringResource(fault.kind.text().title),
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                        TextButton(onClick = { openFault = "${fault.deviceId}-${fault.channelIndex}-${fault.code}" }) {
                            Text(stringResource(R.string.fault_details))
                        }
                    }
                }
            }
        }
    }
}

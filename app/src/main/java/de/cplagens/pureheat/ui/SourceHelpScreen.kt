/*
 * PureHeat – Copyright 2026 Christian Plagens
 * Licensed under the Apache License, Version 2.0 (see LICENSE.md).
 * SPDX-License-Identifier: Apache-2.0
 */
package de.cplagens.pureheat.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import de.cplagens.pureheat.R

@androidx.compose.ui.tooling.preview.Preview(name = "de", locale = "de", widthDp = 360, heightDp = 1400)
@androidx.compose.ui.tooling.preview.Preview(name = "en", locale = "en", widthDp = 360, heightDp = 1400)
@Composable
private fun SourceHelpScreenPreview() {
    androidx.compose.material3.Surface { SourceHelpScreen(onBack = {}) }
}

/**
 * First-use guide for the data source choice on the setup screen: what "Homematic IP Cloud" and
 * "Home Assistant" mean, for whom each fits and what has to be prepared for it.
 */
@Composable
fun SourceHelpScreen(onBack: () -> Unit, modifier: Modifier = Modifier) {
    val sections = listOf(
        R.string.setup_source_cloud to R.string.help_source_cloud_text,
        R.string.help_source_cloud_setup_title to R.string.help_source_cloud_setup_text,
        R.string.setup_source_ha to R.string.help_source_ha_text,
        R.string.help_source_ha_setup_title to R.string.help_source_ha_setup_text,
        R.string.help_source_safety_title to R.string.help_source_safety_text,
    )
    LazyColumn(
        modifier = modifier,
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onBack, contentPadding = PaddingValues(0.dp)) { Text(stringResource(R.string.back)) }
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.help_source_title), style = MaterialTheme.typography.titleLarge)
            }
            Text(stringResource(R.string.help_source_intro), style = MaterialTheme.typography.bodyMedium)
        }
        items(sections) { (title, text) -> HelpCard(title, text) }
    }
}

/*
 * PureHeat – Copyright 2026 Christian Plagens
 * Licensed under the Apache License, Version 2.0 (see LICENSE.md).
 * SPDX-License-Identifier: Apache-2.0
 */
package de.cplagens.pureheat.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import de.cplagens.pureheat.R
import de.cplagens.pureheat.ha.HaDiscovered
import de.cplagens.pureheat.ha.HaDiscoveryScanner
import de.cplagens.pureheat.ha.HaMapping
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.Duration.Companion.seconds

/** Callbacks of the Home Assistant part of the setup (see [MainViewModel.connectHomeAssistant]). */
class HaSetupActions(
    val connect: (url: String, token: String) -> Unit,
    val trustCertificate: () -> Unit,
    val confirm: () -> Unit,
    val cancel: () -> Unit,
)

@Composable
fun SetupScreen(
    state: UiState.Setup,
    onRegister: (sgtin: String, pin: String) -> Unit,
    ha: HaSetupActions,
    onStartDemo: () -> Unit,
    onOpenHelp: () -> Unit,
    onOpenSourceHelp: () -> Unit,
    modifier: Modifier = Modifier,
) {
    state.haProposal?.let {
        HaRoomsConfirm(it, onConfirm = ha.confirm, onCancel = ha.cancel, modifier = modifier)
        return
    }
    state.haFingerprint?.let { fingerprint ->
        AlertDialog(
            onDismissRequest = ha.cancel,
            title = { Text(stringResource(R.string.setup_ha_cert_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.setup_ha_cert_text))
                    Text(fingerprint, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = { TextButton(onClick = ha.trustCertificate) { Text(stringResource(R.string.setup_ha_cert_trust)) } },
            dismissButton = { TextButton(onClick = ha.cancel) { Text(stringResource(R.string.cancel)) } },
        )
    }

    var useHa by rememberSaveable { mutableStateOf(false) }

    Column(modifier.padding(24.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(stringResource(R.string.setup_title), style = MaterialTheme.typography.headlineSmall)
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            SegmentedButton(
                selected = !useHa,
                onClick = { useHa = false },
                shape = SegmentedButtonDefaults.itemShape(0, 2),
                enabled = !state.busy,
            ) { Text(stringResource(R.string.setup_source_cloud)) }
            SegmentedButton(
                selected = useHa,
                onClick = { useHa = true },
                shape = SegmentedButtonDefaults.itemShape(1, 2),
                enabled = !state.busy,
            ) { Text(stringResource(R.string.setup_source_ha)) }
        }
        // First use: explain the two sources and what each needs before the user picks one.
        TextButton(onClick = onOpenSourceHelp, contentPadding = PaddingValues(0.dp)) {
            Text(stringResource(R.string.help_source_link))
        }
        if (useHa) HaFields(state, ha.connect) else CloudFields(state, onRegister)

        if (state.waitingForButton) {
            CircularProgressIndicator()
            Text(stringResource(R.string.setup_press_button), style = MaterialTheme.typography.titleMedium)
        } else if (state.busy) {
            CircularProgressIndicator()
        }
        state.error?.let { Text(it.asString(), color = MaterialTheme.colorScheme.error) }
        HorizontalDivider()
        Text(stringResource(R.string.demo_hint), style = MaterialTheme.typography.bodyMedium)
        OutlinedButton(onClick = onStartDemo, enabled = !state.busy, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.demo_start))
        }
        TextButton(onClick = onOpenHelp) { Text(stringResource(R.string.help)) }
    }
}

@Composable
private fun CloudFields(state: UiState.Setup, onRegister: (sgtin: String, pin: String) -> Unit) {
    var sgtin by rememberSaveable { mutableStateOf("") }
    var pin by rememberSaveable { mutableStateOf("") }
    Text(stringResource(R.string.setup_sgtin_hint), style = MaterialTheme.typography.bodyMedium)
    OutlinedTextField(
        value = sgtin,
        onValueChange = { sgtin = it },
        label = { Text(stringResource(R.string.setup_sgtin)) },
        singleLine = true,
        enabled = !state.busy,
        modifier = Modifier.fillMaxWidth(),
    )
    OutlinedTextField(
        value = pin,
        onValueChange = { pin = it },
        label = { Text(stringResource(R.string.setup_pin)) },
        singleLine = true,
        enabled = !state.busy,
        visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
        modifier = Modifier.fillMaxWidth(),
    )
    Button(
        onClick = { onRegister(sgtin, pin) },
        enabled = !state.busy && sgtin.isNotBlank(),
        modifier = Modifier.fillMaxWidth(),
    ) { Text(stringResource(R.string.setup_connect)) }
}

@Composable
private fun HaFields(state: UiState.Setup, onConnect: (url: String, token: String) -> Unit) {
    var url by rememberSaveable { mutableStateOf("") }
    // Not saveable: the token must not end up in the saved instance state.
    var token by remember { mutableStateOf("") }
    Text(stringResource(R.string.setup_ha_hint), style = MaterialTheme.typography.bodyMedium)
    HaSearch(enabled = !state.busy, onPick = { url = it })
    OutlinedTextField(
        value = url,
        onValueChange = { url = it },
        label = { Text(stringResource(R.string.setup_ha_url)) },
        singleLine = true,
        enabled = !state.busy,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
        modifier = Modifier.fillMaxWidth(),
    )
    OutlinedTextField(
        value = token,
        onValueChange = { token = it },
        label = { Text(stringResource(R.string.setup_ha_token)) },
        singleLine = true,
        enabled = !state.busy,
        visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        modifier = Modifier.fillMaxWidth(),
    )
    Button(
        onClick = { onConnect(url, token) },
        enabled = !state.busy && url.isNotBlank() && token.isNotBlank(),
        modifier = Modifier.fillMaxWidth(),
    ) { Text(stringResource(R.string.setup_connect)) }
}

/**
 * mDNS search for Home Assistant; runs only for [SEARCH_MS] after a tap and stops when the screen
 * leaves (no background scanning). Tapping a result fills the address field.
 */
@Composable
private fun HaSearch(enabled: Boolean, onPick: (String) -> Unit) {
    val context = LocalContext.current
    val scanner = remember { HaDiscoveryScanner(context) }
    var round by remember { mutableIntStateOf(0) } // not saveable: no new scan after rotation
    var searching by remember { mutableStateOf(false) }
    var found by remember { mutableStateOf<List<HaDiscovered>?>(null) }
    LaunchedEffect(round) {
        if (round == 0) return@LaunchedEffect
        searching = true
        found = emptyList()
        withTimeoutOrNull(SEARCH_MS) { scanner.scan().collect { found = it } }
        searching = false
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        OutlinedButton(onClick = { round++ }, enabled = enabled && !searching) {
            Text(stringResource(R.string.setup_ha_search))
        }
        if (searching) CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
    }
    val list = found ?: return
    if (list.isEmpty() && !searching) {
        Text(stringResource(R.string.setup_ha_none_found), style = MaterialTheme.typography.bodySmall)
    }
    list.forEach { d ->
        TextButton(onClick = { onPick(d.url) }, enabled = enabled) {
            Text("${d.name} · ${d.url}")
        }
    }
    if (list.any { !it.announcedHttps }) {
        Text(stringResource(R.string.setup_ha_found_guess), style = MaterialTheme.typography.bodySmall)
    }
}

private val SEARCH_MS = 10.seconds

/** The rooms found in Home Assistant (one per thermostat); confirming stores the login. */
@Composable
private fun HaRoomsConfirm(proposal: HaMapping, onConfirm: () -> Unit, onCancel: () -> Unit, modifier: Modifier) {
    Column(modifier.padding(24.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(stringResource(R.string.setup_ha_rooms_title), style = MaterialTheme.typography.headlineSmall)
        Text(stringResource(R.string.setup_ha_rooms_hint), style = MaterialTheme.typography.bodyMedium)
        proposal.rooms.forEach { Text("• ${it.label}", style = MaterialTheme.typography.bodyLarge) }
        Button(onClick = onConfirm, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.setup_ha_confirm)) }
        TextButton(onClick = onCancel) { Text(stringResource(R.string.cancel)) }
    }
}

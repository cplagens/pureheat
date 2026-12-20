/*
 * PureHeat – Copyright 2026 Christian Plagens
 * Licensed under the Apache License, Version 2.0 (see LICENSE.md).
 * SPDX-License-Identifier: Apache-2.0
 */
package de.cplagens.pureheat

import android.os.Bundle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import de.cplagens.pureheat.ui.ComfortScreen
import de.cplagens.pureheat.ui.ComfortViewModel
import de.cplagens.pureheat.ui.DashboardScreen
import de.cplagens.pureheat.ui.HelpScreen
import de.cplagens.pureheat.ui.SourceHelpScreen
import de.cplagens.pureheat.ui.InfoScreen
import de.cplagens.pureheat.ui.MainViewModel
import de.cplagens.pureheat.ui.ProfileScreen
import de.cplagens.pureheat.ui.ProfileViewModel
import de.cplagens.pureheat.data.RoomOrder
import de.cplagens.pureheat.ui.RoomDetailScreen
import de.cplagens.pureheat.ui.RoomOrderScreen
import de.cplagens.pureheat.ui.HaMappingScreen
import de.cplagens.pureheat.ui.HaMappingViewModel
import de.cplagens.pureheat.ui.RoomDetailViewModel
import de.cplagens.pureheat.ui.RoomPropertiesScreen
import de.cplagens.pureheat.ui.RoomPropertiesViewModel
import de.cplagens.pureheat.ui.SelfCheckScreen
import de.cplagens.pureheat.ui.SelfCheckViewModel
import de.cplagens.pureheat.ui.HaSetupActions
import de.cplagens.pureheat.ui.SetupScreen
import de.cplagens.pureheat.ui.UiState
import kotlinx.coroutines.launch

/** AppCompatActivity is needed for the per-app language (AppCompatDelegate.setApplicationLocales). */
class MainActivity : AppCompatActivity() {
    private val viewModel: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // Poll only while visible; WorkManager records the history in the background.
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) { viewModel.pollWhileVisible() }
        }
        setContent {
            MaterialTheme(colorScheme = if (isSystemInDarkTheme()) darkColorScheme() else lightColorScheme()) {
                val ui by viewModel.ui.collectAsStateWithLifecycle()
                val viewSettings = (application as PureHeatApp).viewSettings
                val roomOrder by viewSettings.roomOrder.collectAsStateWithLifecycle()
                val hiddenRooms by viewSettings.hiddenRooms.collectAsStateWithLifecycle()
                Scaffold(Modifier.fillMaxSize()) { padding ->
                    var profileRoomId by rememberSaveable { mutableStateOf<String?>(null) }
                    var historyRoomId by rememberSaveable { mutableStateOf<String?>(null) }
                    var propertiesRoomId by rememberSaveable { mutableStateOf<String?>(null) }
                    var comfortRoomId by rememberSaveable { mutableStateOf<String?>(null) }
                    var showHelp by rememberSaveable { mutableStateOf(false) }
                    var showSourceHelp by rememberSaveable { mutableStateOf(false) }
                    var showInfo by rememberSaveable { mutableStateOf(false) }
                    var showSelfCheck by rememberSaveable { mutableStateOf(false) }
                    var showOrder by rememberSaveable { mutableStateOf(false) }
                    var showHaMapping by rememberSaveable { mutableStateOf(false) }
                    val screen = Modifier.padding(padding)

                    if (showSourceHelp) {
                        BackHandler { showSourceHelp = false }
                        SourceHelpScreen(onBack = { showSourceHelp = false }, modifier = screen)
                        return@Scaffold
                    }
                    if (showHelp) {
                        BackHandler { showHelp = false }
                        HelpScreen(onBack = { showHelp = false }, onOpenSourceHelp = { showSourceHelp = true }, modifier = screen)
                        return@Scaffold
                    }
                    when (val s = ui) {
                        is UiState.Setup -> SetupScreen(
                            s,
                            viewModel::register,
                            HaSetupActions(
                                connect = viewModel::connectHomeAssistant,
                                trustCertificate = viewModel::trustHaCertificate,
                                confirm = viewModel::confirmHomeAssistant,
                                cancel = viewModel::cancelHomeAssistant,
                            ),
                            viewModel::startDemo,
                            onOpenHelp = { showHelp = true },
                            onOpenSourceHelp = { showSourceHelp = true },
                            modifier = screen,
                        )
                        is UiState.Dashboard -> {
                            val rooms = s.state?.rooms.orEmpty()
                            // Profile and comfort screens need profiles from the source (not via Home Assistant yet).
                            val profiles = s.capabilities.readProfiles
                            val profileRoom = rooms.firstOrNull { it.id == profileRoomId }?.takeIf { profiles }
                            val historyRoom = rooms.firstOrNull { it.id == historyRoomId }
                            val propertiesRoom = rooms.firstOrNull { it.id == propertiesRoomId }
                            val comfortRoom = rooms.firstOrNull { it.id == comfortRoomId }?.takeIf { profiles }
                            when {
                                showHaMapping && s.homeAssistant -> {
                                    val mappingVm = viewModel(key = "ha-mapping") { HaMappingViewModel(application) }
                                    // Leaving without saving drops the edits; the next visit reads HA again.
                                    val close = { mappingVm.reload(); showHaMapping = false }
                                    BackHandler(onBack = close)
                                    HaMappingScreen(
                                        vm = mappingVm,
                                        onBack = close,
                                        onSaved = viewModel::refresh,
                                        modifier = screen,
                                    )
                                }
                                showOrder -> {
                                    BackHandler { showOrder = false }
                                    RoomOrderScreen(
                                        rooms = RoomOrder.arrange(rooms, { it.id }, { it.label }, roomOrder),
                                        hiddenRooms = hiddenRooms,
                                        onChange = (application as PureHeatApp).viewSettings::setRoomOrder,
                                        onHiddenChange = (application as PureHeatApp).viewSettings::setRoomHidden,
                                        onReset = {
                                            val settings = (application as PureHeatApp).viewSettings
                                            settings.replaceAll(settings.hidden.value, emptyList(), emptySet())
                                        },
                                        onBack = { showOrder = false },
                                        modifier = screen,
                                    )
                                }
                                showSelfCheck -> {
                                    BackHandler { showSelfCheck = false }
                                    SelfCheckScreen(
                                        state = s.state,
                                        vm = viewModel(key = "selfcheck") { SelfCheckViewModel(application) },
                                        onBack = { showSelfCheck = false },
                                        modifier = screen,
                                    )
                                }
                                showInfo -> {
                                    BackHandler { showInfo = false }
                                    InfoScreen(
                                        onBack = { showInfo = false },
                                        roomLabels = rooms.associate { it.id to it.label },
                                        modifier = screen,
                                        onOpenSelfCheck = { showSelfCheck = true },
                                    )
                                }
                                comfortRoom != null -> {
                                    BackHandler { comfortRoomId = null }
                                    // Same key as the profile screen below: the suggestion lands in its editor.
                                    val profileVm = viewModel(key = "profile-${comfortRoom.id}") { ProfileViewModel(application, comfortRoom.id) }
                                    ComfortScreen(
                                        room = comfortRoom,
                                        allRooms = rooms,
                                        vm = viewModel(key = "comfort-${comfortRoom.id}") { ComfortViewModel(application, comfortRoom.id) },
                                        onBack = { comfortRoomId = null },
                                        onApplySuggestion = { ref, days ->
                                            profileVm.applySuggestion(ref, days)
                                            profileRoomId = comfortRoom.id
                                            comfortRoomId = null
                                        },
                                        modifier = screen,
                                    )
                                }
                                propertiesRoom != null -> {
                                    BackHandler { propertiesRoomId = null }
                                    RoomPropertiesScreen(
                                        room = propertiesRoom,
                                        vm = viewModel(key = "properties-${propertiesRoom.id}") {
                                            RoomPropertiesViewModel(application, propertiesRoom.id)
                                        },
                                        onBack = { propertiesRoomId = null },
                                        modifier = screen,
                                    )
                                }
                                profileRoom != null -> {
                                    BackHandler { profileRoomId = null }
                                    ProfileScreen(
                                        room = profileRoom,
                                        allRooms = rooms,
                                        capabilities = s.capabilities,
                                        vm = viewModel(key = "profile-${profileRoom.id}") { ProfileViewModel(application, profileRoom.id) },
                                        onBack = { profileRoomId = null },
                                        onChanged = viewModel::refresh,
                                        onOpenComfort = { comfortRoomId = profileRoom.id },
                                        modifier = screen,
                                    )
                                }
                                historyRoom != null -> {
                                    BackHandler { historyRoomId = null }
                                    RoomDetailScreen(
                                        room = historyRoom,
                                        vm = viewModel(key = "history-${historyRoom.id}") { RoomDetailViewModel(application, historyRoom.id) },
                                        onBack = { historyRoomId = null },
                                        onOpenProperties = { propertiesRoomId = historyRoom.id },
                                        modifier = screen,
                                    )
                                }
                                else -> DashboardScreen(
                                    s,
                                    onRefresh = viewModel::refresh,
                                    onLogout = viewModel::logout,
                                    onOpenProfile = { profileRoomId = it },
                                    onOpenHistory = { historyRoomId = it },
                                    onOpenHelp = { showHelp = true },
                                    onOpenInfo = { showInfo = true },
                                    modifier = screen,
                                    roomOrder = roomOrder,
                                    hiddenRooms = hiddenRooms,
                                    onOpenOrder = { showOrder = true },
                                    onOpenHaMapping = { showHaMapping = true },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

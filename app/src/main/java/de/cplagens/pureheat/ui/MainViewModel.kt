/*
 * PureHeat – Copyright 2026 Christian Plagens
 * Licensed under the Apache License, Version 2.0 (see LICENSE.md).
 * SPDX-License-Identifier: Apache-2.0
 */
package de.cplagens.pureheat.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import de.cplagens.pureheat.PureHeatApp
import de.cplagens.pureheat.R
import de.cplagens.pureheat.data.Credentials
import de.cplagens.pureheat.data.HistoryWorker
import de.cplagens.pureheat.data.demo.DemoHome
import de.cplagens.pureheat.data.history.BathingDetector
import de.cplagens.pureheat.data.history.BathingEvent
import de.cplagens.pureheat.data.history.HistoryAnalysis
import de.cplagens.pureheat.data.history.RoomSample
import de.cplagens.pureheat.data.history.StalledHeating
import de.cplagens.pureheat.data.history.WindowDetector
import de.cplagens.pureheat.data.history.WindowEvent
import de.cplagens.pureheat.data.model.RoomInsight
import de.cplagens.pureheat.ha.CertFingerprint
import de.cplagens.pureheat.ha.HaAutoMapping
import de.cplagens.pureheat.ha.HaClient
import de.cplagens.pureheat.ha.HaCredentials
import de.cplagens.pureheat.ha.HaHttp
import de.cplagens.pureheat.data.source.HomeAssistantSource
import de.cplagens.pureheat.data.source.Login
import de.cplagens.pureheat.data.source.SourceCapabilities
import de.cplagens.pureheat.ha.HaMapping
import de.cplagens.pureheat.ha.HaMappingEdit
import de.cplagens.pureheat.hmip.HeatingState
import de.cplagens.pureheat.hmip.HmipClient
import de.cplagens.pureheat.hmip.toUiText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Last 24 h of one room plus the derived warning and detected open-window times. */
data class RoomHistory(
    val samples: List<RoomSample>,
    val stalled: StalledHeating?,
    val windows: List<WindowEvent> = emptyList(),
    /** Only for rooms described as bathroom or with shower/bathtub. */
    val bathing: List<BathingEvent> = emptyList(),
    /** False when the room description says the room has no windows. */
    val hasWindows: Boolean = true,
)

sealed interface UiState {
    data class Setup(
        val waitingForButton: Boolean = false,
        val busy: Boolean = false,
        val error: UiText? = null,
        /** Home Assistant presented an untrusted certificate with this SHA-256 fingerprint → ask the user. */
        val haFingerprint: String? = null,
        /** Home Assistant connected; the user confirms these rooms before the login is stored. */
        val haProposal: HaMapping? = null,
    ) : UiState
    data class Dashboard(
        val state: HeatingState? = null,
        val loading: Boolean = false,
        val error: UiText? = null,
        val lastUpdated: Long? = null,
        val history: Map<String, RoomHistory> = emptyMap(),
        /** Learned room model and heat-up/cool-down predictions per room id. */
        val insights: Map<String, RoomInsight> = emptyMap(),
        /** Forecast min/max outside temperature for the next 24 h, if available. */
        val forecastRange: ClosedFloatingPointRange<Double>? = null,
        /** Step 7: valve hours of the last 7 days vs. the 7 before (weather-adjusted). */
        val valveHours: de.cplagens.pureheat.data.savings.ValveHours.Comparison? = null,
        /** Invented sample flat instead of a real access point. */
        val demo: Boolean = false,
        /** Data via Home Assistant: the dashboard offers the mapping screen. */
        val homeAssistant: Boolean = false,
    ) : UiState {
        /** Which features the screens may offer for the current source. */
        val capabilities: SourceCapabilities
            get() = if (homeAssistant) HomeAssistantSource.CAPABILITIES else SourceCapabilities.ALL
    }
}

class MainViewModel(app: Application) : AndroidViewModel(app) {
    private val pureHeat = app as PureHeatApp
    private val logins = pureHeat.logins
    private val repository = pureHeat.repository
    private val client = HmipClient()

    private val _ui = MutableStateFlow<UiState>(
        logins.load()?.let { UiState.Dashboard(demo = it.demo, homeAssistant = it is Login.HomeAssistant) } ?: UiState.Setup()
    )
    val ui: StateFlow<UiState> = _ui.asStateFlow()

    init {
        viewModelScope.launch {
            repository.forecastSince(System.currentTimeMillis()).collect { hours ->
                val now = System.currentTimeMillis()
                val next = hours.filter { it.timestamp in now..(now + HISTORY_WINDOW_MS) }.map { it.temperature }
                val range = if (next.isEmpty()) null else next.min()..next.max()
                _ui.update { (it as? UiState.Dashboard)?.copy(forecastRange = range) ?: it }
            }
        }
        viewModelScope.launch {
            var insightsAt = 0L
            var descriptionsSeen = repository.descriptions.all.value
            val since = System.currentTimeMillis() - HISTORY_WINDOW_MS
            kotlinx.coroutines.flow.combine(
                repository.roomHistorySince(since),
                repository.weatherHistorySince(since),
                repository.descriptions.all,
            ) { samples, weather, descriptions -> Triple(samples, weather, descriptions) }.collect { (samples, weather, descriptions) ->
                val outsideHumidity = WindowDetector.outsideHumidity(weather)
                val history = samples.groupBy { it.roomId }
                    .mapValues { (id, s) ->
                        // The room description decides what can happen there: no windows → no open window.
                        val props = descriptions[id]?.properties
                        // Same windows as the model: its k (from the last fit) also flags cooling far faster than expected.
                        val windows = if (props?.hasWindows == false) emptyList() else WindowDetector.detect(
                            s, outsideHumidity, WindowDetector.expectedCooling((_ui.value as? UiState.Dashboard)?.insights?.get(id)?.model?.windowK, weather),
                        )
                        val bathing = if (props?.hasBathing == true) BathingDetector.detect(s) else emptyList()
                        RoomHistory(s, HistoryAnalysis.stalledHeating(s), windows, bathing, hasWindows = props?.hasWindows != false)
                    }
                _ui.update { (it as? UiState.Dashboard)?.copy(history = history) ?: it }
                // The model uses up to 60 days of data and changes slowly: refit at most every 30 min.
                val now = System.currentTimeMillis()
                // … or right away when a room description changed (it affects window detection and priors).
                if (now - insightsAt >= INSIGHTS_INTERVAL_MS || descriptions !== descriptionsSeen) {
                    insightsAt = now
                    descriptionsSeen = descriptions
                    val insights = runCatching { repository.roomInsights(now) }.getOrDefault(emptyMap())
                    val valveHours = runCatching { repository.valveHoursWeeks(now) }.getOrNull()
                    _ui.update { (it as? UiState.Dashboard)?.copy(insights = insights, valveHours = valveHours) ?: it }
                }
            }
        }
    }

    fun register(sgtinInput: String, pin: String) {
        val sgtin = client.normalizeSgtin(sgtinInput)
        _ui.value = UiState.Setup(busy = true)
        viewModelScope.launch {
            try {
                val token = client.register(
                    sgtin = sgtin,
                    pin = pin.ifBlank { null },
                    onWaitingForButton = { _ui.value = UiState.Setup(waitingForButton = true, busy = true) },
                )
                logins.saveCloud(Credentials(sgtin, token))
                HistoryWorker.schedule(getApplication(), pureHeat.recordingSettings.current())
                _ui.value = UiState.Dashboard()
                load()
            } catch (e: Exception) {
                _ui.value = UiState.Setup(error = e.toUiText())
            }
        }
    }

    /** Home Assistant login that is connected but not yet confirmed (fingerprint or rooms pending). */
    private var haPending: HaCredentials? = null

    /**
     * Step 1 of the Home Assistant setup: reads `/api/states` once. An untrusted certificate asks the
     * user for its fingerprint ([trustHaCertificate]); on success the rooms are proposed
     * ([confirmHomeAssistant]). Nothing is stored before that confirmation.
     */
    fun connectHomeAssistant(urlInput: String, tokenInput: String) {
        val url = HaClient.normalizeUrl(urlInput)
        if (url == null) {
            _ui.value = UiState.Setup(error = UiText.Res(R.string.setup_ha_url_invalid))
            return
        }
        tryHomeAssistant(HaCredentials(url, tokenInput.trim()))
    }

    /** The user confirmed the shown fingerprint: pin it and connect again. */
    fun trustHaCertificate() {
        val creds = haPending ?: return
        val fingerprint = (_ui.value as? UiState.Setup)?.haFingerprint ?: return
        tryHomeAssistant(creds.copy(pin = fingerprint))
    }

    /** Leaves the fingerprint question or the room list; nothing is stored. */
    fun cancelHomeAssistant() {
        haPending = null
        _ui.value = UiState.Setup()
    }

    private fun tryHomeAssistant(creds: HaCredentials) {
        haPending = creds
        _ui.value = UiState.Setup(busy = true)
        viewModelScope.launch {
            try {
                val client = HaClient(creds.baseUrl, creds.token, HaHttp.client(creds.pin))
                val states = client.states()
                // A mapping restored from an export keeps its circuit assignments for known thermostats.
                val proposal = HaMappingEdit.restore(HaAutoMapping.propose(states, client.areas()), logins.haMapping())
                _ui.value = if (proposal.rooms.isEmpty()) {
                    haPending = null
                    UiState.Setup(error = UiText.Res(R.string.setup_ha_no_thermostats))
                } else {
                    UiState.Setup(haProposal = proposal)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val fingerprint = CertFingerprint.untrusted(e)
                // A pinned certificate that no longer matches is asked again, never silently replaced.
                _ui.value = if (fingerprint != null) UiState.Setup(haFingerprint = fingerprint)
                else UiState.Setup(error = e.toUiText()).also { haPending = null }
            }
        }
    }

    /** Step 2: the user confirmed the proposed rooms → store the login and open the dashboard. */
    fun confirmHomeAssistant() {
        val creds = haPending ?: return
        val mapping = (_ui.value as? UiState.Setup)?.haProposal ?: return
        haPending = null
        logins.saveHomeAssistant(creds, mapping)
        HistoryWorker.schedule(getApplication(), pureHeat.recordingSettings.current())
        _ui.value = UiState.Dashboard(homeAssistant = true)
        viewModelScope.launch { load() }
    }

    /** Sample flat without an access point (for reviewers, testers and a first look). */
    fun startDemo() {
        _ui.value = UiState.Setup(busy = true)
        viewModelScope.launch {
            try {
                repository.seedDemo()
                logins.saveCloud(Credentials(DemoHome.SGTIN, "demo"))
                _ui.value = UiState.Dashboard(demo = true)
                load()
            } catch (e: Exception) {
                _ui.value = UiState.Setup(error = e.toUiText())
            }
        }
    }

    fun refresh() {
        viewModelScope.launch { load() }
    }

    fun logout() {
        stopPush()
        logins.clear()
        HistoryWorker.cancel(getApplication())
        de.cplagens.pureheat.data.FaultNotifier.clear(getApplication())
        viewModelScope.launch { repository.clear() }
        _ui.value = UiState.Setup()
    }

    /**
     * Polls every [POLL_INTERVAL_MS]. Called from the activity inside `repeatOnLifecycle(STARTED)`,
     * so it only runs while the app is visible; in the background [HistoryWorker] takes over.
     * Sources that can push (Home Assistant) additionally trigger a fetch on every change.
     */
    suspend fun pollWhileVisible() {
        try {
            coroutineScope {
                while (true) {
                    ensurePush(this)
                    load()
                    delay(POLL_INTERVAL_MS)
                }
            }
        } finally {
            stopPush()
        }
    }

    /** The push connection and the login it belongs to; replaced when the login changes. */
    private var push: Pair<Login, Job>? = null

    private fun ensurePush(scope: CoroutineScope) {
        val login = logins.load()
        val current = push
        if (current != null && current.first == login && current.second.isActive) return
        stopPush()
        val changes = login?.let { repository.changes(it) } ?: return
        push = login to scope.launch { followChanges(changes) }
    }

    private fun stopPush() {
        push?.second?.cancel()
        push = null
    }

    /**
     * Fetches after each pushed change: waits [PUSH_SETTLE_MS] so changes arriving together cost one
     * fetch, and at most one fetch per [PUSH_MIN_GAP_MS] (`conflate` keeps one pending change).
     * Reconnects after errors with a growing pause, up to the poll interval.
     */
    private suspend fun followChanges(changes: Flow<Unit>) {
        var pause = PUSH_RETRY_MS
        while (true) {
            try {
                changes.conflate().collect {
                    pause = PUSH_RETRY_MS
                    delay(PUSH_SETTLE_MS)
                    load()
                    delay(PUSH_MIN_GAP_MS)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (de.cplagens.pureheat.BuildConfig.DEBUG) android.util.Log.d("PureHeat", "Push: $e")
            }
            delay(pause)
            pause = (pause * 2).coerceAtMost(POLL_INTERVAL_MS)
        }
    }

    private val loadLock = Mutex()

    /** Poll, push and the refresh button may meet; one fetch at a time is enough. */
    private suspend fun load() = loadLock.withLock { loadLocked() }

    private suspend fun loadLocked() {
        val login = logins.load() ?: return
        _ui.update { (it as? UiState.Dashboard)?.copy(loading = true, error = null) ?: it }
        try {
            val parsed = repository.fetch(login)
            // The banner shows them now; no notification for these later.
            de.cplagens.pureheat.data.FaultNotifier.update(getApplication(), parsed.faults, background = false)
            // While the app is open the probe run may happen right away if it is due.
            viewModelScope.launch { repository.maybeRunProbe(parsed, System.currentTimeMillis(), charging = false, foreground = true) }
            // Home Assistant: gaps (and on the first connect the past weeks) from the HA recorder.
            viewModelScope.launch { repository.maybeBackfill() }
            _ui.update {
                (it as? UiState.Dashboard)?.copy(
                    state = parsed,
                    loading = false,
                    error = null,
                    lastUpdated = System.currentTimeMillis(),
                ) ?: it
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            // Screen left while fetching: no error message, the next poll starts over.
            _ui.update { (it as? UiState.Dashboard)?.copy(loading = false) ?: it }
            throw e
        } catch (e: Exception) {
            _ui.update { (it as? UiState.Dashboard)?.copy(loading = false, error = e.toUiText()) ?: it }
        }
    }

    private companion object {
        // Each refresh is ~100 KB uncompressed; floor heating changes slowly. "Aktualisieren" is instant.
        const val POLL_INTERVAL_MS = 5 * 60_000L
        const val PUSH_SETTLE_MS = 3_000L
        const val PUSH_MIN_GAP_MS = 30_000L
        const val PUSH_RETRY_MS = 30_000L
        const val HISTORY_WINDOW_MS = 24 * 60 * 60 * 1000L
        const val INSIGHTS_INTERVAL_MS = 30 * 60 * 1000L
    }
}

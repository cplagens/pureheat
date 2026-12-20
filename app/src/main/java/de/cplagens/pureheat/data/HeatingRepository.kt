/*
 * PureHeat – Copyright 2026 Christian Plagens
 * Licensed under the Apache License, Version 2.0 (see LICENSE.md).
 * SPDX-License-Identifier: Apache-2.0
 */
package de.cplagens.pureheat.data

import android.content.Context
import android.util.Log
import de.cplagens.pureheat.BuildConfig
import de.cplagens.pureheat.R
import de.cplagens.pureheat.ui.UiText
import de.cplagens.pureheat.data.comfort.ComfortDay
import de.cplagens.pureheat.data.comfort.ComfortRows
import de.cplagens.pureheat.hmip.Weekday
import de.cplagens.pureheat.data.history.CircuitSample
import de.cplagens.pureheat.data.savings.ValveHours
import de.cplagens.pureheat.data.history.HistoryDao
import de.cplagens.pureheat.data.history.RoomModelEntity
import de.cplagens.pureheat.data.history.RoomSample
import de.cplagens.pureheat.data.history.SolarSample
import de.cplagens.pureheat.data.history.WeatherSample
import de.cplagens.pureheat.data.history.ForecastSample
import de.cplagens.pureheat.data.history.BathingDetector
import de.cplagens.pureheat.data.model.GreyBoxFitter
import de.cplagens.pureheat.data.model.GreyBoxTraining
import de.cplagens.pureheat.data.model.RoomInsight
import de.cplagens.pureheat.data.model.RoomModelFitter
import de.cplagens.pureheat.data.model.toEntity
import de.cplagens.pureheat.data.model.toModel
import de.cplagens.pureheat.data.history.PredictionEntity
import de.cplagens.pureheat.data.history.AiringAdvice
import de.cplagens.pureheat.data.history.WindowDetector
import de.cplagens.pureheat.data.probe.HeatUpPrediction
import de.cplagens.pureheat.data.probe.ModelSource
import de.cplagens.pureheat.data.probe.ProbeRun
import de.cplagens.pureheat.data.probe.ProbeScore
import de.cplagens.pureheat.data.probe.Strategy
import de.cplagens.pureheat.data.room.RoomDescriptionStore
import de.cplagens.pureheat.data.room.RoomPriors
import de.cplagens.pureheat.data.demo.DemoCloud
import de.cplagens.pureheat.data.demo.DemoHome
import de.cplagens.pureheat.data.diagnosis.CheckItem
import de.cplagens.pureheat.data.diagnosis.SelfCheck
import de.cplagens.pureheat.data.diagnosis.SelfCheckInput
import de.cplagens.pureheat.hmip.ControlMode
import de.cplagens.pureheat.hmip.Faults
import de.cplagens.pureheat.data.source.HeatingSource
import de.cplagens.pureheat.data.source.HmipCloudSource
import de.cplagens.pureheat.data.source.HomeAssistantSource
import de.cplagens.pureheat.data.source.Login
import de.cplagens.pureheat.data.source.LoginStore
import de.cplagens.pureheat.ha.HaClient
import de.cplagens.pureheat.ha.HaHttp
import de.cplagens.pureheat.data.source.RestServerCache
import de.cplagens.pureheat.hmip.ManualMode
import java.time.ZoneId
import de.cplagens.pureheat.hmip.HeatingProfile
import de.cplagens.pureheat.hmip.HeatingState
import de.cplagens.pureheat.hmip.HmipClient
import de.cplagens.pureheat.hmip.Room
import de.cplagens.pureheat.ha.HaHistory
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import java.io.File

/**
 * Fetches the current state from the cloud and records it in the local history.
 * Shared by the UI (polling while visible) and [HistoryWorker] (background, every 15 min).
 * Also reads and writes heating profiles for the profile screen.
 */
class HeatingRepository(
    private val context: Context,
    private val logins: LoginStore,
    private val dao: HistoryDao,
    private val client: HmipClient = HmipClient(),
    private val forecastClient: ForecastClient = ForecastClient(),
    /** What the user wrote about each room; adjusts the model's starting values. */
    val descriptions: RoomDescriptionStore = RoomDescriptionStore(context),
) {
    /** Offline sample flat; used instead of [client] when logged in with [DemoHome.SGTIN]. */
    private val demo by lazy { DemoCloud(context) }

    private val server = RestServerCache(context)

    /** HA source of the current login; reused so the pinned OkHttp client keeps its connections. */
    @Volatile private var haSource: Pair<Login.HomeAssistant, HomeAssistantSource>? = null

    /** The Homematic IP cloud (the demo is a cloud variant) or Home Assistant. */
    private fun source(login: Login): HeatingSource = when (login) {
        is Login.Cloud -> HmipCloudSource(
            context, login.creds, cloud = if (login.demo) demo else client, client = client, server = server,
        )
        is Login.HomeAssistant -> haSource?.takeIf { it.first == login }?.second
            ?: HomeAssistantSource(
                HaClient(login.creds.baseUrl, login.creds.token, HaHttp.client(login.creds.pin)),
                mapping = { login.mapping },
            ).also { haSource = login to it }
    }

    /** Change notifications of the login's source while the app is visible; null = poll only. */
    fun changes(login: Login): Flow<Unit>? = source(login).changes()

    /** Throws on network/API errors; callers turn them into UI messages. */
    suspend fun fetch(login: Login): HeatingState {
        val state = source(login).fetchState()
        val now = System.currentTimeMillis()
        record(state, now)
        refreshForecastIfDue(state, now, demo = login.demo)
        return state
    }

    /**
     * Starts the demo mode: three weeks of invented history, a few room descriptions and probe-run
     * results. Only called from the setup screen, i.e. without a real login and with an empty
     * history; logging out clears it like real data.
     */
    suspend fun seedDemo() {
        val now = System.currentTimeMillis()
        val history = withContext(Dispatchers.Default) { demo.history(now) }
        dao.insertRooms(history.rooms)
        dao.insertCircuits(history.circuits)
        dao.insertWeatherAll(history.weather)
        dao.insertPredictions(history.predictions)
        dao.insertForecast(demo.forecast(now))
        dao.insertSolar(history.solar)
        descriptions.replaceAll(demo.descriptions(now))
    }

    /**
     * Piggybacks on the regular fetch (no extra wake-up): at most every [FORECAST_INTERVAL_MS]
     * one small request (~5–10 KB) to Open-Meteo with the rounded location. It also brings the
     * radiation since the last fetch for the grey box's solar term (the very first one the last
     * [ForecastClient.MAX_PAST_DAYS] days, ~60 KB once). Failures are ignored – the app then works
     * with the measured outside temperature.
     */
    private suspend fun refreshForecastIfDue(state: HeatingState, now: Long, demo: Boolean) {
        val location = state.location
        if (location == null && !demo) return
        val last = dao.lastForecastFetch()
        // No radiation yet (first run after the update to DB v10): fetch right away, not in 6 h.
        val solarMissing = location != null && dao.lastSolarFetch() == null
        if (last != null && now - last < FORECAST_INTERVAL_MS && !solarMissing) return
        runCatching {
            val hours = location?.let {
                forecastClient.hourly(it, pastDays = ForecastClient.pastDaysFor(dao.lastSolarFetch(), now))
            }
            val samples = if (hours == null) this.demo.forecast(now) else ForecastClient.forecastSamples(hours, now)
            // The demo's radiation is invented like its forecast: the last fetch's hours up to three days ahead.
            val solar = if (hours == null) this.demo.solar(last ?: now, now + 3 * 86_400_000L, now) else ForecastClient.solarSamples(hours, now)
            dao.insertSolar(solar)
            if (samples.isEmpty()) return
            dao.insertForecast(samples)
            dao.pruneForecast(before = now - FORECAST_KEEP_PAST_MS, olderFetchThan = now)
        }.onFailure { if (BuildConfig.DEBUG) Log.d(TAG, "Forecast failed: $it") }
    }

    fun forecastSince(since: Long): Flow<List<ForecastSample>> = dao.forecastSince(since)

    /** Hourly radiation (W/m², past and forecast) since [since]. */
    suspend fun solarSince(since: Long): List<SolarSample> = dao.solarSince(since)

    // --- Probe run (step 5) -----------------------------------------------------------------

    private val probePrefs = context.getSharedPreferences("probe", Context.MODE_PRIVATE)

    fun predictionsSince(roomId: String, since: Long): Flow<List<PredictionEntity>> = dao.predictionsSince(roomId, since)

    /**
     * Runs the probe at most once per [PROBE_INTERVAL_MS]: in the background only while charging
     * (or if the last run is older than [PROBE_OVERDUE_MS]), in the foreground always when due.
     * Loads the active profile of each room (one small request per room) – reads only.
     */
    suspend fun maybeRunProbe(state: HeatingState, now: Long, charging: Boolean, foreground: Boolean) {
        val last = probePrefs.getLong(KEY_PROBE_RUN, 0L)
        val since = now - last
        if (since < PROBE_INTERVAL_MS) return
        if (!foreground && !charging && since < PROBE_OVERDUE_MS) return
        probePrefs.edit().putLong(KEY_PROBE_RUN, now).apply()
        runCatching { runProbe(state, now) }.onFailure { if (BuildConfig.DEBUG) Log.d(TAG, "Probe run failed: $it") }
    }

    private suspend fun runProbe(state: HeatingState, now: Long) {
        val zone = ZoneId.systemDefault()
        val samples = dao.roomSamplesSinceOnce(now - PROBE_EVAL_LOOKBACK_MS).groupBy { it.roomId }
        val outsideHumidity = WindowDetector.outsideHumidity(dao.weatherSamplesSinceOnce(now - PROBE_EVAL_LOOKBACK_MS))

        // 1) Evaluate predictions whose time has come.
        val evaluated = dao.openPredictions(now).mapNotNull { p ->
            val roomSamples = samples[p.roomId].orEmpty()
            val result = ProbeRun.evaluate(
                HeatUpPrediction(p.eventTime, p.targetTemperature, p.startTemperature, p.predictedReach),
                roomSamples,
                if (descriptions.get(p.roomId)?.properties?.hasWindows == false) emptyList() else WindowDetector.detect(roomSamples, outsideHumidity),
                now,
            ) ?: return@mapNotNull null
            p.copy(evaluatedAt = now, actualReach = result.actualReach, outcome = result.outcome)
        }
        dao.insertPredictions(evaluated)

        // 2) Predict the next 24 h from the active profiles, the room models and the forecast.
        val insights = roomInsights(now)
        val forecast = dao.forecastFrom(now - 3_600_000L)
        val fallbackOutside = state.outsideTemperature ?: 5.0
        val outsideAt: (Long) -> Double = { t ->
            forecast.minByOrNull { kotlin.math.abs(it.timestamp - t) }
                ?.takeIf { kotlin.math.abs(it.timestamp - t) <= 2 * 3_600_000L }?.temperature ?: fallbackOutside
        }
        // Forecast radiation for the grey box's sun term (0 where none was fetched).
        val radiationAt = GreyBoxFitter.radiationAt(dao.solarSince(now - 3_600_000L))
        val predictions = state.rooms.flatMap { room ->
            val temp = room.actualTemperature ?: return@flatMap emptyList()
            val ref = room.profiles.firstOrNull { it.index == room.activeProfile } ?: return@flatMap emptyList()
            val profile = runCatching { loadProfile(room.id, ref.index, ref.profileId) }.getOrNull()
                ?: return@flatMap emptyList()
            val fitted = insights[room.id]?.model ?: RoomModelFitter.fit(emptyList())
            val (model, source) = ProbeRun.modelFor(fitted, descriptions.get(room.id)?.properties)
            val entity: (HeatUpPrediction, String, String) -> PredictionEntity = { it, strategy, src ->
                PredictionEntity(
                    roomId = room.id,
                    strategy = strategy,
                    eventTime = it.eventTime,
                    createdAt = now,
                    targetTemperature = it.target,
                    startTemperature = it.startTemperature,
                    predictedReach = it.predictedReach,
                    modelSource = src,
                )
            }
            val physics = ProbeRun.predict(model, temp, now, profile.days, zone, outsideAt).map { entity(it, Strategy.PHYSICS, source) }
            // Side by side: the grey box in use (after its first weekly fit); "starting values" while k or P is only estimated.
            val greyBox = dao.currentRoomModel(room.id)?.toModel()?.let { gb ->
                val src = if (gb.kMeasured && gb.powerMeasured) ModelSource.FIT else ModelSource.PRIOR
                ProbeRun.predictGreyBox(gb, temp, now, profile.days, zone, outsideAt, radiationAt).map { entity(it, Strategy.GREYBOX, src) }
            }.orEmpty()
            physics + greyBox
        }
        dao.insertPredictions(predictions)
        dao.deletePredictionsBefore(now - RETENTION_MS)
        if (BuildConfig.DEBUG) Log.d(TAG, "Probe run: ${evaluated.size} evaluated, ${predictions.size} predicted")
    }

    fun roomHistorySince(since: Long): Flow<List<RoomSample>> = dao.roomSamplesSince(since)

    fun circuitHistorySince(since: Long): Flow<List<CircuitSample>> = dao.circuitSamplesSince(since)

    fun weatherHistorySince(since: Long): Flow<List<WeatherSample>> = dao.weatherSamplesSince(since)

    /** Step 7: valve hours of the last 7 days against the 7 before, weather-adjusted (two weeks of rows). */
    suspend fun valveHoursWeeks(now: Long = System.currentTimeMillis()): ValveHours.Comparison {
        // One hold period earlier, so the first sample of the window has its predecessor.
        val from = now - 2 * ValveHours.WEEK_MS - ValveHours.MAX_HOLD_MS
        val circuits = dao.circuitSamplesBetween(from, now + 1)
        val weather = dao.weatherSamplesBetween(from, now + 1)
        return withContext(Dispatchers.Default) { ValveHours.compareWeeks(circuits, weather, now) }
    }

    /** Samples of one room within the model window (not the whole two-year history). */
    suspend fun roomSamples(roomId: String): List<RoomSample> =
        dao.roomSamples(roomId, System.currentTimeMillis() - MODEL_WINDOW_MS)

    /** Room model, setpoint levels and predictions for every room, from the last [MODEL_WINDOW_MS]. */
    suspend fun roomInsights(now: Long = System.currentTimeMillis()): Map<String, RoomInsight> {
        val since = now - MODEL_WINDOW_MS
        val samples = dao.roomSamplesSinceOnce(since)
        val weather = dao.weatherSamplesSinceOnce(since)
        // Predictions are about the coming hours: use the forecast for them when available.
        val forecast = dao.forecastBetween(now, now + PREDICTION_HORIZON_MS).map { it.temperature }
        val forecastOutside = forecast.takeIf { it.isNotEmpty() }?.average()
        val properties = descriptions.all.value.mapValues { it.value.properties }
        val insights = withContext(Dispatchers.Default) { RoomInsight.forAllRooms(samples, weather, now, forecastOutside, properties) }
        // The grey box has values from the start (prior): it is shown while the physics model learns,
        // unless the probe run finds the physics model clearly better.
        val predictions = dao.allPredictionsSince(now - ProbeScore.WINDOW_MS).groupBy { it.roomId }
        return insights.mapValues { (id, insight) ->
            val byStrategy = predictions[id].orEmpty().groupBy { it.strategy }
            insight.copy(
                greyBox = dao.currentRoomModel(id)?.toModel(),
                greyBoxScore = byStrategy[Strategy.GREYBOX]?.let(ProbeScore::of),
                physicsScore = byStrategy[Strategy.PHYSICS]?.let(ProbeScore::of),
            )
        }
    }

    /** Self check: the recorded history and the room models, read only; [state] is the last fetched state. */
    suspend fun selfCheck(state: HeatingState, batteryOptimized: Boolean?, now: Long = System.currentTimeMillis()): List<CheckItem> {
        val since = now - SelfCheck.WINDOW_DAYS * 24 * 3_600_000L
        val input = SelfCheckInput(
            state = state,
            roomSamples = dao.roomSamplesSinceOnce(since),
            circuitSamples = dao.circuitSamplesSinceOnce(since),
            insights = roomInsights(now),
            now = now,
            batteryOptimized = batteryOptimized,
        )
        return withContext(Dispatchers.Default) { SelfCheck.run(input) }
    }

    /** Grey-box model versions of [roomId], newest first; the one in use is the first adopted. */
    suspend fun roomModelVersions(roomId: String, limit: Int = 6): List<RoomModelEntity> =
        dao.roomModelVersions(roomId, limit)

    /** Step 6: comfort windows of [roomId] per weekday; empty until the user saved some. */
    suspend fun comfort(roomId: String): Map<Weekday, ComfortDay> =
        ComfortRows.fromEntities(dao.comfortDays(roomId), dao.comfortWindows(roomId))

    /** Local only (no cloud write): replaces the comfort windows of [roomId]. */
    suspend fun saveComfort(roomId: String, days: Map<Weekday, ComfortDay>) {
        val (dayRows, windowRows) = ComfortRows.toEntities(roomId, days)
        dao.replaceComfort(roomId, dayRows, windowRows)
    }

    /**
     * Fits the grey-box model of every room that is due ([GreyBoxTraining.due]) over its whole
     * history and stores the version; the candidate replaces the model in use only if it predicts
     * the last week at least as well. Local only, no cloud calls.
     */
    suspend fun refitGreyBoxModels(now: Long = System.currentTimeMillis()) {
        val weather = dao.weatherSamplesSinceOnce(0)
        val solar = dao.solarSince(0)
        val outsideHumidity = WindowDetector.outsideHumidity(weather)
        for (roomId in dao.roomIds()) {
            if (!GreyBoxTraining.due(dao.lastRoomModelFit(roomId), now)) continue
            val samples = dao.roomSamples(roomId, 0)
            val result = withContext(Dispatchers.Default) {
                val properties = descriptions.get(roomId)?.properties
                val windows = if (properties?.hasWindows == false) emptyList()
                else WindowDetector.detect(samples, outsideHumidity)
                // Same exclusions as the physics model: open windows and hot water are not the heating.
                val clean = BathingDetector.withoutBathingTimes(WindowDetector.withoutWindowTimes(samples, windows), BathingDetector.detect(samples))
                GreyBoxTraining.train(GreyBoxFitter.hourly(clean, weather, solar), dao.currentRoomModel(roomId)?.toModel(), RoomPriors.greyBox(properties))
            } ?: continue
            dao.insertRoomModel(result.toEntity(roomId, now))
            if (BuildConfig.DEBUG) Log.d(TAG, "Grey box $roomId: n=${result.model.n} hold-out=${result.holdoutRmse} vs ${result.previousHoldoutRmse}, adopted=${result.adopted}")
        }
    }

    // --- History backfill (Home Assistant, concept phase 4) -----------------------------------

    private val backfillPrefs = context.getSharedPreferences("backfill", Context.MODE_PRIVATE)
    private val backfillLock = Mutex()

    /**
     * Fills gaps of the local history from the source's own history (only HA keeps one): on the first
     * connect up to [BACKFILL_MAX_MS] back, later the times the phone didn't record (off, Doze).
     * At most every [BACKFILL_INTERVAL_MS]; times already tried are not asked again, so a recorder
     * that doesn't reach back that far costs nothing. Read-only; failures are retried next time.
     */
    suspend fun maybeBackfill(now: Long = System.currentTimeMillis()) {
        val login = logins.load() as? Login.HomeAssistant ?: return
        if (now - backfillPrefs.getLong(KEY_BACKFILL_RUN, 0L) < BACKFILL_INTERVAL_MS) return
        if (!backfillLock.tryLock()) return
        try {
            backfillPrefs.edit().putLong(KEY_BACKFILL_RUN, now).apply()
            val from = maxOf(backfillPrefs.getLong(KEY_BACKFILL_DONE, 0L), now - BACKFILL_MAX_MS)
            // The last minutes are still being recorded live.
            val to = now - BACKFILL_GAP_MS
            val existing = dao.timestampsBetween(from - MIN_SAMPLE_INTERVAL_MS, to + MIN_SAMPLE_INTERVAL_MS)
            val grid = HaHistory.gapGrid(from, to, existing, BACKFILL_STEP_MS, BACKFILL_GAP_MS, MIN_SAMPLE_INTERVAL_MS)
            var stored = 0
            source(login).history(grid) { chunk ->
                // Logged out meanwhile: don't leave samples behind after clear().
                check(logins.load() == login) { "logged out" }
                // Grid points before the recorder's first state yield no rooms: don't count them.
                stored += chunk.count { (t, state) -> writeSamples(state, t, backfill = true) > 0 }
                chunk.lastOrNull()?.let { backfillPrefs.edit().putLong(KEY_BACKFILL_DONE, it.first).apply() }
            }
            if (to > from) backfillPrefs.edit().putLong(KEY_BACKFILL_DONE, to).apply()
            if (BuildConfig.DEBUG && grid.isNotEmpty()) Log.d(TAG, "Backfill: ${grid.size} grid points, $stored stored")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (BuildConfig.DEBUG) Log.d(TAG, "Backfill failed: $e")
        } finally {
            backfillLock.unlock()
        }
    }

    /** Room samples of the last two recordings (newest first) for [PollingPolicy]. */
    suspend fun lastTwoRecordings(): Pair<List<RoomSample>, List<RoomSample>> {
        val ts = dao.lastTimestamps(2)
        return (ts.getOrNull(0)?.let { dao.roomSamplesAt(it) }.orEmpty()) to
            (ts.getOrNull(1)?.let { dao.roomSamplesAt(it) }.orEmpty())
    }

    suspend fun clear() {
        server.url = null
        haSource = null
        dao.clearRooms()
        dao.clearCircuits()
        dao.clearWeather()
        dao.clearForecast()
        dao.clearSolar()
        dao.clearPredictions()
        dao.clearRoomModels()
        dao.clearComfortDays()
        dao.clearComfortWindows()
        probePrefs.edit().clear().apply()
        backfillPrefs.edit().clear().apply()
        descriptions.clear()
        withContext(Dispatchers.IO) {
            backupDir().deleteRecursively()
            // Last export for the share sheet (history + room labels, see DataViewModel) and debug dumps.
            File(context.cacheDir, "exports").deleteRecursively()
            HmipCloudSource.DEBUG_DUMPS.forEach { File(context.filesDir, it).delete() }
        }
    }

    // --- Heating profiles -------------------------------------------------------------------

    suspend fun loadProfile(groupId: String, index: String, profileId: String): HeatingProfile =
        source(requireLogin()).loadProfile(groupId, index, profileId)

    /**
     * Saves [edited]: backs up the version currently in the cloud, writes the new one, then
     * reads it back and checks that the cloud really stored what we sent.
     */
    suspend fun saveProfile(edited: HeatingProfile, profileId: String): HeatingProfile {
        val login = requireLogin()
        val current = loadProfile(edited.groupId, edited.index, profileId)
        writeBackup(current)
        source(login).saveProfile(edited)
        val check = loadProfile(edited.groupId, edited.index, profileId)
        if (edited.days.any { (day, d) -> check.days[day] != d }) {
            throw HmipClient.HmipException(UiText.Res(R.string.err_profile_mismatch))
        }
        return check
    }

    /**
     * Renames a weekly profile. getProfile doesn't return the name, so the check reads it back
     * from the current state. Throws if the cloud didn't store it.
     */
    suspend fun renameProfile(groupId: String, index: String, profileId: String, name: String) {
        val login = requireLogin()
        val current = loadProfile(groupId, index, profileId)
        writeBackup(current)
        source(login).renameProfile(current, name)
        val stored = fetch(login).rooms.firstOrNull { it.id == groupId }?.profiles?.firstOrNull { it.index == index }?.name
        if (stored != name) throw HmipClient.HmipException(UiText.Res(R.string.err_profile_name_not_stored))
    }

    suspend fun activateProfile(groupId: String, index: String) {
        source(requireLogin()).activateProfile(groupId, index)
    }

    /**
     * Manual mode (user 2026-12-09): fixed [temperature] that stays, the weekly profile paused.
     * Then read back and compare like a profile save.
     */
    suspend fun setManual(groupId: String, temperature: Double): HeatingState {
        val login = requireLogin()
        source(login).setManual(groupId, temperature)
        val state = fetch(login)
        if (!ManualMode.applied(state.rooms.firstOrNull { it.id == groupId }, temperature)) {
            throw HmipClient.HmipException(UiText.Res(R.string.err_manual_not_stored))
        }
        return state
    }

    /** Back to the weekly profile. */
    suspend fun setAutomatic(groupId: String): HeatingState {
        val login = requireLogin()
        source(login).setAutomatic(groupId)
        val state = fetch(login)
        if (state.rooms.firstOrNull { it.id == groupId }?.controlMode != ControlMode.AUTOMATIC) {
            throw HmipClient.HmipException(UiText.Res(R.string.err_manual_not_stored))
        }
        return state
    }

    fun hasBackup(groupId: String, index: String): Boolean = backupFile(groupId, index).exists()

    /** The version from before the last save (local file only, no cloud call), or null. */
    suspend fun backupProfile(groupId: String, index: String): HeatingProfile? {
        val login = logins.load() ?: return null
        return withContext(Dispatchers.IO) {
            runCatching {
                val file = backupFile(groupId, index)
                if (!file.exists()) return@runCatching null
                source(login).parseBackup(Json.parseToJsonElement(file.readText()).jsonObject, groupId, index)
            }.getOrNull()
        }
    }

    /** Restores the version from before the last save (and backs up the current one, so this toggles). */
    suspend fun restoreBackup(groupId: String, index: String, profileId: String): HeatingProfile {
        val raw = withContext(Dispatchers.IO) {
            Json.parseToJsonElement(backupFile(groupId, index).readText()).jsonObject
        }
        return saveProfile(source(requireLogin()).parseBackup(raw, groupId, index), profileId)
    }

    // --- internals --------------------------------------------------------------------------

    private fun requireLogin(): Login =
        logins.load() ?: throw HmipClient.HmipException(UiText.Res(R.string.err_not_logged_in))

    private fun backupDir() = File(context.filesDir, "profile_backups")
    private fun backupFile(groupId: String, index: String) = File(backupDir(), "${groupId}_$index.json")

    private suspend fun writeBackup(profile: HeatingProfile) = withContext(Dispatchers.IO) {
        backupDir().mkdirs()
        backupFile(profile.groupId, profile.index).writeText(profile.raw.toString())
    }

    private suspend fun record(state: HeatingState, now: Long) {
        // The UI polls every minute; five-minute resolution is plenty for floor heating.
        val last = dao.lastTimestamp()
        if (last != null && now - last < MIN_SAMPLE_INTERVAL_MS) return
        // Logged out while this fetch was in flight: don't leave samples behind after clear().
        if (logins.load() == null) return
        writeSamples(state, now, backfill = false)
        dao.deleteRoomSamplesBefore(now - RETENTION_MS)
        dao.deleteCircuitSamplesBefore(now - RETENTION_MS)
        dao.deleteWeatherSamplesBefore(now - RETENTION_MS)
        dao.deleteSolarBefore(now - RETENTION_MS)
    }

    /**
     * One recording at [now]. A [backfill] snapshot may miss entities the recorder had no value for:
     * rooms and weather without any value are skipped instead of stored as empty rows.
     * Returns the number of room rows written.
     */
    private suspend fun writeSamples(state: HeatingState, now: Long, backfill: Boolean): Int {
        // While a valve or device of a room is faulty its valve value says nothing (stuck open at "0"):
        // store it as unknown, so the grey box skips those hours (it drops hours with a null valve).
        val untrusted = Faults.untrustedRooms(state)
        val rooms = if (!backfill) state.rooms
        else state.rooms.filter { it.actualTemperature != null || it.setPointTemperature != null || it.humidity != null }
        dao.insertRooms(rooms.map { it.toSample(now, it.id in untrusted) })
        val circuits = state.rooms.flatMap { it.circuits } + state.unassignedCircuits
        dao.insertCircuits(
            circuits.distinctBy { it.deviceId to it.channelIndex }
                .map { CircuitSample(it.deviceId, it.channelIndex, now, it.valvePosition, it.valveState) },
        )
        val outsideTemp = state.outsideTemperature
        val vapour = AiringAdvice.outsideVapour(state.outsideVapour, outsideTemp, state.outsideHumidity)
        if (!backfill || outsideTemp != null || vapour != null) dao.insertWeather(WeatherSample(now, outsideTemp, vapour))
        return rooms.size
    }

    private fun Room.toSample(now: Long, faulty: Boolean) = RoomSample(
        roomId = id,
        timestamp = now,
        actualTemperature = actualTemperature,
        setPointTemperature = setPointTemperature,
        valvePosition = if (faulty) null else circuits.mapNotNull { it.valvePosition }.maxOrNull() ?: valvePosition,
        humidity = humidity,
        valveActualTemperature = valveActualTemperature,
    )

    private companion object {
        const val TAG = "PureHeat"
        const val FORECAST_INTERVAL_MS = 6 * 3_600_000L
        const val PREDICTION_HORIZON_MS = 12 * 3_600_000L
        const val KEY_PROBE_RUN = "last_run"
        const val PROBE_INTERVAL_MS = 20 * 3_600_000L
        const val PROBE_OVERDUE_MS = 36 * 3_600_000L
        const val PROBE_EVAL_LOOKBACK_MS = 3 * 24 * 3_600_000L
        // Keep a few past hours so the probe run (step 5) can compare forecast and measurement.
        const val FORECAST_KEEP_PAST_MS = 6 * 3_600_000L
        const val MIN_SAMPLE_INTERVAL_MS = 4 * 60 * 1000L
        const val KEY_BACKFILL_RUN = "last_run"
        const val KEY_BACKFILL_DONE = "done_until"
        const val BACKFILL_INTERVAL_MS = 30 * 60 * 1000L
        // The HA recorder keeps 10 days by default; some keep more, and the grey box likes it.
        const val BACKFILL_MAX_MS = 30 * 24 * 3_600_000L
        // Longer than the 15-minute background rhythm, so normal operation never triggers a request.
        const val BACKFILL_GAP_MS = 20 * 60 * 1000L
        const val BACKFILL_STEP_MS = 5 * 60 * 1000L
        // Two years: training data for a later AI/grey-box model in simulation mode (whole heating
        // seasons). Measured ~120 KB/day → roughly 90 MB after two years.
        const val RETENTION_MS = 730 * 24 * 60 * 60 * 1000L
        // The room model only looks at recent weeks: fast to compute and follows changes in the building.
        const val MODEL_WINDOW_MS = 60 * 24 * 60 * 60 * 1000L
    }
}

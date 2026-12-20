/*
 * PureHeat – Copyright 2026 Christian Plagens
 * Licensed under the Apache License, Version 2.0 (see LICENSE.md).
 * SPDX-License-Identifier: Apache-2.0
 */
package de.cplagens.pureheat.data.history

import android.content.Context
import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Transaction
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow

/** One snapshot of a room (HEATING group). [valvePosition] is the most open circuit, 0.0–1.0. */
@Entity(tableName = "room_sample", primaryKeys = ["roomId", "timestamp"], indices = [Index("timestamp")])
data class RoomSample(
    val roomId: String,
    val timestamp: Long,
    val actualTemperature: Double?,
    val setPointTemperature: Double?,
    val valvePosition: Double?,
    /** Relative humidity in %, helps to detect an open window (since DB v3). */
    val humidity: Int? = null,
    /** Actual temperature measured at the valve, if reported (since DB v11). */
    val valveActualTemperature: Double? = null,
)

/** One snapshot of a single floor heating channel. */
@Entity(
    tableName = "circuit_sample",
    primaryKeys = ["deviceId", "channelIndex", "timestamp"],
    indices = [Index("timestamp")],
)
data class CircuitSample(
    val deviceId: String,
    val channelIndex: Int,
    val timestamp: Long,
    val valvePosition: Double?,
    /** Raw `valveState` (e.g. ADAPTION_DONE, ADJUSTMENT_TOO_BIG), since DB v9; null before. */
    val valveState: String? = null,
)

/** Outside weather at the time of a snapshot; one row per recording, shared by all rooms. */
@Entity(tableName = "weather_sample")
data class WeatherSample(
    @PrimaryKey val timestamp: Long,
    val outsideTemperature: Double?,
    /** Water vapour outside in g/m³ (cloud `vaporAmount`, since DB v6). */
    val outsideAbsHumidity: Double? = null,
)

/** Hourly outside temperature forecast (Open-Meteo); replaced on every fetch (since DB v4). */
@Entity(tableName = "forecast_sample")
data class ForecastSample(
    @PrimaryKey val timestamp: Long,
    val temperature: Double,
    val fetchedAt: Long,
)

/**
 * Hourly global (shortwave) radiation on a horizontal surface from Open-Meteo, in W/m² (since DB v10).
 * [timestamp] is the **start** of the hour the value is the mean of. Kept like the history (past
 * hours are overwritten by later fetches), so the grey box can learn the solar gain.
 */
@Entity(tableName = "solar_sample")
data class SolarSample(
    @PrimaryKey val timestamp: Long,
    val radiation: Double,
    val fetchedAt: Long,
)

/**
 * One heat-up prediction of the probe run (step 5, since DB v5). [strategy] lets other models
 * (grey box, AI in simulation mode) predict side by side with the physics model.
 */
@Entity(
    tableName = "prediction",
    primaryKeys = ["roomId", "strategy", "eventTime"],
    indices = [Index("eventTime")],
)
data class PredictionEntity(
    val roomId: String,
    val strategy: String,
    val eventTime: Long,
    val createdAt: Long,
    val targetTemperature: Double,
    val startTemperature: Double,
    val predictedReach: Long?,
    val modelSource: String,
    val evaluatedAt: Long? = null,
    val actualReach: Long? = null,
    val outcome: String? = null,
)

/**
 * One fitted grey-box model version of a room (since DB v7). The model in use is the newest row with
 * [adopted]; rejected candidates are kept so the improvement over time is visible.
 */
@Entity(tableName = "room_model", primaryKeys = ["roomId", "fittedAt"])
data class RoomModelEntity(
    val roomId: String,
    val fittedAt: Long,
    val k: Double,
    val power: Double,
    val gain: Double,
    val lagHours: Int,
    val kSe: Double,
    val powerSe: Double,
    val gainSe: Double,
    val rmse: Double,
    val n: Int,
    /** One-step error on the hold-out week; null for the first model. */
    val holdoutRmse: Double?,
    /** Error of the model in use before, on the same week. */
    val previousHoldoutRmse: Double?,
    val adopted: Boolean,
    val priorK: Double,
    val priorKSd: Double,
    val priorPower: Double,
    val priorPowerSd: Double,
    val priorGain: Double,
    val priorGainSd: Double,
    /** Solar gain in K/h per kW/m² global radiation (since DB v10; 0 in older versions). */
    @ColumnInfo(defaultValue = "0") val solar: Double = 0.0,
    @ColumnInfo(defaultValue = "0") val solarSe: Double = 0.0,
    @ColumnInfo(defaultValue = "0") val priorSolar: Double = 0.0,
    /** 0 = the version was fitted without a solar term. */
    @ColumnInfo(defaultValue = "0") val priorSolarSd: Double = 0.0,
)

/** Step 6: setback temperature of a room on one weekday (since DB v8); [weekday] is a `Weekday` name. */
@Entity(tableName = "comfort_day", primaryKeys = ["roomId", "weekday"])
data class ComfortDayEntity(
    val roomId: String,
    val weekday: String,
    val ecoTemperature: Double,
)

/** Step 6: one comfort window ("warm by" [start] … "may cool from" [end], minutes of the day, since DB v8). */
@Entity(tableName = "comfort_window", primaryKeys = ["roomId", "weekday", "start"])
data class ComfortWindowEntity(
    val roomId: String,
    val weekday: String,
    val start: Int,
    val end: Int,
    val temperature: Double,
)

@Dao
interface HistoryDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertRooms(samples: List<RoomSample>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertCircuits(samples: List<CircuitSample>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertWeather(sample: WeatherSample)

    @Query("SELECT * FROM circuit_sample WHERE timestamp >= :since ORDER BY timestamp")
    fun circuitSamplesSince(since: Long): Flow<List<CircuitSample>>

    @Query("SELECT * FROM circuit_sample WHERE timestamp >= :since ORDER BY timestamp")
    suspend fun circuitSamplesSinceOnce(since: Long): List<CircuitSample>

    @Query("SELECT * FROM weather_sample WHERE timestamp >= :since ORDER BY timestamp")
    fun weatherSamplesSince(since: Long): Flow<List<WeatherSample>>

    @Query("DELETE FROM weather_sample WHERE timestamp < :before")
    suspend fun deleteWeatherSamplesBefore(before: Long)

    @Query("DELETE FROM weather_sample")
    suspend fun clearWeather()

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertForecast(samples: List<ForecastSample>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSolar(samples: List<SolarSample>)

    @Query("SELECT * FROM solar_sample WHERE timestamp >= :since ORDER BY timestamp")
    suspend fun solarSince(since: Long): List<SolarSample>

    @Query("SELECT MAX(fetchedAt) FROM solar_sample")
    suspend fun lastSolarFetch(): Long?

    @Query("DELETE FROM solar_sample WHERE timestamp < :before")
    suspend fun deleteSolarBefore(before: Long)

    @Query("DELETE FROM solar_sample")
    suspend fun clearSolar()

    /** Old forecast hours are dropped; past hours are covered by the measured weather_sample. */
    @Query("DELETE FROM forecast_sample WHERE timestamp < :before OR fetchedAt < :olderFetchThan")
    suspend fun pruneForecast(before: Long, olderFetchThan: Long)

    @Query("SELECT * FROM forecast_sample WHERE timestamp >= :since ORDER BY timestamp")
    fun forecastSince(since: Long): Flow<List<ForecastSample>>

    @Query("SELECT * FROM forecast_sample WHERE timestamp BETWEEN :from AND :to ORDER BY timestamp")
    suspend fun forecastBetween(from: Long, to: Long): List<ForecastSample>

    @Query("SELECT MAX(fetchedAt) FROM forecast_sample")
    suspend fun lastForecastFetch(): Long?

    @Query("DELETE FROM forecast_sample")
    suspend fun clearForecast()

    @Query("SELECT * FROM forecast_sample WHERE timestamp >= :from ORDER BY timestamp")
    suspend fun forecastFrom(from: Long): List<ForecastSample>

    /** Replaces predictions that are not evaluated yet (re-planned with newer data). */
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPredictions(predictions: List<PredictionEntity>)

    @Query("SELECT * FROM prediction WHERE evaluatedAt IS NULL AND eventTime < :now")
    suspend fun openPredictions(now: Long): List<PredictionEntity>

    @Query("SELECT * FROM prediction WHERE roomId = :roomId AND eventTime >= :since ORDER BY eventTime")
    fun predictionsSince(roomId: String, since: Long): Flow<List<PredictionEntity>>

    @Query("SELECT * FROM prediction WHERE eventTime >= :since ORDER BY eventTime")
    suspend fun allPredictionsSince(since: Long): List<PredictionEntity>

    @Query("DELETE FROM prediction WHERE eventTime < :before")
    suspend fun deletePredictionsBefore(before: Long)

    @Query("DELETE FROM prediction")
    suspend fun clearPredictions()

    @Query("SELECT MAX(timestamp) FROM room_sample")
    suspend fun lastTimestamp(): Long?

    /** Timestamps of the most recent recordings, newest first. */
    @Query("SELECT DISTINCT timestamp FROM room_sample WHERE timestamp >= :from AND timestamp <= :to ORDER BY timestamp")
    suspend fun timestampsBetween(from: Long, to: Long): List<Long>

    @Query("SELECT DISTINCT timestamp FROM room_sample ORDER BY timestamp DESC LIMIT :n")
    suspend fun lastTimestamps(n: Int): List<Long>

    @Query("SELECT * FROM room_sample WHERE timestamp = :timestamp")
    suspend fun roomSamplesAt(timestamp: Long): List<RoomSample>

    @Query("SELECT * FROM room_sample WHERE timestamp >= :since ORDER BY timestamp")
    fun roomSamplesSince(since: Long): Flow<List<RoomSample>>

    @Query("SELECT * FROM room_sample WHERE roomId = :roomId AND timestamp >= :since ORDER BY timestamp")
    suspend fun roomSamples(roomId: String, since: Long): List<RoomSample>

    @Query("SELECT * FROM room_sample WHERE timestamp >= :since ORDER BY timestamp")
    suspend fun roomSamplesSinceOnce(since: Long): List<RoomSample>

    @Query("SELECT * FROM weather_sample WHERE timestamp >= :since ORDER BY timestamp")
    suspend fun weatherSamplesSinceOnce(since: Long): List<WeatherSample>

    @Query("DELETE FROM room_sample WHERE timestamp < :before")
    suspend fun deleteRoomSamplesBefore(before: Long)

    @Query("DELETE FROM circuit_sample WHERE timestamp < :before")
    suspend fun deleteCircuitSamplesBefore(before: Long)

    // --- Export/import (in time slices, so two years don't have to fit into memory at once) ---

    @Query("SELECT MIN(timestamp) FROM room_sample")
    suspend fun firstTimestamp(): Long?

    @Query("SELECT * FROM room_sample WHERE timestamp >= :from AND timestamp < :to ORDER BY timestamp")
    suspend fun roomSamplesBetween(from: Long, to: Long): List<RoomSample>

    @Query("SELECT * FROM circuit_sample WHERE timestamp >= :from AND timestamp < :to ORDER BY timestamp")
    suspend fun circuitSamplesBetween(from: Long, to: Long): List<CircuitSample>

    @Query("SELECT * FROM weather_sample WHERE timestamp >= :from AND timestamp < :to ORDER BY timestamp")
    suspend fun weatherSamplesBetween(from: Long, to: Long): List<WeatherSample>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertWeatherAll(samples: List<WeatherSample>)

    @Query("DELETE FROM room_sample")
    suspend fun clearRooms()

    @Query("DELETE FROM circuit_sample")
    suspend fun clearCircuits()

    // --- Grey-box room model (since v7) ---

    @Query("SELECT DISTINCT roomId FROM room_sample")
    suspend fun roomIds(): List<String>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertRoomModel(model: RoomModelEntity)

    @Query("SELECT * FROM room_model WHERE roomId = :roomId AND adopted = 1 ORDER BY fittedAt DESC LIMIT 1")
    suspend fun currentRoomModel(roomId: String): RoomModelEntity?

    /** Newest versions first, adopted or not (detail view). */
    @Query("SELECT * FROM room_model WHERE roomId = :roomId ORDER BY fittedAt DESC LIMIT :limit")
    suspend fun roomModelVersions(roomId: String, limit: Int): List<RoomModelEntity>

    @Query("SELECT MAX(fittedAt) FROM room_model WHERE roomId = :roomId")
    suspend fun lastRoomModelFit(roomId: String): Long?

    @Query("DELETE FROM room_model")
    suspend fun clearRoomModels()

    // --- Comfort windows (step 6, since v8) ---

    @Query("SELECT * FROM comfort_day WHERE roomId = :roomId")
    suspend fun comfortDays(roomId: String): List<ComfortDayEntity>

    @Query("SELECT * FROM comfort_window WHERE roomId = :roomId ORDER BY weekday, start")
    suspend fun comfortWindows(roomId: String): List<ComfortWindowEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertComfortDays(days: List<ComfortDayEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertComfortWindows(windows: List<ComfortWindowEntity>)

    @Query("DELETE FROM comfort_day WHERE roomId = :roomId")
    suspend fun deleteComfortDays(roomId: String)

    @Query("DELETE FROM comfort_window WHERE roomId = :roomId")
    suspend fun deleteComfortWindows(roomId: String)

    /** Replaces all comfort settings of one room at once (editor save). */
    @Transaction
    suspend fun replaceComfort(roomId: String, days: List<ComfortDayEntity>, windows: List<ComfortWindowEntity>) {
        deleteComfortDays(roomId)
        deleteComfortWindows(roomId)
        insertComfortDays(days)
        insertComfortWindows(windows)
    }

    @Query("DELETE FROM comfort_day")
    suspend fun clearComfortDays()

    @Query("DELETE FROM comfort_window")
    suspend fun clearComfortWindows()

    @Query("SELECT * FROM comfort_day")
    suspend fun allComfortDays(): List<ComfortDayEntity>

    @Query("SELECT * FROM comfort_window ORDER BY roomId, weekday, start")
    suspend fun allComfortWindows(): List<ComfortWindowEntity>

    /** Import: replaces the comfort settings of all rooms at once. */
    @Transaction
    suspend fun replaceAllComfort(days: List<ComfortDayEntity>, windows: List<ComfortWindowEntity>) {
        clearComfortDays()
        clearComfortWindows()
        insertComfortDays(days)
        insertComfortWindows(windows)
    }
}

@Database(
    entities = [RoomSample::class, CircuitSample::class, WeatherSample::class, ForecastSample::class, PredictionEntity::class, RoomModelEntity::class,
        ComfortDayEntity::class, ComfortWindowEntity::class, SolarSample::class],
    version = 11,
    exportSchema = false,
)
abstract class HistoryDatabase : RoomDatabase() {
    abstract fun dao(): HistoryDao

    companion object {
        /** v2: outside temperature (weather_sample). Existing history is kept. */
        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `weather_sample` " +
                        "(`timestamp` INTEGER NOT NULL, `outsideTemperature` REAL, PRIMARY KEY(`timestamp`))",
                )
            }
        }

        /** v3: humidity per room sample. */
        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `room_sample` ADD COLUMN `humidity` INTEGER")
            }
        }

        /** v4: outside temperature forecast. */
        private val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `forecast_sample` (`timestamp` INTEGER NOT NULL, " +
                        "`temperature` REAL NOT NULL, `fetchedAt` INTEGER NOT NULL, PRIMARY KEY(`timestamp`))",
                )
            }
        }

        /** v5: probe run predictions. */
        private val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `prediction` (`roomId` TEXT NOT NULL, `strategy` TEXT NOT NULL, " +
                        "`eventTime` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL, `targetTemperature` REAL NOT NULL, " +
                        "`startTemperature` REAL NOT NULL, `predictedReach` INTEGER, `modelSource` TEXT NOT NULL, " +
                        "`evaluatedAt` INTEGER, `actualReach` INTEGER, `outcome` TEXT, " +
                        "PRIMARY KEY(`roomId`, `strategy`, `eventTime`))",
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_prediction_eventTime` ON `prediction` (`eventTime`)")
            }
        }

        /** v6: absolute outside humidity (for the open-window detection). */
        private val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `weather_sample` ADD COLUMN `outsideAbsHumidity` REAL")
            }
        }

        /** v7: grey-box model versions per room. */
        private val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `room_model` (`roomId` TEXT NOT NULL, `fittedAt` INTEGER NOT NULL, " +
                        "`k` REAL NOT NULL, `power` REAL NOT NULL, `gain` REAL NOT NULL, `lagHours` INTEGER NOT NULL, " +
                        "`kSe` REAL NOT NULL, `powerSe` REAL NOT NULL, `gainSe` REAL NOT NULL, `rmse` REAL NOT NULL, " +
                        "`n` INTEGER NOT NULL, `holdoutRmse` REAL, `previousHoldoutRmse` REAL, `adopted` INTEGER NOT NULL, " +
                        "`priorK` REAL NOT NULL, `priorKSd` REAL NOT NULL, `priorPower` REAL NOT NULL, " +
                        "`priorPowerSd` REAL NOT NULL, `priorGain` REAL NOT NULL, `priorGainSd` REAL NOT NULL, " +
                        "PRIMARY KEY(`roomId`, `fittedAt`))",
                )
            }
        }

        /** v8: comfort windows + setback temperature per room and weekday (step 6). */
        private val MIGRATION_7_8 = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `comfort_day` (`roomId` TEXT NOT NULL, `weekday` TEXT NOT NULL, " +
                        "`ecoTemperature` REAL NOT NULL, PRIMARY KEY(`roomId`, `weekday`))",
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `comfort_window` (`roomId` TEXT NOT NULL, `weekday` TEXT NOT NULL, " +
                        "`start` INTEGER NOT NULL, `end` INTEGER NOT NULL, `temperature` REAL NOT NULL, " +
                        "PRIMARY KEY(`roomId`, `weekday`, `start`))",
                )
            }
        }

        /** v9: valve state per circuit sample (fault periods). */
        private val MIGRATION_8_9 = object : Migration(8, 9) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `circuit_sample` ADD COLUMN `valveState` TEXT")
            }
        }

        /** v10: solar radiation (Open-Meteo) + solar term of the grey box. */
        private val MIGRATION_9_10 = object : Migration(9, 10) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `solar_sample` (`timestamp` INTEGER NOT NULL, " +
                        "`radiation` REAL NOT NULL, `fetchedAt` INTEGER NOT NULL, PRIMARY KEY(`timestamp`))",
                )
                for (column in listOf("solar", "solarSe", "priorSolar", "priorSolarSd")) {
                    db.execSQL("ALTER TABLE `room_model` ADD COLUMN `$column` REAL NOT NULL DEFAULT 0")
                }
            }
        }

        /** v11: actual valve temperature per room sample. */
        private val MIGRATION_10_11 = object : Migration(10, 11) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `room_sample` ADD COLUMN `valveActualTemperature` REAL")
            }
        }

        fun create(context: Context): HistoryDatabase =
            Room.databaseBuilder(context, HistoryDatabase::class.java, "history.db")
                .addMigrations(
                    MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7,
                    MIGRATION_7_8, MIGRATION_8_9, MIGRATION_9_10, MIGRATION_10_11,
                )
                .build()
    }
}

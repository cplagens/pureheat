/*
 * PureHeat – Copyright 2026 Christian Plagens
 * Licensed under the Apache License, Version 2.0 (see LICENSE.md).
 * SPDX-License-Identifier: Apache-2.0
 */
package de.cplagens.pureheat

import android.app.Application
import de.cplagens.pureheat.data.CredentialStore
import de.cplagens.pureheat.data.HeatingRepository
import de.cplagens.pureheat.data.HistoryWorker
import de.cplagens.pureheat.data.ViewSettings
import de.cplagens.pureheat.data.export.DataTransfer
import de.cplagens.pureheat.data.history.HistoryDatabase
import de.cplagens.pureheat.data.source.LoginStore
import de.cplagens.pureheat.ha.HaCredentialStore
import de.cplagens.pureheat.ha.HaMappingStore

class PureHeatApp : Application() {
    /** Cloud (incl. demo) or Home Assistant login – see [LoginStore]. */
    val logins by lazy { LoginStore(CredentialStore(this), HaCredentialStore(this), HaMappingStore(this)) }
    private val database by lazy { HistoryDatabase.create(this) }
    val repository by lazy { HeatingRepository(this, logins, database.dao()) }
    val viewSettings by lazy { ViewSettings(this) }
    val recordingSettings by lazy { de.cplagens.pureheat.data.RecordingSettings(this) }
    val dataTransfer by lazy { DataTransfer(database.dao(), repository.descriptions, viewSettings, logins) { recordingSettings.current() } }

    override fun onCreate() {
        super.onCreate()
        if (logins.load() != null) HistoryWorker.schedule(this, recordingSettings.current())
    }
}

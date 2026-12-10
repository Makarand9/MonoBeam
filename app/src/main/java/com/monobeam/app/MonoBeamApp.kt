package com.monobeam.app

import android.app.Application
import com.monobeam.app.audio.MonoBeamAudio
import com.monobeam.app.data.MonoBeamStore
import com.monobeam.app.data.DrivingDynamicsEngine
import com.monobeam.app.data.TimelineStore
import com.monobeam.app.nav.NavigationController
import com.monobeam.app.offline.OfflinePackManager
import com.monobeam.app.routing.MonoBeamRouter
import org.maplibre.android.MapLibre

class MonoBeamApp : Application() {
    lateinit var store: MonoBeamStore
        private set
    lateinit var timeline: TimelineStore
        private set
    lateinit var drivingDynamics: DrivingDynamicsEngine
        private set
    lateinit var audio: MonoBeamAudio
        private set
    lateinit var packManager: OfflinePackManager
        private set
    lateinit var router: MonoBeamRouter
        private set
    lateinit var navController: NavigationController
        private set

    override fun onCreate() {
        super.onCreate()
        MapLibre.getInstance(this)
        store = MonoBeamStore(this)
        timeline = TimelineStore(this)
        drivingDynamics = DrivingDynamicsEngine(this)
        audio = MonoBeamAudio(this, store)
        packManager = OfflinePackManager(this, store, audio)
        router = MonoBeamRouter(store, packManager, drivingDynamics)
        navController = NavigationController(this, router, audio)
        packManager.scheduleAutoUpdates(store.autoUpdateWifiOnly.value)
    }
}

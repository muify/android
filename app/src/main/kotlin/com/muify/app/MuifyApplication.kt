package com.muify.app

import android.app.Application
import com.muify.app.debug.Diagnostics
import com.muify.app.di.AppContainer

class MuifyApplication : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        Diagnostics.init(this)
        Diagnostics.log(
            "app",
            "process start version=${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}) " +
                "${Diagnostics.deviceSummary()} ${Diagnostics.memorySummary()}",
        )
        container = AppContainer(this)
        container.playback.connect()
    }
}

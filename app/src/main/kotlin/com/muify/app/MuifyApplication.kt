package com.muify.app

import android.app.Application
import com.muify.app.di.AppContainer

class MuifyApplication : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        container.playback.connect()
    }
}

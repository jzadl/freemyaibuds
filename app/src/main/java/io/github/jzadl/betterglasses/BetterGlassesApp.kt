package io.github.jzadl.betterglasses

import android.app.Application

class BetterGlassesApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}

package io.github.tanay7.cleaner

import android.app.Application
import io.github.tanay7.cleaner.sys.AutoClean
import io.github.tanay7.cleaner.ui.Look
import io.github.tanay7.photocleaner.Bridge

/**
 * Gives Photo Cleaner the app's look (set here, so it holds when Android starts the app on Photo Cleaner's screen),
 * and keeps the automatic cleanup scheduled if it's on.
 */
class App : Application() {
    override fun onCreate() {
        super.onCreate()
        Bridge.colors = { Look.hostColors(it) }
        Bridge.look = { Look.apply(it) }
        AutoClean.schedule(this)
    }
}

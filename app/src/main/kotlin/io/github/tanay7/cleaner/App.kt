package io.github.tanay7.cleaner

import android.app.Application
import android.os.Looper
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
        // Once there's nothing more urgent to do: the first screen doesn't wait for it.
        Looper.myQueue().addIdleHandler {
            AutoClean.schedule(this)
            false
        }
    }
}

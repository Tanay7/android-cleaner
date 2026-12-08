package io.github.tanay7.cleaner.sys

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Runs [Jobs.autoClean] when Android says so: once a day or a week (Settings › Clean automatically, off unless you
 * turn it on), while the battery isn't low, and again after the phone restarts. What it did shows on Home and in
 * Settings, not in a notification.
 */
class AutoClean : JobService() {
    @Volatile private var cancel = AtomicBoolean()

    override fun onStartJob(params: JobParameters): Boolean {
        val stop = AtomicBoolean()
        cancel = stop
        Thread({
            var later = false
            try {
                later = !Jobs.autoClean(applicationContext, stop)
            } catch (t: Throwable) {
                android.util.Log.w("LeanCleaner", "automatic cleanup failed", t)
            } finally {
                jobFinished(params, later && !stop.get())
            }
        }, "auto clean").apply { isDaemon = true }.start()
        return true
    }

    /** Android wants it to stop (the battery ran low): it stops between two files and runs again another time. */
    override fun onStopJob(params: JobParameters): Boolean {
        cancel.set(true)
        return true
    }

    companion object {
        const val JOB_ID = 4101

        /** Schedules (or cancels) the automatic cleanup as Settings say. */
        fun schedule(ctx: Context) {
            val js = ctx.getSystemService(JobScheduler::class.java) ?: return
            val days = Prefs(ctx).autoDays
            if (days <= 0) {
                js.cancel(JOB_ID)
                return
            }
            val period = days * 86_400_000L
            // Not again if it's waiting already: that would start its wait over.
            if (js.getPendingJob(JOB_ID)?.intervalMillis == period) return
            val job = JobInfo.Builder(JOB_ID, ComponentName(ctx, AutoClean::class.java))
                .setPeriodic(period, 6 * 3_600_000L)
                .setRequiresBatteryNotLow(true)
                .setPersisted(true)
                .build()
            runCatching { js.schedule(job) }
        }
    }
}

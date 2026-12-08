package io.github.tanay7.photocleaner

/**
 * Photo Cleaner's log lines: to Android's log exactly as in the standalone app, and to a host app's own log through
 * [sink], if it sets one (File Explorer does; Lean Cleaner keeps no log of its own, so it doesn't).
 */
object Log {
    /** Where a host app takes the lines: Android's priority (Log.DEBUG...), the tag, the text, what was thrown. */
    fun interface Sink {
        fun log(priority: Int, tag: String, msg: String, tr: Throwable?)
    }

    @JvmStatic
    @Volatile
    var sink: Sink? = null

    private fun send(priority: Int, tag: String, msg: String, tr: Throwable?) {
        // The log must never take the app down.
        try {
            sink?.log(priority, tag, msg, tr)
        } catch (_: Throwable) {
        }
    }

    fun v(tag: String, msg: String): Int { send(android.util.Log.VERBOSE, tag, msg, null); return android.util.Log.v(tag, msg) }
    fun d(tag: String, msg: String): Int { send(android.util.Log.DEBUG, tag, msg, null); return android.util.Log.d(tag, msg) }
    fun i(tag: String, msg: String): Int { send(android.util.Log.INFO, tag, msg, null); return android.util.Log.i(tag, msg) }
    fun w(tag: String, msg: String): Int { send(android.util.Log.WARN, tag, msg, null); return android.util.Log.w(tag, msg) }
    fun w(tag: String, msg: String, tr: Throwable?): Int { send(android.util.Log.WARN, tag, msg, tr); return android.util.Log.w(tag, msg, tr) }
    fun e(tag: String, msg: String): Int { send(android.util.Log.ERROR, tag, msg, null); return android.util.Log.e(tag, msg) }
    fun e(tag: String, msg: String, tr: Throwable?): Int { send(android.util.Log.ERROR, tag, msg, tr); return android.util.Log.e(tag, msg, tr) }
}

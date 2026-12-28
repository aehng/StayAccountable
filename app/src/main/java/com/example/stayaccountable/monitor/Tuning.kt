package com.example.stayaccountable.monitor

import android.content.Context
import com.example.stayaccountable.BuildConfig
import com.stayaccountable.engine.TuningLog
import java.io.File

/**
 * The beta tuning log: screen text, the app, matches and timing, in the app's private storage.
 * It is never uploaded. Only debug builds have it.
 */
object Tuning {
    private const val MAX_BYTES = 20L * 1024 * 1024
    private var log: TuningLog? = null

    private fun log(context: Context) =
        log ?: TuningLog(File(context.filesDir, "tuning"), MAX_BYTES).also { log = it }

    private fun prefs(context: Context) = context.getSharedPreferences("tuning", Context.MODE_PRIVATE)

    fun isOn(context: Context) = BuildConfig.DEBUG && prefs(context).getBoolean("on", true)

    fun setOn(context: Context, on: Boolean) {
        prefs(context).edit().putBoolean("on", on).apply()
        if (!on) clear(context)
    }

    fun record(context: Context, app: String, text: String, hits: List<String>, nodes: Int, millis: Long) {
        if (isOn(context)) runCatching { log(context).record(System.currentTimeMillis(), app, text, hits, nodes, millis) }
    }

    fun clear(context: Context) = log(context).clear()
}

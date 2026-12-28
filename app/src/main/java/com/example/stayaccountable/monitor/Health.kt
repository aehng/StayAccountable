package com.example.stayaccountable.monitor

import android.content.ComponentName
import android.content.Context
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import androidx.core.app.NotificationManagerCompat
import com.example.stayaccountable.data.Repo
import com.stayaccountable.engine.MonitorState

/** Whether monitoring works right now, and telling the backend when that changes. */
object Health {
    private fun prefs(context: Context) = context.getSharedPreferences("monitor", Context.MODE_PRIVATE)

    fun isPaused(context: Context) = prefs(context).getBoolean("paused", false)

    fun setPaused(context: Context, paused: Boolean) {
        prefs(context).edit().putBoolean("paused", paused).apply()
        report(context)
    }

    fun hasAccess(context: Context): Boolean {
        val mine = ComponentName(context, MonitorService::class.java)
        val enabled = Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
        return enabled.orEmpty().split(':').any { ComponentName.unflattenFromString(it) == mine }
    }

    fun notificationsOn(context: Context) = NotificationManagerCompat.from(context).areNotificationsEnabled()

    fun batteryUnrestricted(context: Context) =
        context.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(context.packageName)

    fun current(context: Context): MonitorState {
        val access = hasAccess(context)
        // Android binds an enabled service to this process; give it a moment after a fresh start.
        val running = MonitorService.connected || SystemClock.elapsedRealtime() - MonitorService.processStart < 10_000
        return MonitorState.of(access, running, isPaused(context), notificationsOn(context))
    }

    /** Sends a heartbeat, plus a status event if the state changed since the last report. */
    fun report(context: Context, state: MonitorState = current(context)) {
        val uid = Repo.uid ?: return
        val key = "reported_$uid"
        val previous = prefs(context).getString(key, null)?.let { saved -> MonitorState.entries.firstOrNull { it.id == saved } }
        // The device document first: alerts use its name.
        Repo.heartbeat(context, state.id)
        state.changeFrom(previous)?.let { Repo.recordStatus(context, it) }
        // Until monitoring has worked once there is nothing to lose, so missing access is not remembered.
        if (previous != null || state == MonitorState.OK) prefs(context).edit().putString(key, state.id).apply()
    }
}

package com.example.stayaccountable.monitor

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.ComponentName
import android.content.Context
import android.os.Build
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import androidx.core.app.NotificationManagerCompat
import com.example.stayaccountable.data.Repo
import com.stayaccountable.engine.Gap
import com.stayaccountable.engine.MonitorState

/** Whether monitoring works right now, and telling the backend when that changes. */
object Health {
    private fun prefs(context: Context) = context.getSharedPreferences("monitor", Context.MODE_PRIVATE)

    /** This phone only holds a partner accountable: it is not read and does not check in. */
    fun watchOnly(context: Context) = prefs(context).getBoolean("watchOnly_${Repo.uid}", false)

    /** Turning monitoring off on a phone that had it tells the partner. */
    fun setWatchOnly(context: Context, value: Boolean) {
        val uid = Repo.uid ?: return
        val prefs = prefs(context)
        if (value && prefs.getString("reported_$uid", null) != null) {
            Repo.heartbeat(context, "watch_only")
            Repo.recordStatus(context, "watch_only")
        }
        prefs.edit().putBoolean("watchOnly_$uid", value).remove("reported_$uid").apply()
    }

    /** Notes that the app is running now, so a later start can tell how long it was not. */
    fun alive(context: Context) {
        val now = System.currentTimeMillis()
        val prefs = prefs(context)
        if (now - prefs.getLong("alive", 0) < 60_000) return
        prefs.edit().putLong("alive", now).putInt("boot", bootCount(context)).apply()
    }

    /** Records a break if monitoring had been working and the app has not run for a while. */
    fun reportGap(context: Context) {
        val uid = Repo.uid ?: return
        if (watchOnly(context)) return
        val prefs = prefs(context)
        if (prefs.getString("reported_$uid", null) != MonitorState.OK.id) return
        val lastAlive = prefs.getLong("alive", 0)
        val cause = Gap.cause(
            lastAlive,
            System.currentTimeMillis(),
            rebooted = prefs.getInt("boot", 0) != bootCount(context),
            updated = context.packageManager.getPackageInfo(context.packageName, 0).lastUpdateTime > lastAlive,
            userStopped = userStoppedSince(context, lastAlive),
        ) ?: return
        Repo.recordBreak(context, cause, lastAlive)
        prefs.edit().remove("alive").apply()
    }

    private fun bootCount(context: Context) = Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, 0)

    // Android only says why an app stopped from version 11.
    private fun userStoppedSince(context: Context, time: Long): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return false
        val last = context.getSystemService(ActivityManager::class.java)
            .getHistoricalProcessExitReasons(context.packageName, 0, 1).firstOrNull() ?: return false
        return last.timestamp >= time && last.reason == ApplicationExitInfo.REASON_USER_REQUESTED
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
        return MonitorState.of(access, running, notificationsOn(context))
    }

    /** Sends a heartbeat, plus a status event if the state changed since the last report. */
    fun report(context: Context, state: MonitorState = current(context)) {
        val uid = Repo.uid ?: return
        if (watchOnly(context)) return
        // A new install of a phone that was here before has to be noticed before its heartbeat overwrites the old one.
        if (Repo.checkReinstall(context) { report(context, state) }) return
        alive(context)
        val key = "reported_$uid"
        val previous = prefs(context).getString(key, null)?.let { saved -> MonitorState.entries.firstOrNull { it.id == saved } }
        // The device document first: alerts use its name.
        Repo.heartbeat(context, state.id)
        state.changeFrom(previous)?.let { Repo.recordStatus(context, it) }
        // Until monitoring has worked once there is nothing to lose, so missing access is not remembered.
        if (previous != null || state == MonitorState.OK) prefs(context).edit().putString(key, state.id).apply()
    }
}

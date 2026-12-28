package com.example.stayaccountable

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.os.Build
import com.example.stayaccountable.monitor.Health
import com.example.stayaccountable.monitor.Heartbeat
import com.google.firebase.auth.ktx.auth
import com.google.firebase.firestore.ktx.firestore
import com.google.firebase.ktx.Firebase

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        // Must happen before anything else touches Firebase.
        if (BuildConfig.USE_EMULATOR) {
            Firebase.auth.useEmulator("127.0.0.1", 9099)
            Firebase.firestore.useEmulator("127.0.0.1", 8080)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = getSystemService(NotificationManager::class.java)
            // Older builds told the monitored person about each flagged word.
            manager.deleteNotificationChannel("alerts")
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_STATUS, getString(R.string.channel_status), NotificationManager.IMPORTANCE_LOW),
            )
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_SUGGEST, getString(R.string.channel_suggest), NotificationManager.IMPORTANCE_DEFAULT),
            )
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_PARTNER, getString(R.string.channel_partner), NotificationManager.IMPORTANCE_HIGH),
            )
        }
        // Before anything marks the app as alive again.
        Health.reportGap(this)
        Heartbeat.schedule(this)
    }

    companion object {
        const val CHANNEL_STATUS = "status"
        const val CHANNEL_SUGGEST = "suggestions"
        // The worker names this channel when it sends a push.
        const val CHANNEL_PARTNER = "partner"
    }
}

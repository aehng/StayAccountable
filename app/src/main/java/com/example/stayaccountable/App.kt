package com.example.stayaccountable

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.os.Build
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
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_ALERTS, getString(R.string.channel_alerts), NotificationManager.IMPORTANCE_DEFAULT),
            )
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_STATUS, getString(R.string.channel_status), NotificationManager.IMPORTANCE_LOW),
            )
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_PARTNER, getString(R.string.channel_partner), NotificationManager.IMPORTANCE_HIGH),
            )
        }
        Heartbeat.schedule(this)
    }

    companion object {
        const val CHANNEL_ALERTS = "alerts"
        const val CHANNEL_STATUS = "status"
        // The worker names this channel when it sends a push.
        const val CHANNEL_PARTNER = "partner"
    }
}

package com.example.stayaccountable

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.example.stayaccountable.data.Repo
import com.example.stayaccountable.ui.MainActivity
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage

/**
 * Receives partner alerts. Android shows them itself while the app is in the background;
 * this only has to show the ones that arrive while it is open.
 */
class PushService : FirebaseMessagingService() {
    override fun onNewToken(token: String) = Repo.savePushToken(this, token)

    // notify() does nothing without the permission, which the home screen asks for.
    @SuppressLint("MissingPermission")
    override fun onMessageReceived(message: RemoteMessage) {
        val content = message.notification ?: return
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val notification = NotificationCompat.Builder(this, App.CHANNEL_PARTNER)
            .setSmallIcon(R.drawable.ic_shield)
            .setContentTitle(content.title)
            .setContentText(content.body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(content.body))
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        NotificationManagerCompat.from(this).notify(message.messageId.hashCode(), notification)
    }
}

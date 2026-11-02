package com.nyx.app.notifications

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import com.nyx.app.MainActivity
import com.nyx.app.NyxApplication
import com.nyx.app.R

class NyxMessagingService : FirebaseMessagingService() {
    override fun onNewToken(token: String) {
        (application as? NyxApplication)?.container?.registerPushToken(token)
    }

    override fun onMessageReceived(message: RemoteMessage) {
        // Push payloads deliberately contain no message body or other private conversation text.
        val manager = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "Nyx messages", NotificationManager.IMPORTANCE_HIGH),
            )
        }
        val launch = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            message.data["conversation_id"]?.let { putExtra("conversation_id", it) }
            message.data["group_id"]?.let { putExtra("group_id", it) }
            message.data["type"]?.let { putExtra("notification_type", it) }
        }
        val pending = PendingIntent.getActivity(
            this, 401, launch,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val type = message.data["type"].orEmpty()
        val fallback = when (type) {
            "parent_live_request" -> "طلب إشراف مباشر جديد. افتح Nyx للمراجعة والموافقة من جهاز القاصر."
            "parent_live_started" -> "بدأت جلسة الإشراف المباشر بعد الموافقة الصريحة."
            "parent_live_ended" -> "انتهت جلسة الإشراف المباشر."
            else -> "عندك نشاط جديد"
        }
        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(message.notification?.title ?: "Nyx")
            .setContentText(message.notification?.body ?: fallback)
            .setContentIntent(pending)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .build()
        try { NotificationManagerCompat.from(this).notify((System.currentTimeMillis() % Int.MAX_VALUE).toInt(), notification) }
        catch (_: SecurityException) { /* Android 13+ notification permission has not been granted. */ }
    }

    companion object { private const val CHANNEL_ID = "nyx_messages" }
}

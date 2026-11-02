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
import com.nyx.app.domain.Rules
import com.nyx.app.R

class NyxMessagingService : FirebaseMessagingService() {
    override fun onNewToken(token: String) {
        (application as? NyxApplication)?.container?.registerPushToken(token)
    }

    override fun onMessageReceived(message: RemoteMessage) {
        // Push payloads contain IDs and event types only; private message bodies are never sent here.
        val data = message.data
        val groupId = data["group_id"].orEmpty()
        val conversationId = data["conversation_id"].orEmpty()
        val scopeType = if (groupId.isNotBlank()) "group" else "chat"
        val scopeId = if (groupId.isNotBlank()) groupId else conversationId
        val localPrefs = getSharedPreferences("nyx_prefs", MODE_PRIVATE)
        val owner = localPrefs.getString("account_username", "").orEmpty()
        val serverUrl = localPrefs.getString("server_url", "").orEmpty()
        val scopedOwner = if (owner.isNotBlank() && serverUrl.isNotBlank()) {
            Rules.chatDataScope(serverUrl, owner)
        } else {
            "device"
        }
        val hideContent = localPrefs.getBoolean("hide_notif_content", false)
        if (owner.isNotBlank() && scopeId.isNotBlank()) {
            val prefix = "scope_" + scopedOwner + "_" + scopeType + "_" + scopeId + "_"
            val mutedUntil = localPrefs.getLong(prefix + "muted_until", 0L)
            if (mutedUntil > System.currentTimeMillis()) return
        }
        val vip = owner.isNotBlank() && scopeId.isNotBlank() &&
            localPrefs.getBoolean("scope_" + scopedOwner + "_" + scopeType + "_" + scopeId + "_vip", false)
        val channelId = if (vip) {
            "nyx_vip_" + scopeId.filter { it.isLetterOrDigit() }.take(28)
        } else {
            "nyx_messages_v2"
        }
        val manager = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val importance = if (vip) NotificationManager.IMPORTANCE_HIGH else NotificationManager.IMPORTANCE_DEFAULT
            val channelName = if (vip) "Nyx VIP · ${if (scopeType == "group") "Group" else "Chat"}" else "Nyx messages"
            manager.createNotificationChannel(NotificationChannel(channelId, channelName, importance).apply {
                if (vip) {
                    enableVibration(true)
                    setShowBadge(true)
                    lockscreenVisibility = NotificationCompat.VISIBILITY_PRIVATE
                }
            })
        }
        val launch = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            data["conversation_id"]?.let { putExtra("conversation_id", it) }
            data["group_id"]?.let { putExtra("group_id", it) }
            data["type"]?.let { putExtra("notification_type", it) }
        }
        val pending = PendingIntent.getActivity(
            this, 401, launch,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val type = data["type"].orEmpty()
        val fallback = when (type) {
            "parent_live_request" -> "طلب إشراف مباشر جديد. افتح Nyx للمراجعة والموافقة من جهاز القاصر."
            "parent_live_started" -> "بدأت جلسة الإشراف المباشر بعد الموافقة الصريحة."
            "parent_live_ended" -> "انتهت جلسة الإشراف المباشر."
            else -> "عندك نشاط جديد"
        }
        val contentTitle = if (hideContent) "Nyx" else message.notification?.title ?: "Nyx"
        val contentText = if (hideContent) "عندك نشاط جديد" else message.notification?.body ?: fallback
        val notification = NotificationCompat.Builder(this, channelId)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(contentTitle)
            .setContentText(contentText)
            .setContentIntent(pending)
            .setAutoCancel(true)
            .setPriority(if (vip) NotificationCompat.PRIORITY_MAX else NotificationCompat.PRIORITY_DEFAULT)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .build()
        try { NotificationManagerCompat.from(this).notify((System.currentTimeMillis() % Int.MAX_VALUE).toInt(), notification) }
        catch (_: SecurityException) { /* Android 13+ notification permission has not been granted. */ }
    }


    companion object { private const val CHANNEL_ID = "nyx_messages" }
}

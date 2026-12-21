package com.wisal.app

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage

class WisalMessagingService : FirebaseMessagingService() {
    override fun onNewToken(token: String) {
        getSharedPreferences("wisal_push", Context.MODE_PRIVATE).edit().putString("fcm_token", token).apply()
        saveTokenForCurrentUser(token)
    }

    private fun saveTokenForCurrentUser(token: String) {
        val uid = com.google.firebase.auth.FirebaseAuth.getInstance().currentUser?.uid ?: return
        com.google.firebase.firestore.FirebaseFirestore.getInstance()
            .collection("users").document(uid)
            .set(mapOf("uid" to uid, "fcmToken" to token), com.google.firebase.firestore.SetOptions.merge())
    }

    override fun onMessageReceived(message: RemoteMessage) {
        val isCall = message.data["type"] == "incoming_call"
        val title = message.notification?.title ?: message.data["title"]
            ?: if (isCall) "مكالمة واردة في وصال" else "رسالة جديدة"
        val body = message.notification?.body ?: message.data["body"]
            ?: if (isCall) "اضغط لفتح وصال والرد على المكالمة." else "لديك رسالة جديدة في وصال"
        showNotification(title, body, isCall, message.data)
    }

    private fun showNotification(title: String, body: String, isCall: Boolean, data: Map<String, String>) {
        val channelId = if (isCall) "wisal_calls" else "wisal_messages"
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val sound = RingtoneManager.getDefaultUri(
                if (isCall) RingtoneManager.TYPE_RINGTONE else RingtoneManager.TYPE_NOTIFICATION
            )
            val audio = AudioAttributes.Builder()
                .setUsage(if (isCall) AudioAttributes.USAGE_NOTIFICATION_RINGTONE else AudioAttributes.USAGE_NOTIFICATION)
                .build()
            val channel = NotificationChannel(
                channelId,
                if (isCall) "مكالمات وصال" else "رسائل وصال",
                if (isCall) NotificationManager.IMPORTANCE_HIGH else NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = if (isCall) "تنبيهات المكالمات الواردة" else "تنبيهات الرسائل الجديدة"
                setSound(sound, audio)
                enableVibration(true)
                if (isCall) vibrationPattern = longArrayOf(0, 700, 350, 700, 350, 1000)
            }
            manager.createNotificationChannel(channel)
        }
        val notificationIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra("wisal_notification_type", data["type"].orEmpty())
            putExtra("wisal_notification_chat_id", data["chatId"].orEmpty())
            putExtra("wisal_notification_group_id", data["groupId"].orEmpty())
            putExtra("wisal_notification_sender_uid", data["senderUid"].orEmpty())
            putExtra("wisal_notification_call_id", data["callId"].orEmpty())
        }
        val openApp = PendingIntent.getActivity(
            this,
            (System.currentTimeMillis() % Int.MAX_VALUE).toInt(),
            notificationIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(this, channelId)
            .setSmallIcon(R.drawable.ic_wisal)
            .setCategory(if (isCall) NotificationCompat.CATEGORY_CALL else NotificationCompat.CATEGORY_MESSAGE)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(isCall)
            .setTimeoutAfter(if (isCall) 120_000L else 0L)
            .setContentTitle(title).setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setAutoCancel(true).setContentIntent(openApp)
            .setPriority(if (isCall) NotificationCompat.PRIORITY_MAX else NotificationCompat.PRIORITY_HIGH)
            .setFullScreenIntent(openApp, isCall)
            .setSound(RingtoneManager.getDefaultUri(if (isCall) RingtoneManager.TYPE_RINGTONE else RingtoneManager.TYPE_NOTIFICATION))
            .build()
        try { NotificationManagerCompat.from(this).notify((System.currentTimeMillis() % Int.MAX_VALUE).toInt(), notification) }
        catch (_: SecurityException) { }
    }
}

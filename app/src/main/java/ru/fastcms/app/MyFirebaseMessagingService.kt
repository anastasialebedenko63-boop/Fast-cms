package ru.fastcms.app

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

class MyFirebaseMessagingService : FirebaseMessagingService() {

    override fun onNewToken(token: String) {
        super.onNewToken(token)
        getSharedPreferences("fcms_fcm", Context.MODE_PRIVATE)
            .edit()
            .putString("token", token)
            .apply()
        sendTokenToServer(this, token)
    }

    override fun onMessageReceived(message: RemoteMessage) {
        super.onMessageReceived(message)
        val title = message.data["title"] ?: message.notification?.title ?: "Fast-cms"
        val body = message.data["body"] ?: message.notification?.body ?: "Новое уведомление"
        val urlPath = message.data["url"] ?: "/cabinet/"
        showPushNotification(title, body, urlPath)
    }

    private fun showPushNotification(title: String, body: String, urlPath: String) {
        val channelId = "fcms_alerts_sound"
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val soundUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                channelId,
                "Уведомления Fast-cms",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                enableVibration(true)
                setSound(
                    soundUri,
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_NOTIFICATION)
                        .build()
                )
            }
            nm.createNotificationChannel(channel)
        }

        val fullUrl = if (urlPath.startsWith("http")) urlPath else "${SessionManager.BASE_URL}$urlPath"
        val intent = Intent(this, MainActivity::class.java).apply {
            action = Intent.ACTION_VIEW
            data = Uri.parse(fullUrl)
            putExtra(MainActivity.EXTRA_FROM_NOTIFICATION, true)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }

        val pi = PendingIntent.getActivity(
            this,
            System.currentTimeMillis().toInt(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notif = NotificationCompat.Builder(this, channelId)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setSound(soundUri)
            .setAutoCancel(true)
            .setContentIntent(pi)
            .build()

        nm.notify(System.currentTimeMillis().toInt(), notif)
    }

    companion object {
        fun sendTokenToServer(ctx: Context, token: String) {
            if (token.isBlank()) return
            val cookies = SessionManager(ctx).getCookiesHeader()
            if (cookies.isNullOrBlank()) return

            Thread {
                try {
                    val conn = (URL("${SessionManager.BASE_URL}/api/save_fcm_token.php").openConnection() as HttpURLConnection).apply {
                        requestMethod = "POST"
                        doOutput = true
                        connectTimeout = 8000
                        readTimeout = 8000
                        setRequestProperty("Cookie", cookies)
                        setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
                    }
                    val postData = "token=" + URLEncoder.encode(token, "UTF-8")
                    conn.outputStream.use { it.write(postData.toByteArray(Charsets.UTF_8)) }
                    conn.responseCode
                    conn.disconnect()
                } catch (_: Exception) {
                }
            }.start()
        }
    }
}

package ru.fastcms.app

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.RingtoneManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.Worker
import androidx.work.WorkerParameters
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

class NotificationWorker(
    private val ctx: Context,
    params: WorkerParameters
) : Worker(ctx, params) {

    override fun doWork(): Result {
        val session = SessionManager(ctx)
        val cookies = session.getCookiesHeader()
        if (cookies.isNullOrBlank()) return Result.success()

        return try {
            val conn = (URL("${SessionManager.BASE_URL}/api/notifications_poll.php").openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 10000
                readTimeout = 10000
                setRequestProperty("Cookie", cookies)
                setRequestProperty("User-Agent", "FastCmsApp/1.0 (Android)")
            }

            if (conn.responseCode == 200) {
                val body = conn.inputStream.bufferedReader().use { it.readText() }
                val json = JSONObject(body)
                val latest = json.optJSONObject("latest")
                if (latest != null) {
                    val notifId = latest.optString("id", "")
                    val prefs = ctx.getSharedPreferences("fcms_push_state", Context.MODE_PRIVATE)
                    val lastSeen = prefs.getString("last_id", "")

                    if (notifId.isNotEmpty() && notifId != lastSeen) {
                        prefs.edit().putString("last_id", notifId).apply()
                        showSystemPush(
                            title = latest.optString("title", "Fast-cms"),
                            text = latest.optString("text", "Новое уведомление"),
                            targetPath = latest.optString("url", "/cabinet/")
                        )
                    }
                }
            }
            conn.disconnect()
            Result.success()
        } catch (_: Exception) {
            Result.retry()
        }
    }

    private fun showSystemPush(title: String, text: String, targetPath: String) {
        val channelId = "fcms_alerts_sound"
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val soundUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                channelId,
                "Уведомления Fast-cms",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                enableVibration(true)
                setSound(soundUri, android.media.AudioAttributes.Builder()
                    .setUsage(android.media.AudioAttributes.USAGE_NOTIFICATION)
                    .build())
            }
            nm.createNotificationChannel(channel)
        }

        val fullUrl = if (targetPath.startsWith("http")) targetPath else "${SessionManager.BASE_URL}$targetPath"
        val intent = Intent(ctx, MainActivity::class.java).apply {
            action = Intent.ACTION_VIEW
            data = android.net.Uri.parse(fullUrl)
            putExtra(MainActivity.EXTRA_FROM_NOTIFICATION, true)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pi = PendingIntent.getActivity(
            ctx,
            title.hashCode(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notif = NotificationCompat.Builder(ctx, channelId)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(title)
            .setContentText(text)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setSound(soundUri)
            .setAutoCancel(true)
            .setContentIntent(pi)
            .build()

        nm.notify(System.currentTimeMillis().toInt(), notif)
    }
}

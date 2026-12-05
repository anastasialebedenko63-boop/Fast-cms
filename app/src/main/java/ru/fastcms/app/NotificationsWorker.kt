package ru.fastcms.app

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray

class NotificationsWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val session = SessionManager(applicationContext)
        val syncManager = SiteSyncManager(session)
        val syncStatus = syncManager.checkForRemoteChanges()

        if (syncStatus.hasNewChanges) {
            NotificationHelper.showNotification(
                context = applicationContext,
                notifId = 9001,
                title = applicationContext.getString(R.string.app_name),
                body = applicationContext.getString(R.string.notif_site_updated),
                targetRoute = MainActivity.ROUTE_HOME,
                isAdminAlert = false
            )
        }

        if (!session.hasActiveSession()) {
            return@withContext Result.success()
        }

        val sinceId = session.getLastNotificationId()
        val endpoint = "${SessionManager.BASE_URL}/api/notifications.php?since_id=$sinceId"
        val res = ApiClient.get(endpoint, session)

        if (!res.ok || res.json == null) {
            return@withContext Result.retry()
        }

        var maxId = sinceId
        val items: JSONArray? = res.json.optJSONArray("notifications")
            ?: res.json.optJSONArray("items")
            ?: res.json.optJSONArray("data")

        if (items != null && items.length() > 0) {
            for (i in 0 until items.length()) {
                val obj = items.optJSONObject(i) ?: continue
                val id = obj.optLong("id", sinceId + i + 1)
                val title = obj.optString("title", "Fast-cms уведомление")
                val message = obj.optString("message", obj.optString("body", obj.optString("text", "Новое событие на сайте")))
                val route = obj.optString("route", if (obj.optBoolean("is_admin", false)) "admin" else "cabinet")
                val isAdminAlert = obj.optBoolean("is_admin", false) || route == "admin"

                if (id > sinceId) {
                    NotificationHelper.showNotification(
                        context = applicationContext,
                        notifId = (id % Int.MAX_VALUE).toInt().coerceAtLeast(1),
                        title = title,
                        body = message,
                        targetRoute = route,
                        isAdminAlert = isAdminAlert
                    )
                }
                if (id > maxId) {
                    maxId = id
                }
            }
            session.setLastNotificationId(maxId)
        }

        session.touchActivity()
        Result.success()
    }
}

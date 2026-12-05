package ru.fastcms.app

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class SiteSyncManager(private val sessionManager: SessionManager) {

    data class SyncStatus(
        val hasNewChanges: Boolean,
        val latestRevision: String
    )

    suspend fun checkForRemoteChanges(): SyncStatus = withContext(Dispatchers.IO) {
        val currentRevision = sessionManager.getSiteRevision()
        val cacheBuster = System.currentTimeMillis()
        val apiRes = ApiClient.get("${SessionManager.URL_SITE_VERSION}?_t=$cacheBuster", sessionManager)

        var remoteRevision = ""
        if (apiRes.ok && apiRes.json != null) {
            val data = apiRes.json.optJSONObject("data") ?: apiRes.json
            remoteRevision = data.optString(
                "revision",
                data.optString("version", data.optString("updated_at", data.optString("hash", "")))
            ).trim()
        }

        if (remoteRevision.isEmpty()) {
            val headRes = ApiClient.get("${SessionManager.URL_HOME}?_sync=$cacheBuster", sessionManager)
            if (headRes.code in 200..299) {
                val etag = headRes.headers["etag"].orEmpty()
                val lastMod = headRes.headers["last-modified"].orEmpty()
                remoteRevision = when {
                    etag.isNotBlank() && lastMod.isNotBlank() -> "$etag|$lastMod"
                    etag.isNotBlank() -> etag
                    lastMod.isNotBlank() -> lastMod
                    else -> headRes.rawBody.hashCode().toString()
                }
            }
        }

        if (remoteRevision.isEmpty()) {
            return@withContext SyncStatus(hasNewChanges = false, latestRevision = currentRevision)
        }

        if (currentRevision.isEmpty()) {
            sessionManager.setSiteRevision(remoteRevision)
            return@withContext SyncStatus(hasNewChanges = false, latestRevision = remoteRevision)
        }

        val changed = remoteRevision != currentRevision
        if (changed) {
            sessionManager.setSiteRevision(remoteRevision)
        }

        SyncStatus(hasNewChanges = changed, latestRevision = remoteRevision)
    }
}

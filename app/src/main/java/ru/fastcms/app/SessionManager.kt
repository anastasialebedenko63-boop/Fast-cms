package ru.fastcms.app

import android.content.Context
import android.content.SharedPreferences
import android.webkit.CookieManager
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import org.json.JSONObject

class SessionManager(context: Context) {

    private val appContext = context.applicationContext

    private val prefs: SharedPreferences by lazy {
        try {
            val masterKey = MasterKey.Builder(appContext)
                .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                .build()

            EncryptedSharedPreferences.create(
                appContext,
                PREFS_NAME,
                masterKey,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
            )
        } catch (_: Exception) {
            appContext.getSharedPreferences(PREFS_NAME + "_fallback", Context.MODE_PRIVATE)
        }
    }

    fun saveSession(
        userId: String,
        role: String,
        authToken: String,
        cookiesHeader: String,
        displayName: String = "",
        adminConfirmed: Boolean = false
    ) {
        prefs.edit()
            .putString(KEY_USER_ID, userId)
            .putString(KEY_USER_ROLE, role)
            .putString(KEY_AUTH_TOKEN, authToken)
            .putString(KEY_COOKIES_HEADER, cookiesHeader)
            .putString(KEY_DISPLAY_NAME, displayName)
            .putBoolean(KEY_ADMIN_CONFIRMED, adminConfirmed)
            .putLong(KEY_LAST_ACTIVE_MS, System.currentTimeMillis())
            .apply()
        syncCookiesToWebView()
    }

    fun updateFromJson(json: JSONObject, fallbackCookies: String = "") {
        val id = json.optString("id", json.optString("user_id", getUserId())).trim()
        val role = json.optString("role", getUserRole()).trim().lowercase()
        val token = json.optString("token", json.optString("session_token", getAuthToken())).trim()
        val name = json.optString("name", json.optString("username", getDisplayName())).trim()
        val confirmed = json.optBoolean(
            "admin_confirmed",
            json.optBoolean("is_admin_confirmed", isAdminConfirmed())
        )

        val cookies = if (fallbackCookies.isNotBlank()) fallbackCookies else getCookiesHeader()
        if (id.isNotEmpty() || token.isNotEmpty() || cookies.isNotEmpty()) {
            saveSession(
                userId = if (id.isNotEmpty()) id else getUserId(),
                role = if (role.isNotEmpty()) role else getUserRole(),
                authToken = if (token.isNotEmpty()) token else getAuthToken(),
                cookiesHeader = cookies,
                displayName = if (name.isNotEmpty()) name else getDisplayName(),
                adminConfirmed = confirmed || role == "admin" || id == "1"
            )
        }
    }

    fun setAdminConfirmed(confirmed: Boolean) {
        prefs.edit().putBoolean(KEY_ADMIN_CONFIRMED, confirmed).apply()
    }

    fun isAdminConfirmed(): Boolean {
        val role = getUserRole().lowercase()
        return prefs.getBoolean(KEY_ADMIN_CONFIRMED, false) || role == "admin" || getUserId() == "1"
    }

    fun getUserId(): String = prefs.getString(KEY_USER_ID, "") ?: ""

    fun getUserRole(): String = prefs.getString(KEY_USER_ROLE, "user") ?: "user"

    fun getAuthToken(): String = prefs.getString(KEY_AUTH_TOKEN, "") ?: ""

    fun getDisplayName(): String = prefs.getString(KEY_DISPLAY_NAME, "") ?: ""

    fun getSiteRevision(): String = prefs.getString(KEY_SITE_REVISION, "") ?: ""

    fun setSiteRevision(revision: String) {
        prefs.edit().putString(KEY_SITE_REVISION, revision).apply()
    }

    fun getCookiesHeader(): String {
        val liveCookies = try {
            val cm = CookieManager.getInstance()
            val c1 = cm.getCookie(BASE_URL) ?: ""
            val c2 = cm.getCookie("https://www.fast-cms.ru") ?: ""
            val c3 = cm.getCookie(URL_CABINET) ?: ""
            val c4 = cm.getCookie(URL_ADMIN) ?: ""
            listOf(c1, c2, c3, c4)
                .flatMap { it.split(";") }
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .distinct()
                .joinToString("; ")
        } catch (_: Exception) {
            ""
        }
        if (liveCookies.isNotEmpty()) return liveCookies
        return prefs.getString(KEY_COOKIES_HEADER, "") ?: ""
    }

    fun getLastNotificationId(): Long = prefs.getLong(KEY_LAST_NOTIF_ID, 0L)

    fun setLastNotificationId(id: Long) {
        if (id > getLastNotificationId()) {
            prefs.edit().putLong(KEY_LAST_NOTIF_ID, id).apply()
        }
    }

    fun touchActivity() {
        prefs.edit().putLong(KEY_LAST_ACTIVE_MS, System.currentTimeMillis()).apply()
    }

    fun hasActiveSession(): Boolean {
        return getAuthToken().isNotEmpty() || getCookiesHeader().isNotEmpty() || getUserId().isNotEmpty()
    }

    fun syncCookiesToWebView() {
        try {
            val cm = CookieManager.getInstance()
            cm.setAcceptCookie(true)
            val rawCookies = prefs.getString(KEY_COOKIES_HEADER, "") ?: ""
            if (rawCookies.isNotEmpty()) {
                rawCookies.split(";")
                    .map { it.trim() }
                    .filter { it.isNotEmpty() }
                    .forEach { cookie ->
                        cm.setCookie(BASE_URL, cookie)
                        cm.setCookie("https://www.fast-cms.ru", cookie)
                        cm.setCookie(URL_CABINET, cookie)
                        cm.setCookie(URL_ADMIN, cookie)
                    }
            }
            val token = getAuthToken()
            if (token.isNotEmpty()) {
                cm.setCookie(BASE_URL, "fcms_app_token=$token; Path=/; SameSite=Lax")
                cm.setCookie("https://www.fast-cms.ru", "fcms_app_token=$token; Path=/; SameSite=Lax")
            }
            cm.flush()
        } catch (_: Exception) {
        }
    }

    fun captureCookiesFromWebView() {
        try {
            val cm = CookieManager.getInstance()
            val c1 = cm.getCookie(BASE_URL) ?: ""
            val c2 = cm.getCookie("https://www.fast-cms.ru") ?: ""
            val c3 = cm.getCookie(URL_CABINET) ?: ""
            val c4 = cm.getCookie(URL_ADMIN) ?: ""
            val merged = listOf(c1, c2, c3, c4)
                .flatMap { it.split(";") }
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .distinct()
                .joinToString("; ")
            if (merged.isNotEmpty()) {
                prefs.edit()
                    .putString(KEY_COOKIES_HEADER, merged)
                    .putLong(KEY_LAST_ACTIVE_MS, System.currentTimeMillis())
                    .apply()
                cm.flush()
            }
        } catch (_: Exception) {
        }
    }

    fun clearSession() {
        prefs.edit()
            .remove(KEY_USER_ID)
            .remove(KEY_USER_ROLE)
            .remove(KEY_AUTH_TOKEN)
            .remove(KEY_COOKIES_HEADER)
            .remove(KEY_DISPLAY_NAME)
            .putBoolean(KEY_ADMIN_CONFIRMED, false)
            .apply()
        try {
            CookieManager.getInstance().removeAllCookies(null)
            CookieManager.getInstance().flush()
        } catch (_: Exception) {
        }
    }

    companion object {
        const val BASE_URL = "https://fast-cms.ru"
        const val URL_HOME = "https://fast-cms.ru/"
        const val URL_CABINET = "https://fast-cms.ru/cabinet/"
        const val URL_ADMIN = "https://fast-cms.ru/cabinet/admin_entry.php"
        const val URL_ANALYTICS = "https://fast-cms.ru/admin/index.php?tab=analytics"
        const val URL_AUTH = "https://fast-cms.ru/auth.php"
        const val URL_SITE_VERSION = "https://fast-cms.ru/api/site_version.php"

        private const val PREFS_NAME = "fastcms_secure_session_v1"
        private const val KEY_USER_ID = "user_id"
        private const val KEY_USER_ROLE = "user_role"
        private const val KEY_AUTH_TOKEN = "auth_token"
        private const val KEY_COOKIES_HEADER = "cookies_header"
        private const val KEY_DISPLAY_NAME = "display_name"
        private const val KEY_ADMIN_CONFIRMED = "admin_confirmed"
        private const val KEY_LAST_ACTIVE_MS = "last_active_ms"
        private const val KEY_LAST_NOTIF_ID = "last_notif_id"
        private const val KEY_SITE_REVISION = "site_revision"
    }
}

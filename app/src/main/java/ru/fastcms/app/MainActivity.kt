package ru.fastcms.app

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.webkit.*
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import com.google.android.material.bottomnavigation.BottomNavigationView
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

class MainActivity : AppCompatActivity() {

    private lateinit var webView: WebView
    private lateinit var swipeRefresh: SwipeRefreshLayout
    private var filePathCallback: ValueCallback<Array<Uri>>? = null
    private val baseUrl = "https://fast-cms.ru"
    private val pollHandler = Handler(Looper.getMainLooper())
    private var lastNotifiedTotal = 0

    private val fileChooserLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val uris = WebChromeClient.FileChooserParams.parseResult(result.resultCode, result.data)
        filePathCallback?.onReceiveValue(uris)
        filePathCallback = null
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        createNotificationChannel()
        requestNotificationPermission()

        webView = findViewById(R.id.webView)
        swipeRefresh = findViewById(R.id.swipeRefresh)
        val bottomNav = findViewById<BottomNavigationView>(R.id.bottomNav)

        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            allowFileAccess = true
            useWideViewPort = true
            loadWithOverviewMode = true
        }

        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(webView, true)

        webView.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView?, url: String?) {
                swipeRefresh.isRefreshing = false
            }
        }

        // Поддержка загрузки фото в редакторе сайтов
        webView.webChromeClient = object : WebChromeClient() {
            override fun onShowFileChooser(
                webView: WebView?,
                filePathCallback: ValueCallback<Array<Uri>>?,
                fileChooserParams: FileChooserParams?
            ): Boolean {
                this@MainActivity.filePathCallback?.onReceiveValue(null)
                this@MainActivity.filePathCallback = filePathCallback
                val intent = fileChooserParams?.createIntent() ?: Intent(Intent.ACTION_GET_CONTENT).apply {
                    type = "*/*"
                }
                fileChooserLauncher.launch(intent)
                return true
            }
        }

        swipeRefresh.setOnRefreshListener { webView.reload() }

        bottomNav.setOnItemSelectedListener { item ->
            val targetUrl = when (item.itemId) {
                R.id.nav_cabinet -> "$baseUrl/cabinet/"
                R.id.nav_templates -> "$baseUrl/templates.php"
                R.id.nav_ai -> "$baseUrl/cabinet/ai.php"
                R.id.nav_support -> "$baseUrl/cabinet/support.php"
                R.id.nav_admin -> "$baseUrl/admin/"
                else -> "$baseUrl/cabinet/"
            }
            webView.loadUrl(targetUrl)
            true
        }

        webView.loadUrl("$baseUrl/cabinet/")
        startNotificationPolling()
    }

    private fun startNotificationPolling() {
        val runnable = object : Runnable {
            override fun run() {
                checkServerNotifications()
                pollHandler.postDelayed(this, 60_000) // Проверка раз в минуту
            }
        }
        pollHandler.postDelayed(runnable, 10_000)
    }

    private fun checkServerNotifications() {
        val cookie = CookieManager.getInstance().getCookie(baseUrl) ?: return
        Thread {
            try {
                val conn = URL("$baseUrl/api/app_notifications.php").openConnection() as HttpURLConnection
                conn.setRequestProperty("Cookie", cookie)
                conn.connectTimeout = 5000
                conn.readTimeout = 5000
                if (conn.responseCode == 200) {
                    val text = conn.inputStream.bufferedReader().readText()
                    val json = JSONObject(text)
                    val total = json.optInt("unread_user", 0) + json.optInt("unread_admin", 0)
                    if (total > lastNotifiedTotal) {
                        lastNotifiedTotal = total
                        showNotification("Fast-cms: Новые сообщения", "У вас $total непрочитанных обращений или ответов.")
                    } else if (total == 0) {
                        lastNotifiedTotal = 0
                    }
                }
            } catch (_: Exception) {}
        }.start()
    }

    private fun showNotification(title: String, message: String) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ActivityCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return

        val notif = NotificationCompat.Builder(this, "fastcms_alerts")
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(title)
            .setContentText(message)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .build()

        NotificationManagerCompat.from(this).notify(1001, notif)
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel("fastcms_alerts", "Уведомления Fast-cms", NotificationManager.IMPORTANCE_HIGH)
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    private fun requestNotificationPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ActivityCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.POST_NOTIFICATIONS), 101)
        }
    }

    override fun onBackPressed() {
        if (webView.canGoBack()) webView.goBack() else super.onBackPressed()
    }
}

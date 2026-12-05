package ru.fastcms.app

import android.Manifest
import android.annotation.SuppressLint
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.View
import android.webkit.CookieManager
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import ru.fastcms.app.databinding.ActivityMainBinding

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var sessionManager: SessionManager
    private lateinit var siteSyncManager: SiteSyncManager
    private var currentRoute: String = ROUTE_HOME
    private var fileUploadCallback: ValueCallback<Array<Uri>>? = null
    private var liveSyncJob: Job? = null

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { _ ->
        (application as? FastCmsApplication)?.scheduleNotificationWorker()
    }

    private val fileChooserLauncher = registerForActivityResult(
        ActivityResultContracts.GetMultipleContents()
    ) { uris ->
        fileUploadCallback?.onReceiveValue(uris.toTypedArray())
        fileUploadCallback = null
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        sessionManager = SessionManager(this)
        siteSyncManager = SiteSyncManager(sessionManager)
        requestNotificationPermissionIfNeeded()
        setupWebView()
        setupBottomNavigation()
        setupAnalyticsButton()
        setupBackNavigation()

        val initialRoute = intent?.getStringExtra(EXTRA_INITIAL_ROUTE) ?: ROUTE_HOME
        navigateTo(initialRoute, forceReload = true, bypassCache = true)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val route = intent.getStringExtra(EXTRA_INITIAL_ROUTE)
        if (!route.isNullOrBlank()) {
            navigateTo(route, forceReload = true, bypassCache = true)
        }
    }

    override fun onResume() {
        super.onResume()
        sessionManager.syncCookiesToWebView()
        sessionManager.touchActivity()
        startLiveSyncLoop()
    }

    override fun onPause() {
        stopLiveSyncLoop()
        sessionManager.captureCookiesFromWebView()
        super.onPause()
    }

    private fun startLiveSyncLoop() {
        stopLiveSyncLoop()
        liveSyncJob = lifecycleScope.launch {
            // Немедленная проверка при возврате в приложение
            checkAndApplyHostingUpdates(showBanner = false)
            while (isActive) {
                delay(POLL_INTERVAL_MS)
                checkAndApplyHostingUpdates(showBanner = true)
            }
        }
    }

    private fun stopLiveSyncLoop() {
        liveSyncJob?.cancel()
        liveSyncJob = null
    }

    private suspend fun checkAndApplyHostingUpdates(showBanner: Boolean) {
        val status = siteSyncManager.checkForRemoteChanges()
        if (status.hasNewChanges) {
            reloadCurrentRouteFresh(showBanner = showBanner)
        }
    }

    private fun reloadCurrentRouteFresh(showBanner: Boolean) {
        binding.webView.clearCache(true)
        when (currentRoute) {
            ROUTE_HOME -> loadUrlWithSession(withCacheBust(SessionManager.URL_HOME), bypassCache = true)
            ROUTE_CABINET -> loadUrlWithSession(withCacheBust(SessionManager.URL_CABINET), bypassCache = true)
            ROUTE_ADMIN -> loadUrlWithSession(withCacheBust(SessionManager.URL_ADMIN), bypassCache = true)
            ROUTE_ANALYTICS -> loadUrlWithSession(withCacheBust(SessionManager.URL_ANALYTICS), bypassCache = true)
        }
        if (showBanner) {
            binding.tvSyncBanner.visibility = View.VISIBLE
            binding.tvSyncBanner.postDelayed({
                if (!isFinishing) {
                    binding.tvSyncBanner.visibility = View.GONE
                }
            }, 2500L)
        }
    }

    private fun withCacheBust(url: String): String {
        val sep = if (url.contains("?")) "&" else "?"
        return "${url}${sep}_v=${System.currentTimeMillis()}"
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun setupWebView() {
        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(binding.webView, true)

        binding.webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            allowFileAccess = true
            allowContentAccess = true
            loadWithOverviewMode = true
            useWideViewPort = true
            builtInZoomControls = true
            displayZoomControls = false
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            cacheMode = WebSettings.LOAD_NO_CACHE
        }

        binding.webView.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                binding.progressBar.visibility = if (newProgress in 1..99) View.VISIBLE else View.GONE
                binding.progressBar.progress = newProgress
                if (newProgress >= 100) {
                    binding.swipeRefresh.isRefreshing = false
                }
            }

            override fun onShowFileChooser(
                webView: WebView?,
                filePathCallback: ValueCallback<Array<Uri>>?,
                fileChooserParams: FileChooserParams?
            ): Boolean {
                fileUploadCallback?.onReceiveValue(null)
                fileUploadCallback = filePathCallback
                fileChooserLauncher.launch("*/*")
                return true
            }
        }

        binding.webView.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                val uri = request?.url ?: return false
                val host = uri.host?.lowercase().orEmpty()
                if (host.endsWith("fast-cms.ru") || host.endsWith("xn--80aah1ahbhf0a.xn--p1ai")) {
                    return false
                }
                return try {
                    startActivity(Intent(Intent.ACTION_VIEW, uri))
                    true
                } catch (_: Exception) {
                    false
                }
            }

            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                binding.progressBar.visibility = View.VISIBLE
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                binding.progressBar.visibility = View.GONE
                binding.swipeRefresh.isRefreshing = false
                sessionManager.captureCookiesFromWebView()
                injectSessionBridge(view)
            }
        }

        binding.swipeRefresh.setOnRefreshListener {
            binding.webView.clearCache(true)
            reloadCurrentRouteFresh(showBanner = false)
        }
    }

        private fun injectSessionBridge(webView: WebView?) {
        val token = sessionManager.getAuthToken()
        val userId = sessionManager.getUserId()
        val role = sessionManager.getUserRole()
        val js = """
            (function() {
                try {
                    if ('$token'.length > 0) {
                        localStorage.setItem('fastcms_token', '$token');
                    }
                    if ('$userId'.length > 0) {
                        localStorage.setItem('fastcms_user_id', '$userId');
                    }
                    if ('$role'.length > 0) {
                        localStorage.setItem('fastcms_role', '$role');
                    }
                } catch (e) {}
            })();
        """.trimIndent()
        webView?.evaluateJavascript(js, null)
    }

    private fun setupBottomNavigation() {
        binding.bottomNav.setOnItemSelectedListener { item ->
            when (item.itemId) {
                R.id.nav_home -> {
                    navigateTo(ROUTE_HOME, forceReload = true, bypassCache = true)
                    true
                }
                R.id.nav_cabinet -> {
                    navigateTo(ROUTE_CABINET, forceReload = true, bypassCache = true)
                    true
                }
                R.id.nav_admin -> {
                    handleAdminTabClick()
                    true
                }
                else -> false
            }
        }
    }

    private fun handleAdminTabClick() {
        if (sessionManager.isAdminConfirmed()) {
            navigateTo(ROUTE_ADMIN, forceReload = true, bypassCache = true)
            return
        }

        lifecycleScope.launch {
            val verifiedOnServer = withContext(Dispatchers.IO) {
                val res = ApiClient.get(SessionManager.URL_ADMIN, sessionManager)
                res.code == 200 &&
                    !res.rawBody.contains("name=\"password\"", ignoreCase = true) &&
                    !res.rawBody.contains("Вход в панель", ignoreCase = true)
            }
            if (verifiedOnServer) {
                sessionManager.setAdminConfirmed(true)
                navigateTo(ROUTE_ADMIN, forceReload = true, bypassCache = true)
            } else {
                startActivity(Intent(this@MainActivity, AdminConfirmActivity::class.java))
            }
        }
    }

    private fun setupAnalyticsButton() {
        binding.btnOpenAnalytics.setOnClickListener {
            if (!sessionManager.isAdminConfirmed()) {
                startActivity(Intent(this, AdminConfirmActivity::class.java))
                return@setOnClickListener
            }
            currentRoute = ROUTE_ANALYTICS
            updateAnalyticsButtonVisibility()
            loadUrlWithSession(withCacheBust(SessionManager.URL_ANALYTICS), bypassCache = true)
        }
    }

    private fun updateAnalyticsButtonVisibility() {
        val showAnalytics = (currentRoute == ROUTE_ADMIN || currentRoute == ROUTE_ANALYTICS) &&
            sessionManager.isAdminConfirmed()
        binding.btnOpenAnalytics.visibility = if (showAnalytics) View.VISIBLE else View.GONE
    }

    fun navigateTo(route: String, forceReload: Boolean = false, bypassCache: Boolean = false) {
        currentRoute = route
        when (route) {
            ROUTE_HOME -> {
                if (binding.bottomNav.selectedItemId != R.id.nav_home) {
                    binding.bottomNav.selectedItemId = R.id.nav_home
                }
                updateAnalyticsButtonVisibility()
                if (forceReload || binding.webView.url.isNullOrBlank()) {
                    val url = if (bypassCache) withCacheBust(SessionManager.URL_HOME) else SessionManager.URL_HOME
                    loadUrlWithSession(url, bypassCache)
                }
            }
            ROUTE_CABINET -> {
                if (binding.bottomNav.selectedItemId != R.id.nav_cabinet) {
                    binding.bottomNav.selectedItemId = R.id.nav_cabinet
                }
                updateAnalyticsButtonVisibility()
                if (forceReload || binding.webView.url?.contains("/cabinet") != true) {
                    val url = if (bypassCache) withCacheBust(SessionManager.URL_CABINET) else SessionManager.URL_CABINET
                    loadUrlWithSession(url, bypassCache)
                }
            }
            ROUTE_ADMIN -> {
                if (binding.bottomNav.selectedItemId != R.id.nav_admin) {
                    binding.bottomNav.selectedItemId = R.id.nav_admin
                }
                updateAnalyticsButtonVisibility()
                if (forceReload || binding.webView.url?.contains("/admin") != true) {
                    val url = if (bypassCache) withCacheBust(SessionManager.URL_ADMIN) else SessionManager.URL_ADMIN
                    loadUrlWithSession(url, bypassCache)
                }
            }
            ROUTE_ANALYTICS -> {
                if (binding.bottomNav.selectedItemId != R.id.nav_admin) {
                    binding.bottomNav.selectedItemId = R.id.nav_admin
                }
                updateAnalyticsButtonVisibility()
                val url = if (bypassCache) withCacheBust(SessionManager.URL_ANALYTICS) else SessionManager.URL_ANALYTICS
                loadUrlWithSession(url, bypassCache)
            }
        }
    }

    private fun loadUrlWithSession(targetUrl: String, bypassCache: Boolean = false) {
        if (bypassCache) {
            binding.webView.clearCache(true)
        }
        sessionManager.syncCookiesToWebView()
        val headers = mutableMapOf<String, String>()
        if (bypassCache) {
            headers["Cache-Control"] = "no-cache, no-store, must-revalidate"
            headers["Pragma"] = "no-cache"
        }
        val token = sessionManager.getAuthToken()
        if (token.isNotEmpty()) {
            headers["Authorization"] = "Bearer $token"
            headers["X-Auth-Token"] = token
        }
        val cookies = sessionManager.getCookiesHeader()
        if (cookies.isNotEmpty()) {
            headers["Cookie"] = cookies
        }
        if (headers.isEmpty()) {
            binding.webView.loadUrl(targetUrl)
        } else {
            binding.webView.loadUrl(targetUrl, headers)
        }
    }

    private fun setupBackNavigation() {
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (binding.webView.canGoBack()) {
                    binding.webView.goBack()
                } else if (currentRoute != ROUTE_HOME) {
                    navigateTo(ROUTE_HOME, forceReload = true, bypassCache = true)
                } else {
                    finish()
                }
            }
        })
    }

    companion object {
        const val EXTRA_INITIAL_ROUTE = "extra_initial_route"
        const val EXTRA_FROM_NOTIFICATION = "extra_from_notification"

        const val ROUTE_HOME = "home"
        const val ROUTE_CABINET = "cabinet"
        const val ROUTE_ADMIN = "admin"
        const val ROUTE_ANALYTICS = "analytics"

        private const val POLL_INTERVAL_MS = 20_000L
    }
}

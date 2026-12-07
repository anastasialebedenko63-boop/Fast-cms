package ru.fastcms.app

import android.annotation.SuppressLint
import android.app.AlertDialog
import android.app.DownloadManager
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.URLUtil
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.ProgressBar
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.bottomnavigation.BottomNavigationView
import ru.fastcms.app.databinding.ActivityMainBinding

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var sessionManager: SessionManager
    private var fileChooserCallback: ValueCallback<Array<Uri>>? = null
    private var isLoggingOut = false
    private var activeNavItemId: Int = 0

    private val fileChooserLauncher = registerForActivityResult(
        ActivityResultContracts.GetMultipleContents()
    ) { uris ->
        fileChooserCallback?.onReceiveValue(uris.toTypedArray())
        fileChooserCallback = null
    }

    private fun findProgressBar(view: View = binding.root): ProgressBar? {
        if (view is ProgressBar) return view
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) {
                val found = findProgressBar(view.getChildAt(i))
                if (found != null) return found
            }
        }
        return null
    }

    private fun findBottomNav(view: View = binding.root): BottomNavigationView? {
        if (view is BottomNavigationView) return view
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) {
                val found = findBottomNav(view.getChildAt(i))
                if (found != null) return found
            }
        }
        return null
    }

    private fun flushCookies() {
        try {
            CookieManager.getInstance().flush()
        } catch (_: Exception) {
        }
    }

    private fun showLoadingInstant() {
        findProgressBar()?.apply {
            progress = 15
            visibility = View.VISIBLE
        }
    }

    private fun updateSwipeRefreshState(url: String?) {
        val current = url?.lowercase().orEmpty()
        val disablePullToRefresh = current.contains("code_editor") || current.contains("theme_builder")
        binding.swipeRefresh.isEnabled = !disablePullToRefresh
        if (disablePullToRefresh) {
            binding.swipeRefresh.isRefreshing = false
        }
    }

    private fun hideSiteNavigationInWebView(view: WebView?) {
        val webView = view ?: return
        val js = """
            (function() {
                if (document.getElementById('fcms-app-clean-css')) return;
                var style = document.createElement('style');
                style.id = 'fcms-app-clean-css';
                style.textContent = `
                    .fcms-sidebar-trigger,
                    .fcms-drawer,
                    header,
                    nav.navbar,
                    .topbar,
                    .top-nav,
                    .site-header,
                    .admin-nav,
                    [class*="sidebar-toggle"],
                    [class*="mobile-menu"] {
                        display: none !important;
                    }
                `;
                (document.head || document.documentElement).appendChild(style);
            })();
        """.trimIndent()
        try {
            webView.evaluateJavascript(js, null)
        } catch (_: Exception) {
        }
    }

    private fun performLogout() {
        isLoggingOut = true
        sessionManager.clearSession()
        try {
            val cm = CookieManager.getInstance()
            cm.setAcceptCookie(true)
            cm.removeSessionCookies(null)
            cm.removeAllCookies(null)
            cm.flush()
        } catch (_: Exception) {
        }
        showLoadingInstant()
        binding.webView.clearCache(true)
        binding.webView.clearHistory()
        binding.webView.loadUrl("${SessionManager.BASE_URL}/logout.php")
    }

    private fun showLogoutConfirmDialog(previousItemId: Int) {
        val bottomNav = findBottomNav()
        AlertDialog.Builder(this)
            .setTitle("Выход из аккаунта")
            .setMessage("Вы точно хотите выйти из аккаунта?")
            .setCancelable(true)
            .setPositiveButton("Выйти") { dialog, _ ->
                dialog.dismiss()
                performLogout()
            }
            .setNegativeButton("Остаться") { dialog, _ ->
                dialog.dismiss()
                if (previousItemId != 0) {
                    bottomNav?.menu?.findItem(previousItemId)?.isChecked = true
                }
            }
            .setOnCancelListener {
                if (previousItemId != 0) {
                    bottomNav?.menu?.findItem(previousItemId)?.isChecked = true
                }
            }
            .show()
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        sessionManager = SessionManager(this)
        sessionManager.captureCookiesFromWebView()
        sessionManager.syncCookiesToWebView()

        setupWebView()
        setupSwipeRefresh()
        setupBottomNavigation()
        setupBackNavigation()

        val initialUrl = resolveTargetUrl(intent)
        showLoadingInstant()
        binding.webView.loadUrl(initialUrl)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        sessionManager.captureCookiesFromWebView()
        sessionManager.syncCookiesToWebView()
        showLoadingInstant()
        binding.webView.loadUrl(resolveTargetUrl(intent))
    }

    override fun onStop() {
        super.onStop()
        if (!isLoggingOut) {
            sessionManager.captureCookiesFromWebView()
            sessionManager.touchActivity()
        }
        flushCookies()
    }

    private fun openAdminSafely() {
        isLoggingOut = false
        showLoadingInstant()
        sessionManager.captureCookiesFromWebView()
        sessionManager.syncCookiesToWebView()
        flushCookies()
        binding.webView.loadUrl(SessionManager.URL_ADMIN)
    }

    private fun openRoute(route: String) {
        isLoggingOut = false
        when (route.trim().lowercase()) {
            "admin" -> openAdminSafely()
            "cabinet" -> {
                showLoadingInstant()
                binding.webView.loadUrl(SessionManager.URL_CABINET)
            }
            "analytics" -> {
                showLoadingInstant()
                binding.webView.loadUrl(SessionManager.URL_ANALYTICS)
            }
            "ai" -> {
                showLoadingInstant()
                binding.webView.loadUrl("${SessionManager.BASE_URL}/cabinet/ai.php")
            }
            "support" -> {
                showLoadingInstant()
                binding.webView.loadUrl("${SessionManager.BASE_URL}/cabinet/support.php")
            }
            "auth", "login" -> {
                showLoadingInstant()
                binding.webView.loadUrl(SessionManager.URL_AUTH)
            }
            ROUTE_HOME -> {
                showLoadingInstant()
                binding.webView.loadUrl(SessionManager.URL_HOME)
            }
            else -> {
                showLoadingInstant()
                binding.webView.loadUrl(SessionManager.URL_HOME)
            }
        }
    }

    private fun resolveTargetUrl(intent: Intent?): String {
        val route = intent?.getStringExtra(EXTRA_INITIAL_ROUTE)?.trim()?.lowercase().orEmpty()
        return when (route) {
            "admin" -> SessionManager.URL_ADMIN
            "cabinet" -> SessionManager.URL_CABINET
            "analytics" -> SessionManager.URL_ANALYTICS
            "auth", "login" -> SessionManager.URL_AUTH
            ROUTE_HOME -> SessionManager.URL_HOME
            else -> {
                val dataUri = intent?.data
                if (dataUri != null && !dataUri.toString().isNullOrBlank()) {
                    dataUri.toString()
                } else {
                    SessionManager.URL_HOME
                }
            }
        }
    }

    private fun setupBottomNavigation() {
        val bottomNav = findBottomNav() ?: return
        activeNavItemId = bottomNav.selectedItemId
        bottomNav.setOnItemSelectedListener { item ->
            val title = item.title?.toString()?.trim()?.lowercase().orEmpty()
            val entryName = try {
                resources.getResourceEntryName(item.itemId).lowercase()
            } catch (_: Exception) {
                ""
            }

            if (entryName.contains("logout") || entryName.contains("exit") || title.contains("выйт")) {
                showLogoutConfirmDialog(activeNavItemId)
                return@setOnItemSelectedListener true
            }

            activeNavItemId = item.itemId
            when {
                entryName.contains("cabinet") || title.contains("кабинет") -> openRoute("cabinet")
                entryName.contains("ai") || entryName.contains("ии") || title.contains("ии") -> openRoute("ai")
                entryName.contains("support") || title.contains("поддерж") -> openRoute("support")
                entryName.contains("admin") || title.contains("админ") -> openRoute("admin")
                entryName.contains("home") || title.contains("главн") -> openRoute(ROUTE_HOME)
                else -> openRoute(ROUTE_HOME)
            }
            true
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun setupWebView() {
        binding.webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            allowFileAccess = true
            allowContentAccess = true
            mediaPlaybackRequiresUserGesture = false
            mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            cacheMode = WebSettings.LOAD_DEFAULT
        }

        binding.webView.setDownloadListener { url, userAgent, contentDisposition, mimeType, _ ->
            try {
                val fileName = URLUtil.guessFileName(url, contentDisposition, mimeType)
                    .ifBlank { "file_${System.currentTimeMillis()}" }
                val cookies = CookieManager.getInstance().getCookie(url)
                    ?: sessionManager.getCookiesHeader()

                val request = DownloadManager.Request(Uri.parse(url)).apply {
                    if (!mimeType.isNullOrBlank()) {
                        setMimeType(mimeType)
                    }
                    if (!cookies.isNullOrBlank()) {
                        addRequestHeader("Cookie", cookies)
                    }
                    if (!userAgent.isNullOrBlank()) {
                        addRequestHeader("User-Agent", userAgent)
                    }
                    setTitle(fileName)
                    setDescription("Загрузка файла...")
                    setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                    setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, fileName)
                }

                val dm = getSystemService(DOWNLOAD_SERVICE) as DownloadManager
                dm.enqueue(request)
                Toast.makeText(this, "Скачивание: $fileName", Toast.LENGTH_SHORT).show()
            } catch (_: Exception) {
                try {
                    startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                } catch (_: Exception) {
                    Toast.makeText(this, "Не удалось скачать файл", Toast.LENGTH_SHORT).show()
                }
            }
        }

        binding.webView.webViewClient = object : WebViewClient() {
            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                super.onPageStarted(view, url, favicon)
                findProgressBar()?.visibility = View.VISIBLE
                updateSwipeRefreshState(url)
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                findProgressBar()?.visibility = View.GONE
                binding.swipeRefresh.isRefreshing = false
                updateSwipeRefreshState(url)
                hideSiteNavigationInWebView(view)
                if (isLoggingOut) {
                    try {
                        CookieManager.getInstance().removeAllCookies(null)
                        CookieManager.getInstance().flush()
                    } catch (_: Exception) {
                    }
                    isLoggingOut = false
                } else {
                    sessionManager.captureCookiesFromWebView()
                    sessionManager.touchActivity()
                    flushCookies()
                }
            }

            override fun shouldOverrideUrlLoading(
                view: WebView?,
                request: WebResourceRequest?
            ): Boolean {
                val targetUri = request?.url ?: return false
                val targetUrl = targetUri.toString()
                val host = targetUri.host?.lowercase().orEmpty()

                if (host.endsWith("fast-cms.ru")) {
                    return false
                }

                return try {
                    startActivity(Intent(Intent.ACTION_VIEW, targetUri))
                    true
                } catch (_: Exception) {
                    targetUrl.isEmpty()
                }
            }
        }

        binding.webView.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                super.onProgressChanged(view, newProgress)
                val bar = findProgressBar() ?: return
                bar.progress = newProgress
                if (newProgress >= 100) {
                    bar.visibility = View.GONE
                }
            }

            override fun onShowFileChooser(
                webView: WebView?,
                filePathCallback: ValueCallback<Array<Uri>>?,
                fileChooserParams: FileChooserParams?
            ): Boolean {
                fileChooserCallback?.onReceiveValue(null)
                fileChooserCallback = filePathCallback
                return try {
                    fileChooserLauncher.launch("*/*")
                    true
                } catch (_: Exception) {
                    fileChooserCallback = null
                    false
                }
            }
        }
    }

    private fun setupSwipeRefresh() {
        binding.swipeRefresh.setOnChildScrollUpCallback { _, _ ->
            binding.webView.scrollY > 0
        }
        binding.swipeRefresh.setOnRefreshListener {
            binding.webView.reload()
        }
    }

    private fun setupBackNavigation() {
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (binding.webView.canGoBack()) {
                    binding.webView.goBack()
                } else {
                    isEnabled = false
                    onBackPressedDispatcher.onBackPressed()
                }
            }
        })
    }

    companion object {
        const val EXTRA_INITIAL_ROUTE = "extra_initial_route"
        const val EXTRA_FROM_NOTIFICATION = "extra_from_notification"
        const val ROUTE_HOME = "home"
    }
}

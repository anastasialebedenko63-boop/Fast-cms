package ru.fastcms.app

import android.animation.ObjectAnimator
import android.animation.PropertyValuesHolder
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.AnimationDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.animation.OvershootInterpolator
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
import com.google.android.material.button.MaterialButton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ru.fastcms.app.databinding.ActivityMainBinding

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var sessionManager: SessionManager

    private var currentRoute: String = ROUTE_HOME
    private var liveSyncJob: Job? = null
    private var fileUploadCallback: ValueCallback<Array<Uri>>? = null
    private var secretTapCount: Int = 0
    private var lastSecretTapTime: Long = 0L
    private var isLaunchDismissed: Boolean = false
    private var pulseAnimator: ObjectAnimator? = null

    private val fileChooserLauncher = registerForActivityResult(
        ActivityResultContracts.GetMultipleContents()
    ) { uris ->
        fileUploadCallback?.onReceiveValue(uris?.toTypedArray() ?: emptyArray())
        fileUploadCallback = null
    }

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { _ -> }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        supportActionBar?.hide()
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        sessionManager = SessionManager(this)

        startDynamicLaunchExperience()
        requestNotificationPermissionIfNeeded()
        setupWebView()
        setupActionButtons()
        setupBackNavigation()
        refreshButtonsState()

        val initialRoute = intent?.getStringExtra(EXTRA_INITIAL_ROUTE)?.takeIf { it.isNotBlank() } ?: ROUTE_HOME
        navigateTo(initialRoute, forceReload = true)
    }

    private fun startDynamicLaunchExperience() {
        (binding.rootContainer.background as? AnimationDrawable)?.apply {
            setEnterFadeDuration(900)
            setExitFadeDuration(1200)
            start()
        }
        (binding.launchOverlay.background as? AnimationDrawable)?.apply {
            setEnterFadeDuration(900)
            setExitFadeDuration(1200)
            start()
        }

        val scaleX = PropertyValuesHolder.ofFloat(View.SCALE_X, 0.92f, 1.18f)
        val scaleY = PropertyValuesHolder.ofFloat(View.SCALE_Y, 0.92f, 1.18f)
        val alpha = PropertyValuesHolder.ofFloat(View.ALPHA, 0.55f, 0.12f)
        pulseAnimator = ObjectAnimator.ofPropertyValuesHolder(binding.logoPulseRing, scaleX, scaleY, alpha).apply {
            duration = 1200L
            repeatCount = ValueAnimator.INFINITE
            repeatMode = ValueAnimator.REVERSE
            start()
        }

        binding.interactiveLogoContainer.setOnClickListener { view ->
            animateInteractiveIcon(view, binding.ivInteractiveLogo)
            handleSecretAdminGesture()
        }

        binding.fabInteractiveOrb.setOnClickListener { view ->
            animateInteractiveIcon(view, binding.ivOrbIcon)
            handleSecretAdminGesture()
            val nextRoute = if (currentRoute == ROUTE_HOME) ROUTE_CABINET else ROUTE_HOME
            navigateTo(nextRoute, forceReload = true)
        }

        // Гарантированно убираем экран запуска даже при медленной сети
        binding.launchOverlay.postDelayed({
            dismissLaunchOverlay()
        }, 3200L)
    }

    private fun animateInteractiveIcon(container: View, iconView: View) {
        container.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
        container.animate()
            .scaleX(1.16f)
            .scaleY(1.16f)
            .setDuration(140L)
            .setInterpolator(OvershootInterpolator())
            .withEndAction {
                container.animate()
                    .scaleX(1f)
                    .scaleY(1f)
                    .setDuration(180L)
                    .start()
            }
            .start()

        iconView.animate()
            .rotationBy(360f)
            .setDuration(420L)
            .setInterpolator(OvershootInterpolator())
            .start()
    }

    private fun dismissLaunchOverlay() {
        if (isLaunchDismissed) return
        isLaunchDismissed = true
        pulseAnimator?.cancel()
        binding.launchOverlay.animate()
            .alpha(0f)
            .scaleX(1.04f)
            .scaleY(1.04f)
            .setDuration(380L)
            .withEndAction {
                binding.launchOverlay.visibility = View.GONE
            }
            .start()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val route = intent.getStringExtra(EXTRA_INITIAL_ROUTE)
        if (!route.isNullOrBlank()) {
            navigateTo(route, forceReload = true)
        }
    }

    override fun onResume() {
        super.onResume()
        sessionManager.syncCookiesToWebView()
        sessionManager.touchActivity()
        refreshButtonsState()
        startLiveSyncLoop()
    }

    override fun onPause() {
        stopLiveSyncLoop()
        sessionManager.captureCookiesFromWebView()
        super.onPause()
    }

    override fun onDestroy() {
        pulseAnimator?.cancel()
        super.onDestroy()
    }

    private fun startLiveSyncLoop() {
        stopLiveSyncLoop()
        liveSyncJob = lifecycleScope.launch {
            while (isActive) {
                delay(POLL_INTERVAL_MS)
                sessionManager.syncCookiesToWebView()
            }
        }
    }

    private fun stopLiveSyncLoop() {
        liveSyncJob?.cancel()
        liveSyncJob = null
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
            }, 2200L)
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
                android.Manifest.permission.POST_NOTIFICATIONS
            ) == android.content.pm.PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notificationPermissionLauncher.launch(android.Manifest.permission.POST_NOTIFICATIONS)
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
                binding.progressBar.visibility = if (newProgress < 100) View.VISIBLE else View.GONE
                binding.progressBar.progress = newProgress
                if (newProgress >= 75) {
                    dismissLaunchOverlay()
                }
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
            override fun shouldOverrideUrlLoading(
                view: WebView?,
                request: WebResourceRequest?
            ): Boolean {
                val uri = request?.url ?: return false
                val host = uri.host?.lowercase() ?: return false
                if (host.endsWith("fast-cms.ru")) {
                    return false
                }
                return try {
                    startActivity(Intent(Intent.ACTION_VIEW, uri))
                    true
                } catch (_: Exception) {
                    false
                }
            }

            override fun onPageStarted(view: WebView?, url: String?, favicon: android.graphics.Bitmap?) {
                binding.progressBar.visibility = View.VISIBLE
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                binding.progressBar.visibility = View.GONE
                binding.swipeRefresh.isRefreshing = false
                dismissLaunchOverlay()
                sessionManager.captureCookiesFromWebView()
                injectSessionBridge(view)
                injectCleanButtonsMode(view, url.orEmpty())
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

    /**
     * Скрывает стандартное верхнее и боковое меню сайта в кабинете и админке,
     * превращая пункты навигации в панель быстрых кнопок в верхней части экрана.
     */
    private fun injectCleanButtonsMode(webView: WebView?, currentUrl: String) {
        val isCabinetOrAdmin = currentUrl.contains("/cabinet", ignoreCase = true) ||
            currentUrl.contains("/admin", ignoreCase = true) ||
            currentRoute == ROUTE_CABINET ||
            currentRoute == ROUTE_ADMIN ||
            currentRoute == ROUTE_ANALYTICS

        val js = """
            (function() {
                try {
                    var oldStyle = document.getElementById('fastcms-app-clean-ui');
                    if (oldStyle) oldStyle.remove();

                    var style = document.createElement('style');
                    style.id = 'fastcms-app-clean-ui';
                    style.innerHTML = `
                        body { padding-bottom: 84px !important; }
                        ${if (isCabinetOrAdmin) """
                        header, nav, aside, .sidebar, .side-menu, .navbar, .topbar, .mobile-menu, .menu-toggle, [class*="sidebar"], [class*="navbar"] {
                            display: none !important;
                        }
                        main, .content, .main-content, .wrapper, .container-fluid {
                            margin-left: 0 !important;
                            padding-left: 12px !important;
                            padding-right: 12px !important;
                            width: 100% !important;
                            max-width: 100% !important;
                        }
                        """ else ""}
                        #fastcms-quick-bar {
                            display: flex;
                            flex-wrap: wrap;
                            gap: 8px;
                            padding: 10px 64px 10px 12px;
                            margin: 8px 0 12px 0;
                            background: rgba(30, 41, 59, 0.92);
                            border: 1px solid rgba(148, 163, 184, 0.25);
                            border-radius: 16px;
                        }
                        #fastcms-quick-bar a, #fastcms-quick-bar button {
                            appearance: none;
                            border: 0;
                            border-radius: 12px;
                            padding: 8px 14px;
                            font-size: 13px;
                            font-weight: 600;
                            color: #F8FAFC;
                            background: #334155;
                            text-decoration: none;
                            cursor: pointer;
                        }
                        #fastcms-quick-bar a.active {
                            background: #0284C7;
                            color: #FFFFFF;
                        }
                    `;
                    document.head.appendChild(style);

                    var existingBar = document.getElementById('fastcms-quick-bar');
                    if (existingBar) existingBar.remove();

                    if (${if (isCabinetOrAdmin) "true" else "false"}) {
                        var links = Array.from(document.querySelectorAll('nav a, aside a, .sidebar a, header a'));
                        var seen = {};
                        var items = [];
                        links.forEach(function(a) {
                            var href = a.getAttribute('href') || '';
                            var text = (a.innerText || a.textContent || '').trim();
                            if (!href || href === '#' || href.startsWith('javascript:')) return;
                            if (text.length < 2 || text.length > 26) return;
                            if (seen[href]) return;
                            seen[href] = true;
                            items.push({ href: href, text: text });
                        });

                        if (items.length > 0) {
                            var bar = document.createElement('div');
                            bar.id = 'fastcms-quick-bar';
                            items.slice(0, 10).forEach(function(item) {
                                var btn = document.createElement('a');
                                btn.href = item.href;
                                btn.textContent = item.text;
                                if (window.location.href.indexOf(item.href) !== -1) {
                                    btn.className = 'active';
                                }
                                bar.appendChild(btn);
                            });
                            document.body.insertBefore(bar, document.body.firstChild);
                        }
                    }
                } catch (e) {}
            })();
        """.trimIndent()
        webView?.evaluateJavascript(js, null)
    }

    private fun setupActionButtons() {
        binding.btnNavHome.setOnClickListener {
            handleSecretAdminGesture()
            navigateTo(ROUTE_HOME, forceReload = true)
        }

        binding.btnNavCabinet.setOnClickListener {
            navigateTo(ROUTE_CABINET, forceReload = true)
        }

        binding.btnNavReload.setOnClickListener {
            animateInteractiveIcon(binding.fabInteractiveOrb, binding.ivOrbIcon)
            reloadCurrentRouteFresh(showBanner = true)
        }

        binding.btnNavAdmin.setOnClickListener {
            handleAdminButtonClick()
        }

        binding.btnOpenAnalytics.setOnClickListener {
            if (!sessionManager.isAdminConfirmed()) {
                startActivity(Intent(this, AdminConfirmActivity::class.java))
                return@setOnClickListener
            }
            navigateTo(ROUTE_ANALYTICS, forceReload = true)
        }
    }

    /**
     * Секретное открытие входа в админку: 5 быстрых нажатий на интерактивную иконку или «Главная»,
     * чтобы обычные пользователи не видели кнопки «Админка».
     */
    private fun handleSecretAdminGesture() {
        if (sessionManager.isAdminConfirmed()) return
        val now = System.currentTimeMillis()
        if (now - lastSecretTapTime > 1500L) {
            secretTapCount = 1
        } else {
            secretTapCount += 1
        }
        lastSecretTapTime = now

        if (secretTapCount >= 5) {
            secretTapCount = 0
            startActivity(Intent(this, AdminConfirmActivity::class.java))
        }
    }

    private fun handleAdminButtonClick() {
        if (sessionManager.isAdminConfirmed()) {
            navigateTo(ROUTE_ADMIN, forceReload = true)
            return
        }

        lifecycleScope.launch {
            val verifiedOnServer = try {
                withContext(Dispatchers.IO) {
                    val res = ApiClient.get(SessionManager.URL_ADMIN, sessionManager)
                    res.code == 200 &&
                        !res.rawBody.contains("name=\"password\"", ignoreCase = true) &&
                        !res.rawBody.contains("Вход в панель", ignoreCase = true) &&
                        (res.rawBody.contains("admin", ignoreCase = true) ||
                            res.rawBody.contains("Аналитика", ignoreCase = true) ||
                            res.rawBody.contains("Пользователи", ignoreCase = true) ||
                            res.rawBody.contains("Сайты", ignoreCase = true))
                }
            } catch (_: Exception) {
                false
            }

            if (verifiedOnServer) {
                sessionManager.setAdminConfirmed(true)
                refreshButtonsState()
                navigateTo(ROUTE_ADMIN, forceReload = true)
            } else {
                startActivity(Intent(this@MainActivity, AdminConfirmActivity::class.java))
            }
        }
    }

    private fun refreshButtonsState() {
        val isAdmin = sessionManager.isAdminConfirmed() ||
            sessionManager.getUserRole().equals("admin", ignoreCase = true)

        binding.btnNavAdmin.visibility = if (isAdmin) View.VISIBLE else View.GONE
        binding.btnOpenAnalytics.visibility = if (isAdmin) View.VISIBLE else View.GONE

        stylePrimaryButton(binding.btnNavHome, currentRoute == ROUTE_HOME)
        stylePrimaryButton(binding.btnNavCabinet, currentRoute == ROUTE_CABINET)
        if (isAdmin) {
            styleAdminButton(binding.btnNavAdmin, currentRoute == ROUTE_ADMIN, "#7C3AED")
            styleAdminButton(binding.btnOpenAnalytics, currentRoute == ROUTE_ANALYTICS, "#0284C7")
        }
    }

    private fun stylePrimaryButton(button: MaterialButton, isActive: Boolean) {
        if (isActive) {
            button.backgroundTintList = ColorStateList.valueOf(Color.parseColor("#0284C7"))
            button.setTextColor(Color.WHITE)
        } else {
            button.backgroundTintList = ColorStateList.valueOf(Color.parseColor("#334155"))
            button.setTextColor(Color.parseColor("#E2E8F0"))
        }
    }

    private fun styleAdminButton(button: MaterialButton, isActive: Boolean, activeHex: String) {
        val color = if (isActive) activeHex else "#475569"
        button.backgroundTintList = ColorStateList.valueOf(Color.parseColor(color))
        button.setTextColor(Color.WHITE)
    }

    fun navigateTo(route: String, forceReload: Boolean = false, bypassCache: Boolean = false) {
        currentRoute = route
        refreshButtonsState()
        when (route) {
            ROUTE_HOME -> {
                if (forceReload || binding.webView.url.isNullOrBlank()) {
                    val url = if (bypassCache) withCacheBust(SessionManager.URL_HOME) else SessionManager.URL_HOME
                    loadUrlWithSession(url, bypassCache)
                }
            }
            ROUTE_CABINET -> {
                if (forceReload || binding.webView.url?.contains("/cabinet") != true) {
                    val url = if (bypassCache) withCacheBust(SessionManager.URL_CABINET) else SessionManager.URL_CABINET
                    loadUrlWithSession(url, bypassCache)
                }
            }
            ROUTE_ADMIN -> {
                if (forceReload || binding.webView.url?.contains("/admin") != true) {
                    val url = if (bypassCache) withCacheBust(SessionManager.URL_ADMIN) else SessionManager.URL_ADMIN
                    loadUrlWithSession(url, bypassCache)
                }
            }
            ROUTE_ANALYTICS -> {
                val url = if (bypassCache) withCacheBust(SessionManager.URL_ANALYTICS) else SessionManager.URL_ANALYTICS
                loadUrlWithSession(url, bypassCache)
            }
        }
    }

    private fun loadUrlWithSession(targetUrl: String, bypassCache: Boolean = false) {
        if (targetUrl.isBlank()) return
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
                    navigateTo(ROUTE_HOME, forceReload = false)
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

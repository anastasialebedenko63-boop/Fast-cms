package ru.fastcms.app

import android.annotation.SuppressLint
import android.app.AlertDialog
import android.app.DownloadManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.view.Gravity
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
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.bottomnavigation.BottomNavigationView
import org.json.JSONObject
import org.json.JSONTokener
import ru.fastcms.app.databinding.ActivityMainBinding

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var sessionManager: SessionManager
    private var fileChooserCallback: ValueCallback<Array<Uri>>? = null
    private var isLoggingOut = false
    private var isUserAuthorized = false
    private var isAdminUser = false
    private var savedGreetingName = ""
    private var savedEditorUrl = ""
    private var wasOnAuthPage = false
    private var pendingWelcomeAfterAuth = false
    private var activeNavItemId: Int = 0

    private val mainHandler = Handler(Looper.getMainLooper())
    private var hideWelcomeRunnable: Runnable? = null
    private var welcomeOverlay: FrameLayout? = null
    private var welcomeBadgeView: TextView? = null
    private var welcomeTitleView: TextView? = null
    private var welcomeSubView: TextView? = null

    private val authPrefs by lazy {
        getSharedPreferences("fcms_auth_state", Context.MODE_PRIVATE)
    }

    private val fileChooserLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val callback = fileChooserCallback
        fileChooserCallback = null
        if (callback == null) return@registerForActivityResult

        if (result.resultCode == RESULT_OK) {
            val data = result.data
            val uris = when {
                data?.clipData != null -> {
                    val count = data.clipData!!.itemCount
                    Array(count) { i -> data.clipData!!.getItemAt(i).uri }
                }
                data?.data != null -> arrayOf(data.data!!)
                else -> null
            }
            callback.onReceiveValue(uris)
        } else {
            callback.onReceiveValue(null)
        }
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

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

    private fun ensureWelcomeOverlay() {
        if (welcomeOverlay != null) return
        val contentRoot = findViewById<FrameLayout>(android.R.id.content) ?: return

        val overlay = FrameLayout(this).apply {
            visibility = View.GONE
            elevation = 100f
            isClickable = true
            isFocusable = true
            background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(
                    Color.parseColor("#060913"),
                    Color.parseColor("#0D152B"),
                    Color.parseColor("#060913")
                )
            )
        }

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(26), dp(30), dp(26), dp(30))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(24).toFloat()
                setColor(Color.parseColor("#111933"))
                setStroke(dp(1), Color.parseColor("#384B82"))
            }
        }

        val brandRow = TextView(this).apply {
            text = "FAST-CMS"
            textSize = 12f
            letterSpacing = 0.16f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor("#67E8F9"))
            gravity = Gravity.CENTER
        }

        val badge = TextView(this).apply {
            text = "ЛИЧНЫЙ КАБИНЕТ"
            textSize = 11f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            setPadding(dp(14), dp(5), dp(14), dp(5))
            background = GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                intArrayOf(Color.parseColor("#6366F1"), Color.parseColor("#06B6D4"))
            ).apply {
                cornerRadius = dp(999).toFloat()
            }
        }

        val title = TextView(this).apply {
            text = "Добро пожаловать!"
            textSize = 22f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor("#F8FAFC"))
            gravity = Gravity.CENTER
            setLineSpacing(dp(4).toFloat(), 1f)
        }

        val subtitle = TextView(this).apply {
            text = "Подготавливаем рабочее пространство..."
            textSize = 14f
            setTextColor(Color.parseColor("#94A3B8"))
            gravity = Gravity.CENTER
        }

        val spinner = ProgressBar(this).apply {
            isIndeterminate = true
        }

        card.addView(brandRow, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = dp(12) })

        card.addView(badge, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = dp(18) })

        card.addView(title, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = dp(10) })

        card.addView(subtitle, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = dp(20) })

        card.addView(spinner, LinearLayout.LayoutParams(dp(30), dp(30)))

        val cardParams = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.CENTER
        ).apply {
            leftMargin = dp(22)
            rightMargin = dp(22)
        }

        overlay.addView(card, cardParams)
        contentRoot.addView(
            overlay,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )

        welcomeOverlay = overlay
        welcomeBadgeView = badge
        welcomeTitleView = title
        welcomeSubView = subtitle
    }

    private fun updateWelcomeContent(name: String, isAdmin: Boolean) {
        val cleanName = name.trim()
        welcomeBadgeView?.apply {
            text = if (isAdmin) "👑 АДМИНИСТРАТОР" else "✨ ЛИЧНЫЙ КАБИНЕТ"
            background = GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                if (isAdmin) {
                    intArrayOf(Color.parseColor("#F59E0B"), Color.parseColor("#EC4899"))
                } else {
                    intArrayOf(Color.parseColor("#6366F1"), Color.parseColor("#06B6D4"))
                }
            ).apply {
                cornerRadius = dp(999).toFloat()
            }
        }

        welcomeTitleView?.text = when {
            cleanName.isNotEmpty() -> "Добро пожаловать,\n$cleanName!"
            isAdmin -> "Добро пожаловать,\nАдминистратор!"
            else -> "Добро пожаловать!"
        }

        welcomeSubView?.text = if (isAdmin) {
            "Открываем панель управления платформой Fast-cms..."
        } else {
            "Рады видеть вас в личном кабинете Fast-cms..."
        }
    }

    private fun showWelcomeOverlay(name: String, isAdmin: Boolean) {
        ensureWelcomeOverlay()
        hideWelcomeRunnable?.let { mainHandler.removeCallbacks(it) }
        updateWelcomeContent(name, isAdmin)

        welcomeOverlay?.apply {
            animate().cancel()
            alpha = 1f
            visibility = View.VISIBLE
        }

        val safetyRunnable = Runnable { hideWelcomeOverlaySmoothly() }
        hideWelcomeRunnable = safetyRunnable
        mainHandler.postDelayed(safetyRunnable, 4500L)
    }

    private fun scheduleHideWelcomeOverlay(delayMs: Long = 1500L) {
        hideWelcomeRunnable?.let { mainHandler.removeCallbacks(it) }
        val runnable = Runnable { hideWelcomeOverlaySmoothly() }
        hideWelcomeRunnable = runnable
        mainHandler.postDelayed(runnable, delayMs)
    }

    private fun hideWelcomeOverlaySmoothly() {
        val overlay = welcomeOverlay ?: return
        if (overlay.visibility != View.VISIBLE) return
        overlay.animate()
            .alpha(0f)
            .setDuration(350L)
            .withEndAction {
                overlay.visibility = View.GONE
                overlay.alpha = 1f
            }
            .start()
    }

    private fun setAuthState(
        authorized: Boolean,
        isAdmin: Boolean,
        greetingName: String? = null,
        editorUrl: String? = null
    ) {
        isUserAuthorized = authorized
        isAdminUser = authorized && isAdmin
        if (!authorized) {
            savedGreetingName = ""
            savedEditorUrl = ""
        } else {
            if (!greetingName.isNullOrBlank()) {
                savedGreetingName = greetingName.trim()
            }
            if (!editorUrl.isNullOrBlank()) {
                savedEditorUrl = editorUrl.trim()
            }
        }

        authPrefs.edit()
            .putBoolean("is_authorized", isUserAuthorized)
            .putBoolean("is_admin", isAdminUser)
            .putString("greeting_name", savedGreetingName)
            .putString("editor_url", savedEditorUrl)
            .apply()
        updateNavigationMenuState()
    }

    private fun updateNavigationMenuState() {
        val bottomNav = findBottomNav() ?: return
        val isCompactScreen = (resources.displayMetrics.widthPixels / resources.displayMetrics.density) < 380f
        val loginLabel = if (isCompactScreen) "Вход/Рег." else "Вход / Регистрация"

        for (i in 0 until bottomNav.menu.size()) {
            val item = bottomNav.menu.getItem(i)
            val entryName = try {
                resources.getResourceEntryName(item.itemId).lowercase()
            } catch (_: Exception) {
                ""
            }
            val titleLower = item.title?.toString()?.lowercase().orEmpty()

            // Слот «Админка»: для админа — Админка, для обычного пользователя — Редактор, для гостя — скрыт
            if (entryName.contains("admin") || entryName.contains("editor") ||
                titleLower.contains("админ") || titleLower.contains("редакт")
            ) {
                when {
                    isUserAuthorized && isAdminUser -> {
                        item.isVisible = true
                        item.title = "Админка"
                        item.setIcon(android.R.drawable.ic_menu_manage)
                    }
                    isUserAuthorized && !isAdminUser -> {
                        item.isVisible = true
                        item.title = "Редактор"
                        item.setIcon(android.R.drawable.ic_menu_edit)
                    }
                    else -> {
                        item.isVisible = false
                    }
                }
            }

            if (entryName.contains("logout") || entryName.contains("exit") || entryName.contains("auth") ||
                titleLower.contains("выйт") || titleLower.contains("вход") ||
                titleLower.contains("войт") || titleLower.contains("регистр")
            ) {
                if (isUserAuthorized) {
                    item.title = "Выйти"
                    item.setIcon(android.R.drawable.ic_lock_power_off)
                } else {
                    item.title = loginLabel
                    item.setIcon(android.R.drawable.ic_menu_directions)
                }
            }
        }
    }

    private fun detectAuthStateFromPage(view: WebView?, url: String?) {
        val currentUrl = url?.lowercase().orEmpty()
        if (currentUrl.isEmpty()) return

        if (currentUrl.contains("/auth.php") ||
            currentUrl.contains("/register.php") ||
            currentUrl.contains("logged_out=1") ||
            currentUrl.contains("account_deleted=1")
        ) {
            wasOnAuthPage = true
            setAuthState(authorized = false, isAdmin = false)
            return
        }

        val webView = view ?: return
        val checkJs = """
            (function() {
                var body = document.body;
                if (!body) return JSON.stringify({ role: 'unknown', name: '', editUrl: '' });
                var attrAdmin = body.getAttribute('data-is-admin');
                var attrName = body.getAttribute('data-greeting-name') || '';
                var html = body.innerHTML || '';
                var hasLogout = html.indexOf('logout.php') !== -1 || html.indexOf('Выйти') !== -1;
                var hasAdminLink = html.indexOf('admin_entry.php') !== -1 || html.indexOf('/admin/') !== -1;
                var hasLoginLink = html.indexOf('auth.php') !== -1 || html.indexOf('register.php') !== -1;

                var editLinkEl = document.querySelector('a[href*="/cabinet/edit.php?id="]');
                var editUrl = editLinkEl ? editLinkEl.getAttribute('href') : '';

                var role = 'unknown';
                if (attrAdmin === '1') role = 'admin';
                else if (attrAdmin === '0') role = 'user';
                else if (hasAdminLink) role = 'admin';
                else if (hasLogout) role = 'user';
                else if (hasLoginLink) role = 'guest';

                return JSON.stringify({ role: role, name: attrName, editUrl: editUrl });
            })();
        """.trimIndent()

        try {
            webView.evaluateJavascript(checkJs) { rawResult ->
                var role = "unknown"
                var parsedName = ""
                var parsedEditUrl = ""
                try {
                    val unwrapped = JSONTokener(rawResult ?: "").nextValue()?.toString().orEmpty()
                    if (unwrapped.startsWith("{")) {
                        val obj = JSONObject(unwrapped)
                        role = obj.optString("role", "unknown")
                        parsedName = obj.optString("name", "").trim()
                        parsedEditUrl = obj.optString("editUrl", "").trim()
                    }
                } catch (_: Exception) {
                }

                when (role) {
                    "admin" -> setAuthState(authorized = true, isAdmin = true, greetingName = parsedName, editorUrl = parsedEditUrl)
                    "user" -> setAuthState(authorized = true, isAdmin = false, greetingName = parsedName, editorUrl = parsedEditUrl)
                    "guest" -> setAuthState(authorized = false, isAdmin = false)
                    else -> {
                        if (currentUrl.contains("/admin/")) {
                            setAuthState(authorized = true, isAdmin = true, greetingName = parsedName, editorUrl = parsedEditUrl)
                        } else if (currentUrl.contains("/cabinet/")) {
                            setAuthState(authorized = true, isAdmin = isAdminUser, greetingName = parsedName, editorUrl = parsedEditUrl)
                        }
                    }
                }

                if (pendingWelcomeAfterAuth || welcomeOverlay?.visibility == View.VISIBLE) {
                    val displayName = parsedName.ifEmpty { savedGreetingName }
                    updateWelcomeContent(displayName, isAdminUser)
                    scheduleHideWelcomeOverlay(1500L)
                    pendingWelcomeAfterAuth = false
                }
            }
        } catch (_: Exception) {
            if (pendingWelcomeAfterAuth) {
                scheduleHideWelcomeOverlay(1200L)
                pendingWelcomeAfterAuth = false
            }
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
        val disablePullToRefresh = current.contains("code_editor") || current.contains("theme_builder") || current.contains("/cabinet/edit.php")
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
                    html, body {
                        background-color: #060913 !important;
                    }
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
        wasOnAuthPage = false
        pendingWelcomeAfterAuth = false
        activeNavItemId = 0
        sessionManager.clearSession()
        setAuthState(authorized = false, isAdmin = false)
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

        val darkBg = Color.parseColor("#060913")
        window.decorView.setBackgroundColor(darkBg)
        binding.root.setBackgroundColor(darkBg)
        binding.webView.setBackgroundColor(darkBg)

        isUserAuthorized = authPrefs.getBoolean("is_authorized", false)
        isAdminUser = isUserAuthorized && authPrefs.getBoolean("is_admin", false)
        savedGreetingName = authPrefs.getString("greeting_name", "").orEmpty()
        savedEditorUrl = authPrefs.getString("editor_url", "").orEmpty()

        sessionManager = SessionManager(this)
        sessionManager.captureCookiesFromWebView()
        sessionManager.syncCookiesToWebView()

        setupWebView()
        setupSwipeRefresh()
        setupBottomNavigation()
        updateNavigationMenuState()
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
        updateNavigationMenuState()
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
        if (!isUserAuthorized || !isAdminUser) {
            openRoute("cabinet")
            return
        }
        isLoggingOut = false
        showLoadingInstant()
        sessionManager.captureCookiesFromWebView()
        sessionManager.syncCookiesToWebView()
        flushCookies()
        binding.webView.loadUrl(SessionManager.URL_ADMIN)
    }

    private fun openUserEditor() {
        isLoggingOut = false
        showLoadingInstant()
        val target = when {
            savedEditorUrl.startsWith("http") -> savedEditorUrl
            savedEditorUrl.startsWith("/") -> "${SessionManager.BASE_URL}$savedEditorUrl"
            else -> "${SessionManager.BASE_URL}/cabinet/edit.php"
        }
        binding.webView.loadUrl(target)
    }

    private fun openRoute(route: String) {
        isLoggingOut = false
        when (route.trim().lowercase()) {
            "admin" -> openAdminSafely()
            "editor" -> openUserEditor()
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
            "admin" -> if (isUserAuthorized && isAdminUser) SessionManager.URL_ADMIN else SessionManager.URL_CABINET
            "editor" -> if (isUserAuthorized && !isAdminUser) "${SessionManager.BASE_URL}/cabinet/edit.php" else SessionManager.URL_CABINET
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

            if (entryName.contains("logout") || entryName.contains("exit") || entryName.contains("auth") ||
                title.contains("выйт") || title.contains("вход") ||
                title.contains("войт") || title.contains("регистр")
            ) {
                if (isUserAuthorized) {
                    showLogoutConfirmDialog(activeNavItemId)
                } else {
                    activeNavItemId = item.itemId
                    openRoute("auth")
                }
                return@setOnItemSelectedListener true
            }

            activeNavItemId = item.itemId
            when {
                entryName.contains("cabinet") || title.contains("кабинет") -> openRoute("cabinet")
                entryName.contains("ai") || entryName.contains("ии") || title.contains("ии") -> openRoute("ai")
                entryName.contains("support") || title.contains("поддерж") -> openRoute("support")
                entryName.contains("admin") || entryName.contains("editor") ||
                    title.contains("админ") || title.contains("редакт") -> {
                    if (isAdminUser) openRoute("admin") else openRoute("editor")
                }
                entryName.contains("home") || title.contains("главн") -> openRoute(ROUTE_HOME)
                else -> openRoute(ROUTE_HOME)
            }
            true
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun setupWebView() {
        binding.webView.setBackgroundColor(Color.parseColor("#060913"))
        binding.webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            allowFileAccess = true
            allowContentAccess = true
            mediaPlaybackRequiresUserGesture = false
            mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            cacheMode = WebSettings.LOAD_DEFAULT
            val defaultUa = userAgentString.orEmpty()
            if (!defaultUa.contains("FastCmsApp")) {
                userAgentString = "$defaultUa FastCmsApp/1.0 (Android)"
            }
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

                val currentUrl = url?.lowercase().orEmpty()
                if (currentUrl.contains("/auth.php") || currentUrl.contains("/register.php")) {
                    wasOnAuthPage = true
                } else if (wasOnAuthPage && (currentUrl.contains("/cabinet") || currentUrl.contains("/admin"))) {
                    wasOnAuthPage = false
                    pendingWelcomeAfterAuth = true
                    val targetIsAdmin = currentUrl.contains("/admin") || isAdminUser
                    showWelcomeOverlay(savedGreetingName, targetIsAdmin)
                }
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
                    setAuthState(authorized = false, isAdmin = false)
                } else {
                    sessionManager.captureCookiesFromWebView()
                    sessionManager.touchActivity()
                    flushCookies()
                    detectAuthStateFromPage(view, url)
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

                val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type = "*/*"
                    if (fileChooserParams?.mode == FileChooserParams.MODE_OPEN_MULTIPLE) {
                        putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
                    }
                }

                return try {
                    fileChooserLauncher.launch(intent)
                    true
                } catch (_: Exception) {
                    fileChooserCallback?.onReceiveValue(null)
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

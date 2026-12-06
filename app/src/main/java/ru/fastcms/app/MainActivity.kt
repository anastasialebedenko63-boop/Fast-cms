package ru.fastcms.app

import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.ProgressBar
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import ru.fastcms.app.databinding.ActivityMainBinding

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var sessionManager: SessionManager
    private var fileChooserCallback: ValueCallback<Array<Uri>>? = null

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

    private fun flushCookies() {
        try {
            CookieManager.getInstance().flush()
        } catch (_: Exception) {
        }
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
        setupBackNavigation()

        val initialUrl = resolveTargetUrl(intent)
        binding.webView.loadUrl(initialUrl)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        sessionManager.captureCookiesFromWebView()
        sessionManager.syncCookiesToWebView()
        binding.webView.loadUrl(resolveTargetUrl(intent))
    }

    override fun onStop() {
        super.onStop()
        sessionManager.captureCookiesFromWebView()
        sessionManager.touchActivity()
        flushCookies()
    }

    private fun resolveTargetUrl(intent: Intent?): String {
        val route = intent?.getStringExtra(EXTRA_INITIAL_ROUTE)?.trim()?.lowercase().orEmpty()
        return when (route) {
            "admin" -> {
                if (!sessionManager.isAdminConfirmed()) {
                    startActivity(Intent(this, AdminConfirmActivity::class.java))
                    SessionManager.URL_CABINET
                } else {
                    SessionManager.URL_ADMIN
                }
            }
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
            userAgentString = "$userAgentString FastCmsAndroidApp/1.0"
        }

        binding.webView.webViewClient = object : WebViewClient() {
            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                super.onPageStarted(view, url, favicon)
                findProgressBar()?.visibility = View.VISIBLE
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                findProgressBar()?.visibility = View.GONE
                binding.swipeRefresh.isRefreshing = false
                sessionManager.captureCookiesFromWebView()
                sessionManager.touchActivity()
                flushCookies()
            }

            override fun shouldOverrideUrlLoading(
                view: WebView?,
                request: WebResourceRequest?
            ): Boolean {
                val targetUri = request?.url ?: return false
                val targetUrl = targetUri.toString()
                val host = targetUri.host?.lowercase().orEmpty()

                if (host.endsWith("fast-cms.ru")) {
                    if (targetUri.path?.startsWith("/admin") == true && !sessionManager.isAdminConfirmed()) {
                        startActivity(Intent(this@MainActivity, AdminConfirmActivity::class.java))
                        return true
                    }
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

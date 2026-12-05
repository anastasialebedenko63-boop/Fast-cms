package ru.fastcms.app

import android.annotation.SuppressLint
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.animation.AlphaAnimation
import android.view.animation.AnimationSet
import android.view.animation.TranslateAnimation
import androidx.appcompat.app.AppCompatActivity
import ru.fastcms.app.databinding.ActivitySplashBinding

@SuppressLint("CustomSplashScreen")
class SplashActivity : AppCompatActivity() {

    private lateinit var binding: ActivitySplashBinding
    private lateinit var sessionManager: SessionManager
    private val handler = Handler(Looper.getMainLooper())
    private var launchedNext = false

    private val openNextRunnable = Runnable {
        proceedToMain()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivitySplashBinding.inflate(layoutInflater)
        setContentView(binding.root)

        sessionManager = SessionManager(this)
        sessionManager.syncCookiesToWebView()

        val displayName = sessionManager.getDisplayName()
        if (displayName.isNotBlank()) {
            binding.tvWelcomeTitle.text = getString(R.string.splash_welcome_user, displayName)
        } else {
            binding.tvWelcomeTitle.text = getString(R.string.splash_welcome_default)
        }

        val animSet = AnimationSet(true).apply {
            addAnimation(AlphaAnimation(0.0f, 1.0f).apply { duration = 650 })
            addAnimation(TranslateAnimation(0f, 0f, 28f, 0f).apply { duration = 650 })
            fillAfter = true
        }
        binding.splashContentCard.startAnimation(animSet)

        binding.btnContinueNow.setOnClickListener {
            handler.removeCallbacks(openNextRunnable)
            proceedToMain()
        }

        handler.postDelayed(openNextRunnable, 1800L)
    }

    private fun proceedToMain() {
        if (launchedNext || isFinishing) return
        launchedNext = true

        val intent = Intent(this, MainActivity::class.java).apply {
            putExtra(MainActivity.EXTRA_INITIAL_ROUTE, "home")
            putExtra(MainActivity.EXTRA_FROM_NOTIFICATION, false)
        }
        startActivity(intent)
        overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out)
        finish()
    }

    override fun onDestroy() {
        handler.removeCallbacks(openNextRunnable)
        super.onDestroy()
    }
}

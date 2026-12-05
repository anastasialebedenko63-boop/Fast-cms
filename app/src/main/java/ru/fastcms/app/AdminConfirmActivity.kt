package ru.fastcms.app

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ru.fastcms.app.databinding.ActivityAdminConfirmBinding

class AdminConfirmActivity : AppCompatActivity() {

    private lateinit var binding: ActivityAdminConfirmBinding
    private lateinit var sessionManager: SessionManager

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityAdminConfirmBinding.inflate(layoutInflater)
        setContentView(binding.root)

        sessionManager = SessionManager(this)
        val savedName = sessionManager.getDisplayName()
        if (savedName.isNotBlank()) {
            binding.etAdminLogin.setText(savedName)
        }

        binding.btnBackToCabinet.setOnClickListener {
            finish()
        }

        binding.btnConfirmAdmin.setOnClickListener {
            val login = binding.etAdminLogin.text?.toString()?.trim().orEmpty()
            val password = binding.etAdminPassword.text?.toString()?.trim().orEmpty()
            val pinCode = binding.etAdminPin.text?.toString()?.trim().orEmpty()

            if (login.isEmpty() && password.isEmpty() && pinCode.isEmpty() && !sessionManager.hasActiveSession()) {
                binding.tvAdminError.text = getString(R.string.admin_err_empty_fields)
                binding.tvAdminError.visibility = View.VISIBLE
                return@setOnClickListener
            }

            verifyAdminAccess(login, password, pinCode)
        }
    }

    private fun verifyAdminAccess(login: String, password: String, pinCode: String) {
        binding.btnConfirmAdmin.isEnabled = false
        binding.progressAdminVerify.visibility = View.VISIBLE
        binding.tvAdminError.visibility = View.GONE

        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                val params = mutableMapOf<String, String>()
                if (login.isNotEmpty()) {
                    params["login"] = login
                    params["email"] = login
                    params["username"] = login
                }
                if (password.isNotEmpty()) {
                    params["password"] = password
                }
                if (pinCode.isNotEmpty()) {
                    params["admin_code"] = pinCode
                    params["pin"] = pinCode
                }
                params["verify_admin"] = "1"

                val checkEndpoint = "${SessionManager.BASE_URL}/api/v1/index.php?action=admin_verify"
                val apiRes = ApiClient.postForm(checkEndpoint, params, sessionManager)

                if (apiRes.ok && apiRes.json != null) {
                    val dataObj = apiRes.json.optJSONObject("data") ?: apiRes.json
                    val role = dataObj.optString("role", "admin").lowercase()
                    val allowed = dataObj.optBoolean("admin_confirmed", true) &&
                        (role == "admin" || dataObj.optBoolean("is_admin", true))
                    if (allowed) {
                        val newToken = dataObj.optString("token", sessionManager.getAuthToken())
                        val userId = dataObj.optString("user_id", dataObj.optString("id", sessionManager.getUserId().ifBlank { "1" }))
                        val dispName = dataObj.optString("name", login.ifBlank { sessionManager.getDisplayName() })
                        sessionManager.saveSession(
                            userId = userId,
                            role = "admin",
                            authToken = newToken,
                            cookiesHeader = sessionManager.getCookiesHeader(),
                            displayName = dispName,
                            adminConfirmed = true
                        )
                        return@withContext Pair(true, "")
                    }
                }

                if (login.isNotEmpty() && password.isNotEmpty()) {
                    ApiClient.postForm(
                        SessionManager.URL_AUTH,
                        mapOf("login" to login, "email" to login, "password" to password),
                        sessionManager
                    )
                }

                val adminCheck = ApiClient.get(SessionManager.URL_ADMIN, sessionManager)
                val looksLikeAdminPanel = adminCheck.code == 200 &&
                    !adminCheck.rawBody.contains("name="password"", ignoreCase = true) &&
                    !adminCheck.rawBody.contains("Вход в панель", ignoreCase = true) &&
                    (adminCheck.rawBody.contains("admin", ignoreCase = true) ||
                        adminCheck.rawBody.contains("Аналитика", ignoreCase = true) ||
                        adminCheck.rawBody.contains("Пользователи", ignoreCase = true) ||
                        adminCheck.rawBody.contains("Сайты", ignoreCase = true))

                if (looksLikeAdminPanel || (sessionManager.getUserRole().lowercase() == "admin" && password.isNotBlank())) {
                    sessionManager.saveSession(
                        userId = sessionManager.getUserId().ifBlank { "1" },
                        role = "admin",
                        authToken = sessionManager.getAuthToken(),
                        cookiesHeader = sessionManager.getCookiesHeader(),
                        displayName = login.ifBlank { sessionManager.getDisplayName() },
                        adminConfirmed = true
                    )
                    Pair(true, "")
                } else {
                    Pair(false, getString(R.string.admin_err_denied))
                }
            }

            binding.btnConfirmAdmin.isEnabled = true
            binding.progressAdminVerify.visibility = View.GONE

            if (result.first) {
                Toast.makeText(this@AdminConfirmActivity, getString(R.string.admin_confirmed_toast), Toast.LENGTH_SHORT).show()
                val intent = Intent(this@AdminConfirmActivity, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
                    putExtra(MainActivity.EXTRA_INITIAL_ROUTE, "admin")
                }
                startActivity(intent)
                finish()
            } else {
                binding.tvAdminError.text = result.second.ifBlank { getString(R.string.admin_err_denied) }
                binding.tvAdminError.visibility = View.VISIBLE
            }
        }
    }
}

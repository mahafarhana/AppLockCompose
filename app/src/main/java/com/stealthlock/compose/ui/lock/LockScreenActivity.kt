package com.stealthlock.compose.ui.lock

import android.content.Intent
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.appcompat.app.AppCompatActivity
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.stealthlock.compose.StealthLockApp
import com.stealthlock.compose.data.LockConfig
import com.stealthlock.compose.data.LockModule
import com.stealthlock.compose.ui.theme.StealthLockTheme
import kotlinx.coroutines.launch

class LockScreenActivity : AppCompatActivity() {

    private val repo by lazy { (application as StealthLockApp).securityRepository }
    private var currentConfig by mutableStateOf<LockConfig?>(null)
    private var targetPackage: String = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        isShowing = true
        targetPackage = intent.getStringExtra(EXTRA_TARGET_PACKAGE).orEmpty()

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                exitToHome()
            }
        })

        lifecycleScope.launch {
            val cfg = repo.getCurrentConfig()
            currentConfig = cfg
            if (cfg.blurInRecents) {
                window.setFlags(
                    WindowManager.LayoutParams.FLAG_SECURE,
                    WindowManager.LayoutParams.FLAG_SECURE
                )
            }
            if (cfg.unlockModule == LockModule.FINGERPRINT) {
                launchBiometricPrompt(cfg)
            }
        }

        setContent {
            StealthLockTheme {
                val config = currentConfig ?: return@StealthLockTheme
                LockOverlayScreen(
                    config = config,
                    targetAppLabel = repo.resolveAppName(targetPackage),
                    repo = repo,
                    onTriggerBiometric = { launchBiometricPrompt(config) },
                    onUnlocked = {
                        repo.markTemporarilyUnlocked(targetPackage)
                        isShowing = false
                        finish()
                    },
                    onCancelToHome = { exitToHome() }
                )
            }
        }
    }

    override fun onDestroy() {
        isShowing = false
        super.onDestroy()
    }

    private fun exitToHome() {
        repo.markLockCancelled(targetPackage)
        val home = Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_HOME)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK
        }
        runCatching { startActivity(home) }
        isShowing = false
        finish()
    }

    private fun launchBiometricPrompt(config: LockConfig) {
        if (isFinishing || isDestroyed) return
        val authenticators = BiometricManager.Authenticators.BIOMETRIC_STRONG or
            BiometricManager.Authenticators.BIOMETRIC_WEAK
        val canBio = runCatching {
            BiometricManager.from(this)
                .canAuthenticate(authenticators) == BiometricManager.BIOMETRIC_SUCCESS
        }.getOrDefault(false)
        if (!canBio) return

        val prompt = BiometricPrompt(
            this,
            ContextCompat.getMainExecutor(this),
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    if (isFinishing || isDestroyed) return
                    repo.markTemporarilyUnlocked(targetPackage)
                    isShowing = false
                    finish()
                }
            }
        )

        val negativeLabel = config.knowledgeModule?.let { "Use ${it.name}" } ?: "Cancel"
        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle(if (config.stealthZeroBranding) " " else repo.resolveAppName(targetPackage))
            .setNegativeButtonText(negativeLabel)
            .setAllowedAuthenticators(authenticators)
            .build()

        runCatching { prompt.authenticate(info) }
    }

    companion object {
        const val EXTRA_TARGET_PACKAGE = "extra_target_package"
        @Volatile
        var isShowing: Boolean = false
    }
}

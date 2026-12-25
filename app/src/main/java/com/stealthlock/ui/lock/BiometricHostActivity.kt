package com.stealthlock.ui.lock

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
import com.stealthlock.StealthLockApp
import com.stealthlock.data.LockConfig
import com.stealthlock.data.LockModule
import com.stealthlock.ui.theme.StealthLockTheme
import kotlinx.coroutines.launch

class BiometricHostActivity : AppCompatActivity() {

    private val repo by lazy { (application as StealthLockApp).securityRepository }
    private var showGateUi by mutableStateOf(false)
    private var currentConfig by mutableStateOf(LockConfig())
    private var targetPackage: String = ""
    private var promptActive = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        isReady = false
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

            val authenticators = BiometricManager.Authenticators.BIOMETRIC_STRONG or
                BiometricManager.Authenticators.BIOMETRIC_WEAK
            val canBio = runCatching {
                BiometricManager.from(this@BiometricHostActivity)
                    .canAuthenticate(authenticators) == BiometricManager.BIOMETRIC_SUCCESS
            }.getOrDefault(false)

            if (canBio) {
                launchBiometricPrompt(cfg)
            } else {
                showGateUi = true
            }
        }

        setContent {
            StealthLockTheme {
                if (showGateUi) {
                    val methodToShow = currentConfig.knowledgeModule ?: LockModule.FINGERPRINT
                    LockOverlayScreen(
                        config = currentConfig,
                        targetAppLabel = repo.resolveAppName(targetPackage),
                        activeMethodOverride = methodToShow,
                        repo = repo,
                        onTriggerBiometric = { launchBiometricPrompt(currentConfig) },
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
    }

    override fun onResume() {
        super.onResume()
        // Leave time for the first frame, so nothing shows through when the cover goes
        window.decorView.postDelayed({ isReady = true }, 100L)
    }

    override fun onDestroy() {
        isShowing = false
        isReady = false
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
        if (promptActive || isFinishing || isDestroyed) return
        promptActive = true

        val authenticators = BiometricManager.Authenticators.BIOMETRIC_STRONG or
            BiometricManager.Authenticators.BIOMETRIC_WEAK
        val executor = ContextCompat.getMainExecutor(this)
        val prompt = BiometricPrompt(
            this,
            executor,
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    promptActive = false
                    if (isFinishing || isDestroyed) return
                    repo.markTemporarilyUnlocked(targetPackage)
                    isShowing = false
                    finish()
                }

                override fun onAuthenticationFailed() {
                    // System BiometricPrompt handles retry count natively
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    promptActive = false
                    if (isFinishing || isDestroyed) return
                    if (errorCode == BiometricPrompt.ERROR_USER_CANCELED) {
                        exitToHome()
                    } else {
                        // Any other failure leads to the PIN, pattern or password, never a dead end
                        showGateUi = true
                    }
                }
            }
        )

        val negativeLabel = config.knowledgeModule?.let { "Use ${it.name}" } ?: "Cancel"
        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle(if (config.stealthZeroBranding) " " else repo.resolveAppName(targetPackage))
            .setNegativeButtonText(negativeLabel)
            .setAllowedAuthenticators(authenticators)
            .build()

        runCatching {
            prompt.authenticate(info)
        }.onFailure {
            promptActive = false
            showGateUi = true
        }
    }

    companion object {
        const val EXTRA_TARGET_PACKAGE = "extra_target_package"
        @Volatile
        var isShowing: Boolean = false

        /** True once this screen is drawn and covers the locked app. */
        @Volatile
        var isReady: Boolean = false
            private set
    }
}

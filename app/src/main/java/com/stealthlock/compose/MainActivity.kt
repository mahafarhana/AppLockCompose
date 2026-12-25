package com.stealthlock.compose

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import com.stealthlock.compose.data.LockConfig
import com.stealthlock.compose.data.LockModule
import com.stealthlock.compose.service.AppLockMonitorService
import com.stealthlock.compose.ui.lock.LockOverlayScreen
import com.stealthlock.compose.ui.theme.StealthLockTheme
import com.stealthlock.compose.ui.vault.PinSetupScreen
import com.stealthlock.compose.ui.vault.VaultHomeScreen
import com.stealthlock.compose.ui.vault.VaultSession
import kotlinx.coroutines.launch

class MainActivity : AppCompatActivity() {

    private val repo by lazy { (application as StealthLockApp).securityRepository }
    private val session: VaultSession by viewModels()

    override fun onStart() {
        super.onStart()
        session.onReturned()
    }

    override fun onResume() {
        super.onResume()
        AppLockMonitorService.start(this)
    }

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) session.onLeft()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        AppLockMonitorService.start(this)

        setContent {
            // Null until the saved settings are loaded
            val loadedConfig by repo.configFlow.collectAsState(initial = null)
            val scope = rememberCoroutineScope()
            var justCreatedPin by remember { mutableStateOf(false) }

            LaunchedEffect(loadedConfig?.blurInRecents) {
                if (loadedConfig?.blurInRecents != false) {
                    window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
                } else {
                    window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
                }
            }

            StealthLockTheme {
                val config = loadedConfig ?: return@StealthLockTheme
                when {
                    config.unlockModule != null && !session.unlocked -> VaultGate(config)

                    !config.pinSet -> PinSetupScreen(
                        onCreatePin = { pin ->
                            session.unlock()
                            justCreatedPin = true
                            scope.launch { repo.setPin(pin) }
                        }
                    )

                    else -> VaultHomeScreen(
                        repo = repo,
                        config = config,
                        startOnMethodTab = justCreatedPin,
                        onOpeningSettings = session::onOpeningSettings
                    )
                }
            }
        }
    }

    @Composable
    private fun VaultGate(config: LockConfig) {
        var useFallback by remember { mutableStateOf(false) }
        val method = if (useFallback) config.knowledgeModule else config.unlockModule
        val askFingerprint = {
            promptFingerprint(config, onUnavailable = { useFallback = true })
        }

        LaunchedEffect(method) {
            if (method == LockModule.FINGERPRINT) askFingerprint()
        }

        LockOverlayScreen(
            config = config,
            targetAppLabel = getString(R.string.app_name),
            repo = repo,
            activeMethodOverride = method,
            onTriggerBiometric = askFingerprint,
            onUnlocked = session::unlock,
            onCancelToHome = { finish() }
        )
    }

    private fun promptFingerprint(config: LockConfig, onUnavailable: () -> Unit) {
        val authenticators = BiometricManager.Authenticators.BIOMETRIC_STRONG or
            BiometricManager.Authenticators.BIOMETRIC_WEAK
        val prompt = BiometricPrompt(
            this,
            ContextCompat.getMainExecutor(this),
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    session.unlock()
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    if (errorCode != BiometricPrompt.ERROR_USER_CANCELED) onUnavailable()
                }
            }
        )
        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle(getString(R.string.app_name))
            .setNegativeButtonText("Use ${config.knowledgeModule?.name ?: LockModule.PIN.name}")
            .setAllowedAuthenticators(authenticators)
            .build()
        runCatching { prompt.authenticate(info) }.onFailure { onUnavailable() }
    }
}

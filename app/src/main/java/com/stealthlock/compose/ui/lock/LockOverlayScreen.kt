package com.stealthlock.compose.ui.lock

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.stealthlock.compose.data.LockConfig
import com.stealthlock.compose.data.LockModule
import com.stealthlock.compose.data.SecurityRepository
import com.stealthlock.compose.data.VerifyResult
import com.stealthlock.compose.ui.theme.ObsidianColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

@Composable
fun LockOverlayScreen(
    config: LockConfig,
    targetAppLabel: String,
    repo: SecurityRepository,
    activeMethodOverride: LockModule? = null,
    onTriggerBiometric: () -> Unit,
    onUnlocked: () -> Unit,
    onCancelToHome: () -> Unit = {}
) {
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val initialMethod = activeMethodOverride ?: config.unlockModule ?: LockModule.PIN
    var currentMethod by remember(initialMethod) { mutableStateOf(initialMethod) }
    var errorText by remember { mutableStateOf<String?>(null) }
    var shakeNonce by remember { mutableIntStateOf(0) }
    var verifying by remember { mutableStateOf(false) }
    var lockoutMs by remember { mutableLongStateOf(0L) }

    val shakeOffset = remember { Animatable(0f) }

    LaunchedEffect(shakeNonce) {
        if (shakeNonce > 0) {
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            val offsets = listOf(-18f, 16f, -12f, 10f, -6f, 0f)
            offsets.forEach { target ->
                shakeOffset.animateTo(target, animationSpec = tween(durationMillis = 55))
            }
        }
    }

    // Also runs on first display, so reopening the lock screen does not skip the wait
    val isLockedOut = lockoutMs > 0L
    LaunchedEffect(isLockedOut) {
        do {
            lockoutMs = repo.lockoutRemainingMs()
            if (lockoutMs > 0L) delay(500L)
        } while (lockoutMs > 0L)
    }

    // Runs in a scope that is not tied to the input state, so recomposition cannot cancel a check
    fun submit(wrongText: String, verify: suspend () -> VerifyResult) {
        if (verifying) return
        verifying = true
        scope.launch {
            try {
                when (val result = verify()) {
                    VerifyResult.Success -> onUnlocked()
                    is VerifyResult.Wrong -> {
                        errorText = if (result.attemptsLeft <= 2) {
                            "$wrongText · ${result.attemptsLeft} left"
                        } else {
                            wrongText
                        }
                        shakeNonce += 1
                    }
                    is VerifyResult.LockedOut -> {
                        errorText = null
                        lockoutMs = result.remainingMs
                    }
                }
            } finally {
                verifying = false
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianColors.Background)
            .systemBarsPadding()
            .imePadding()
            .padding(horizontal = 24.dp, vertical = 28.dp)
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.SpaceBetween,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Top area remains completely blank when Stealth Zero-Branding is active
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(72.dp),
                contentAlignment = Alignment.Center
            ) {
                if (!config.stealthZeroBranding) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = targetAppLabel,
                            color = ObsidianColors.OnSurface,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "Authentication required",
                            color = ObsidianColors.OnSurfaceVariant,
                            fontSize = 12.sp
                        )
                    }
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .offset { IntOffset(shakeOffset.value.roundToInt(), 0) },
                contentAlignment = Alignment.Center
            ) {
                if (isLockedOut && currentMethod != LockModule.FINGERPRINT) {
                    LockoutNotice(remainingMs = lockoutMs)
                } else when (currentMethod) {
                    LockModule.PIN -> PinPadComposable(
                        pinLength = config.pinLength,
                        randomizeKeys = config.randomizePinPad,
                        errorText = errorText,
                        onPinComplete = { pin -> submit("Incorrect PIN") { repo.verifyPin(pin) } },
                        onClearError = { errorText = null }
                    )

                    LockModule.PATTERN -> PatternCanvasComposable(
                        hideLines = config.hidePatternLines,
                        errorText = errorText,
                        onPatternComplete = { nodes ->
                            if (nodes.size < 4) {
                                errorText = "Connect at least 4 dots"
                                shakeNonce += 1
                            } else {
                                submit("Wrong pattern") { repo.verifyPattern(nodes) }
                            }
                        },
                        onClearError = { errorText = null }
                    )

                    LockModule.PASSWORD -> PasswordGateComposable(
                        errorText = errorText,
                        onSubmitPassword = { password ->
                            if (password.isNotBlank()) {
                                submit("Incorrect password") { repo.verifyPassword(password) }
                            }
                        },
                        onClearError = { errorText = null }
                    )

                    LockModule.FINGERPRINT -> BiometricGateComposable(
                        fallbackModule = config.knowledgeModule,
                        errorText = errorText,
                        onTriggerBiometric = onTriggerBiometric,
                        onUseFallback = {
                            val fb = config.knowledgeModule
                            if (fb != null) {
                                errorText = null
                                currentMethod = fb
                            }
                        },
                        onCancel = onCancelToHome
                    )
                }
            }

            Spacer(modifier = Modifier.height(24.dp))
        }
    }
}

@Composable
private fun LockoutNotice(remainingMs: Long) {
    val totalSeconds = (remainingMs + 999L) / 1000L
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = "Too many wrong attempts",
            color = ObsidianColors.ErrorCrimson,
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = "Try again in %d:%02d".format(totalSeconds / 60, totalSeconds % 60),
            color = ObsidianColors.OnSurfaceVariant,
            fontSize = 13.sp
        )
    }
}

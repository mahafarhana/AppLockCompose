package com.stealthlock.compose.data

import androidx.compose.ui.graphics.ImageBitmap

enum class LockModule {
    PIN,
    PATTERN,
    FINGERPRINT,
    PASSWORD
}

enum class RelockPolicy(val label: String, val timeoutMs: Long) {
    IMMEDIATE("Instant", 0L),
    SCREEN_OFF("Screen Off", -1L),
    SECONDS_30("30 Seconds", 30_000L),
    MINUTES_5("5 Minutes", 300_000L)
}

data class LockConfig(
    val activeModule: LockModule = LockModule.PIN,
    val biometricFallback: LockModule? = null,
    val stealthZeroBranding: Boolean = true,
    val pinLength: Int = 4,
    val pinSet: Boolean = false,
    val patternSet: Boolean = false,
    val passwordSet: Boolean = false,
    val randomizePinPad: Boolean = false,
    val hidePatternLines: Boolean = false,
    val relockPolicy: RelockPolicy = RelockPolicy.IMMEDIATE,
    val blurInRecents: Boolean = true,
    val lockedPackages: Set<String> = emptySet()
) {
    fun isSet(module: LockModule): Boolean = when (module) {
        LockModule.PIN -> pinSet
        LockModule.PATTERN -> patternSet
        LockModule.PASSWORD -> passwordSet
        LockModule.FINGERPRINT -> true
    }

    /** The PIN, pattern or password that always works, even when fingerprint does not. Null before setup. */
    val knowledgeModule: LockModule?
        get() = listOf(biometricFallback, LockModule.PIN, LockModule.PATTERN, LockModule.PASSWORD)
            .firstOrNull { it != null && it != LockModule.FINGERPRINT && isSet(it) }

    /** The method to show on a lock screen. Never one the user has no way to pass. Null before setup. */
    val unlockModule: LockModule?
        get() = when {
            knowledgeModule == null -> null
            isSet(activeModule) -> activeModule
            else -> knowledgeModule
        }
}

sealed interface VerifyResult {
    data object Success : VerifyResult
    data class Wrong(val attemptsLeft: Int) : VerifyResult
    data class LockedOut(val remainingMs: Long) : VerifyResult
}

object LockoutPolicy {
    const val FREE_ATTEMPTS = 5
    private const val BASE_MS = 30_000L
    private const val MAX_MS = 15 * 60_000L

    /** Wait after the given number of consecutive failures: 30s from the 5th, doubling up to 15 minutes. */
    fun delayMs(failures: Int): Long {
        if (failures < FREE_ATTEMPTS) return 0L
        val doublings = (failures - FREE_ATTEMPTS).coerceAtMost(10)
        return (BASE_MS shl doublings).coerceAtMost(MAX_MS)
    }
}

data class InstalledAppInfo(
    val packageName: String,
    val appName: String,
    val icon: ImageBitmap? = null
)

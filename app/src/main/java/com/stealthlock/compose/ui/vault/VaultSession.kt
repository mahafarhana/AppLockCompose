package com.stealthlock.compose.ui.vault

import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel

/** Whether the user has unlocked AppLock itself. Survives rotation, but not leaving the app. */
class VaultSession : ViewModel() {
    var unlocked by mutableStateOf(false)
        private set

    private var settingsTripStartedAt: Long? = null

    fun unlock() {
        unlocked = true
    }

    /** Call before opening a system settings page, so granting permissions does not re-lock every time. */
    fun onOpeningSettings() {
        settingsTripStartedAt = SystemClock.elapsedRealtime()
    }

    fun onLeft() {
        if (settingsTripStartedAt == null) unlocked = false
    }

    fun onReturned() {
        val startedAt = settingsTripStartedAt ?: return
        settingsTripStartedAt = null
        if (SystemClock.elapsedRealtime() - startedAt > SETTINGS_TRIP_MAX_MS) unlocked = false
    }

    private companion object {
        const val SETTINGS_TRIP_MAX_MS = 2 * 60_000L
    }
}

package com.stealthlock.service

import android.accessibilityservice.AccessibilityService
import android.view.accessibility.AccessibilityEvent

class AppLockAccessibilityService : AccessibilityService() {

    // Android reconnects this service after the phone kills the app, so bring the guard back with it
    override fun onServiceConnected() {
        super.onServiceConnected()
        isConnected = true
        AppLockMonitorService.start(this)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event?.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val pkg = event.packageName?.toString() ?: return
        val cls = event.className?.toString().orEmpty()
        // Our own lock screens also send events. Only the main screen means the user opened AppLock.
        if (pkg == packageName && !cls.endsWith("MainActivity")) return

        val callback = onPackageDetected
        if (callback != null) {
            callback(pkg)
        } else {
            AppLockMonitorService.start(this, pkg)
        }
    }

    override fun onInterrupt() = Unit

    override fun onDestroy() {
        isConnected = false
        super.onDestroy()
    }

    companion object {
        /** Some phones stop this service with "Clear all" and still show it as on. */
        @Volatile
        var isConnected: Boolean = false
            private set

        @Volatile
        var onPackageDetected: ((String) -> Unit)? = null
    }
}

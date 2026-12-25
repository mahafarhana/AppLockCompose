package com.stealthlock.compose.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Settings
import com.stealthlock.compose.service.AppLockMonitorService

class BootCompletedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED ||
            intent.action == Intent.ACTION_LOCKED_BOOT_COMPLETED
        ) {
            // Android 14/15 allows FGS start from BOOT_COMPLETED cleanly when SYSTEM_ALERT_WINDOW is granted
            if (Settings.canDrawOverlays(context)) {
                AppLockMonitorService.start(context)
            }
        }
    }
}

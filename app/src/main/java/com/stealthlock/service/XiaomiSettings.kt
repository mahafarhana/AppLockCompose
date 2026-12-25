package com.stealthlock.service

import android.app.AppOpsManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Process

/**
 * Xiaomi, Redmi and POCO phones have two extra settings that are off for new apps:
 * - pop-up windows from the background: when off, the fingerprint screen is silently blocked
 * - autostart: when off, the phone does not restart AppLock after "Clear all"
 */
object XiaomiSettings {
    const val SECURITY_APP = "com.miui.securitycenter"

    // Xiaomi's own permission numbers, not part of Android
    private const val OP_AUTOSTART = 10008
    private const val OP_BACKGROUND_POPUP = 10021

    fun isXiaomiPhone(): Boolean =
        Build.MANUFACTURER.lowercase() in setOf("xiaomi", "redmi", "poco")

    /** Null when the phone does not say. */
    fun isBackgroundPopupAllowed(context: Context): Boolean? = readOp(context, OP_BACKGROUND_POPUP)

    /** Null when the phone does not say. */
    fun isAutostartAllowed(context: Context): Boolean? = readOp(context, OP_AUTOSTART)

    /** True only when a setting is known to be off, so other phones never see a warning. */
    fun needsSetup(context: Context): Boolean =
        isBackgroundPopupAllowed(context) == false || isAutostartAllowed(context) == false

    fun popupSettingsIntents(context: Context): List<Intent> = listOf(
        Intent("miui.intent.action.APP_PERM_EDITOR")
            .setPackage(SECURITY_APP)
            .putExtra("extra_pkgname", context.packageName)
    )

    fun autostartSettingsIntents(): List<Intent> = listOf(
        Intent().setClassName(
            SECURITY_APP,
            "com.miui.permcenter.autostart.AutoStartManagementActivity"
        )
    )

    private fun readOp(context: Context, op: Int): Boolean? {
        if (!isXiaomiPhone()) return null
        return runCatching {
            val appOps = context.getSystemService(AppOpsManager::class.java)
            val check = AppOpsManager::class.java.getMethod(
                "checkOpNoThrow",
                Int::class.javaPrimitiveType,
                Int::class.javaPrimitiveType,
                String::class.java
            )
            check.invoke(appOps, op, Process.myUid(), context.packageName) as Int == AppOpsManager.MODE_ALLOWED
        }.getOrNull()
    }
}

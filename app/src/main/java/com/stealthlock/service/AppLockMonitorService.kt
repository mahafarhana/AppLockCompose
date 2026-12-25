package com.stealthlock.service

import android.app.AppOpsManager
import android.app.Notification
import android.app.PendingIntent
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.PowerManager
import android.os.Process
import android.view.inputmethod.InputMethodManager
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.lifecycleScope
import com.stealthlock.MainActivity
import com.stealthlock.R
import com.stealthlock.StealthLockApp
import com.stealthlock.data.LockConfig
import com.stealthlock.data.LockModule
import com.stealthlock.data.RelockPolicy
import com.stealthlock.ui.lock.BiometricHostActivity
import com.stealthlock.ui.lock.LockScreenActivity
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class AppLockMonitorService : LifecycleService() {

    private val repo by lazy { (application as StealthLockApp).securityRepository }
    private lateinit var overlayManager: OverlayLockManager
    private var usageStatsManager: UsageStatsManager? = null
    private var powerManager: PowerManager? = null
    private var inputMethodManager: InputMethodManager? = null
    private val evalMutex = Mutex()

    private var lastPackage: String? = null
    private var lastEventTimeMs: Long = 0L

    /** An app seen in front, and when. Usage data is reliable but late; accessibility is instant but can be wrong. */
    private data class Detection(val pkg: String, val timeMs: Long, val fromUsage: Boolean)

    private var usageTop: Detection? = null
    private var accessibilityTop: Detection? = null
    private var overlayBasis: Detection? = null
    private var lastLeft: Detection? = null
    private var isScreenInteractive = true

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_SCREEN_OFF -> {
                    isScreenInteractive = false
                    overlayManager.dismissOverlay()
                    lastPackage?.let(repo::onPackageLeft)
                    lifecycleScope.launch {
                        val cfg = repo.getCurrentConfig()
                        if (cfg.relockPolicy == RelockPolicy.SCREEN_OFF ||
                            cfg.relockPolicy == RelockPolicy.IMMEDIATE
                        ) {
                            repo.clearSessionUnlocks()
                        }
                    }
                }
                Intent.ACTION_SCREEN_ON -> {
                    isScreenInteractive = true
                    lifecycleScope.launch { currentDetection()?.let { evaluateForegroundPackage(it) } }
                }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        usageStatsManager = getSystemService(UsageStatsManager::class.java)
        powerManager = getSystemService(PowerManager::class.java)
        inputMethodManager = getSystemService(InputMethodManager::class.java)
        isScreenInteractive = powerManager?.isInteractive ?: true
        lastEventTimeMs = System.currentTimeMillis() - 10_000L

        overlayManager = OverlayLockManager(
            context = applicationContext,
            repo = repo
        )

        AppLockAccessibilityService.onPackageDetected = { pkg ->
            onAccessibilityPackage(pkg)
        }

        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
        }
        ContextCompat.registerReceiver(
            this,
            screenReceiver,
            filter,
            ContextCompat.RECEIVER_NOT_EXPORTED
        )

        startForegroundNotification()
        startMonitoringLoop()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        val pkgFromAccessibility = intent?.getStringExtra(EXTRA_FOREGROUND_PACKAGE)
        if (!pkgFromAccessibility.isNullOrBlank()) {
            onAccessibilityPackage(pkgFromAccessibility)
        }
        return START_STICKY
    }

    private fun startForegroundNotification() {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val notification: Notification = NotificationCompat.Builder(this, StealthLockApp.CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_lock_shield)
            .setContentTitle("AppLock Active")
            .setContentText("App protection running silently")
            .setContentIntent(openIntent)
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()

        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                startForeground(
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
                )
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
        }
    }

    private fun startMonitoringLoop() {
        lifecycleScope.launch {
            while (isActive) {
                if (isScreenInteractive) {
                    currentDetection()?.let { evaluateForegroundPackage(it) }
                }
                delay(250L)
            }
        }
    }

    private fun onAccessibilityPackage(pkg: String) {
        if (isTransientSystemPackage(pkg)) return
        val now = System.currentTimeMillis()
        if (hasUsageAccess()) {
            readUsageEvents(now)
            // Apps such as WhatsApp send a signal seconds after they close. For an app the user just left,
            // wait for usage data to show that it was really opened again.
            val left = lastLeft
            if (left != null && left.pkg == pkg && usageTop?.pkg != pkg &&
                now - left.timeMs in 0L..LATE_SIGNAL_MS
            ) {
                return
            }
        } else {
            usageTop = null
        }
        val detection = Detection(pkg, now, fromUsage = false)
        accessibilityTop = detection
        lifecycleScope.launch { evaluateForegroundPackage(detection) }
    }

    /** True when the user has moved on from the app the overlay covers, so the overlay must go too. */
    private fun hasLeftOverlayTarget(detection: Detection): Boolean {
        val target = overlayManager.activeTargetPackage ?: return false
        val basis = overlayBasis ?: return false
        if (detection.pkg == target) return false
        return if (detection.fromUsage) {
            // A late accessibility signal can put the overlay up after the user already left.
            // Once usage data has had time to catch up, it decides.
            detection.timeMs > basis.timeMs ||
                System.currentTimeMillis() - basis.timeMs > USAGE_CATCH_UP_MS
        } else {
            // Without usage access this is all there is. Ignore events from the opening animation.
            usageTop == null && detection.timeMs > basis.timeMs + 500L
        }
    }

    private suspend fun evaluateForegroundPackage(detection: Detection) = evalMutex.withLock {
        val currentPkg = detection.pkg
        if (isTransientSystemPackage(currentPkg)) return@withLock
        if (overlayManager.isShowing && hasLeftOverlayTarget(detection)) overlayManager.dismissOverlay()
        // The fingerprint screen came up late, after the PIN took its place: only one of them may stay
        if (overlayManager.isShowing && BiometricHostActivity.isShowing) overlayManager.dismissOverlay()
        if (overlayManager.isShowing || BiometricHostActivity.isShowing || LockScreenActivity.isShowing) {
            return@withLock
        }
        if (repo.isClosingAfterCancel(currentPkg, detection.timeMs, detection.fromUsage)) return@withLock

        val config = repo.getCurrentConfig()
        if (!repo.isRealAppOrLauncher(currentPkg, config)) return@withLock

        repo.onForegroundPackageChanged(lastPackage, currentPkg, config)
        lastPackage = currentPkg

        if (repo.shouldLockPackage(currentPkg, config)) {
            if (config.unlockModule == null) {
                // No credential exists yet (updated from a version with defaults): finish setup first
                launchVaultSetup()
            } else if (config.unlockModule == LockModule.FINGERPRINT) {
                showFingerprintLock(detection, config)
            } else {
                showOverlayLock(detection, config)
            }
        }
    }

    private fun showOverlayLock(detection: Detection, config: LockConfig, method: LockModule? = null) {
        overlayBasis = detection
        val shown = overlayManager.showLockOverlay(
            packageName = detection.pkg,
            config = config,
            methodOverride = method,
            onBiometricRequested = { launchBiometricHost(detection.pkg) },
            onCancelled = { repo.markLockCancelled(detection.pkg) }
        )
        if (!shown) launchFallbackLockActivity(detection.pkg)
    }

    /**
     * Some phones silently block a screen that a background app opens. The locked app must never stay open
     * because of that, so the PIN, pattern or password takes over when the fingerprint screen does not appear.
     */
    private suspend fun showFingerprintLock(detection: Detection, config: LockConfig) {
        if (XiaomiSettings.isBackgroundPopupAllowed(this) == false) {
            showOverlayLock(detection, config, config.knowledgeModule)
            return
        }
        // The fingerprint screen can take a second to open. Hide the locked app until then.
        overlayManager.showCover()
        try {
            launchBiometricHost(detection.pkg)
            waitUntil(FINGERPRINT_START_MS) { BiometricHostActivity.isShowing }
            if (BiometricHostActivity.isShowing) {
                waitUntil(FINGERPRINT_DRAW_MS) { BiometricHostActivity.isReady }
                return
            }
            // The user may have left, or turned the screen off, while waiting
            if (!isScreenInteractive || currentDetection()?.pkg != detection.pkg) return
            showOverlayLock(detection, config, config.knowledgeModule)
        } finally {
            overlayManager.hideCover()
        }
    }

    private suspend fun waitUntil(timeoutMs: Long, condition: () -> Boolean) {
        var waitedMs = 0L
        while (!condition() && waitedMs < timeoutMs) {
            delay(50L)
            waitedMs += 50L
        }
    }

    private fun isTransientSystemPackage(pkg: String): Boolean {
        if (pkg == "android" ||
            pkg == "com.android.systemui" ||
            pkg == "com.android.permissioncontroller" ||
            pkg == "com.google.android.permissioncontroller" ||
            pkg == "com.android.intentresolver" ||
            pkg == "com.google.android.gms" ||
            pkg == "com.samsung.android.biometrics.app.setting"
        ) {
            return true
        }
        val imePackages = runCatching {
            inputMethodManager?.enabledInputMethodList?.map { it.packageName }.orEmpty()
        }.getOrDefault(emptyList())
        return pkg in imePackages
    }

    private fun launchVaultSetup() {
        val intent = Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { startActivity(intent) }
    }

    private fun launchBiometricHost(targetPackage: String) {
        if (BiometricHostActivity.isShowing) return
        val intent = Intent(this, BiometricHostActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
            putExtra(BiometricHostActivity.EXTRA_TARGET_PACKAGE, targetPackage)
        }
        runCatching { startActivity(intent) }
    }

    private fun launchFallbackLockActivity(targetPackage: String) {
        if (LockScreenActivity.isShowing) return
        val intent = Intent(this, LockScreenActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
            putExtra(LockScreenActivity.EXTRA_TARGET_PACKAGE, targetPackage)
        }
        runCatching { startActivity(intent) }
    }

    private fun hasUsageAccess(): Boolean {
        val appOps = getSystemService(AppOpsManager::class.java) ?: return false
        @Suppress("DEPRECATION")
        val mode = appOps.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), packageName)
        return mode == AppOpsManager.MODE_ALLOWED
    }

    private fun currentDetection(): Detection? {
        val now = System.currentTimeMillis()
        readUsageEvents(now)
        val usage = usageTop
        val accessibility = accessibilityTop
        return when {
            usage == null -> accessibility ?: mostRecentlyUsedPackage(now)
            // Trust accessibility briefly, until usage data catches up
            accessibility != null &&
                accessibility.timeMs > usage.timeMs &&
                now - accessibility.timeMs in 0L..1_000L -> accessibility
            else -> usage
        }
    }

    private fun readUsageEvents(now: Long) {
        val usm = usageStatsManager ?: return
        // If the clock was moved back, old timestamps would hide every new event
        if (lastEventTimeMs > now) {
            lastEventTimeMs = now - 10_000L
            usageTop = null
        }
        val start = maxOf(lastEventTimeMs - 1000L, now - 10_000L)
        val events = runCatching { usm.queryEvents(start, now) }.getOrNull() ?: return
        val event = UsageEvents.Event()
        while (events.hasNextEvent()) {
            events.getNextEvent(event)
            if (event.eventType != UsageEvents.Event.ACTIVITY_RESUMED || event.timeStamp < lastEventTimeMs) continue
            lastEventTimeMs = event.timeStamp
            val pkg = event.packageName ?: continue
            if (!isTransientSystemPackage(pkg)) {
                usageTop?.let { if (it.pkg != pkg) lastLeft = Detection(it.pkg, event.timeStamp, fromUsage = true) }
                usageTop = Detection(pkg, event.timeStamp, fromUsage = true)
            }
        }
    }

    private fun mostRecentlyUsedPackage(now: Long): Detection? {
        val stats = runCatching {
            usageStatsManager?.queryUsageStats(UsageStatsManager.INTERVAL_DAILY, now - 60_000L, now)
        }.getOrNull()
        return stats?.maxByOrNull { it.lastTimeUsed }
            ?.let { Detection(it.packageName, it.lastTimeUsed, fromUsage = true) }
    }

    override fun onDestroy() {
        AppLockAccessibilityService.onPackageDetected = null
        overlayManager.dismissOverlay()
        overlayManager.hideCover()
        runCatching { unregisterReceiver(screenReceiver) }
        super.onDestroy()
    }

    companion object {
        const val NOTIFICATION_ID = 1001
        private const val USAGE_CATCH_UP_MS = 2_000L
        private const val LATE_SIGNAL_MS = 5_000L
        private const val FINGERPRINT_START_MS = 1_500L
        private const val FINGERPRINT_DRAW_MS = 500L
        const val EXTRA_FOREGROUND_PACKAGE = "extra_foreground_package"

        fun start(context: Context, foregroundPackage: String? = null) {
            val intent = Intent(context, AppLockMonitorService::class.java)
                .putExtra(EXTRA_FOREGROUND_PACKAGE, foregroundPackage)
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(intent)
                } else {
                    context.startService(intent)
                }
            }
        }
    }
}

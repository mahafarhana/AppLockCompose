package com.stealthlock.compose.data

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.SystemClock
import android.provider.Settings
import android.util.Base64
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.drawable.toBitmap
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

private val Context.lockDataStore by preferencesDataStore(name = "stealthlock_prefs")

class SecurityRepository(private val context: Context) {

    private object Keys {
        val ACTIVE_MODULE = stringPreferencesKey("active_module")
        val BIOMETRIC_FALLBACK = stringPreferencesKey("biometric_fallback")
        val STEALTH_ZERO_BRANDING = booleanPreferencesKey("stealth_zero_branding")
        val PIN_LENGTH = intPreferencesKey("pin_length")
        val RANDOMIZE_PIN = booleanPreferencesKey("randomize_pin")
        val HIDE_PATTERN_LINES = booleanPreferencesKey("hide_pattern_lines")
        val LEGACY_PATTERN_LABEL = stringPreferencesKey("pattern_label")
        val RELOCK_POLICY = stringPreferencesKey("relock_policy")
        val BLUR_RECENTS = booleanPreferencesKey("blur_recents")
        val LOCKED_PACKAGES = stringSetPreferencesKey("locked_packages")

        val PIN_HASH = stringPreferencesKey("pin_hash")
        val PIN_SALT = stringPreferencesKey("pin_salt")
        val PATTERN_HASH = stringPreferencesKey("pattern_hash")
        val PATTERN_SALT = stringPreferencesKey("pattern_salt")
        val PASSWORD_HASH = stringPreferencesKey("password_hash")
        val PASSWORD_SALT = stringPreferencesKey("password_salt")

        val DEFAULTS_PURGED = booleanPreferencesKey("defaults_purged")
        val FAILED_ATTEMPTS = intPreferencesKey("failed_attempts")
        val LOCKOUT_STARTED_AT = longPreferencesKey("lockout_started_at")
        val LOCKOUT_BOOT_COUNT = intPreferencesKey("lockout_boot_count")
    }

    private val repoScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val migrationMutex = Mutex()
    private val verifyMutex = Mutex()
    @Volatile
    private var migrated = false

    // Both use time since boot, which the user cannot change
    private val unlockedAtMap = ConcurrentHashMap<String, Long>()
    private val leftAtMap = ConcurrentHashMap<String, Long>()
    @Volatile
    private var cachedLaunchableSet: Set<String> = emptySet()
    @Volatile
    private var cachedLauncherSet: Set<String> = emptySet()

    init {
        repoScope.launch {
            ensureMigrated()
            refreshPackageCaches()
        }
    }

    val configFlow: Flow<LockConfig> = flow {
        ensureMigrated()
        emitAll(context.lockDataStore.data.map { it.toConfig() })
    }

    private fun Preferences.toConfig(): LockConfig = LockConfig(
        activeModule = this[Keys.ACTIVE_MODULE]?.let { runCatching { LockModule.valueOf(it) }.getOrNull() }
            ?: LockModule.PIN,
        biometricFallback = this[Keys.BIOMETRIC_FALLBACK]?.let { runCatching { LockModule.valueOf(it) }.getOrNull() },
        stealthZeroBranding = this[Keys.STEALTH_ZERO_BRANDING] ?: true,
        pinLength = (this[Keys.PIN_LENGTH] ?: 4).coerceIn(4, 6),
        pinSet = this[Keys.PIN_HASH] != null,
        patternSet = this[Keys.PATTERN_HASH] != null,
        passwordSet = this[Keys.PASSWORD_HASH] != null,
        randomizePinPad = this[Keys.RANDOMIZE_PIN] ?: false,
        hidePatternLines = this[Keys.HIDE_PATTERN_LINES] ?: false,
        relockPolicy = this[Keys.RELOCK_POLICY]?.let { runCatching { RelockPolicy.valueOf(it) }.getOrNull() }
            ?: RelockPolicy.IMMEDIATE,
        blurInRecents = this[Keys.BLUR_RECENTS] ?: true,
        lockedPackages = this[Keys.LOCKED_PACKAGES] ?: emptySet()
    )

    /**
     * Version 1.0.0 stored publicly known default credentials and a readable copy of the pattern.
     * Removes both once. Credentials the user chose are kept.
     */
    private suspend fun ensureMigrated() {
        if (migrated) return
        migrationMutex.withLock {
            if (migrated) return
            val prefs = context.lockDataStore.data.first()
            if (prefs[Keys.DEFAULTS_PURGED] != true) {
                val defaultPin = verifySecret("2580", prefs[Keys.PIN_SALT], prefs[Keys.PIN_HASH])
                val defaultPattern = verifySecret("0-1-2-4-6", prefs[Keys.PATTERN_SALT], prefs[Keys.PATTERN_HASH])
                val defaultPassword = verifySecret("obsidian26", prefs[Keys.PASSWORD_SALT], prefs[Keys.PASSWORD_HASH])
                context.lockDataStore.edit { p ->
                    if (defaultPin) {
                        p.remove(Keys.PIN_SALT)
                        p.remove(Keys.PIN_HASH)
                        p.remove(Keys.PIN_LENGTH)
                    }
                    if (defaultPattern) {
                        p.remove(Keys.PATTERN_SALT)
                        p.remove(Keys.PATTERN_HASH)
                    }
                    if (defaultPassword) {
                        p.remove(Keys.PASSWORD_SALT)
                        p.remove(Keys.PASSWORD_HASH)
                    }
                    p.remove(Keys.LEGACY_PATTERN_LABEL)
                    // AppLock now always guards itself, so it is no longer a lockable entry
                    p[Keys.LOCKED_PACKAGES]?.let { p[Keys.LOCKED_PACKAGES] = it - context.packageName }
                    p[Keys.DEFAULTS_PURGED] = true
                }
            }
            migrated = true
        }
    }

    suspend fun getCurrentConfig(): LockConfig = configFlow.first()

    /**
     * Reads and writes in one transaction so concurrent changes are never lost.
     * Credential state (pinSet, pinLength, ...) is changed only by the set functions.
     */
    suspend fun updateConfig(transform: (LockConfig) -> LockConfig) {
        ensureMigrated()
        context.lockDataStore.edit { prefs ->
            val updated = transform(prefs.toConfig())
            prefs[Keys.ACTIVE_MODULE] = updated.activeModule.name
            prefs[Keys.BIOMETRIC_FALLBACK] = updated.biometricFallback?.name ?: "NONE"
            prefs[Keys.STEALTH_ZERO_BRANDING] = updated.stealthZeroBranding
            prefs[Keys.RANDOMIZE_PIN] = updated.randomizePinPad
            prefs[Keys.HIDE_PATTERN_LINES] = updated.hidePatternLines
            prefs[Keys.RELOCK_POLICY] = updated.relockPolicy.name
            prefs[Keys.BLUR_RECENTS] = updated.blurInRecents
            prefs[Keys.LOCKED_PACKAGES] = updated.lockedPackages
        }
    }

    suspend fun togglePackageLock(packageName: String) {
        updateConfig { cfg ->
            val next = if (packageName in cfg.lockedPackages) {
                cfg.lockedPackages - packageName
            } else {
                cfg.lockedPackages + packageName
            }
            cfg.copy(lockedPackages = next)
        }
    }

    suspend fun setPin(pin: String): Boolean {
        ensureMigrated()
        val clean = pin.trim()
        if (clean.length !in 4..6 || !clean.all { it in '0'..'9' }) return false
        val (salt, hash) = hashSecret(clean)
        context.lockDataStore.edit { prefs ->
            prefs[Keys.PIN_SALT] = salt
            prefs[Keys.PIN_HASH] = hash
            prefs[Keys.PIN_LENGTH] = clean.length
        }
        return true
    }

    suspend fun verifyPin(pin: String): VerifyResult =
        verifyLimited(pin.trim(), Keys.PIN_SALT, Keys.PIN_HASH)

    suspend fun setPattern(nodes: List<Int>): Boolean {
        ensureMigrated()
        val clean = nodes.filter { it in 0..8 }.distinct()
        if (clean.size < 4) return false
        val (salt, hash) = hashSecret(clean.joinToString("-"))
        context.lockDataStore.edit { prefs ->
            prefs[Keys.PATTERN_SALT] = salt
            prefs[Keys.PATTERN_HASH] = hash
        }
        return true
    }

    suspend fun verifyPattern(nodes: List<Int>): VerifyResult =
        verifyLimited(
            nodes.filter { it in 0..8 }.distinct().joinToString("-"),
            Keys.PATTERN_SALT,
            Keys.PATTERN_HASH
        )

    suspend fun setPassword(password: String): Boolean {
        ensureMigrated()
        val clean = password.trim()
        if (clean.length < 4) return false
        val (salt, hash) = hashSecret(clean)
        context.lockDataStore.edit { prefs ->
            prefs[Keys.PASSWORD_SALT] = salt
            prefs[Keys.PASSWORD_HASH] = hash
        }
        return true
    }

    suspend fun verifyPassword(password: String): VerifyResult =
        verifyLimited(password.trim(), Keys.PASSWORD_SALT, Keys.PASSWORD_HASH)

    /**
     * Checks a secret and counts failures across all methods. One check runs at a time, and it cannot be
     * cancelled, so closing the lock screen mid-check does not give a free guess.
     */
    private suspend fun verifyLimited(
        candidate: String,
        saltKey: Preferences.Key<String>,
        hashKey: Preferences.Key<String>
    ): VerifyResult = withContext(NonCancellable) {
        ensureMigrated()
        verifyMutex.withLock {
            val waitMs = lockoutRemainingMs()
            if (waitMs > 0L) return@withLock VerifyResult.LockedOut(waitMs)

            val prefs = context.lockDataStore.data.first()
            if (verifySecret(candidate, prefs[saltKey], prefs[hashKey])) {
                if (prefs[Keys.FAILED_ATTEMPTS] != null) {
                    context.lockDataStore.edit { clearLockout(it) }
                }
                return@withLock VerifyResult.Success
            }

            val failures = (prefs[Keys.FAILED_ATTEMPTS] ?: 0) + 1
            context.lockDataStore.edit { p ->
                p[Keys.FAILED_ATTEMPTS] = failures
                p[Keys.LOCKOUT_STARTED_AT] = SystemClock.elapsedRealtime()
                p[Keys.LOCKOUT_BOOT_COUNT] = bootCount()
            }
            val delayMs = LockoutPolicy.delayMs(failures)
            if (delayMs > 0L) {
                VerifyResult.LockedOut(delayMs)
            } else {
                VerifyResult.Wrong(LockoutPolicy.FREE_ATTEMPTS - failures)
            }
        }
    }

    private fun clearLockout(prefs: MutablePreferences) {
        prefs.remove(Keys.FAILED_ATTEMPTS)
        prefs.remove(Keys.LOCKOUT_STARTED_AT)
        prefs.remove(Keys.LOCKOUT_BOOT_COUNT)
    }

    /**
     * Uses time since boot, which the user cannot change. That clock restarts on reboot, so the wait
     * then starts again in full instead of being skipped.
     */
    suspend fun lockoutRemainingMs(): Long {
        val prefs = context.lockDataStore.data.first()
        val delayMs = LockoutPolicy.delayMs(prefs[Keys.FAILED_ATTEMPTS] ?: 0)
        if (delayMs == 0L) return 0L

        val now = SystemClock.elapsedRealtime()
        val boot = bootCount()
        val startedAt = prefs[Keys.LOCKOUT_STARTED_AT]
        if (startedAt == null || startedAt > now || prefs[Keys.LOCKOUT_BOOT_COUNT] != boot) {
            context.lockDataStore.edit { p ->
                p[Keys.LOCKOUT_STARTED_AT] = now
                p[Keys.LOCKOUT_BOOT_COUNT] = boot
            }
            return delayMs
        }
        return (delayMs - (now - startedAt)).coerceAtLeast(0L)
    }

    private fun bootCount(): Int =
        Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, 0)

    fun refreshPackageCaches() {
        val pm = context.packageManager
        val launcherIntent = Intent(Intent.ACTION_MAIN, null).apply {
            addCategory(Intent.CATEGORY_LAUNCHER)
        }
        val homeIntent = Intent(Intent.ACTION_MAIN, null).apply {
            addCategory(Intent.CATEGORY_HOME)
        }
        cachedLaunchableSet = runCatching {
            pm.queryIntentActivities(launcherIntent, PackageManager.MATCH_ALL)
                .mapNotNull { it.activityInfo?.packageName }
                .toSet()
        }.getOrDefault(emptySet())
        cachedLauncherSet = runCatching {
            pm.queryIntentActivities(homeIntent, PackageManager.MATCH_ALL)
                .mapNotNull { it.activityInfo?.packageName }
                .toSet()
        }.getOrDefault(emptySet())
    }

    fun isRealAppOrLauncher(packageName: String, config: LockConfig): Boolean {
        if (cachedLaunchableSet.isEmpty() && cachedLauncherSet.isEmpty()) {
            refreshPackageCaches()
        }
        return packageName in cachedLauncherSet ||
            packageName in cachedLaunchableSet ||
            packageName in config.lockedPackages
    }

    fun markTemporarilyUnlocked(packageName: String) {
        leftAtMap.remove(packageName)
        unlockedAtMap[packageName] = SystemClock.elapsedRealtime()
    }

    @Volatile
    private var cancelledLock: Pair<String, Long>? = null

    /** The user closed the lock screen without unlocking and is being sent Home. */
    fun markLockCancelled(packageName: String) {
        cancelledLock = packageName to System.currentTimeMillis()
    }

    /**
     * True while a cancelled app is still closing. Apps send late signals as they close, which must not
     * bring the lock back. Really opening the app again gives a newer usage event, which does lock.
     */
    fun isClosingAfterCancel(packageName: String, detectedAtMs: Long, fromUsage: Boolean): Boolean {
        val (pkg, cancelledAt) = cancelledLock ?: return false
        if (pkg != packageName) return false
        if (System.currentTimeMillis() - cancelledAt !in 0L..CANCEL_GRACE_MS) return false
        return !fromUsage || detectedAtMs <= cancelledAt
    }

    fun clearSessionUnlocks() {
        unlockedAtMap.clear()
        leftAtMap.clear()
    }

    fun shouldLockPackage(packageName: String, config: LockConfig): Boolean {
        if (packageName == context.packageName || packageName !in config.lockedPackages) return false
        if (!unlockedAtMap.containsKey(packageName)) return true

        val timeoutMs = config.relockPolicy.timeoutMs
        if (timeoutMs <= 0L) return false // Re-locked when the user leaves, or when the screen turns off

        // The timer runs only while the user is away, never while the app is in use
        val leftAt = leftAtMap[packageName] ?: return false
        if (SystemClock.elapsedRealtime() - leftAt > timeoutMs) {
            unlockedAtMap.remove(packageName)
            leftAtMap.remove(packageName)
            return true
        }
        leftAtMap.remove(packageName)
        return false
    }

    /** Starts the re-lock timer of an unlocked app. */
    fun onPackageLeft(packageName: String) {
        if (unlockedAtMap.containsKey(packageName)) {
            leftAtMap.putIfAbsent(packageName, SystemClock.elapsedRealtime())
        }
    }

    fun onForegroundPackageChanged(previousPkg: String?, currentPkg: String, config: LockConfig) {
        if (previousPkg == null || previousPkg == currentPkg) return
        if (config.relockPolicy != RelockPolicy.IMMEDIATE) {
            onPackageLeft(previousPkg)
            return
        }

        val unlockedAt = unlockedAtMap[previousPkg]
        if (currentPkg !in cachedLauncherSet &&
            unlockedAt != null &&
            SystemClock.elapsedRealtime() - unlockedAt < 1_500L
        ) {
            return
        }
        unlockedAtMap.remove(previousPkg)
    }

    suspend fun getLaunchableApps(): List<InstalledAppInfo> =
        withContext(Dispatchers.IO) {
            val pm = context.packageManager
            val appMap = LinkedHashMap<String, InstalledAppInfo>()

            val launcherIntent = Intent(Intent.ACTION_MAIN, null).apply {
                addCategory(Intent.CATEGORY_LAUNCHER)
            }
            val resolveInfos = runCatching {
                pm.queryIntentActivities(launcherIntent, PackageManager.MATCH_ALL)
            }.getOrDefault(emptyList())

            for (info in resolveInfos) {
                val pkg = info.activityInfo?.packageName ?: continue
                if (pkg in appMap || pkg == context.packageName) continue
                val label = runCatching { info.loadLabel(pm).toString() }
                    .getOrDefault(pkg)
                    .ifBlank { pkg }
                val iconBitmap = runCatching {
                    info.loadIcon(pm)?.toBitmap(width = 96, height = 96)?.asImageBitmap()
                }.getOrNull()
                appMap[pkg] = InstalledAppInfo(
                    packageName = pkg,
                    appName = label,
                    icon = iconBitmap
                )
            }

            // Merge any installed launchable apps not returned by queryIntentActivities
            val installedApps: List<ApplicationInfo> = runCatching {
                pm.getInstalledApplications(PackageManager.GET_META_DATA)
            }.getOrDefault(emptyList())

            for (appInfo in installedApps) {
                val pkg = appInfo.packageName
                if (pkg in appMap || pkg == context.packageName) continue
                val hasLaunchIntent = runCatching {
                    pm.getLaunchIntentForPackage(pkg) != null
                }.getOrDefault(false)
                if (!hasLaunchIntent) continue

                val label = runCatching { pm.getApplicationLabel(appInfo).toString() }
                    .getOrDefault(pkg)
                    .ifBlank { pkg }
                val iconBitmap = runCatching {
                    pm.getApplicationIcon(appInfo).toBitmap(width = 96, height = 96).asImageBitmap()
                }.getOrNull()
                appMap[pkg] = InstalledAppInfo(
                    packageName = pkg,
                    appName = label,
                    icon = iconBitmap
                )
            }

            appMap.values.sortedBy { it.appName.lowercase() }
        }

    fun resolveAppName(packageName: String): String {
        return runCatching {
            val info = context.packageManager.getApplicationInfo(packageName, 0)
            context.packageManager.getApplicationLabel(info).toString()
        }.getOrDefault(packageName)
    }

    private suspend fun hashSecret(secret: String): Pair<String, String> =
        withContext(Dispatchers.Default) {
            val salt = ByteArray(16).apply { SecureRandom().nextBytes(this) }
            val hash = deriveKey(secret, salt)
            Base64.encodeToString(salt, Base64.NO_WRAP) to
                Base64.encodeToString(hash, Base64.NO_WRAP)
        }

    private suspend fun verifySecret(
        candidate: String,
        saltB64: String?,
        hashB64: String?
    ): Boolean = withContext(Dispatchers.Default) {
        if (saltB64.isNullOrBlank() || hashB64.isNullOrBlank()) return@withContext false
        runCatching {
            val salt = Base64.decode(saltB64, Base64.NO_WRAP)
            val expectedHash = Base64.decode(hashB64, Base64.NO_WRAP)
            val actualHash = deriveKey(candidate, salt)
            MessageDigest.isEqual(expectedHash, actualHash)
        }.getOrDefault(false)
    }

    private fun deriveKey(secret: String, salt: ByteArray): ByteArray {
        return runCatching {
            val spec = PBEKeySpec(secret.toCharArray(), salt, PBKDF2_ITERATIONS, 256)
            val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
            factory.generateSecret(spec).encoded
        }.getOrElse {
            val digest = MessageDigest.getInstance("SHA-256")
            digest.update(salt)
            digest.digest(secret.toByteArray(Charsets.UTF_8))
        }
    }

    companion object {
        private const val PBKDF2_ITERATIONS = 10_000
        private const val CANCEL_GRACE_MS = 1_500L
    }
}

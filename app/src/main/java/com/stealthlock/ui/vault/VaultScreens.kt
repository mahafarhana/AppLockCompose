package com.stealthlock.ui.vault

import android.Manifest
import android.accessibilityservice.AccessibilityServiceInfo
import android.app.Activity
import android.app.AppOpsManager
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.os.Process
import android.provider.Settings
import android.text.TextUtils
import android.view.accessibility.AccessibilityManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.biometric.BiometricManager
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.stealthlock.R
import com.stealthlock.data.InstalledAppInfo
import com.stealthlock.data.LockConfig
import com.stealthlock.data.LockModule
import com.stealthlock.data.RelockPolicy
import com.stealthlock.data.SecurityRepository
import com.stealthlock.service.AppLockAccessibilityService
import com.stealthlock.service.AppLockMonitorService
import com.stealthlock.service.XiaomiSettings
import com.stealthlock.ui.lock.LockOverlayScreen
import com.stealthlock.ui.lock.PatternCanvasComposable
import com.stealthlock.ui.theme.ObsidianColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private data class PatternPresetItem(
    val title: String,
    val subtitle: String,
    val nodes: List<Int>
)

private val BUILTIN_PATTERN_PRESETS = listOf(
    PatternPresetItem("Z Pattern", "Dots 1-2-3-5-7", listOf(0, 1, 2, 4, 6)),
    PatternPresetItem("L Pattern", "Dots 1-4-7-8-9", listOf(0, 3, 6, 7, 8)),
    PatternPresetItem("V Pattern", "Dots 1-5-9-6-3", listOf(0, 4, 8, 5, 2))
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VaultHomeScreen(
    repo: SecurityRepository,
    config: LockConfig,
    startOnMethodTab: Boolean,
    onOpeningSettings: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    var selectedTab by remember { mutableIntStateOf(if (startOnMethodTab) 1 else 0) }
    var installedApps by remember { mutableStateOf<List<InstalledAppInfo>>(emptyList()) }
    var isLoadingApps by remember { mutableStateOf(true) }
    var searchQuery by remember { mutableStateOf("") }
    var resumeNonce by remember { mutableIntStateOf(0) }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                resumeNonce += 1
                AppLockMonitorService.start(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val hasDetection = remember(resumeNonce) {
        hasUsageStatsPermission(context) || isAccessibilityEnabled(context)
    }
    val hasOverlay = remember(resumeNonce) {
        Settings.canDrawOverlays(context)
    }
    val xiaomiSetupNeeded = remember(resumeNonce) { XiaomiSettings.needsSetup(context) }
    val guardReady = hasDetection && hasOverlay && !xiaomiSetupNeeded

    // Load installed apps & real icons ONCE so toggling locks never re-queries or jumps scroll position
    LaunchedEffect(Unit) {
        installedApps = repo.getLaunchableApps()
        isLoadingApps = false
    }

    Scaffold(
        containerColor = ObsidianColors.Background,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = "AppLock",
                        fontSize = 18.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = ObsidianColors.OnSurface
                    )
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = ObsidianColors.Background
                ),
                actions = {
                    TextButton(
                        onClick = {
                            if (guardReady) {
                                AppLockMonitorService.start(context)
                            } else {
                                selectedTab = 2
                            }
                        }
                    ) {
                        Text(
                            text = if (guardReady) "Guard Active" else "Setup Guard",
                            color = if (guardReady) ObsidianColors.VerifiedEmerald else ObsidianColors.WarningAmber,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            )
        },
        bottomBar = {
            NavigationBar(containerColor = ObsidianColors.Stage) {
                val navItems = listOf(
                    "Apps" to Icons.Default.Apps,
                    "Method" to Icons.Default.Lock,
                    "Permissions" to Icons.Default.Security
                )
                navItems.forEachIndexed { idx, (label, icon) ->
                    NavigationBarItem(
                        selected = selectedTab == idx,
                        onClick = { selectedTab = idx },
                        icon = { Icon(imageVector = icon, contentDescription = label) },
                        label = { Text(label, fontSize = 11.sp) },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = ObsidianColors.PrimaryCobalt,
                            selectedTextColor = ObsidianColors.OnSurface,
                            unselectedIconColor = ObsidianColors.OnSurfaceVariant,
                            unselectedTextColor = ObsidianColors.OnSurfaceVariant,
                            indicatorColor = ObsidianColors.SurfaceContainerHigh
                        )
                    )
                }
            }
        }
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            when (selectedTab) {
                0 -> AppsTab(
                    apps = installedApps,
                    isLoading = isLoadingApps,
                    lockedPackages = config.lockedPackages,
                    query = searchQuery,
                    permissionsReady = guardReady,
                    onlyXiaomiSetupLeft = hasDetection && hasOverlay && xiaomiSetupNeeded,
                    onOpenPermissions = { selectedTab = 2 },
                    onQueryChange = { searchQuery = it },
                    onToggleLock = { pkg ->
                        scope.launch {
                            repo.togglePackageLock(pkg)
                        }
                    }
                )

                1 -> MethodTab(
                    repo = repo,
                    config = config
                )

                2 -> PermissionsTab(
                    onOpeningSettings = onOpeningSettings,
                    resumeNonce = resumeNonce,
                    onPermissionChanged = { resumeNonce += 1 }
                )
            }
        }
    }
}

@Composable
private fun AppsTab(
    apps: List<InstalledAppInfo>,
    isLoading: Boolean,
    lockedPackages: Set<String>,
    query: String,
    permissionsReady: Boolean,
    onlyXiaomiSetupLeft: Boolean,
    onOpenPermissions: () -> Unit,
    onQueryChange: (String) -> Unit,
    onToggleLock: (String) -> Unit
) {
    val filtered = remember(apps, query) {
        if (query.isBlank()) apps
        else apps.filter {
            it.appName.contains(query, ignoreCase = true) ||
                it.packageName.contains(query, ignoreCase = true)
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        if (!permissionsReady) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
                    .clickable(onClick = onOpenPermissions),
                shape = RoundedCornerShape(12.dp),
                color = ObsidianColors.WarningAmber.copy(alpha = 0.14f),
                border = BorderStroke(1.dp, ObsidianColors.WarningAmber.copy(alpha = 0.45f))
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (onlyXiaomiSetupLeft) "One more step on this phone" else "Permissions needed to lock over apps",
                            color = ObsidianColors.OnSurface,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = if (onlyXiaomiSetupLeft) {
                                "Allow pop-up windows and Autostart, or your locked apps may open without a lock."
                            } else {
                                "Grant Display Over Other Apps and Usage Access (or Accessibility)."
                            },
                            color = ObsidianColors.OnSurfaceVariant,
                            fontSize = 11.sp
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Button(
                        onClick = onOpenPermissions,
                        colors = ButtonDefaults.buttonColors(containerColor = ObsidianColors.WarningAmber)
                    ) {
                        Text("Fix", color = Color.Black, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        } else {
            Text(
                text = "Protection active · ${lockedPackages.size} of ${apps.size} app(s) locked",
                color = ObsidianColors.VerifiedEmerald,
                fontSize = 12.sp,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
            )
        }

        OutlinedTextField(
            value = query,
            onValueChange = onQueryChange,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp),
            placeholder = { Text("Search installed apps", color = ObsidianColors.OnSurfaceVariant) },
            singleLine = true,
            shape = RoundedCornerShape(12.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = ObsidianColors.SurfaceContainer,
                unfocusedContainerColor = ObsidianColors.SurfaceContainer,
                focusedBorderColor = ObsidianColors.PrimaryCobalt,
                unfocusedBorderColor = Color.White.copy(alpha = 0.08f),
                focusedTextColor = ObsidianColors.OnSurface,
                unfocusedTextColor = ObsidianColors.OnSurface,
                cursorColor = ObsidianColors.PrimaryCobalt
            )
        )

        if (isLoading) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = ObsidianColors.PrimaryCobalt)
            }
        } else {
            LazyColumn(
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(filtered, key = { it.packageName }) { app ->
                    val isLocked = app.packageName in lockedPackages
                    AppLockItemRow(
                        app = app,
                        isLocked = isLocked,
                        onToggle = { onToggleLock(app.packageName) }
                    )
                }
            }
        }
    }
}

@Composable
private fun AppLockItemRow(
    app: InstalledAppInfo,
    isLocked: Boolean,
    onToggle: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = if (isLocked) ObsidianColors.PrimaryCobalt.copy(alpha = 0.12f) else ObsidianColors.SurfaceContainer,
        border = BorderStroke(
            1.dp,
            if (isLocked) ObsidianColors.PrimaryCobalt.copy(alpha = 0.55f) else Color.White.copy(alpha = 0.07f)
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onToggle)
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            val iconBitmap = app.icon
            if (iconBitmap != null) {
                Image(
                    bitmap = iconBitmap,
                    contentDescription = app.appName,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(10.dp))
                )
            } else {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(
                            if (isLocked) ObsidianColors.PrimaryCobalt.copy(alpha = 0.22f)
                            else ObsidianColors.Stage
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = app.appName.take(1).uppercase(),
                        color = if (isLocked) ObsidianColors.PrimaryCobalt else ObsidianColors.OnSurfaceVariant,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = app.appName,
                    color = ObsidianColors.OnSurface,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium
                )
                Text(
                    text = app.packageName,
                    color = ObsidianColors.OnSurfaceVariant,
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
            Switch(
                checked = isLocked,
                onCheckedChange = { onToggle() },
                colors = SwitchDefaults.colors(
                    checkedThumbColor = Color.White,
                    checkedTrackColor = ObsidianColors.PrimaryCobalt
                )
            )
        }
    }
}

@Composable
private fun MethodTab(
    repo: SecurityRepository,
    config: LockConfig
) {
    val scope = rememberCoroutineScope()
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current

    var newPin by remember { mutableStateOf("") }
    var newPassword by remember { mutableStateOf("") }
    var showNewPassword by remember { mutableStateOf(false) }
    var isSavingCredential by remember { mutableStateOf(false) }
    var statusMessage by remember { mutableStateOf<String?>(null) }
    var isErrorStatus by remember { mutableStateOf(false) }
    var showPatternDialog by remember { mutableStateOf(false) }
    // A credential change waiting for the user to enter their current one
    var pendingChange by remember { mutableStateOf<(() -> Unit)?>(null) }
    val context = LocalContext.current

    fun saveNewPin() {
        val clean = newPin.trim()
        if (clean.length !in 4..6 || !clean.all(Char::isDigit)) {
            statusMessage = "Enter a 4 to 6 digit numeric PIN"
            isErrorStatus = true
            return
        }
        if (isSavingCredential) return
        focusManager.clearFocus()
        keyboardController?.hide()
        pendingChange = {
            isSavingCredential = true
            scope.launch {
                val saved = repo.setPin(clean)
                isSavingCredential = false
                if (saved) {
                    newPin = ""
                    statusMessage = "PIN updated (${clean.length} digits)"
                    isErrorStatus = false
                } else {
                    statusMessage = "Could not save PIN"
                    isErrorStatus = true
                }
            }
        }
    }

    fun saveNewPassword() {
        val clean = newPassword.trim()
        if (clean.length < 4) {
            statusMessage = "Password must be at least 4 characters"
            isErrorStatus = true
            return
        }
        if (isSavingCredential) return
        focusManager.clearFocus()
        keyboardController?.hide()
        pendingChange = {
            isSavingCredential = true
            scope.launch {
                val saved = repo.setPassword(clean)
                isSavingCredential = false
                if (saved) {
                    newPassword = ""
                    statusMessage = "Password updated"
                    isErrorStatus = false
                } else {
                    statusMessage = "Could not save password"
                    isErrorStatus = true
                }
            }
        }
    }

    if (showPatternDialog) {
        PatternSetupDialog(
            patternSet = config.patternSet,
            onDismiss = { showPatternDialog = false },
            onSelectExisting = {
                scope.launch {
                    repo.updateConfig { it.copy(activeModule = LockModule.PATTERN) }
                    statusMessage = "Pattern active"
                    isErrorStatus = false
                    showPatternDialog = false
                }
            },
            onSelectPreset = { preset ->
                pendingChange = {
                    scope.launch {
                        repo.setPattern(preset.nodes)
                        repo.updateConfig { it.copy(activeModule = LockModule.PATTERN) }
                        statusMessage = "Pattern set to ${preset.title}"
                        isErrorStatus = false
                        showPatternDialog = false
                    }
                }
            },
            onSaveManual = { drawn ->
                pendingChange = {
                    scope.launch {
                        val ok = repo.setPattern(drawn)
                        if (ok) {
                            repo.updateConfig { it.copy(activeModule = LockModule.PATTERN) }
                            statusMessage = "Custom pattern saved"
                            isErrorStatus = false
                            showPatternDialog = false
                        }
                    }
                }
            }
        )
    }

    pendingChange?.let { change ->
        ConfirmCredentialDialog(
            repo = repo,
            config = config,
            onConfirmed = {
                pendingChange = null
                change()
            },
            onDismiss = { pendingChange = null }
        )
    }

    fun selectModule(module: LockModule) {
        when {
            module == LockModule.PATTERN && !config.patternSet -> showPatternDialog = true
            module == LockModule.FINGERPRINT && !canUseFingerprint(context) -> {
                statusMessage = "No fingerprint is set up on this phone. Add one in Settings first."
                isErrorStatus = true
            }
            !config.isSet(module) -> {
                statusMessage = "Save a password below first"
                isErrorStatus = true
            }
            else -> {
                statusMessage = null
                scope.launch { repo.updateConfig { it.copy(activeModule = module) } }
                if (module == LockModule.PATTERN) showPatternDialog = true
            }
        }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .imePadding(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (statusMessage != null) {
            item {
                val accent = if (isErrorStatus) ObsidianColors.ErrorCrimson else ObsidianColors.VerifiedEmerald
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = accent.copy(alpha = 0.14f),
                    border = BorderStroke(1.dp, accent.copy(alpha = 0.45f))
                ) {
                    Text(
                        text = statusMessage.orEmpty(),
                        color = accent,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp)
                    )
                }
            }
        }

        item {
            Text(
                text = "Unlock With",
                color = ObsidianColors.OnSurface,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold
            )
        }

        items(LockModule.entries) { module ->
            val selected = config.unlockModule == module
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { selectModule(module) },
                shape = RoundedCornerShape(12.dp),
                color = if (selected) ObsidianColors.PrimaryCobalt.copy(alpha = 0.16f) else ObsidianColors.SurfaceContainer,
                border = BorderStroke(
                    1.dp,
                    if (selected) ObsidianColors.PrimaryCobalt else Color.White.copy(alpha = 0.07f)
                )
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(module.name, color = ObsidianColors.OnSurface, fontSize = 14.sp)
                        if (module == LockModule.PASSWORD && !config.passwordSet) {
                            Text(
                                text = "Not set · Save a password below first",
                                color = ObsidianColors.OnSurfaceVariant,
                                fontSize = 11.sp
                            )
                        }
                        if (module == LockModule.PATTERN) {
                            Text(
                                text = if (config.patternSet) "Pattern saved · Tap to change" else "Not set · Tap to create",
                                color = ObsidianColors.OnSurfaceVariant,
                                fontSize = 11.sp
                            )
                        }
                    }
                    Text(
                        text = if (selected) "ACTIVE" else "SELECT",
                        color = if (selected) ObsidianColors.PrimaryCobalt else ObsidianColors.OnSurfaceVariant,
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace
                    )
                }
            }
        }

        if (config.unlockModule == LockModule.PATTERN) {
            item {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = ObsidianColors.SurfaceContainer,
                    border = BorderStroke(1.dp, ObsidianColors.PrimaryCobalt.copy(alpha = 0.35f))
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Pattern Options",
                                color = ObsidianColors.OnSurface,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = if (config.patternSet) "Pattern saved" else "Not set",
                                color = ObsidianColors.OnSurfaceVariant,
                                fontSize = 11.sp
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Button(
                            onClick = { showPatternDialog = true },
                            colors = ButtonDefaults.buttonColors(containerColor = ObsidianColors.PrimaryCobalt)
                        ) {
                            Text("Draw / Preset", fontSize = 12.sp)
                        }
                    }
                }
            }
        }

        if (config.unlockModule == LockModule.FINGERPRINT) {
            item {
                Text(
                    text = "If Fingerprint Fails, Use",
                    color = ObsidianColors.OnSurface,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(modifier = Modifier.height(6.dp))
                val fallbackOptions: List<Pair<String, LockModule>> = listOf(
                    "PIN" to LockModule.PIN,
                    "Pattern" to LockModule.PATTERN,
                    "Password" to LockModule.PASSWORD
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    fallbackOptions.forEach { (label, mod) ->
                        val active = config.knowledgeModule == mod
                        val available = config.isSet(mod)
                        Surface(
                            modifier = Modifier
                                .weight(1f)
                                .clickable(enabled = available) {
                                    scope.launch { repo.updateConfig { it.copy(biometricFallback = mod) } }
                                },
                            shape = RoundedCornerShape(10.dp),
                            color = if (active) ObsidianColors.PrimaryCobalt else ObsidianColors.SurfaceContainer
                        ) {
                            Box(modifier = Modifier.padding(vertical = 10.dp), contentAlignment = Alignment.Center) {
                                Text(
                                    text = label,
                                    color = if (available) Color.White else ObsidianColors.OnSurfaceVariant.copy(alpha = 0.5f),
                                    fontSize = 11.sp
                                )
                            }
                        }
                    }
                }
            }
        }

        item {
            ToggleCard(
                title = "Zero-Branding Lock Overlay",
                subtitle = "Hide app title and lock headers when opening locked apps",
                checked = config.stealthZeroBranding,
                onToggle = { v -> scope.launch { repo.updateConfig { it.copy(stealthZeroBranding = v) } } }
            )
        }

        item {
            ToggleCard(
                title = "Randomize PIN Keypad",
                subtitle = "Shuffle digits 0-9 on each lock overlay launch",
                checked = config.randomizePinPad,
                onToggle = { v -> scope.launch { repo.updateConfig { it.copy(randomizePinPad = v) } } }
            )
        }

        item {
            ToggleCard(
                title = "Invisible Pattern Lines",
                subtitle = "Suppress trace lines and node glow while dragging",
                checked = config.hidePatternLines,
                onToggle = { v -> scope.launch { repo.updateConfig { it.copy(hidePatternLines = v) } } }
            )
        }

        item {
            ToggleCard(
                title = "Mask Recents & Screenshots",
                subtitle = "Apply FLAG_SECURE to prevent Android Overview previews",
                checked = config.blurInRecents,
                onToggle = { v -> scope.launch { repo.updateConfig { it.copy(blurInRecents = v) } } }
            )
        }

        item {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = ObsidianColors.SurfaceContainer,
                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.07f))
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Update PIN / Password",
                        color = ObsidianColors.OnSurface,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedTextField(
                            value = newPin,
                            onValueChange = { input ->
                                val filtered = input.filter(Char::isDigit).take(6)
                                newPin = filtered
                            },
                            modifier = Modifier.weight(1f),
                            placeholder = {
                                Text(
                                    text = "New 4-6 digit PIN",
                                    color = ObsidianColors.OnSurfaceVariant,
                                    fontSize = 12.sp
                                )
                            },
                            singleLine = true,
                            shape = RoundedCornerShape(10.dp),
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Number,
                                imeAction = ImeAction.Done
                            ),
                            keyboardActions = KeyboardActions(onDone = { saveNewPin() }),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedContainerColor = ObsidianColors.Stage,
                                unfocusedContainerColor = ObsidianColors.Stage,
                                focusedBorderColor = ObsidianColors.PrimaryCobalt,
                                unfocusedBorderColor = Color.White.copy(alpha = 0.12f),
                                focusedTextColor = ObsidianColors.OnSurface,
                                unfocusedTextColor = ObsidianColors.OnSurface,
                                cursorColor = ObsidianColors.PrimaryCobalt
                            )
                        )
                        Button(
                            onClick = { saveNewPin() },
                            enabled = !isSavingCredential && newPin.length >= 4,
                            colors = ButtonDefaults.buttonColors(containerColor = ObsidianColors.PrimaryCobalt)
                        ) {
                            Text("Save")
                        }
                    }
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedTextField(
                            value = newPassword,
                            onValueChange = { newPassword = it },
                            modifier = Modifier.weight(1f),
                            placeholder = {
                                Text(
                                    text = "New password (min 4 chars)",
                                    color = ObsidianColors.OnSurfaceVariant,
                                    fontSize = 12.sp
                                )
                            },
                            singleLine = true,
                            shape = RoundedCornerShape(10.dp),
                            visualTransformation = if (showNewPassword) VisualTransformation.None else PasswordVisualTransformation(),
                            trailingIcon = {
                                IconButton(onClick = { showNewPassword = !showNewPassword }) {
                                    Icon(
                                        imageVector = if (showNewPassword) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                        contentDescription = "Toggle password visibility",
                                        tint = ObsidianColors.OnSurfaceVariant
                                    )
                                }
                            },
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Password,
                                imeAction = ImeAction.Done
                            ),
                            keyboardActions = KeyboardActions(onDone = { saveNewPassword() }),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedContainerColor = ObsidianColors.Stage,
                                unfocusedContainerColor = ObsidianColors.Stage,
                                focusedBorderColor = ObsidianColors.PrimaryCobalt,
                                unfocusedBorderColor = Color.White.copy(alpha = 0.12f),
                                focusedTextColor = ObsidianColors.OnSurface,
                                unfocusedTextColor = ObsidianColors.OnSurface,
                                cursorColor = ObsidianColors.PrimaryCobalt
                            )
                        )
                        Button(
                            onClick = { saveNewPassword() },
                            enabled = !isSavingCredential && newPassword.trim().length >= 4,
                            colors = ButtonDefaults.buttonColors(containerColor = ObsidianColors.PrimaryCobalt)
                        ) {
                            Text("Save")
                        }
                    }
                }
            }
        }

        item {
            Text("Re-lock Timing", color = ObsidianColors.OnSurface, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            Spacer(modifier = Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                RelockPolicy.entries.forEach { policy ->
                    val active = config.relockPolicy == policy
                    Surface(
                        modifier = Modifier
                            .weight(1f)
                            .clickable { scope.launch { repo.updateConfig { it.copy(relockPolicy = policy) } } },
                        shape = RoundedCornerShape(10.dp),
                        color = if (active) ObsidianColors.PrimaryCobalt else ObsidianColors.SurfaceContainer
                    ) {
                        Box(modifier = Modifier.padding(vertical = 10.dp), contentAlignment = Alignment.Center) {
                            Text(policy.label, color = Color.White, fontSize = 11.sp)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ConfirmCredentialDialog(
    repo: SecurityRepository,
    config: LockConfig,
    onConfirmed: () -> Unit,
    onDismiss: () -> Unit
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        LockOverlayScreen(
            config = config.copy(stealthZeroBranding = false),
            targetAppLabel = "Enter your current ${config.knowledgeModule?.name}",
            repo = repo,
            activeMethodOverride = config.knowledgeModule,
            onTriggerBiometric = {},
            onUnlocked = onConfirmed,
            onCancelToHome = onDismiss
        )
    }
}

private fun canUseFingerprint(context: Context): Boolean =
    BiometricManager.from(context).canAuthenticate(
        BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.BIOMETRIC_WEAK
    ) == BiometricManager.BIOMETRIC_SUCCESS

@Composable
private fun PatternSetupDialog(
    patternSet: Boolean,
    onDismiss: () -> Unit,
    onSelectExisting: () -> Unit,
    onSelectPreset: (PatternPresetItem) -> Unit,
    onSaveManual: (List<Int>) -> Unit
) {
    var mode by remember { mutableIntStateOf(0) } // 0 = Saved / Preset, 1 = Draw Manual
    var drawnNodes by remember { mutableStateOf<List<Int>>(emptyList()) }
    var drawError by remember { mutableStateOf<String?>(null) }
    var clearNonce by remember { mutableIntStateOf(0) }

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = ObsidianColors.Stage,
            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.10f))
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "Pattern Setup",
                    color = ObsidianColors.OnSurface,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold
                )

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("Use Saved / Preset", "Draw Manual").forEachIndexed { idx, title ->
                        val active = mode == idx
                        Surface(
                            modifier = Modifier
                                .weight(1f)
                                .clickable { mode = idx },
                            shape = RoundedCornerShape(10.dp),
                            color = if (active) ObsidianColors.PrimaryCobalt else ObsidianColors.SurfaceContainer
                        ) {
                            Box(
                                modifier = Modifier.padding(vertical = 10.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = title,
                                    color = Color.White,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Medium
                                )
                            }
                        }
                    }
                }

                if (mode == 0) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = ObsidianColors.SurfaceContainer,
                        border = BorderStroke(1.dp, ObsidianColors.VerifiedEmerald.copy(alpha = 0.4f))
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = "Current Saved Pattern",
                                color = ObsidianColors.VerifiedEmerald,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = if (patternSet) "Saved (hidden for security)" else "Not set",
                                color = ObsidianColors.OnSurface,
                                fontSize = 13.sp,
                                fontFamily = FontFamily.Monospace
                            )
                            Button(
                                onClick = onSelectExisting,
                                enabled = patternSet,
                                modifier = Modifier.fillMaxWidth(),
                                colors = ButtonDefaults.buttonColors(containerColor = ObsidianColors.PrimaryCobalt)
                            ) {
                                Text("Use Existing Pattern", fontSize = 12.sp)
                            }
                        }
                    }

                    Text(
                        text = "Or pick a quick preset:",
                        color = ObsidianColors.OnSurfaceVariant,
                        fontSize = 12.sp
                    )

                    BUILTIN_PATTERN_PRESETS.forEach { preset ->
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onSelectPreset(preset) },
                            shape = RoundedCornerShape(12.dp),
                            color = ObsidianColors.SurfaceContainer,
                            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.08f))
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                MiniPatternPreview(nodes = preset.nodes)
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = preset.title,
                                        color = ObsidianColors.OnSurface,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Medium
                                    )
                                    Text(
                                        text = preset.subtitle,
                                        color = ObsidianColors.OnSurfaceVariant,
                                        fontSize = 11.sp,
                                        fontFamily = FontFamily.Monospace
                                    )
                                }
                                Text(
                                    text = "Use",
                                    color = ObsidianColors.PrimaryCobalt,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }

                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        TextButton(onClick = onDismiss) {
                            Text("Close", color = ObsidianColors.OnSurfaceVariant)
                        }
                    }
                } else {
                    Text(
                        text = if (drawnNodes.isEmpty()) {
                            "Drag across at least 4 dots on the 3x3 grid"
                        } else {
                            "${drawnNodes.size} dots selected"
                        },
                        color = ObsidianColors.OnSurfaceVariant,
                        fontSize = 12.sp,
                        fontFamily = FontFamily.Monospace
                    )

                    PatternCanvasComposable(
                        hideLines = false,
                        errorText = drawError,
                        persistSelectionOnComplete = true,
                        clearTrigger = clearNonce,
                        canvasSize = 224.dp,
                        onPatternComplete = { nodes ->
                            if (nodes.size < 4) {
                                drawError = "Connect at least 4 dots"
                                drawnNodes = emptyList()
                            } else {
                                drawError = null
                                drawnNodes = nodes
                            }
                        },
                        onClearError = { drawError = null }
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                drawnNodes = emptyList()
                                drawError = null
                                clearNonce += 1
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Redraw", color = ObsidianColors.OnSurface, fontSize = 12.sp)
                        }
                        Button(
                            onClick = {
                                if (drawnNodes.size >= 4) {
                                    onSaveManual(drawnNodes)
                                } else {
                                    drawError = "Connect at least 4 dots"
                                }
                            },
                            enabled = drawnNodes.size >= 4,
                            modifier = Modifier.weight(1f),
                            colors = ButtonDefaults.buttonColors(containerColor = ObsidianColors.PrimaryCobalt)
                        ) {
                            Text("Save Pattern", fontSize = 12.sp)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MiniPatternPreview(nodes: List<Int>) {
    Canvas(modifier = Modifier.size(44.dp)) {
        val positions = listOf(0.2f, 0.5f, 0.8f)
        fun centerFor(idx: Int): Offset {
            val col = idx % 3
            val row = idx / 3
            return Offset(positions[col] * size.width, positions[row] * size.height)
        }
        if (nodes.size >= 2) {
            val path = Path().apply {
                val start = centerFor(nodes.first())
                moveTo(start.x, start.y)
                nodes.drop(1).forEach {
                    val p = centerFor(it)
                    lineTo(p.x, p.y)
                }
            }
            drawPath(
                path = path,
                color = ObsidianColors.PrimaryCobalt,
                style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
            )
        }
        for (i in 0..8) {
            drawCircle(
                color = if (i in nodes) ObsidianColors.PrimaryCobalt else Color.White.copy(alpha = 0.3f),
                radius = if (i in nodes) 2.5.dp.toPx() else 1.8.dp.toPx(),
                center = centerFor(i)
            )
        }
    }
}

@Composable
private fun ToggleCard(
    title: String,
    subtitle: String,
    checked: Boolean,
    onToggle: (Boolean) -> Unit
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = ObsidianColors.SurfaceContainer,
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.07f))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(title, color = ObsidianColors.OnSurface, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                Text(subtitle, color = ObsidianColors.OnSurfaceVariant, fontSize = 11.sp)
            }
            Switch(
                checked = checked,
                onCheckedChange = onToggle,
                colors = SwitchDefaults.colors(
                    checkedThumbColor = Color.White,
                    checkedTrackColor = ObsidianColors.PrimaryCobalt
                )
            )
        }
    }
}

@Composable
private fun PermissionsTab(
    onOpeningSettings: () -> Unit,
    resumeNonce: Int,
    onPermissionChanged: () -> Unit
) {
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }

    val settingsLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        onPermissionChanged()
        AppLockMonitorService.start(context)
    }
    val launchSettings: (Intent) -> Unit = { intent ->
        onOpeningSettings()
        settingsLauncher.launch(intent)
    }

    val notifLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        onPermissionChanged()
        if (granted) {
            AppLockMonitorService.start(context)
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            activity != null &&
            !ActivityCompat.shouldShowRequestPermissionRationale(activity, Manifest.permission.POST_NOTIFICATIONS)
        ) {
            openAppDetailsSettings(context, launchSettings)
        }
    }

    var showAccessibilityDisclosure by remember { mutableStateOf(false) }
    var showPrivacyPolicy by remember { mutableStateOf(false) }

    // Google Play requires this explanation and consent before the user is sent to Accessibility settings
    if (showAccessibilityDisclosure) {
        InfoDialog(
            title = stringResource(R.string.accessibility_disclosure_title),
            body = stringResource(R.string.accessibility_disclosure_body),
            confirmText = stringResource(R.string.accessibility_disclosure_agree),
            onConfirm = {
                showAccessibilityDisclosure = false
                launchFirstSupported(
                    context = context,
                    launcher = launchSettings,
                    intents = listOf(
                        Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS),
                        Intent(Settings.ACTION_SETTINGS)
                    )
                )
            },
            dismissText = stringResource(R.string.accessibility_disclosure_decline),
            onDismiss = { showAccessibilityDisclosure = false }
        )
    }

    if (showPrivacyPolicy) {
        InfoDialog(
            title = stringResource(R.string.privacy_title),
            body = stringResource(R.string.privacy_body),
            confirmText = stringResource(R.string.close),
            onConfirm = { showPrivacyPolicy = false },
            onDismiss = { showPrivacyPolicy = false }
        )
    }

    val hasOverlay = remember(resumeNonce) { Settings.canDrawOverlays(context) }
    val hasUsage = remember(resumeNonce) { hasUsageStatsPermission(context) }
    val hasAccessibility = remember(resumeNonce) { isAccessibilityEnabled(context) }
    val hasNotifications = remember(resumeNonce) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }
    var accessibilityStopped by remember { mutableStateOf(false) }
    LaunchedEffect(resumeNonce) {
        // Android may need a moment to connect the service after AppLock starts
        delay(2_000L)
        accessibilityStopped = isAccessibilityEnabled(context) && !AppLockAccessibilityService.isConnected
    }
    val batteryIgnored = remember(resumeNonce) { isBatteryOptimizationIgnored(context) }
    val coreReady = hasOverlay && (hasUsage || hasAccessibility)
    val popupAllowed = remember(resumeNonce) { XiaomiSettings.isBackgroundPopupAllowed(context) }
    val autostartAllowed = remember(resumeNonce) { XiaomiSettings.isAutostartAllowed(context) }
    val appInfoIntent = Intent(
        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
        Uri.parse("package:${context.packageName}")
    )

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = if (coreReady) ObsidianColors.VerifiedEmerald.copy(alpha = 0.12f) else ObsidianColors.SurfaceContainerHigh,
                border = BorderStroke(
                    1.dp,
                    if (coreReady) ObsidianColors.VerifiedEmerald.copy(alpha = 0.45f) else ObsidianColors.PrimaryCobalt.copy(alpha = 0.35f)
                )
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (coreReady) "Core App Lock Permissions Ready" else "Setup App Lock Permissions",
                            color = ObsidianColors.OnSurface,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = if (coreReady) {
                                "Foreground detection and lock overlay are enabled."
                            } else {
                                "Enable Display Over Other Apps plus Usage Access or Accessibility."
                            },
                            color = ObsidianColors.OnSurfaceVariant,
                            fontSize = 11.sp
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    OutlinedButton(
                        onClick = { openAppDetailsSettings(context, launchSettings) }
                    ) {
                        Text("App Info", fontSize = 11.sp, color = ObsidianColors.OnSurface)
                    }
                }
            }
        }

        if (XiaomiSettings.isXiaomiPhone()) {
            item {
                PermissionRow(
                    title = "Pop-up Windows (Required on this phone)",
                    subtitle = if (popupAllowed == true) {
                        "The fingerprint screen can open over locked apps"
                    } else {
                        "Open Other permissions -> Display pop-up windows while running in the background -> Always allow"
                    },
                    granted = popupAllowed == true,
                    pendingText = if (popupAllowed == null) "Check that it is allowed" else "Action required",
                    buttonText = "Open",
                    onGrant = {
                        launchFirstSupported(
                            context = context,
                            launcher = launchSettings,
                            intents = XiaomiSettings.popupSettingsIntents(context) + appInfoIntent
                        )
                    }
                )
            }
            item {
                PermissionRow(
                    title = "Autostart (Required on this phone)",
                    subtitle = if (autostartAllowed == true) {
                        "AppLock can start again after Clear all"
                    } else {
                        "Without it, Clear all stops AppLock and your apps stay unlocked. Turn AppLock on in the list."
                    },
                    granted = autostartAllowed == true,
                    pendingText = if (autostartAllowed == null) "Check that AppLock is on" else "Action required",
                    buttonText = "Open",
                    onGrant = {
                        launchFirstSupported(
                            context = context,
                            launcher = launchSettings,
                            intents = XiaomiSettings.autostartSettingsIntents() + appInfoIntent
                        )
                    }
                )
            }
        }

        item {
            PermissionRow(
                title = "Display Over Other Apps (Required)",
                subtitle = if (hasOverlay) "Lock overlay can draw on top of apps" else "Find AppLock -> Allow display over other apps",
                granted = hasOverlay,
                onGrant = {
                    val pkgUri = Uri.parse("package:${context.packageName}")
                    launchFirstSupported(
                        context = context,
                        launcher = launchSettings,
                        intents = listOf(
                            Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, pkgUri),
                            Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION),
                            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkgUri)
                        )
                    )
                }
            )
        }

        item {
            PermissionRow(
                title = "Usage Access (Detect Opened Apps)",
                subtitle = if (hasUsage) "Detects protected apps entering foreground" else "Find AppLock -> Permit usage access",
                granted = hasUsage,
                onGrant = {
                    val pkgUri = Uri.parse("package:${context.packageName}")
                    launchFirstSupported(
                        context = context,
                        launcher = launchSettings,
                        intents = listOf(
                            Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS, pkgUri),
                            Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS),
                            Intent(Settings.ACTION_SECURITY_SETTINGS),
                            Intent(Settings.ACTION_SETTINGS)
                        )
                    )
                }
            )
        }

        item {
            PermissionRow(
                title = "Accessibility Service (Optional, Faster)",
                subtitle = when {
                    accessibilityStopped -> "The phone stopped it. Open Accessibility and turn AppLock off and on again."
                    hasAccessibility -> "Shows the lock screen as soon as an app opens"
                    else -> "Open Downloaded/Installed Apps -> AppLock -> On"
                },
                granted = hasAccessibility && !accessibilityStopped,
                pendingText = if (accessibilityStopped) "Stopped, locking is slower" else "Action required",
                buttonText = if (accessibilityStopped) "Open" else "Grant",
                onGrant = { showAccessibilityDisclosure = true }
            )
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            item {
                PermissionRow(
                    title = "Foreground Guard Notification",
                    subtitle = if (hasNotifications) "Keeps lock monitor alive in background" else "Allow notifications so Android keeps service running",
                    granted = hasNotifications,
                    onGrant = { notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) }
                )
            }
        }

        if (isTranssionPhone()) {
            item {
                PermissionRow(
                    title = "Auto-start (Required on this phone)",
                    subtitle = "Without it, Clear All stops AppLock and the phone blocks it from restarting. Turn AppLock on in the list.",
                    granted = false,
                    pendingText = "Check that AppLock is on",
                    buttonText = "Open",
                    onGrant = {
                        launchFirstSupported(
                            context = context,
                            launcher = launchSettings,
                            intents = listOf(
                                Intent().setClassName(
                                    "com.transsion.phonemaster",
                                    "com.cyin.himgr.autostart.AutoStartActivity"
                                ),
                                Intent(
                                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                    Uri.parse("package:${context.packageName}")
                                )
                            )
                        )
                    }
                )
            }
        }

        item {
            PermissionRow(
                title = "Battery Optimization (Recommended)",
                subtitle = if (batteryIgnored) "Unrestricted background execution enabled" else "Set Battery to Unrestricted in App Info for reliability",
                granted = batteryIgnored,
                onGrant = {
                    val pkgUri = Uri.parse("package:${context.packageName}")
                    launchFirstSupported(
                        context = context,
                        launcher = launchSettings,
                        intents = listOf(
                            Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS),
                            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkgUri)
                        )
                    )
                }
            )
        }

        item {
            TextButton(onClick = { showPrivacyPolicy = true }, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.privacy_title), color = ObsidianColors.OnSurfaceVariant, fontSize = 12.sp)
            }
        }
    }
}

@Composable
private fun InfoDialog(
    title: String,
    body: String,
    confirmText: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    dismissText: String? = null
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = ObsidianColors.SurfaceContainerHigh,
        title = { Text(title, color = ObsidianColors.OnSurface, fontSize = 18.sp) },
        text = {
            Text(
                text = body,
                color = ObsidianColors.OnSurfaceVariant,
                fontSize = 13.sp,
                modifier = Modifier.verticalScroll(rememberScrollState())
            )
        },
        confirmButton = { TextButton(onClick = onConfirm) { Text(confirmText) } },
        dismissButton = dismissText?.let { { TextButton(onClick = onDismiss) { Text(it) } } }
    )
}

@Composable
private fun PermissionRow(
    title: String,
    subtitle: String,
    granted: Boolean,
    onGrant: () -> Unit,
    pendingText: String = "Action required",
    buttonText: String = "Grant"
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = !granted, onClick = onGrant),
        shape = RoundedCornerShape(12.dp),
        color = ObsidianColors.SurfaceContainer,
        border = BorderStroke(
            1.dp,
            if (granted) ObsidianColors.VerifiedEmerald.copy(alpha = 0.28f) else Color.White.copy(alpha = 0.07f)
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(title, color = ObsidianColors.OnSurface, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                Text(subtitle, color = ObsidianColors.OnSurfaceVariant, fontSize = 11.sp)
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = if (granted) "Granted" else pendingText,
                    color = if (granted) ObsidianColors.VerifiedEmerald else ObsidianColors.WarningAmber,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium
                )
            }
            Spacer(modifier = Modifier.width(10.dp))
            if (granted) {
                Icon(
                    imageVector = Icons.Default.CheckCircle,
                    contentDescription = "Granted",
                    tint = ObsidianColors.VerifiedEmerald,
                    modifier = Modifier.size(22.dp)
                )
            } else {
                Button(
                    onClick = onGrant,
                    colors = ButtonDefaults.buttonColors(containerColor = ObsidianColors.PrimaryCobalt)
                ) {
                    Text(buttonText, fontSize = 12.sp)
                }
            }
        }
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

private fun launchFirstSupported(
    context: Context,
    launcher: (Intent) -> Unit,
    intents: List<Intent>
) {
    val pm = context.packageManager
    for (intent in intents) {
        if (intent.resolveActivity(pm) == null) continue
        val launched = runCatching {
            launcher(intent)
            true
        }.getOrElse {
            runCatching {
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(intent)
                true
            }.getOrDefault(false)
        }
        if (launched) return
    }
}

private fun openAppDetailsSettings(context: Context, launcher: (Intent) -> Unit) {
    val pkgUri = Uri.parse("package:${context.packageName}")
    launchFirstSupported(
        context = context,
        launcher = launcher,
        intents = listOf(
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkgUri),
            Intent(Settings.ACTION_SETTINGS)
        )
    )
}

private fun hasUsageStatsPermission(context: Context): Boolean {
    val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as? AppOpsManager ?: return false
    val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        appOps.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName)
    } else {
        @Suppress("DEPRECATION")
        appOps.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName)
    }
    return if (mode == AppOpsManager.MODE_DEFAULT) {
        context.checkCallingOrSelfPermission("android.permission.PACKAGE_USAGE_STATS") == PackageManager.PERMISSION_GRANTED
    } else {
        mode == AppOpsManager.MODE_ALLOWED
    }
}

private fun isAccessibilityEnabled(context: Context): Boolean {
    val am = context.getSystemService(AccessibilityManager::class.java)
    val enabledList = runCatching {
        am?.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK).orEmpty()
    }.getOrDefault(emptyList())

    val fullName = AppLockAccessibilityService::class.java.name
    if (enabledList.any {
            val svc = it.resolveInfo?.serviceInfo
            svc?.packageName == context.packageName &&
                (svc?.name == fullName || svc?.name?.endsWith(".AppLockAccessibilityService") == true)
        }
    ) {
        return true
    }

    val enabledServices = runCatching {
        Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
    }.getOrNull() ?: return false

    val splitter = TextUtils.SimpleStringSplitter(':')
    splitter.setString(enabledServices)
    val shortComponent = "${context.packageName}/.service.AppLockAccessibilityService"
    val fullComponent = "${context.packageName}/$fullName"
    while (splitter.hasNext()) {
        val entry = splitter.next()
        if (entry.equals(fullComponent, ignoreCase = true) ||
            entry.equals(shortComponent, ignoreCase = true)
        ) {
            return true
        }
    }
    return false
}

/** Infinix, Tecno and itel phones stop cleared apps and block restarts unless auto-start is on. */
private fun isTranssionPhone(): Boolean =
    Build.MANUFACTURER.lowercase() in setOf("infinix", "tecno", "itel", "transsion")

private fun isBatteryOptimizationIgnored(context: Context): Boolean {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return true
    val pm = context.getSystemService(PowerManager::class.java) ?: return true
    return runCatching { pm.isIgnoringBatteryOptimizations(context.packageName) }.getOrDefault(false)
}

package com.stealthlock.service

import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.os.Build
import android.provider.Settings
import android.view.KeyEvent
import android.view.View
import android.view.WindowInsetsController
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.ComposeView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.stealthlock.data.LockConfig
import com.stealthlock.data.LockModule
import com.stealthlock.data.SecurityRepository
import com.stealthlock.ui.lock.LockOverlayScreen
import com.stealthlock.ui.theme.ObsidianColors
import com.stealthlock.ui.theme.StealthLockTheme

class OverlayLockManager(
    private val context: Context,
    private val repo: SecurityRepository
) {
    private val windowManager = context.getSystemService(WindowManager::class.java)
    private var currentOverlay: View? = null
    private var overlayLifecycleOwner: OverlayLifecycleOwner? = null
    var activeTargetPackage: String? = null
        private set

    val isShowing: Boolean
        get() = currentOverlay != null

    fun showLockOverlay(
        packageName: String,
        config: LockConfig,
        methodOverride: LockModule? = null,
        onBiometricRequested: () -> Unit,
        onCancelled: () -> Unit
    ): Boolean {
        val wm = windowManager ?: return false
        if (!Settings.canDrawOverlays(context)) return false
        if (currentOverlay != null && activeTargetPackage == packageName) return true

        dismissOverlay()
        activeTargetPackage = packageName

        val lifecycleOwner = OverlayLifecycleOwner().apply {
            performRestore()
            handleLifecycleEvent(Lifecycle.Event.ON_CREATE)
            handleLifecycleEvent(Lifecycle.Event.ON_START)
            handleLifecycleEvent(Lifecycle.Event.ON_RESUME)
        }
        overlayLifecycleOwner = lifecycleOwner

        val container = object : FrameLayout(context) {
            override fun dispatchKeyEvent(event: KeyEvent): Boolean {
                if (event.keyCode == KeyEvent.KEYCODE_BACK && event.action == KeyEvent.ACTION_UP) {
                    cancelToHome(onCancelled)
                    return true
                }
                return super.dispatchKeyEvent(event)
            }
        }.apply {
            isFocusable = true
            isFocusableInTouchMode = true
            setViewTreeLifecycleOwner(lifecycleOwner)
            setViewTreeViewModelStoreOwner(lifecycleOwner)
            setViewTreeSavedStateRegistryOwner(lifecycleOwner)
        }

        val composeView = ComposeView(context).apply {
            isFocusable = true
            isFocusableInTouchMode = true
            setViewTreeLifecycleOwner(lifecycleOwner)
            setViewTreeViewModelStoreOwner(lifecycleOwner)
            setViewTreeSavedStateRegistryOwner(lifecycleOwner)
            setContent {
                StealthLockTheme {
                    LockOverlayScreen(
                        config = config,
                        targetAppLabel = repo.resolveAppName(packageName),
                        repo = repo,
                        activeMethodOverride = methodOverride,
                        onTriggerBiometric = {
                            dismissOverlay()
                            onBiometricRequested()
                        },
                        onUnlocked = {
                            repo.markTemporarilyUnlocked(packageName)
                            dismissOverlay()
                        },
                        onCancelToHome = { cancelToHome(onCancelled) }
                    )
                }
            }
        }
        container.addView(composeView)

        val secureFlag = if (config.blurInRecents) WindowManager.LayoutParams.FLAG_SECURE else 0
        @Suppress("DEPRECATION")
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or secureFlag,
            PixelFormat.TRANSLUCENT
        ).apply {
            softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
            // Cover the status bar, navigation bar and camera cutout, so the locked app never shows at the edges
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                fitInsetsTypes = 0
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }

        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            @Suppress("DEPRECATION")
            container.systemUiVisibility = View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
                View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
                View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
        }

        return runCatching {
            wm.addView(container, params)
            useLightBarIcons(container)
            container.requestFocus()
            currentOverlay = container
            true
        }.getOrElse {
            dismissOverlay()
            false
        }
    }

    private var cover: View? = null

    /** A plain dark window that hides the locked app and blocks touches while the fingerprint screen opens. */
    fun showCover() {
        val wm = windowManager ?: return
        if (cover != null || !Settings.canDrawOverlays(context)) return
        val view = View(context).apply { setBackgroundColor(ObsidianColors.Background.toArgb()) }
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            // Not focusable, so the fingerprint screen gets the focus as usual
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.OPAQUE
        ).apply {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                fitInsetsTypes = 0
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
        runCatching {
            wm.addView(view, params)
            cover = view
        }
    }

    fun hideCover() {
        val view = cover ?: return
        cover = null
        runCatching { windowManager?.removeViewImmediate(view) }
    }

    private fun cancelToHome(onCancelled: () -> Unit) {
        val home = Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_HOME)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK
        }
        runCatching { context.startActivity(home) }
        onCancelled()
        // This phone may block the way Home too. Then the lock must stay until the monitor sees the user leave.
        if (XiaomiSettings.isBackgroundPopupAllowed(context) != false) dismissOverlay()
    }

    /** The lock screen is dark, so the clock and the navigation buttons must be light to stay visible. */
    private fun useLightBarIcons(view: View) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            view.windowInsetsController?.setSystemBarsAppearance(
                0,
                WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or
                    WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
            )
        }
    }

    fun dismissOverlay() {
        val view = currentOverlay ?: return
        runCatching { windowManager?.removeViewImmediate(view) }
        overlayLifecycleOwner?.apply {
            handleLifecycleEvent(Lifecycle.Event.ON_PAUSE)
            handleLifecycleEvent(Lifecycle.Event.ON_STOP)
            handleLifecycleEvent(Lifecycle.Event.ON_DESTROY)
            clearStore()
        }
        currentOverlay = null
        overlayLifecycleOwner = null
        activeTargetPackage = null
    }

    private class OverlayLifecycleOwner :
        LifecycleOwner,
        ViewModelStoreOwner,
        SavedStateRegistryOwner {

        private val registry = LifecycleRegistry(this)
        private val store = ViewModelStore()
        private val savedStateController = SavedStateRegistryController.create(this)

        override val lifecycle: Lifecycle get() = registry
        override val viewModelStore: ViewModelStore get() = store
        override val savedStateRegistry: SavedStateRegistry get() = savedStateController.savedStateRegistry

        fun performRestore() {
            savedStateController.performRestore(null)
        }

        fun handleLifecycleEvent(event: Lifecycle.Event) {
            registry.handleLifecycleEvent(event)
        }

        fun clearStore() {
            store.clear()
        }
    }
}

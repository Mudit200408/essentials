/*
 * Copyright (c) 2026 sameerasw.com
 * License: MIT License
 *
 * Feature Module: Background Services & Receivers
 * File: ScreenOffAccessibilityService.kt
 * Description: Background service component for ScreenOffAccessibilityService.kt.
 */

package com.sameerasw.essentials.services.tiles

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import androidx.core.content.ContextCompat
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.SystemClock
import android.os.Vibrator
import android.util.Log
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent
import com.sameerasw.essentials.data.repository.SettingsRepository
import com.sameerasw.essentials.domain.HapticFeedbackType
import com.sameerasw.essentials.services.AppDetectionService
import com.sameerasw.essentials.services.InputEventListenerService
import rikka.shizuku.Shizuku
import com.sameerasw.essentials.services.LiveUpdateSnoozer
import com.sameerasw.essentials.services.NotificationListener
import com.sameerasw.essentials.services.handlers.AmbientGlanceHandler
import com.sameerasw.essentials.services.handlers.AodForceTurnOffHandler
import com.sameerasw.essentials.services.handlers.AodWallpaperOverlayHandler
import com.sameerasw.essentials.services.handlers.LockWallpaperAlbumArtHandler
import com.sameerasw.essentials.services.handlers.AppFlowHandler
import com.sameerasw.essentials.services.handlers.ButtonRemapHandler
import com.sameerasw.essentials.services.handlers.DuoOverlayHandler
import com.sameerasw.essentials.services.handlers.FlashlightHandler
import com.sameerasw.essentials.island.service.IslandCoordinator
import com.sameerasw.essentials.services.handlers.NotificationLightingHandler
import com.sameerasw.essentials.services.handlers.SnippetExpansionHandler
import com.sameerasw.essentials.services.handlers.OmniGestureOverlayHandler
import com.sameerasw.essentials.services.handlers.FaceUnlockBrightnessHandler
import com.sameerasw.essentials.services.handlers.PocketModeHandler
import com.sameerasw.essentials.services.handlers.ScreenshotAutoCleanHandler
import com.sameerasw.essentials.services.handlers.ScreenshotShareCleanupHandler
import com.sameerasw.essentials.services.handlers.AppVolumeOverlayHandler
import com.sameerasw.essentials.services.handlers.SmartPixelsHandler
import com.sameerasw.essentials.services.handlers.StatusBarIconHandler
import com.sameerasw.essentials.services.handlers.LockscreenShortcutsHandler
import com.sameerasw.essentials.services.handlers.StatusGlanceHandler
import com.sameerasw.essentials.services.handlers.VolumeStepsHandler
import com.sameerasw.essentials.services.handlers.WallpaperDockHandler
import com.sameerasw.essentials.services.handlers.DoubleTapToSleepHandler
import com.sameerasw.essentials.services.handlers.RecentsClearAllHandler
import com.sameerasw.essentials.services.receivers.FlashlightActionReceiver
import com.sameerasw.essentials.utils.CameraSession
import com.sameerasw.essentials.utils.AppUtil
import com.sameerasw.essentials.utils.FreezeManager
import com.sameerasw.essentials.utils.PowerButtonGestures
import com.sameerasw.essentials.utils.BubbleWindowDetector
import com.sameerasw.essentials.utils.VolumePanelDetector
import com.sameerasw.essentials.utils.media.AppVolumeController
import com.sameerasw.essentials.utils.ServiceUtils
import com.sameerasw.essentials.utils.ShutUpManager
import com.sameerasw.essentials.utils.performHapticFeedback
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicBoolean

class ScreenOffAccessibilityService :
    AccessibilityService(),
    SensorEventListener {
    private val serviceScope = CoroutineScope(Dispatchers.Main + SupervisorJob())

    private val sensorManager by lazy { getSystemService(SENSOR_SERVICE) as SensorManager }
    private var proximitySensor: Sensor? = null

    // Handlers
    lateinit var flashlightHandler: FlashlightHandler
    private lateinit var notificationLightingHandler: NotificationLightingHandler
    private lateinit var buttonRemapHandler: ButtonRemapHandler
    private lateinit var volumeStepsHandler: VolumeStepsHandler
    private lateinit var appFlowHandler: AppFlowHandler
    private lateinit var ambientGlanceHandler: AmbientGlanceHandler
    private lateinit var aodForceTurnOffHandler: AodForceTurnOffHandler
    private lateinit var aodWallpaperOverlayHandler: AodWallpaperOverlayHandler
    private lateinit var lockWallpaperAlbumArtHandler: LockWallpaperAlbumArtHandler
    private lateinit var omniGestureOverlayHandler: OmniGestureOverlayHandler
    private lateinit var statusBarIconHandler: StatusBarIconHandler
    private lateinit var pocketModeHandler: PocketModeHandler
    private lateinit var faceUnlockBrightnessHandler: FaceUnlockBrightnessHandler
    private lateinit var smartPixelsHandler: SmartPixelsHandler
    private lateinit var duoOverlayHandler: DuoOverlayHandler
    lateinit var islandOverlayHandler: IslandCoordinator
    private lateinit var statusGlanceHandler: StatusGlanceHandler
    private lateinit var screenshotShareCleanupHandler: ScreenshotShareCleanupHandler
    private lateinit var screenshotAutoCleanHandler: ScreenshotAutoCleanHandler
    private lateinit var lockscreenShortcutsHandler: LockscreenShortcutsHandler
    private lateinit var appVolumeOverlayHandler: AppVolumeOverlayHandler
    private lateinit var snippetExpansionHandler: SnippetExpansionHandler
    private lateinit var wallpaperDockHandler: WallpaperDockHandler
    private lateinit var statusBarSectionsDebugHandler: com.sameerasw.essentials.services.handlers.StatusBarSectionsDebugHandler
    private lateinit var doubleTapToSleepHandler: DoubleTapToSleepHandler
    private lateinit var recentsClearAllHandler: RecentsClearAllHandler

    private var lightSensor: Sensor? = null
    private var lightSensorLux: Float = 100f
    private val keyguardManager by lazy { getSystemService(KEYGUARD_SERVICE) as KeyguardManager }

    private var isScreenOn = true
    private var isA11yConnected = false
    private var isKeyguardLocked = false
    private var isLightSensorRegistered = false
    private var isProximityRegisteredForPocket = false
    private var isProximityRegistered = false
    private var isCameraCallbackRegistered = false

    private val remapReceiver =
        object : BroadcastReceiver() {
            override fun onReceive(
                context: Context?,
                intent: Intent?,
            ) {
                if (!::buttonRemapHandler.isInitialized) return
                when (intent?.action) {
                    InputEventListenerService.ACTION_VOLUME_LONG_PRESSED -> buttonRemapHandler.handleExternalVolumeLongPress(intent)
                    InputEventListenerService.ACTION_POWER_GESTURE -> buttonRemapHandler.handlePowerGesture(intent)
                }
            }
        }

    @Volatile private var cameraSessions: List<CameraSession> = emptyList()
    private val cameraIdToLens = mutableMapOf<String, Int>()

    private val cameraAvailabilityCallback =
        object : CameraManager.AvailabilityCallback() {
            override fun onCameraUnavailable(cameraId: String) {
                val facing =
                    try {
                        val cameraManager = getSystemService(CameraManager::class.java)
                        cameraManager?.getCameraCharacteristics(cameraId)?.get(CameraCharacteristics.LENS_FACING)
                    } catch (_: Exception) {
                        null
                    }
                if (facing != null) {
                    cameraIdToLens[cameraId] = facing
                    val session = CameraSession(lens = facing, openedAt = SystemClock.elapsedRealtime())
                    cameraSessions = (cameraSessions + session).takeLast(3)
                }
            }

            override fun onCameraAvailable(cameraId: String) {
                val facing = cameraIdToLens[cameraId] ?: return
                val now = SystemClock.elapsedRealtime()
                val index = cameraSessions.indexOfLast { it.lens == facing && it.closedAt == null }
                if (index != -1) {
                    val updated = cameraSessions.toMutableList()
                    updated[index] = updated[index].copy(closedAt = now)
                    cameraSessions = updated.toList()
                }
            }
        }

    private fun updateCameraLensTracking() {
        val prefs = getSharedPreferences("essentials_prefs", MODE_PRIVATE)
        val shouldTrack = prefs.getBoolean(SettingsRepository.KEY_BUTTON_REMAP_POWER_CAMERA_FLIP, false)
        val cameraManager = getSystemService(CameraManager::class.java) ?: return
        if (shouldTrack && !isCameraCallbackRegistered) {
            try {
                cameraManager.registerAvailabilityCallback(cameraAvailabilityCallback, uiHandler)
                isCameraCallbackRegistered = true
            } catch (_: Exception) {
            }
        } else if (!shouldTrack && isCameraCallbackRegistered) {
            try {
                cameraManager.unregisterAvailabilityCallback(cameraAvailabilityCallback)
            } catch (_: Exception) {
            }
            isCameraCallbackRegistered = false
            cameraSessions = emptyList()
            cameraIdToLens.clear()
        }
    }

    private val prefs by lazy { getSharedPreferences("essentials_prefs", MODE_PRIVATE) }

    fun invalidateBypassCache() {
        if (::pocketModeHandler.isInitialized && ::appFlowHandler.isInitialized) {
            pocketModeHandler.invalidateBypassCache(appFlowHandler.currentPackage)
        }
    }

    private fun updatePocketModePrefs() {
        if (::pocketModeHandler.isInitialized) {
            pocketModeHandler.updatePocketModePrefs()
        }
        invalidateBypassCache()
    }

    @Volatile private var playingMediaPackages: Set<String> = emptySet()

    @Volatile private var mediaSessionRefreshAt = 0L
    private val mediaSessionExecutor = java.util.concurrent.Executors.newSingleThreadExecutor()

    private fun hasActiveMediaSession(packageName: String): Boolean {
        val now = android.os.SystemClock.elapsedRealtime()
        if (now - mediaSessionRefreshAt > 2000L) {
            mediaSessionRefreshAt = now
            mediaSessionExecutor.execute {
                playingMediaPackages =
                    try {
                        val msm = getSystemService(MEDIA_SESSION_SERVICE) as MediaSessionManager
                        val componentName =
                            android.content.ComponentName(this, NotificationListener::class.java)
                        msm
                            .getActiveSessions(componentName)
                            .filter { it.playbackState?.state == android.media.session.PlaybackState.STATE_PLAYING }
                            .map { it.packageName }
                            .toSet()
                    } catch (e: Exception) {
                        emptySet()
                    }
            }
        }
        return packageName in playingMediaPackages
    }

    private fun updatePocketModeExcludedAppsSet() {
        if (::pocketModeHandler.isInitialized) {
            pocketModeHandler.updatePocketModeExcludedAppsSet()
        }
        invalidateBypassCache()
    }

    private var screenReceiver: BroadcastReceiver? = null

    // Freeze Logic
    private val freezeHandler = Handler(Looper.getMainLooper())
    private val freezeRunnable =
        Runnable {
            FreezeManager.freezeAll(this)
        }

    // Pocket Detection
    private val pocketFlashlightHandler = Handler(Looper.getMainLooper())
    private val pocketFlashlightRunnable = Runnable {
        // Re-check at fire time — guards against external torch-off between scheduling and firing
        if (::pocketModeHandler.isInitialized && pocketModeHandler.flashlightPocketTurnOffEnabled && flashlightHandler.isProximityBlocked && flashlightHandler.isTorchOn) {
            flashlightHandler.toggleFlashlight()
        }
    }

    private fun schedulePocketFlashlightTurnOff() {
        pocketFlashlightHandler.removeCallbacks(pocketFlashlightRunnable)
        pocketFlashlightHandler.postDelayed(pocketFlashlightRunnable, 1500L)
    }

    private fun cancelPocketFlashlightTurnOff() {
        pocketFlashlightHandler.removeCallbacks(pocketFlashlightRunnable)
    }

    private fun updateProximitySensorRegistration() {
        val flashlightNeedsProximity =
            ::pocketModeHandler.isInitialized && pocketModeHandler.flashlightPocketTurnOffEnabled && flashlightHandler.isTorchOn

        val shouldRegister = isProximityRegisteredForPocket || flashlightNeedsProximity

        if (shouldRegister) {
            if (!isProximityRegistered) {
                if (proximitySensor == null) {
                    proximitySensor = sensorManager.getDefaultSensor(Sensor.TYPE_PROXIMITY)
                }
                proximitySensor?.let {
                    sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_NORMAL)
                    isProximityRegistered = true
                    android.util.Log.d("ScreenOffService", "Registered proximity sensor listener")
                }
            }
        } else {
            if (isProximityRegistered) {
                proximitySensor?.let {
                    sensorManager.unregisterListener(this, it)
                }
                isProximityRegistered = false
                android.util.Log.d("ScreenOffService", "Unregistered proximity sensor listener")
            }
        }
    }

    fun updateFlashlightProximityRegistration() {
        updateProximitySensorRegistration()
    }

    private val preferenceChangeListener =
        android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == SettingsRepository.KEY_DEBUG_UI_MARGIN_OVERLAY) {
                statusBarSectionsDebugHandler.start()
            } else if (key == SettingsRepository.KEY_ISLAND_HIDE_LIVE_UPDATES) {
                LiveUpdateSnoozer.onSettingChanged()
            } else if (key == "circle_to_search_gesture_enabled" ||
                key == "circle_to_search_gesture_height" ||
                key == "circle_to_search_gesture_width" ||
                key == "circle_to_search_preview_enabled" ||
                key == SettingsRepository.KEY_CIRCLE_TO_SEARCH_HIDE_ON_SHADE
            ) {
                updateOmniOverlay()
            } else if (key == "smart_wifi_enabled" ||
                key == "smart_data_enabled" ||
                key == "battery_percent_mode" ||
                key?.startsWith(
                    "icon_",
                ) == true
            ) {
                statusBarIconHandler.updateAll()
            } else if (key == "pocket_mode_enabled" || key == "pocket_mode_use_light_sensor" || key == "pocket_mode_trigger_delay" || key == "pocket_mode_lock_screen_only" || key == "flashlight_pocket_turn_off_enabled") {
                updatePocketModePrefs()
                updatePocketModeSensors()
                ServiceUtils.startRequiredServices(this)
            } else if (key == "pocket_mode_excluded_apps") {
                updatePocketModeExcludedAppsSet()
                ServiceUtils.startRequiredServices(this)
            } else if (key == SettingsRepository.KEY_SMART_PIXELS_ENABLED ||
                key == SettingsRepository.KEY_SMART_PIXELS_INTENSITY ||
                key == SettingsRepository.KEY_SMART_PIXELS_DISABLE_ON_CAST
            ) {
                smartPixelsHandler.updateState()
            } else if (key == SettingsRepository.KEY_AOD_WALLPAPER_ENABLED ||
                key == SettingsRepository.KEY_AOD_WALLPAPER_OPACITY ||
                key == SettingsRepository.KEY_AOD_WALLPAPER_TIMEOUT ||
                key == SettingsRepository.KEY_AOD_WALLPAPER_CUSTOM_TIMEOUT ||
                key == SettingsRepository.KEY_AOD_WALLPAPER_BLUR ||
                key == SettingsRepository.KEY_AOD_WALLPAPER_VIGNETTE ||
                key == SettingsRepository.KEY_AOD_WALLPAPER_BLACK_THRESHOLD ||
                key == SettingsRepository.KEY_AOD_WALLPAPER_CUSTOM_IMAGE ||
                key == SettingsRepository.KEY_AOD_WALLPAPER_CUSTOM_IMAGE_VERSION ||
                key == SettingsRepository.KEY_AOD_WALLPAPER_COMPAT ||
                key == SettingsRepository.KEY_AOD_WALLPAPER_USE_ALBUM_ART ||
                key == SettingsRepository.KEY_AOD_WALLPAPER_KEEP_ON_MEDIA ||
                key == SettingsRepository.KEY_AOD_WALLPAPER_USE_DAILY_LIVE ||
                key == SettingsRepository.KEY_AOD_WALLPAPER_EXTENDED_MEDIA ||
                key == SettingsRepository.KEY_AOD_WALLPAPER_EXTENDED_APP_ICON ||
                key == SettingsRepository.KEY_AOD_WALLPAPER_EXTENDED_TEXT_SCALE ||
                key == SettingsRepository.KEY_AOD_WALLPAPER_MEDIA_EXCLUDED_APPS
            ) {
                if (key == SettingsRepository.KEY_AOD_WALLPAPER_CUSTOM_IMAGE ||
                    key == SettingsRepository.KEY_AOD_WALLPAPER_CUSTOM_IMAGE_VERSION ||
                    key == SettingsRepository.KEY_AOD_WALLPAPER_USE_DAILY_LIVE
                ) {
                    aodWallpaperOverlayHandler.invalidateWallpaperCache()
                }
                aodWallpaperOverlayHandler.updateState()
                if (key == SettingsRepository.KEY_AOD_WALLPAPER_MEDIA_EXCLUDED_APPS) {
                    duoOverlayHandler.updateState()
                    statusGlanceHandler.updateState()
                }
            } else if (key == SettingsRepository.KEY_WALLPAPER_ALBUM_ART_LOCK ||
                key == SettingsRepository.KEY_WALLPAPER_MEDIA_EXCLUDED_APPS
            ) {
                lockWallpaperAlbumArtHandler.updateState()
            } else if (key?.startsWith("duo_") == true ||
                key == SettingsRepository.KEY_DUO_ENABLED ||
                key == SettingsRepository.KEY_ISLAND_ENABLED ||
                key == SettingsRepository.KEY_ISLAND_DISMISSIBLE ||
                key == SettingsRepository.KEY_ENABLE_UNSUPPORTED_FEATURES
            ) {
                duoOverlayHandler.updateState()
            } else if (key == SettingsRepository.KEY_ISLAND_SUPPRESS_SYSTEM_HEADS_UP) {
                SettingsRepository(this).applyHeadsUpSuppression()
            } else if (key?.startsWith("status_glance_") == true ||
                key == SettingsRepository.KEY_STATUS_GLANCE_ENABLED ||
                key == SettingsRepository.KEY_STATUS_GLANCE_USE_AUTO_DETECT ||
                key == SettingsRepository.KEY_STATUS_GLANCE_OFFSET_X ||
                key == SettingsRepository.KEY_STATUS_GLANCE_OFFSET_Y ||
                key == SettingsRepository.KEY_STATUS_GLANCE_MAX_WIDTH ||
                key == SettingsRepository.KEY_STATUS_GLANCE_FONT_SIZE ||
                key == SettingsRepository.KEY_STATUS_GLANCE_SHOW_FLASHLIGHT ||
                key == SettingsRepository.KEY_STATUS_GLANCE_SHOW_CALENDAR ||
                key == SettingsRepository.KEY_STATUS_GLANCE_SHOW_MEDIA ||
                key == SettingsRepository.KEY_STATUS_GLANCE_SHOW_TIME ||
                key == SettingsRepository.KEY_STATUS_GLANCE_BACKGROUND_PILL ||
                key == SettingsRepository.KEY_STATUS_GLANCE_ALBUM_ART_COLORS ||
                key == SettingsRepository.KEY_STATUS_GLANCE_HIDE_WHEN_FULLSCREEN ||
                key == SettingsRepository.KEY_STATUS_GLANCE_HIDE_IN_QUICK_SETTINGS ||
                key == SettingsRepository.KEY_STATUS_GLANCE_HIDE_WHEN_LOCKED
            ) {
                statusGlanceHandler.updateState()
            } else if (key == SettingsRepository.KEY_LOCKSCREEN_SHORTCUTS_ENABLED ||
                key == SettingsRepository.KEY_LOCKSCREEN_SHORTCUT_LEFT_ACTIONS ||
                key == SettingsRepository.KEY_LOCKSCREEN_SHORTCUT_RIGHT_ACTIONS
            ) {
                lockscreenShortcutsHandler.updateState()
            } else if (key == SettingsRepository.KEY_TEXT_SNIPPETS_ENABLED) {
                updateSnippetTextListening()
            } else if (key == SettingsRepository.KEY_APP_VOLUME_ENABLED ||
                key == SettingsRepository.KEY_APP_VOLUME_LEVELS
            ) {
                AppVolumeController.updateState(this)
            } else if (key == SettingsRepository.KEY_DOUBLE_TAP_TO_SLEEP_ENABLED ||
                key == SettingsRepository.KEY_DOUBLE_TAP_TO_SLEEP_VIBRATE ||
                key == SettingsRepository.KEY_DOUBLE_TAP_TO_SLEEP_ON_HOME ||
                key == SettingsRepository.KEY_DOUBLE_TAP_TO_SLEEP_ON_LOCKSCREEN ||
                key == SettingsRepository.KEY_DOUBLE_TAP_TO_SLEEP_TIMEOUT ||
                key == SettingsRepository.KEY_DOUBLE_TAP_TO_SLEEP_FLICKER_PROTECTION
            ) {
                doubleTapToSleepHandler.updateState()
            } else if (key == SettingsRepository.KEY_RECENTS_CLEAR_ALL_ENABLED) {
                recentsClearAllHandler.updateState()
            } else if (key == "button_remap_enabled" ||
                key == "button_remap_use_shizuku" ||
                key == SettingsRepository.KEY_BUTTON_REMAP_POWER_HOLD_CHOICE_OFF ||
                key == SettingsRepository.KEY_BUTTON_REMAP_POWER_HOLD_CHOICE_ON ||
                key == SettingsRepository.KEY_BUTTON_REMAP_POWER_CAMERA_FLIP
            ) {
                updateCameraLensTracking()
                updateInputEventListener()
            }
        }

    override fun onCreate() {
        super.onCreate()
        instance = this

        flashlightHandler = FlashlightHandler(this, serviceScope)
        notificationLightingHandler = NotificationLightingHandler(this)
        volumeStepsHandler = VolumeStepsHandler(this)
        buttonRemapHandler =
            ButtonRemapHandler(
                this,
                flashlightHandler,
                volumeStepsHandler,
                cameraSessions = { cameraSessions },
            )
        appFlowHandler = AppFlowHandler.getInstance(this)
        ambientGlanceHandler = AmbientGlanceHandler(this)
        aodForceTurnOffHandler = AodForceTurnOffHandler(this)
        aodWallpaperOverlayHandler = AodWallpaperOverlayHandler(this)
        lockWallpaperAlbumArtHandler = LockWallpaperAlbumArtHandler(this)
        lockWallpaperAlbumArtHandler.onLockWallpaperRestored = { aodWallpaperOverlayHandler.invalidateWallpaperCache() }
        omniGestureOverlayHandler = OmniGestureOverlayHandler(this)
        statusBarIconHandler = StatusBarIconHandler(this)
        pocketModeHandler = PocketModeHandler(this)
        faceUnlockBrightnessHandler = FaceUnlockBrightnessHandler(this)
        smartPixelsHandler = SmartPixelsHandler(this)
        duoOverlayHandler = DuoOverlayHandler(this)
        islandOverlayHandler = IslandCoordinator(this)
        islandOverlayHandler.onVisibilityChanged = {
            LiveUpdateSnoozer.onIslandVisibility(this, it)
        }
        islandOverlayHandler.onCameraOccupiedChanged = { duoOverlayHandler.setIslandVisible(it) }
        duoOverlayHandler.openBrief = { islandOverlayHandler.openBrief() }
        islandOverlayHandler.onDismissedChanged = { duoOverlayHandler.setIslandDismissed(it) }
        duoOverlayHandler.showIsland = { islandOverlayHandler.showDismissed() }
        statusGlanceHandler = StatusGlanceHandler(this)
        statusBarSectionsDebugHandler = com.sameerasw.essentials.services.handlers.StatusBarSectionsDebugHandler(this)
        lockscreenShortcutsHandler = LockscreenShortcutsHandler(this, flashlightHandler)
        appVolumeOverlayHandler = AppVolumeOverlayHandler(this)
        screenshotShareCleanupHandler = ScreenshotShareCleanupHandler(this, serviceScope)
        screenshotAutoCleanHandler = ScreenshotAutoCleanHandler(this, serviceScope)
        snippetExpansionHandler = SnippetExpansionHandler(this)
        wallpaperDockHandler = WallpaperDockHandler(this)
        doubleTapToSleepHandler =
            DoubleTapToSleepHandler(
                service = this,
                currentPackageProvider = { appFlowHandler.currentPackage },
                isScreenOnProvider = { isScreenOn },
            )
        recentsClearAllHandler =
            RecentsClearAllHandler(
                service = this,
                onClearAllTriggered = { doubleTapToSleepHandler.suppressTaps(2500L) },
            )

        flashlightHandler.register()
        statusBarIconHandler.register()
        screenshotAutoCleanHandler.register()
        wallpaperDockHandler.start()
        smartPixelsHandler.init()
        duoOverlayHandler.init()
        statusGlanceHandler.init()
        lockWallpaperAlbumArtHandler.init()
        doubleTapToSleepHandler.init()
        recentsClearAllHandler.init()
        AppVolumeController.updateState(this)
        setupReceivers()
    }

    fun getActiveConsciousGateSession(): AppFlowHandler.ConsciousGateSession? =
        if (::appFlowHandler.isInitialized) appFlowHandler.getActiveConsciousGateSession() else null

    private fun setupReceivers() {
        screenReceiver =
            object : BroadcastReceiver() {
                override fun onReceive(
                    context: Context?,
                    intent: Intent?,
                ) {
                    when (intent?.action) {
                        Intent.ACTION_SCREEN_ON -> {
                            isScreenOn = true
                            isKeyguardLocked = keyguardManager.isKeyguardLocked
                            updateAccessibilityThrottling(true)
                            invalidateBypassCache()
                            doubleTapToSleepHandler.onScreenOn()
                            notificationLightingHandler.onScreenOn()
                            ambientGlanceHandler.dismissImmediately()
                            aodForceTurnOffHandler.removeOverlay()
                            aodWallpaperOverlayHandler.onScreenOn()
                            duoOverlayHandler.onScreenOn()
                            statusGlanceHandler.onScreenOn()
                            faceUnlockBrightnessHandler.onScreenOn()
                            lockscreenShortcutsHandler.onScreenOn()
                            islandOverlayHandler.updateState()
                            freezeHandler.removeCallbacks(freezeRunnable)
                            updateInputEventListener()
                            updateOmniOverlay()
                            updatePocketModeSensors()
                        }

                        Intent.ACTION_SCREEN_OFF -> {
                            isScreenOn = false
                            isKeyguardLocked = true
                            updateAccessibilityThrottling(false)
                            invalidateBypassCache()
                            doubleTapToSleepHandler.onScreenOff()
                            recentsClearAllHandler.onScreenOff()
                            volumeStepsHandler.stop()
                            screenshotShareCleanupHandler.onScreenOff()
                            statusGlanceHandler.setShadeExpanded(false)
                            islandOverlayHandler.setShadeExpanded(false)
                            duoOverlayHandler.setShadeExpanded(false)
                            shadeExpandedNow = false
                            appFlowHandler.clearAuthenticated()
                            appFlowHandler.clearConsciousGate()
                            scheduleFreeze()
                            updateInputEventListener()
                            ambientGlanceHandler.checkAndShowOnScreenOff()
                            aodWallpaperOverlayHandler.onScreenOff()
                            duoOverlayHandler.onScreenOff()
                            statusGlanceHandler.onScreenOff()
                            lockscreenShortcutsHandler.onScreenOff()
                            appVolumeOverlayHandler.onScreenOff()
                            omniGestureOverlayHandler.updateOverlay(false) // Always hide when screen is off
                            pocketModeHandler.onScreenOff()
                            faceUnlockBrightnessHandler.onScreenOff()
                            updatePocketModeSensors()
                        }

                        Intent.ACTION_USER_PRESENT -> {
                            isKeyguardLocked = false
                            invalidateBypassCache()
                            lastUnlockAt = android.os.SystemClock.elapsedRealtime()
                            windowHandler.removeCallbacks(shadeRecheckRunnable)
                            windowHandler.postDelayed(shadeRecheckRunnable, UNLOCK_SHADE_GRACE_MS + 100)
                            doubleTapToSleepHandler.onUserPresent()
                            faceUnlockBrightnessHandler.onUserPresent()
                            aodWallpaperOverlayHandler.onUserPresent()
                            statusGlanceHandler.onUserPresent()
                            lockscreenShortcutsHandler.onUserPresent()
                            duoOverlayHandler.onUserPresent()
                            islandOverlayHandler.updateState()
                            val currentApp = appFlowHandler.currentPackage
                            if (pocketModeHandler.pocketModeLockScreenOnly || isAppBypassedForPocketMode(currentApp)) {
                                pocketModeHandler.onScreenOff() // cancel pending timer + remove overlay + reset isBypassed
                            }
                            updateOmniOverlay()
                        }

                        "com.sameerasw.essentials.MEDIA_PLAYBACK_CHANGED" -> {
                            invalidateBypassCache()
                            val currentApp = appFlowHandler.currentPackage
                            if (isAppBypassedForPocketMode(currentApp)) {
                                pocketModeHandler.dismissForAppSwitch()
                            }
                        }

                        InputEventListenerService.ACTION_VOLUME_LONG_PRESSED -> {
                            buttonRemapHandler.handleExternalVolumeLongPress(intent)
                        }
                        "SHOW_AMBIENT_GLANCE",
                        "HIDE_AMBIENT_GLANCE_TEMPORARILY",
                        -> {
                            ambientGlanceHandler.handleIntent(intent)
                        }

                        "FORCE_TURN_OFF_AOD" -> {
                            aodForceTurnOffHandler.forceTurnOff()
                        }

                        "CONSCIOUS_GATE_CONFIRMED" -> {
                            intent?.getStringExtra("package_name")?.let { appFlowHandler.onConsciousGateConfirmed(it) }
                            islandOverlayHandler.updateConsciousGateState()
                        }

                        "CONSCIOUS_GATE_CLOSED" -> {
                            intent?.getStringExtra("package_name")?.let { appFlowHandler.onConsciousGateClosed(it) }
                            islandOverlayHandler.updateConsciousGateState()
                        }

                        @Suppress("DEPRECATION")
                        Intent.ACTION_CLOSE_SYSTEM_DIALOGS -> {
                            if (intent?.getStringExtra("reason") == "recentapps") {
                                recentsClearAllHandler.onRecentAppsBroadcast()
                            }
                        }

                        FlashlightActionReceiver.ACTION_TOGGLE,
                        FlashlightActionReceiver.ACTION_OFF,
                        FlashlightActionReceiver.ACTION_SET_INTENSITY,
                        FlashlightActionReceiver.ACTION_INCREASE,
                        FlashlightActionReceiver.ACTION_DECREASE,
                        -> {
                            flashlightHandler.handleIntent(intent)
                        }
                    }
                }
            }

        val filter =
            IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_ON)
                addAction(Intent.ACTION_SCREEN_OFF)
                @Suppress("DEPRECATION")
                addAction(Intent.ACTION_CLOSE_SYSTEM_DIALOGS)
                addAction("com.sameerasw.essentials.MEDIA_PLAYBACK_CHANGED")
                addAction("SHOW_AMBIENT_GLANCE")
                addAction("HIDE_AMBIENT_GLANCE_TEMPORARILY")
                addAction("FORCE_TURN_OFF_AOD")
                addAction("CONSCIOUS_GATE_CONFIRMED")
                addAction("CONSCIOUS_GATE_CLOSED")
                addAction(FlashlightActionReceiver.ACTION_TOGGLE)
                addAction(FlashlightActionReceiver.ACTION_OFF)
                addAction(FlashlightActionReceiver.ACTION_SET_INTENSITY)
                addAction(FlashlightActionReceiver.ACTION_INCREASE)
                addAction(FlashlightActionReceiver.ACTION_DECREASE)
            }
        ContextCompat.registerReceiver(this, screenReceiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        ContextCompat.registerReceiver(
            this,
            screenReceiver,
            IntentFilter(Intent.ACTION_USER_PRESENT),
            ContextCompat.RECEIVER_EXPORTED,
        )
        registerReceiver(
            remapReceiver,
            IntentFilter().apply {
                addAction(InputEventListenerService.ACTION_VOLUME_LONG_PRESSED)
                addAction(InputEventListenerService.ACTION_POWER_GESTURE)
            },
            RECEIVER_NOT_EXPORTED,
        )

        prefs.registerOnSharedPreferenceChangeListener(preferenceChangeListener)

        val powerManager = getSystemService(POWER_SERVICE) as? android.os.PowerManager
        isScreenOn = powerManager?.isInteractive ?: true
        isKeyguardLocked = keyguardManager.isKeyguardLocked

        updatePocketModePrefs()
        updatePocketModeExcludedAppsSet()
        updatePocketModeSensors()
        updateInputEventListener()
        updateCameraLensTracking()
    }

    private fun scheduleFreeze() {
        val isFreezeWhenLockedEnabled = prefs.getBoolean("freeze_when_locked_enabled", false)

        if (isFreezeWhenLockedEnabled) {
            val delayIndex = prefs.getInt("freeze_lock_delay_index", 1)
            val delayMs =
                when (delayIndex) {
                    0 -> 0L // Immediately
                    1 -> 60_000L // 1 minute
                    2 -> 300_000L // 5 minutes
                    3 -> 900_000L // 15 minutes
                    else -> -1L // Never
                }

            if (delayMs >= 0) {
                freezeHandler.removeCallbacks(freezeRunnable)
                freezeHandler.postDelayed(freezeRunnable, delayMs)
            }
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        isA11yConnected = true
        serviceInfo =
            serviceInfo.apply {
                flags = flags or
                    AccessibilityServiceInfo.FLAG_REQUEST_FILTER_KEY_EVENTS or
                    AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
            }
        updateSnippetTextListening()
        wallpaperDockHandler.updateEventSubscription()

        // If ShutUp had muted accessibility (by blanking enabled_accessibility_services) and
        // the service was killed and then restarted by the OS after restore, the in-memory
        // flags may still be true from a prior partial restore. Clear them here so that
        // Duo, AppFlowHandler, and AppDetectionService all resume normal event routing.
        // Only reset if no ShutUp backup is currently pending (i.e. restore is done / not active).
        val repo = SettingsRepository(this)
        if (ShutUpManager.isAccessibilityMuted &&
            repo.getShutUpOriginalSettings().isEmpty()
        ) {
            ShutUpManager.isAccessibilityMuted = false
            ShutUpManager.settingsCurrentlyApplied = false
            android.util.Log.d("ScreenOffService", "onServiceConnected: cleared stale ShutUp mute flags")
        }
        updateOmniOverlay()
        com.sameerasw.essentials.island.service.SharedOverlayWindow.revalidate()
        duoOverlayHandler.restart()
        statusGlanceHandler.restart()
        islandOverlayHandler.restart()
        statusBarSectionsDebugHandler.start()
        doubleTapToSleepHandler.updateLauncherPackage()
        doubleTapToSleepHandler.updateState()
        updateAccessibilityThrottling(isScreenOn)
        Shizuku.addBinderReceivedListenerSticky(shizukuBinderListener)
        restartInputEventListenerIfScreenOff()
    }

    private fun updateAccessibilityThrottling(screenOn: Boolean) {
        if (!isA11yConnected) return
        try {
            val info = serviceInfo ?: return
            info.notificationTimeout = if (screenOn) 50L else 5000L
            serviceInfo = info
        } catch (_: Exception) {
        }
    }

    private val shizukuBinderListener =
        Shizuku.OnBinderReceivedListener { restartInputEventListenerIfScreenOff() }

    private fun restartInputEventListenerIfScreenOff() {
        val interactive =
            try {
                (getSystemService(POWER_SERVICE) as android.os.PowerManager).isInteractive
            } catch (_: Exception) {
                true
            }
        if (!interactive) startInputEventListenerIfEnabled() else updateInputEventListener()
    }

    private fun updateOmniOverlay() {
        val isGestureEnabled = prefs.getBoolean("circle_to_search_gesture_enabled", false)
        val height =
            try {
                prefs.getFloat("circle_to_search_gesture_height", 48f)
            } catch (e: Exception) {
                48f
            }
        val width =
            try {
                prefs.getFloat("circle_to_search_gesture_width", 240f)
            } catch (e: Exception) {
                240f
            }
        val isPreview = prefs.getBoolean("circle_to_search_preview_enabled", false)
        val hiddenByShade = shadeExpandedNow && prefs.getBoolean(SettingsRepository.KEY_CIRCLE_TO_SEARCH_HIDE_ON_SHADE, false)
        val shouldShow = isGestureEnabled && isScreenOn && !keyguardManager.isKeyguardLocked && !hiddenByShade
        omniGestureOverlayHandler.updateOverlay(shouldShow, height, width, isPreview)
    }

    private fun updateSnippetTextListening() {
        val info = serviceInfo ?: return
        val enabled = SettingsRepository(this).isTextSnippetsEnabled()
        val target =
            if (enabled) {
                info.eventTypes or AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED
            } else {
                info.eventTypes and AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED.inv()
            }
        if (info.eventTypes != target) {
            info.eventTypes = target
            serviceInfo = info
        }
    }

    override fun onDestroy() {
        Shizuku.removeBinderReceivedListener(shizukuBinderListener)
        mediaSessionExecutor.shutdown()
        try {
            unregisterReceiver(screenReceiver)
        } catch (_: Exception) {
        }
        try {
            unregisterReceiver(remapReceiver)
        } catch (_: Exception) {
        }
        LiveUpdateSnoozer.release()
        volumeStepsHandler.stop()
        AppVolumeController.stop()
        flashlightHandler.unregister()
        notificationLightingHandler.removeOverlay()
        ambientGlanceHandler.removeOverlay()
        aodForceTurnOffHandler.removeOverlay()
        aodWallpaperOverlayHandler.removeOverlay()
        lockWallpaperAlbumArtHandler.destroy()
        pocketModeHandler.removeOverlay()
        faceUnlockBrightnessHandler.onDestroy()
        buttonRemapHandler.isVolumeDialogVisible = false
        omniGestureOverlayHandler.removeOverlay()
        smartPixelsHandler.destroy()
        duoOverlayHandler.destroy()
        islandOverlayHandler.onDestroy()
        statusGlanceHandler.destroy()
        lockscreenShortcutsHandler.onDestroy()
        appVolumeOverlayHandler.onDestroy()
        statusBarSectionsDebugHandler.destroy()
        statusBarIconHandler.unregister()
        screenshotAutoCleanHandler.unregister()
        wallpaperDockHandler.destroy()
        doubleTapToSleepHandler.onDestroy()
        recentsClearAllHandler.onDestroy()
        stopInputEventListener()
        cancelPocketFlashlightTurnOff()
        if (isProximityRegistered) {
            proximitySensor?.let {
                sensorManager.unregisterListener(this, it)
            }
            isProximityRegistered = false
        }
        if (isLightSensorRegistered) {
            lightSensor?.let {
                sensorManager.unregisterListener(this, it)
            }
            isLightSensorRegistered = false
        }
        if (isCameraCallbackRegistered) {
            try {
                getSystemService(CameraManager::class.java)?.unregisterAvailabilityCallback(cameraAvailabilityCallback)
            } catch (_: Exception) {
            }
            isCameraCallbackRegistered = false
            cameraSessions = emptyList()
            cameraIdToLens.clear()
        }
        windowHandler.removeCallbacksAndMessages(null)
        windowThread.quitSafely()
        serviceScope.cancel()
        prefs.unregisterOnSharedPreferenceChangeListener(preferenceChangeListener)
        if (!AppDetectionService.isRunning) {
            try {
                appFlowHandler.destroy()
            } catch (_: Exception) {
            }
        }
        if (instance === this) instance = null
        super.onDestroy()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return

        if (event.eventType == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED) {
            wallpaperDockHandler.onContentChanged(event)
            return
        }

        val trustsEventPackage = event.eventType != AccessibilityEvent.TYPE_WINDOWS_CHANGED
        val detectedPackage = if (trustsEventPackage) event.packageName?.toString() else null
        if (detectedPackage == null || detectedPackage == "android") {
            resolveActivePackageAsync()
        } else {
            applyDetectedPackage(detectedPackage)
        }

        if (event.eventType == AccessibilityEvent.TYPE_VIEW_CLICKED) {
            screenshotShareCleanupHandler.onViewClicked(event, appFlowHandler.currentPackage)
        }

        if (event.eventType == AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED) {
            snippetExpansionHandler.onTextChanged(event)
        }

        // Jamworks K-flag equivalent: pulse the DT2S debounce on user-interaction events so
        // lockscreen sleep is refused while the keyguard is churning (e.g. AOD tap-pulse wake).
        // Jamworks pulses on eventType 4096 (VIEW_SCROLLED) and 1 (VIEW_CLICKED).
        if (doubleTapToSleepHandler.isListeningForTaps &&
            (event.eventType == AccessibilityEvent.TYPE_VIEW_CLICKED ||
                event.eventType == AccessibilityEvent.TYPE_VIEW_SCROLLED)
        ) {
            doubleTapToSleepHandler.onAccessibilityEventPulse()
        }

        recentsClearAllHandler.onAccessibilityEvent(event)

        if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED ||
            event.eventType == AccessibilityEvent.TYPE_WINDOWS_CHANGED
        ) {
            requestWindowScan()
            windowHandler.removeCallbacks(shadeRecheckRunnable)
            windowHandler.postDelayed(shadeRecheckRunnable, 300)
            faceUnlockBrightnessHandler.onWindowsChanged()
            lockscreenShortcutsHandler.onWindowsChanged()
            appVolumeOverlayHandler.onWindowsChanged()
            statusBarSectionsDebugHandler.onWindowsChanged()
            wallpaperDockHandler.onWindowsChanged()
        }
    }

    private fun applyDetectedPackage(detectedPackage: String) {
        appFlowHandler.onPackageChanged(detectedPackage)
        screenshotShareCleanupHandler.onForegroundPackage(appFlowHandler.currentPackage)
        duoOverlayHandler.onForegroundPackage(appFlowHandler.currentPackage)
        islandOverlayHandler.onForegroundPackage(detectedPackage)
        islandOverlayHandler.updateConsciousGateState()
        doubleTapToSleepHandler.onForegroundPackageChanged(detectedPackage)
    }

    private val isResolvingPackage = AtomicBoolean(false)

    private fun resolveActivePackageAsync() {
        if (!isResolvingPackage.compareAndSet(false, true)) return
        serviceScope.launch {
            try {
                val activePkg =
                    withContext(Dispatchers.Default) {
                        try {
                            windows
                                ?.firstOrNull { it.type == android.view.accessibility.AccessibilityWindowInfo.TYPE_APPLICATION && it.isFocused }
                                ?.root?.packageName?.toString()
                                ?: rootInActiveWindow?.packageName?.toString()
                                ?: windows?.firstOrNull { it.isFocused }?.root?.packageName?.toString()
                        } catch (_: Exception) {
                            null
                        }
                    }
                if (activePkg != null) applyDetectedPackage(activePkg)
            } finally {
                isResolvingPackage.set(false)
            }
        }
    }

    private val windowThread = HandlerThread("essentials-windows").apply { start() }
    private val windowHandler = Handler(windowThread.looper)
    private val uiHandler = Handler(Looper.getMainLooper())
    private val windowScanQueued = AtomicBoolean(false)
    private val shadeRecheckRunnable = Runnable { requestWindowScan() }

    @Volatile
    private var lastUnlockAt = 0L
    private var shadeExpandedNow = false

    // Window queries are binder calls, so they run on their own thread, once per burst of events, and only the results hop to main
    private fun requestWindowScan() {
        if (windowScanQueued.compareAndSet(false, true)) windowHandler.post(windowScanRunnable)
    }

    private val windowScanRunnable = Runnable {
        windowScanQueued.set(false)
        val snapshot = try {
            windows
        } catch (_: Exception) {
            null
        }
        val fullscreen = fullscreenOf(snapshot)
        val shadeExpanded = try {
            isScreenOn && !keyguardManager.isKeyguardLocked &&
                android.os.SystemClock.elapsedRealtime() - lastUnlockAt > UNLOCK_SHADE_GRACE_MS &&
                isShadeWindowVisible(snapshot)
        } catch (_: Exception) {
            false
        }
        val volumeDialogVisible = try {
            val prefs = getSharedPreferences("essentials_prefs", MODE_PRIVATE)
            prefs.getBoolean("button_remap_pause_on_volume_dialog", true) &&
                snapshot?.any(VolumePanelDetector::isVolumePanel) == true
        } catch (_: Exception) {
            false
        }
        uiHandler.post {
            fullscreen?.let {
                duoOverlayHandler.setFullscreen(it)
                statusGlanceHandler.setFullscreen(it)
                islandOverlayHandler.setFullscreen(it)
            }
            statusGlanceHandler.setShadeExpanded(shadeExpanded)
            islandOverlayHandler.setShadeExpanded(shadeExpanded)
            duoOverlayHandler.setShadeExpanded(shadeExpanded)
            if (shadeExpandedNow != shadeExpanded) {
                shadeExpandedNow = shadeExpanded
                updateOmniOverlay()
            }
            buttonRemapHandler.isVolumeDialogVisible = volumeDialogVisible
            appVolumeOverlayHandler.onWindowsChanged()
        }
    }

    private fun isShadeWindowVisible(currentWindows: List<android.view.accessibility.AccessibilityWindowInfo>?): Boolean {
        if (currentWindows.isNullOrEmpty()) return false
        val screenHeight = resources.displayMetrics.heightPixels
        val bounds = android.graphics.Rect()
        return currentWindows.any { window ->
            if (window.type != android.view.accessibility.AccessibilityWindowInfo.TYPE_SYSTEM) return@any false
            val title = window.title?.toString().orEmpty()
            if (VolumePanelDetector.isVolumePanel(window)) return@any false
            val titled = SHADE_WINDOW_TITLES.any { title.contains(it, ignoreCase = true) }
            window.getBoundsInScreen(bounds)
            bounds.height() >= screenHeight * (if (titled) 0.2f else 0.4f) &&
                (titled || !BubbleWindowDetector.isBubbleWindow(window))
        }
    }

    private fun fullscreenOf(currentWindows: List<android.view.accessibility.AccessibilityWindowInfo>?): Boolean? {
        if (currentWindows.isNullOrEmpty()) return null
        return try {
            val hasStatusBar = currentWindows.any { window ->
                if (window.type != android.view.accessibility.AccessibilityWindowInfo.TYPE_SYSTEM) return@any false
                val pkg = window.root?.packageName?.toString()
                val title = window.title?.toString().orEmpty()
                when {
                    pkg != null && pkg != "com.android.systemui" -> false
                    pkg == "com.android.systemui" -> true
                    else -> title.contains("StatusBar", ignoreCase = true) ||
                        title.contains("NavigationBar", ignoreCase = true)
                }
            }
            val appWindow = currentWindows.firstOrNull { it.type == android.view.accessibility.AccessibilityWindowInfo.TYPE_APPLICATION && it.isFocused }
                ?: currentWindows.firstOrNull { it.type == android.view.accessibility.AccessibilityWindowInfo.TYPE_APPLICATION }
                ?: return null
            val outBounds = android.graphics.Rect()
            appWindow.getBoundsInScreen(outBounds)
            val displayMetrics = resources.displayMetrics
            val isCoveringFullDisplay = outBounds.width() >= displayMetrics.widthPixels &&
                outBounds.height() >= displayMetrics.heightPixels
            isCoveringFullDisplay && !hasStatusBar
        } catch (_: Exception) {
            null
        }
    }

    override fun onInterrupt() {
        if (::volumeStepsHandler.isInitialized) volumeStepsHandler.stop()
    }

    fun isAppBypassedForPocketMode(packageName: String?): Boolean {
        if (!::pocketModeHandler.isInitialized) return false
        return pocketModeHandler.isAppBypassed(packageName, isKeyguardLocked)
    }

    fun dismissPocketMode() {
        pocketModeHandler.dismissForAppSwitch()
    }

    private fun updatePocketModeSensors() {
        if (!::pocketModeHandler.isInitialized) return
        val shouldRegisterLight = pocketModeHandler.pocketModeEnabled && pocketModeHandler.pocketModeUseLightSensor && isScreenOn
        val shouldRegisterProximity = pocketModeHandler.pocketModeEnabled && isScreenOn

        if (shouldRegisterLight) {
            if (lightSensor == null) {
                lightSensor = sensorManager.getDefaultSensor(Sensor.TYPE_LIGHT)
            }
            if (lightSensor != null && !isLightSensorRegistered) {
                sensorManager.registerListener(this, lightSensor, SensorManager.SENSOR_DELAY_NORMAL)
                isLightSensorRegistered = true
                android.util.Log.d("ScreenOffService", "Registered light sensor for pocket mode")
            }
        } else {
            if (isLightSensorRegistered) {
                lightSensor?.let {
                    sensorManager.unregisterListener(this, it)
                }
                isLightSensorRegistered = false
                android.util.Log.d("ScreenOffService", "Unregistered light sensor for pocket mode")
            }
            lightSensorLux = 100f
        }

        isProximityRegisteredForPocket = shouldRegisterProximity

        updateProximitySensorRegistration()
    }

    override fun onSensorChanged(event: SensorEvent?) {
        if (event == null || !::pocketModeHandler.isInitialized) return
        if (event.sensor.type == Sensor.TYPE_LIGHT) {
            lightSensorLux = event.values[0]
            if (pocketModeHandler.pocketModeEnabled && !pocketModeHandler.isBypassed) {
                val currentApp = appFlowHandler.currentPackage
                val shouldBypass = isAppBypassedForPocketMode(currentApp)
                if (shouldBypass) {
                    pocketModeHandler.dismissForAppSwitch()
                } else {
                    pocketModeHandler.onProximityChanged(
                        isBlocked = flashlightHandler.isProximityBlocked,
                        isLightDark = lightSensorLux <= 3f,
                        useLightSensor = pocketModeHandler.pocketModeUseLightSensor,
                        triggerDelayMs = pocketModeHandler.pocketModeTriggerDelayMs,
                    )
                }
            }
        } else if (event.sensor.type == Sensor.TYPE_PROXIMITY) {
            val distance = event.values[0]
            val maxRange = event.sensor.maximumRange
            val isBlocked = distance < maxRange && distance < 5f

            flashlightHandler.isProximityBlocked = isBlocked

            if (pocketModeHandler.flashlightPocketTurnOffEnabled && isBlocked && flashlightHandler.isTorchOn) {
                schedulePocketFlashlightTurnOff()
            } else {
                cancelPocketFlashlightTurnOff()
            }

            if (pocketModeHandler.pocketModeEnabled && !pocketModeHandler.isBypassed) {
                val currentApp = appFlowHandler.currentPackage
                val shouldBypass = isAppBypassedForPocketMode(currentApp)
                if (shouldBypass) {
                    pocketModeHandler.dismissForAppSwitch()
                } else {
                    pocketModeHandler.onProximityChanged(
                        isBlocked = isBlocked,
                        isLightDark = lightSensorLux <= 3f,
                        useLightSensor = pocketModeHandler.pocketModeUseLightSensor,
                        triggerDelayMs = pocketModeHandler.pocketModeTriggerDelayMs,
                    )
                }
            }
        }
    }

    override fun onAccuracyChanged(
        sensor: Sensor?,
        accuracy: Int,
    ) {}

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        updateOmniOverlay() // Force refresh overlay on rotation
        duoOverlayHandler.onConfigurationChanged(newConfig)
        islandOverlayHandler.onConfigurationChanged()
        statusGlanceHandler.onConfigurationChanged(newConfig)
        ambientGlanceHandler.onConfigurationChanged()
        faceUnlockBrightnessHandler.onConfigurationChanged()
        lockscreenShortcutsHandler.onConfigurationChanged()
        invalidateBypassCache()
        val currentApp = appFlowHandler.currentPackage
        if (isAppBypassedForPocketMode(currentApp)) {
            pocketModeHandler.dismissForAppSwitch()
        }
    }

    override fun onKeyEvent(event: KeyEvent): Boolean {
        val keyCode = event.keyCode
        val isVolumeKey =
            keyCode == KeyEvent.KEYCODE_VOLUME_UP || keyCode == KeyEvent.KEYCODE_VOLUME_DOWN

        if (isVolumeKey) {
            if (pocketModeHandler.isOverlayVisible) {
                if (event.action == KeyEvent.ACTION_DOWN) {
                    pocketModeHandler.isBypassed = true
                    pocketModeHandler.removeOverlay()
                }
                return true
            }
            // Bypass logic for Camera apps to resolve conflicts with shutter/zoom functions
            val foregroundPackage = appFlowHandler.currentPackage
            if (appFlowHandler.isCameraApp(foregroundPackage)) {
                return false
            }
        }

        val handled = buttonRemapHandler.onKeyEvent(event)
        if (handled) {
            return true
        }

        if (isVolumeKey) {
            val powerManager = getSystemService(POWER_SERVICE) as? android.os.PowerManager
            if (powerManager?.isInteractive == false && event.action == KeyEvent.ACTION_DOWN) {
                triggerAmbientGlanceVolume(keyCode)
            }
            if (volumeStepsHandler.onKeyEvent(event)) {
                return true
            }
        }
        return super.onKeyEvent(event)
    }

    private fun triggerAmbientGlanceVolume(keyCode: Int) {
        if (prefs.getBoolean(SettingsRepository.KEY_AMBIENT_MUSIC_GLANCE_ENABLED, false)) {
            // Skip if Android Auto is running
            if (AppUtil.isAndroidAutoRunning(this)) {
                return
            }

            val mediaSessionManager =
                getSystemService(MEDIA_SESSION_SERVICE) as MediaSessionManager
            val componentName =
                ComponentName(this, NotificationListener::class.java)
            val sessions =
                try {
                    mediaSessionManager.getActiveSessions(componentName)
                } catch (e: Exception) {
                    emptyList()
                }
            val isPlaying =
                sessions.any { it.playbackState?.state == PlaybackState.STATE_PLAYING }
            if (!isPlaying) {
                return
            }

            val title = prefs.getString("current_media_title", null)
            val artist = prefs.getString("current_media_artist", null)

            val audioManager = getSystemService(AUDIO_SERVICE) as AudioManager
            val currentVolume =
                audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
            val maxVolume = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
            val percentage = (currentVolume.toFloat() / maxVolume.toFloat() * 100).toInt()

            val isDockedMode =
                prefs.getBoolean(SettingsRepository.KEY_AMBIENT_MUSIC_GLANCE_DOCKED_MODE, false)

            val intent =
                Intent("SHOW_AMBIENT_GLANCE").apply {
                    putExtra("event_type", "volume")
                    putExtra("track_title", title)
                    putExtra("artist_name", artist)
                    putExtra("volume_percentage", percentage)
                    putExtra("volume_key_code", keyCode)
                    putExtra("is_docked_mode", isDockedMode)
                }
            ambientGlanceHandler.handleIntent(intent)
        }
    }

    override fun onStartCommand(
        intent: Intent?,
        flags: Int,
        startId: Int,
    ): Int {
        val action = intent?.action
        if (action == null) {
            if (!isA11yConnected) stopSelf(startId)
            return START_NOT_STICKY
        }

        when (action) {
            "LOCK_SCREEN" -> {
                val hapticTypeStr =
                    prefs.getString("haptic_feedback_type", HapticFeedbackType.NONE.name)
                val hapticType =
                    try {
                        HapticFeedbackType.valueOf(hapticTypeStr ?: HapticFeedbackType.NONE.name)
                    } catch (e: Exception) {
                        HapticFeedbackType.NONE
                    }

                if (hapticType != HapticFeedbackType.NONE) {
                    val vibrator = ContextCompat.getSystemService(this, Vibrator::class.java)
                    vibrator?.let { performHapticFeedback(it, hapticType) }
                }
                performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN)
            }

            "SHOW_NOTIFICATION_LIGHTING" -> notificationLightingHandler.handleIntent(intent)
            "SHOW_AMBIENT_GLANCE" -> ambientGlanceHandler.handleIntent(intent)
            "FORCE_TURN_OFF_AOD" -> aodForceTurnOffHandler.forceTurnOff()

            "APP_AUTHENTICATED" ->
                intent
                    .getStringExtra("package_name")
                    ?.let { appFlowHandler.onAuthenticated(it) }

            "APP_AUTHENTICATION_FAILED" -> performGlobalAction(GLOBAL_ACTION_HOME)

            "CONSCIOUS_GATE_CONFIRMED" -> {
                intent
                    .getStringExtra("package_name")
                    ?.let { appFlowHandler.onConsciousGateConfirmed(it) }
                islandOverlayHandler.updateConsciousGateState()
            }

            "CONSCIOUS_GATE_CLOSED" -> {
                intent
                    .getStringExtra("package_name")
                    ?.let { appFlowHandler.onConsciousGateClosed(it) }
                islandOverlayHandler.updateConsciousGateState()
                performGlobalAction(GLOBAL_ACTION_HOME)
            }

            FlashlightActionReceiver.ACTION_INCREASE,
            FlashlightActionReceiver.ACTION_DECREASE,
            FlashlightActionReceiver.ACTION_OFF,
            FlashlightActionReceiver.ACTION_TOGGLE,
            FlashlightActionReceiver.ACTION_SET_INTENSITY,
            FlashlightActionReceiver.ACTION_START_SOS,
            FlashlightActionReceiver.ACTION_START_STROBE,
            FlashlightActionReceiver.ACTION_STOP_SPECIAL_MODES,
            FlashlightActionReceiver.ACTION_PULSE_NOTIFICATION,
            ->
                flashlightHandler.handleIntent(
                    intent,
                )
        }
        if (!isA11yConnected) stopSelf(startId)
        return START_NOT_STICKY
    }

    override fun onUnbind(intent: Intent?): Boolean {
        isA11yConnected = false
        stopSelf()
        return super.onUnbind(intent)
    }

    private var isInputEventListenerRequested = false

    private fun updateInputEventListener() {
        val prefs = getSharedPreferences("essentials_prefs", MODE_PRIVATE)
        val isEnabled = prefs.getBoolean("button_remap_enabled", false)
        val useShizuku = prefs.getBoolean("button_remap_use_shizuku", false)
        val needed =
            isEnabled &&
                ((useShizuku && !isScreenOn) || PowerButtonGestures.isListenerNeeded(SettingsRepository(this)))
        if (needed) startInputEventListenerIfEnabled() else stopInputEventListener()
    }

    private fun startInputEventListenerIfEnabled() {
        val isEnabled = prefs.getBoolean("button_remap_enabled", false)
        val useShizuku = prefs.getBoolean("button_remap_use_shizuku", false)

        if (isEnabled && (useShizuku || PowerButtonGestures.isListenerNeeded(SettingsRepository(this)))) {
            try {
                val intent = Intent(this, InputEventListenerService::class.java)
                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                    startForegroundService(intent)
                } else {
                    startService(intent)
                }
                isInputEventListenerRequested = true
            } catch (e: Exception) {
                // Ignore
            }
        }
    }

    private fun stopInputEventListener() {
        if (!isInputEventListenerRequested) {
            try {
                stopService(Intent(this, InputEventListenerService::class.java))
            } catch (_: Exception) {
            }
            return
        }
        isInputEventListenerRequested = false
        try {
            val intent =
                Intent(this, InputEventListenerService::class.java).apply {
                    action = InputEventListenerService.ACTION_STOP
                }
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                startForegroundService(intent)
            } else {
                startService(intent)
            }
        } catch (e: Exception) {
            try {
                stopService(Intent(this, InputEventListenerService::class.java))
            } catch (_: Exception) {
            }
        }
    }

    companion object {
        private val SHADE_WINDOW_TITLES = listOf("NotificationShade", "Notification shade", "Quick settings", "QuickSettings")
        private const val UNLOCK_SHADE_GRACE_MS = 1500L

        var instance: ScreenOffAccessibilityService? = null

        fun updateSmartPixelsState() {
            instance?.smartPixelsHandler?.updateState()
        }
    }
}

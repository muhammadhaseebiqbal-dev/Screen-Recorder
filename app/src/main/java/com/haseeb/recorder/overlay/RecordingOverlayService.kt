package com.haseeb.recorder.overlay

import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.util.Log
import android.view.WindowManager
import com.haseeb.recorder.data.ConfigManager
import com.haseeb.recorder.recording.RecordingStateManager
import com.haseeb.recorder.recording.ScreenRecordService
import com.haseeb.recorder.ui.activity.TileRecordingPermissionActivity

/*
 * Main overlay controller service orchestrating recording session state and decoupled floating window UIs.
 */
class RecordingOverlayService : Service(), RecordingOverlayController, RecordingStateManager.StateListener {

    companion object {
        const val ACTION_OVERLAY_CONFIG_CHANGED = "com.haseeb.recorder.ACTION_OVERLAY_CONFIG_CHANGED"
        private const val TAG = "RecordingOverlayService"
    }

    private var windowManager: WindowManager? = null
    private lateinit var configManager: ConfigManager
    private var currentWindow: RecordingOverlayWindow? = null
    private var currentStyle: String = ConfigManager.OVERLAY_STYLE_HORIZONTAL
    private var currentThemeMode: String = ConfigManager.THEME_SYSTEM
    private var currentDynamicColors: Boolean = ConfigManager.DEFAULT_DYNAMIC_COLORS

    private val configReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == ACTION_OVERLAY_CONFIG_CHANGED) {
                handleOverlayConfigChange()
            }
        }
    }

    /*
     * Returns null since the overlay operates as an unbound foreground overlay service.
     */
    override fun onBind(intent: Intent?): IBinder? = null

    /*
     * Initializes configuration, registers state and broadcast listeners, and creates the overlay window.
     */
    override fun onCreate() {
        super.onCreate()
        configManager = ConfigManager(this)
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager

        currentStyle = resolveTargetStyle()

        attachOverlayWindow(currentStyle)

        RecordingStateManager.addListener(this)

        val filter = IntentFilter(ACTION_OVERLAY_CONFIG_CHANGED)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(configReceiver, filter, RECEIVER_NOT_EXPORTED)
        } else {
            registerReceiver(configReceiver, filter)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val shouldRun = FloatingBarPolicy.shouldRunOverlayService(
            isRecording = RecordingStateManager.isRecording,
            isStarting = ScreenRecordService.isStarting,
            isOverlayEnabledDuringRecording = configManager.isRecordingOverlayEnabled,
            isAlwaysShowEnabled = configManager.isAlwaysShowFloatingBarEnabled,
            hasOverlayPermission = Settings.canDrawOverlays(this)
        )
        if (!shouldRun) {
            stopSelf()
            return START_NOT_STICKY
        }
        ensureOverlayWindow()
        notifyWindowStateChanged()
        return START_NOT_STICKY
    }

    /*
     * Callback from RecordingStateManager when any recording property changes.
     */
    override fun onStateChanged() {
        val shouldRun = FloatingBarPolicy.shouldRunOverlayService(
            isRecording = RecordingStateManager.isRecording,
            isStarting = ScreenRecordService.isStarting,
            isOverlayEnabledDuringRecording = configManager.isRecordingOverlayEnabled,
            isAlwaysShowEnabled = configManager.isAlwaysShowFloatingBarEnabled,
            hasOverlayPermission = Settings.canDrawOverlays(this)
        )
        if (!shouldRun) {
            stopSelf()
            return
        }
        val targetStyle = resolveTargetStyle()
        if (targetStyle != currentStyle || currentWindow?.isAttached() != true) {
            currentStyle = targetStyle
            attachOverlayWindow(targetStyle)
        } else {
            notifyWindowStateChanged()
        }
    }

    /*
     * Refreshes the attached overlay without letting a UI fault crash recording.
     */
    private fun notifyWindowStateChanged() {
        try {
            currentWindow?.onRecordingStateChanged()
        } catch (t: Throwable) {
            Log.e(TAG, "Overlay state refresh failed", t)
        }
    }

    /*
     * Instantiates and presents the requested floating overlay UI window implementation.
     */
    private fun attachOverlayWindow(style: String) {
        val wm = windowManager ?: return
        currentWindow?.dismiss()
        currentThemeMode = configManager.themeMode
        currentDynamicColors = configManager.isDynamicColorsEnabled
        val window: RecordingOverlayWindow = if (style == ConfigManager.OVERLAY_STYLE_RADIAL) {
            RadialOverlayWindow(this, wm, this)
        } else {
            HorizontalOverlayWindow(this, wm, this)
        }
        currentWindow = window
        try {
            window.show()
        } catch (t: Throwable) {
            // A broken overlay must never take down the recording process.
            Log.e(TAG, "Unable to show recording overlay", t)
            try { window.dismiss() } catch (_: Throwable) {}
            currentWindow = null
        }
    }

    /*
     * Updates overlay style or control visibility dynamically without restarting recording.
     */
    private fun handleOverlayConfigChange() {
        val shouldRun = FloatingBarPolicy.shouldRunOverlayService(
            isRecording = RecordingStateManager.isRecording,
            isStarting = ScreenRecordService.isStarting,
            isOverlayEnabledDuringRecording = configManager.isRecordingOverlayEnabled,
            isAlwaysShowEnabled = configManager.isAlwaysShowFloatingBarEnabled,
            hasOverlayPermission = Settings.canDrawOverlays(this)
        )
        if (!shouldRun) {
            stopSelf()
            return
        }

        val targetStyle = resolveTargetStyle()
        val themeChanged = currentThemeMode != configManager.themeMode ||
            currentDynamicColors != configManager.isDynamicColorsEnabled

        if (targetStyle != currentStyle || themeChanged || currentWindow?.isAttached() != true) {
            currentStyle = targetStyle
            attachOverlayWindow(currentStyle)
        } else {
            try {
                currentWindow?.onConfigurationChanged()
            } catch (t: Throwable) {
                Log.e(TAG, "Overlay configuration update failed", t)
            }
        }
    }

    private fun resolveTargetStyle(): String {
        val mode = FloatingBarPolicy.resolveMode(
            isRecording = RecordingStateManager.isRecording,
            isStarting = ScreenRecordService.isStarting,
            isPaused = RecordingStateManager.isPaused,
            isCountingDown = RecordingStateManager.isCountingDown
        )
        // Persistent launcher must be identical regardless of Horizontal/Radial selection.
        return if (mode == FloatingBarPolicy.OverlayMode.IDLE_READY) {
            ConfigManager.OVERLAY_STYLE_HORIZONTAL
        } else {
            configManager.overlayStyle
        }
    }

    private fun ensureOverlayWindow() {
        val targetStyle = resolveTargetStyle()
        if (currentWindow == null || currentWindow?.isAttached() != true || targetStyle != currentStyle) {
            currentStyle = targetStyle
            attachOverlayWindow(currentStyle)
        }
    }

    /*
     * Retrieves the base timestamp in milliseconds used for chronometer synchronization.
     */
    override fun getChronometerBase(): Long = RecordingStateManager.getChronometerBase()

    /*
     * Returns whether the active recording session is currently paused.
     */
    override fun isPaused(): Boolean = RecordingStateManager.isPaused

    /*
     * Returns whether a recording session is actively running.
     */
    override fun isRecording(): Boolean = RecordingStateManager.isRecording

    /*
     * Returns whether OS surface screenshot-skip permission is available on this device.
     */
    override fun canSkipScreenshot(): Boolean = OverlayCaptureExclusion.canUseSkipScreenshot(this)

    /*
     * Returns whether microphone audio recording is currently muted.
     */
    override fun isMuted(): Boolean = RecordingStateManager.isMuted

    /*
     * Returns whether floating camera preview overlay is currently active.
     */
    override fun isCameraActive(): Boolean = RecordingStateManager.isCameraActive

    /*
     * Returns whether screen annotation drawing overlay is currently active.
     */
    override fun isDrawActive(): Boolean = RecordingStateManager.isDrawActive

    /*
     * Returns whether the pause control button should be displayed in the overlay.
     */
    override fun isShowPauseEnabled(): Boolean = configManager.isOverlayShowPauseEnabled

    /*
     * Returns whether the stop control button should be displayed in the overlay.
     */
    override fun isShowStopEnabled(): Boolean = configManager.isOverlayShowStopEnabled

    /*
     * Returns whether the microphone mute control button should be displayed in the overlay.
     */
    override fun isShowMuteEnabled(): Boolean = configManager.isOverlayShowMuteEnabled

    /*
     * Returns whether the camera preview toggle button should be displayed in the overlay.
     */
    override fun isShowCameraEnabled(): Boolean = configManager.isOverlayShowCameraEnabled

    /*
     * Returns whether the screen draw toggle button should be displayed in the overlay.
     */
    override fun isShowDrawEnabled(): Boolean = configManager.isOverlayShowDrawEnabled

    /*
     * Invoked when the pause or resume control action is triggered by the user.
     */
    override fun onPauseClicked() {
        RecordingStateManager.togglePause(this)
    }

    /*
     * Invoked when the microphone mute or unmute control action is triggered by the user.
     */
    override fun onMuteClicked() {
        RecordingStateManager.toggleMute(this)
    }

    /*
     * Invoked when the camera preview toggle control action is triggered by the user.
     */
    override fun onCameraClicked() {
        RecordingStateManager.toggleCamera(this)
    }

    /*
     * Invoked when the screen annotation draw tool action is triggered by the user.
     */
    override fun onDrawClicked() {
        RecordingStateManager.toggleDraw(this)
    }

    /*
     * Invoked when the stop recording action is triggered by the user.
     */
    override fun onStopClicked() {
        RecordingStateManager.stopRecording(this)
    }

    override fun getOverlayMode(): FloatingBarPolicy.OverlayMode =
        FloatingBarPolicy.resolveMode(
            isRecording = RecordingStateManager.isRecording,
            isStarting = ScreenRecordService.isStarting,
            isPaused = RecordingStateManager.isPaused,
            isCountingDown = RecordingStateManager.isCountingDown
        )

    override fun onStartRecordingClicked() {
        if (!FloatingBarPolicy.isStartActionAllowed(RecordingStateManager.isRecording, ScreenRecordService.isStarting)) {
            return
        }
        val intent = Intent(this, TileRecordingPermissionActivity::class.java).apply {
            putExtra("RECORD_MIC", configManager.isMicEnabled)
            putExtra("RECORD_SYSTEM_AUDIO", configManager.isSystemAudioEnabled)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        startActivity(intent)
    }

    override fun onDismissIdleOverlayClicked() {
        if (!RecordingStateManager.isRecording && !ScreenRecordService.isStarting) {
            configManager.isAlwaysShowFloatingBarEnabled = false
            stopSelf()
        }
    }

    /*
     * Cleans up receivers, listeners, and dismisses active floating window upon destruction.
     */
    override fun onDestroy() {
        super.onDestroy()
        RecordingStateManager.removeListener(this)

        try {
            unregisterReceiver(configReceiver)
        } catch (_: Exception) {}

        currentWindow?.let { window ->
            try {
                window.dismiss()
            } catch (t: Throwable) {
                Log.w(TAG, "Overlay dismiss failed", t)
            }
        }
        currentWindow = null
        windowManager = null
    }
}

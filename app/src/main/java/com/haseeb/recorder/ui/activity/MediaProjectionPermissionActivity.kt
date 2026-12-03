package com.haseeb.recorder.ui.activity

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.AnimatorSet
import android.animation.ObjectAnimator
import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import android.view.View
import android.view.WindowManager
import android.view.animation.AccelerateInterpolator
import android.view.animation.DecelerateInterpolator
import android.widget.TextView
import android.widget.Toast
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.google.android.material.progressindicator.CircularProgressIndicator
import com.haseeb.recorder.R
import com.haseeb.recorder.data.ConfigManager
import com.haseeb.recorder.privileged.PrivilegedAccessManager
import com.haseeb.recorder.recording.RecordingCountdown
import com.haseeb.recorder.recording.RecordingSessionStore
import com.haseeb.recorder.recording.RecordingStateManager
import com.haseeb.recorder.recording.ScreenRecordService
import com.haseeb.recorder.util.LocaleHelper

/*
 * Transparent gateway activity that validates all required permissions
 * before launching the screen recording service.
 * Handles background-to-foreground transition to prevent Android 14+ crash
 * when starting MediaProjection from a background activity.
 */
open class MediaProjectionPermissionActivity : Activity() {

    companion object {
        private const val TAG = "MediaProjectionActivity"
        private const val REQUEST_MEDIA_PROJECTION = 1001
        private const val REQUEST_RUNTIME_PERMISSIONS = 1002
    }

    private var pendingResultCode: Int = -1
    private var pendingData: Intent? = null
    private var isProjectionRequestPending = false
    private var isPreparingProjection = false
    private var isActivityResumed = false
    private var isRuntimePermissionRequestPending = false
    private var countdown: RecordingCountdown? = null
    private var countdownView: TextView? = null
    private var countdownProgress: CircularProgressIndicator? = null
    private var countdownTotalMillis: Long = 0L
    private var displayedCountdownSecond: Int = Int.MIN_VALUE
    private var countdownCancelled = false
    private var serviceStarted = false
    private var serviceStartReceiverRegistered = false
    private var autoGrantAttempted = false
    private var overlaySettingsLaunched = false
    private val countdownHandler = Handler(Looper.getMainLooper())
    private val serviceStartTimeout = Runnable {
        if (!isFinishing && !isDestroyed) finish()
    }
    private val serviceStartReceiver = object : android.content.BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action != ScreenRecordService.ACTION_STATE_CHANGED) return
            val state = intent.getStringExtra(ScreenRecordService.EXTRA_STATE)
            if (state == ScreenRecordService.STATE_START) {
                finish()
            } else if (state == ScreenRecordService.STATE_START_FAILED) {
                if (!isFinishing && !isDestroyed) {
                    Toast.makeText(
                        this@MediaProjectionPermissionActivity,
                        R.string.MediaProjectionPermissionActivity_log_service_failed,
                        Toast.LENGTH_LONG
                    ).show()
                }
                finish()
            }
        }
    }
    private val countdownTick = object : Runnable {
        override fun run() {
            if (countdownCancelled || !isActivityResumed || isFinishing || isDestroyed || pendingData == null || serviceStarted) return
            try {
                val now = SystemClock.elapsedRealtime()
                val timer = countdown ?: return
                val seconds = timer.seconds(now)
                updateCountdownProgress(timer.remainingMillis(now))
                if (seconds > 0) {
                    updateCountdownText(seconds)
                    countdownHandler.postDelayed(this, 100)
                } else {
                    completeCountdown()
                }
            } catch (t: Throwable) {
                Log.e(TAG, "Countdown update failed; starting recording", t)
                if (!countdownCancelled) pendingData?.let { startRecordingService(pendingResultCode, it) }
            }
        }
    }
    private val startServiceAfterCountdown = Runnable {
        if (!countdownCancelled && isActivityResumed && !isFinishing && !isDestroyed && !serviceStarted) {
            pendingData?.let { startRecordingService(pendingResultCode, it) }
        }
    }

    private lateinit var configManager: ConfigManager

    /*
     * Wraps the base context with the user-selected locale configuration.
     */
    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(LocaleHelper.wrapContext(newBase))
    }

    /*
     * Initializes the activity, reads intent extras, and starts the permission validation flow.
     */
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        configManager = ConfigManager(this)
        handleIntentExtras(intent)
        if (savedInstanceState != null) {
            pendingResultCode = savedInstanceState.getInt("projection_result", RESULT_CANCELED)
            @Suppress("DEPRECATION")
            pendingData = savedInstanceState.getParcelable("projection_data")
            isProjectionRequestPending = savedInstanceState.getBoolean("projection_pending")
            isRuntimePermissionRequestPending = savedInstanceState.getBoolean("runtime_pending")
            countdownTotalMillis = savedInstanceState.getLong("countdown_total")
            if (pendingData != null) {
                countdown = RecordingCountdown(savedInstanceState.getLong("countdown_remaining"))
            }
        }
    }

    /*
     * Updates ConfigManager with audio settings passed from the calling component.
     */
    private fun handleIntentExtras(intent: Intent) {
        if (intent.hasExtra("RECORD_MIC")) {
            configManager.isMicEnabled = intent.getBooleanExtra("RECORD_MIC", true)
        }
        if (intent.hasExtra("RECORD_SYSTEM_AUDIO")) {
            configManager.isSystemAudioEnabled = intent.getBooleanExtra("RECORD_SYSTEM_AUDIO", true)
        }
    }

    /*
     * Validates all permission layers in order.
     * Stops and waits if any permission is missing.
     */
    private fun validateAndProceed() {
        if (isFinishing || isDestroyed) return
        if (isProjectionRequestPending || isPreparingProjection || isRuntimePermissionRequestPending || pendingData != null || serviceStarted) return
        if (RecordingSessionStore.isBusy(this)) {
            if (!RecordingSessionStore.isFinishing) RecordingSessionStore.recoverInterruptedSession(this)
            android.widget.Toast.makeText(this, R.string.RecordingSessionStore_busy, android.widget.Toast.LENGTH_LONG).show()
            finish()
            return
        }
        if (PrivilegedAccessManager.isPermissionGranted() &&
            !autoGrantAttempted &&
            !PrivilegedAccessManager.hasRequiredAppPermissions(this, includeCamera = false)
        ) {
            autoGrantAttempted = true
            PrivilegedAccessManager.runAsync {
                try {
                    PrivilegedAccessManager.grantRequiredPermissions(this)
                } finally {
                    runOnUiThread {
                        if (isActivityResumed && !isFinishing && !isDestroyed) validateAndProceed()
                    }
                }
            }
            return
        }
        if (!checkRuntimePermissions()) return
        if (!checkOverlayPermission()) return
        if (PrivilegedAccessManager.isPermissionGranted() &&
            configManager.isShizukuDirectRecordingEnabled &&
            PrivilegedAccessManager.canControlProjectMedia()
        ) {
            isPreparingProjection = true
            PrivilegedAccessManager.runAsync {
                PrivilegedAccessManager.grantProjectMediaPermission(applicationContext)
                runOnUiThread {
                    isPreparingProjection = false
                    if (!isFinishing && !isDestroyed) requestMediaProjection()
                }
            }
            return
        }
        requestMediaProjection()
    }

    /*
     * Checks and requests standard runtime permissions (audio, notifications).
     */
    private fun checkRuntimePermissions(): Boolean {
        val perms = PrivilegedAccessManager.requiredRuntimePermissions(includeCamera = false)
        val missing = perms.filter {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }
        return if (missing.isNotEmpty()) {
            isRuntimePermissionRequestPending = true
            ActivityCompat.requestPermissions(this, missing.toTypedArray(), REQUEST_RUNTIME_PERMISSIONS)
            false
        } else {
            true
        }
    }

    /*
     * Checks overlay permission required for floating controls.
     * A privileged backend can grant it directly; otherwise the system page opens once.
     */
    private fun checkOverlayPermission(): Boolean {
        if (Settings.canDrawOverlays(this)) return true
        if (overlaySettingsLaunched) {
            Toast.makeText(this, R.string.MediaProjectionPermissionActivity_permission_denied, Toast.LENGTH_LONG).show()
            finish()
            return false
        }
        overlaySettingsLaunched = true
        try {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
        } catch (e: Exception) {
            Log.e(TAG, "Cannot open overlay settings", e)
            Toast.makeText(this, R.string.MediaProjectionPermissionActivity_permission_denied, Toast.LENGTH_LONG).show()
            finish()
        }
        return false
    }

    /*
     * Requests screen capture authorization from the user.
     * Sets a flag to prevent duplicate dialogs.
     */
    private fun requestMediaProjection() {
        if (isProjectionRequestPending) return
        val projectionManager = getSystemService(MEDIA_PROJECTION_SERVICE) as? MediaProjectionManager
        projectionManager?.let {
            isProjectionRequestPending = true
            startActivityForResult(it.createScreenCaptureIntent(), REQUEST_MEDIA_PROJECTION)
        } ?: finish()
    }

    /* Begin the countdown only after the system permission screen has returned. */
    override fun onResume() {
        super.onResume()
        isActivityResumed = true

        if (serviceStarted) {
            countdownHandler.removeCallbacks(serviceStartTimeout)
            countdownHandler.postDelayed(serviceStartTimeout, 10_000)
            return
        }
        if (pendingData != null) {
            startCountdown()
        } else {
            validateAndProceed()
        }
    }

    /*
     * Tracks that the activity has moved to the background.
     */
    override fun onPause() {
        super.onPause()
        isActivityResumed = false
        countdown?.pause(SystemClock.elapsedRealtime())
        countdownHandler.removeCallbacksAndMessages(null)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putInt("projection_result", pendingResultCode)
        outState.putParcelable("projection_data", pendingData)
        outState.putBoolean("projection_pending", isProjectionRequestPending)
        outState.putBoolean("runtime_pending", isRuntimePermissionRequestPending)
        outState.putLong("countdown_remaining", countdown?.remainingMillis(SystemClock.elapsedRealtime()) ?: 0)
        outState.putLong("countdown_total", countdownTotalMillis)
        super.onSaveInstanceState(outState)
    }

    override fun onDestroy() {
        countdownHandler.removeCallbacksAndMessages(null)
        unregisterServiceStartReceiver()
        if (!serviceStarted) {
            RecordingStateManager.setCountingDown(false)
        }
        super.onDestroy()
    }

    /*
     * Handles new intents when activity is brought back using REORDER_TO_FRONT.
     * The pending start is handled in onResume so no action is needed here.
     */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntentExtras(intent)
    }

    /*
     * Handles the result of runtime permission requests and re-validates.
     */
    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQUEST_RUNTIME_PERMISSIONS) {
            isRuntimePermissionRequestPending = false
            if (grantResults.isNotEmpty() && grantResults.all { it == PackageManager.PERMISSION_GRANTED }) {
                if (isActivityResumed) validateAndProceed()
            } else {
                finish()
            }
        }
    }

    /*
     * Handles the result of the media projection permission dialog.
     * Resets the pending flag and starts the countdown on success.
     */
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQUEST_MEDIA_PROJECTION) {
            isProjectionRequestPending = false
            if (resultCode == RESULT_OK && data != null) {
                pendingResultCode = resultCode
                pendingData = data
                countdownTotalMillis = configManager.countdownSeconds.coerceAtLeast(0) * 1000L
                countdown = RecordingCountdown(countdownTotalMillis)
                if (isActivityResumed) startCountdown()
            } else {
                finish()
            }
        }
    }

    private fun updateCountdownProgress(remainingMillis: Long) {
        val progress = countdownProgress ?: return
        val total = countdownTotalMillis.coerceAtLeast(1L)
        val elapsed = (total - remainingMillis.coerceIn(0L, total)).coerceIn(0L, total)
        val value = ((elapsed * progress.max) / total).toInt().coerceIn(0, progress.max)
        progress.setProgressCompat(value, true)
    }

    private fun updateCountdownText(seconds: Int) {
        val view = countdownView ?: return
        if (displayedCountdownSecond == seconds) return
        val previous = displayedCountdownSecond
        displayedCountdownSecond = seconds
        if (previous == Int.MIN_VALUE) {
            view.text = seconds.toString()
            view.translationY = 0f
            view.alpha = 1f
            return
        }
        val height = (view.height.takeIf { it > 0 } ?: view.resources.displayMetrics.density.times(120)).toFloat()
        view.animate().cancel()
        val out = ObjectAnimator.ofFloat(view, View.TRANSLATION_Y, 0f, -height * 0.35f).apply {
            duration = 140
            interpolator = AccelerateInterpolator()
        }
        val fadeOut = ObjectAnimator.ofFloat(view, View.ALPHA, 1f, 0f).apply { duration = 140 }
        val inAnim = ObjectAnimator.ofFloat(view, View.TRANSLATION_Y, height * 0.35f, 0f).apply {
            duration = 180
            interpolator = DecelerateInterpolator()
        }
        val fadeIn = ObjectAnimator.ofFloat(view, View.ALPHA, 0f, 1f).apply { duration = 180 }
        AnimatorSet().apply {
            playTogether(out, fadeOut)
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    if (countdownCancelled || isFinishing || isDestroyed) return
                    view.text = seconds.toString()
                    view.translationY = height * 0.35f
                    view.alpha = 0f
                    AnimatorSet().apply { playTogether(inAnim, fadeIn) }.start()
                }
            })
            start()
        }
    }

    private fun completeCountdown() {
        if (countdownCancelled || serviceStarted || isFinishing || isDestroyed) return
        countdownProgress?.apply {
            setProgressCompat(max, true)
            visibility = View.GONE
        }
        window.decorView.alpha = 0f
        countdownHandler.postDelayed(startServiceAfterCountdown, 80)
    }

    private fun skipCountdown() {
        if (countdownCancelled || serviceStarted || isFinishing || isDestroyed) return
        countdownHandler.removeCallbacksAndMessages(null)
        completeCountdown()
    }

    private fun cancelCountdown() {
        if (serviceStarted || isFinishing || isDestroyed) return
        countdownCancelled = true
        pendingData = null
        countdown = null
        countdownHandler.removeCallbacksAndMessages(null)
        RecordingStateManager.setCountingDown(false)
        finish()
    }

    /*
     * Runs configured countdown before starting recording or starts immediately if disabled.
     * Maintains transparent activity lifecycle to guarantee safe foreground service start.
     */
    private fun startCountdown() {
        if (!isActivityResumed || serviceStarted || isFinishing || isDestroyed) return
        val timer = countdown
        if (timer == null) {
            // Missing countdown state must never block the recording from starting.
            pendingData?.let { startRecordingService(pendingResultCode, it) } ?: finish()
            return
        }
        try {
            countdownHandler.removeCallbacksAndMessages(null)
            val now = SystemClock.elapsedRealtime()
            timer.resume(now)
            val seconds = timer.seconds(now)
            if (seconds > 0) {
                RecordingStateManager.setCountingDown(true)
                try {
                    if (countdownView == null) {
                        setContentView(R.layout.activity_countdown)
                        window.setBackgroundDrawableResource(android.R.color.transparent)
                        countdownView = checkNotNull(findViewById(R.id.tvCountdown))
                        countdownProgress = findViewById(R.id.progressCountdown)
                        findViewById<View>(R.id.btnSkipTimer).setOnClickListener { skipCountdown() }
                        findViewById<View>(R.id.btnCancelCountdown).setOnClickListener { cancelCountdown() }
                    }
                    window.decorView.alpha = 1f
                    displayedCountdownSecond = Int.MIN_VALUE
                    countdownProgress?.visibility = View.VISIBLE
                    updateCountdownProgress(timer.remainingMillis(now))
                    updateCountdownText(seconds)
                } catch (e: Exception) {
                    // Still start recording, but tell the user the countdown could not be shown.
                    Log.e(TAG, "Unable to show recording countdown", e)
                    Toast.makeText(this, R.string.recording_countdown_failed, Toast.LENGTH_LONG).show()
                    RecordingStateManager.setCountingDown(false)
                    pendingData?.let { startRecordingService(pendingResultCode, it) } ?: finish()
                    return
                }
            } else {
                // A disabled countdown starts immediately without flashing a stale number.
                window.decorView.alpha = 0f
            }
            countdownHandler.removeCallbacks(startServiceAfterCountdown)
            countdownTick.run()
        } catch (t: Throwable) {
            Log.e(TAG, "Countdown setup failed; starting recording", t)
            RecordingStateManager.setCountingDown(false)
            pendingData?.let { startRecordingService(pendingResultCode, it) } ?: finish()
        }
    }

    /*
     * Starts the ScreenRecordService as a foreground service with the projection data.
     * The activity stays in the foreground until the service reports that recording started,
     * so microphone/camera foreground-service types remain allowed on recent Android versions.
     */
    private fun startRecordingService(resultCode: Int, data: Intent) {
        if (serviceStarted) return
        serviceStarted = true
        countdownHandler.removeCallbacksAndMessages(null)
        try {
            val filter = IntentFilter(ScreenRecordService.ACTION_STATE_CHANGED)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                registerReceiver(serviceStartReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
            } else {
                registerReceiver(serviceStartReceiver, filter)
            }
            serviceStartReceiverRegistered = true
            val serviceIntent = Intent(this, ScreenRecordService::class.java).apply {
                action = ScreenRecordService.ACTION_START
                putExtra(ScreenRecordService.EXTRA_RESULT_CODE, resultCode)
                putExtra(ScreenRecordService.EXTRA_DATA, data)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                startForegroundService(serviceIntent)
            } else {
                startService(serviceIntent)
            }
            pendingData = null
            countdownHandler.postDelayed(serviceStartTimeout, 10_000)
        } catch (e: Exception) {
            Log.e(TAG, "Unable to start recording service", e)
            serviceStarted = false
            pendingData = null
            RecordingStateManager.setCountingDown(false)
            unregisterServiceStartReceiver()
            Toast.makeText(this, R.string.recording_countdown_failed, Toast.LENGTH_LONG).show()
            finish()
        }
    }

    private fun unregisterServiceStartReceiver() {
        if (!serviceStartReceiverRegistered) return
        try { unregisterReceiver(serviceStartReceiver) } catch (_: Exception) {}
        serviceStartReceiverRegistered = false
    }
}

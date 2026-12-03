package com.haseeb.recorder.recording

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.*
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.*
import android.provider.Settings
import android.util.DisplayMetrics
import android.util.Log
import android.view.Surface
import android.view.WindowManager
import androidx.core.app.NotificationCompat
import com.haseeb.recorder.R
import com.haseeb.recorder.camera.CameraOverlayService
import com.haseeb.recorder.data.ConfigManager
import com.haseeb.recorder.draw.DrawOverlayService
import com.haseeb.recorder.overlay.FloatingBarPolicy
import com.haseeb.recorder.overlay.RecordingOverlayService
import com.haseeb.recorder.privileged.PrivilegedAccessManager
import com.haseeb.recorder.ui.activity.MainActivity
import com.haseeb.recorder.ui.activity.CameraPermissionActivity
import java.text.SimpleDateFormat
import java.util.*

/*
 * Professional screen recording service.
 * Handles display capture, hardware encoding, audio multiplexing, and lock screen lifecycle.
 */
class ScreenRecordService : Service() {

    companion object {
        const val TAG = "ScreenRecordService"
        const val CHANNEL_ID = "screen_record_channel"
        const val NOTIFICATION_ID = 1
        
        const val ACTION_START = "com.haseeb.recorder.ACTION_START"
        const val ACTION_STOP = "com.haseeb.recorder.ACTION_STOP"
        const val ACTION_PAUSE = "com.haseeb.recorder.ACTION_PAUSE"
        const val ACTION_RESUME = "com.haseeb.recorder.ACTION_RESUME"
        const val ACTION_TOGGLE_MUTE = "com.haseeb.recorder.ACTION_TOGGLE_MUTE"
        const val ACTION_TOGGLE_CAMERA = "com.haseeb.recorder.ACTION_TOGGLE_CAMERA"
        const val ACTION_REFRESH_CAMERA = "com.haseeb.recorder.ACTION_REFRESH_CAMERA"
        const val ACTION_TOGGLE_DRAW = "com.haseeb.recorder.ACTION_TOGGLE_DRAW"
        
        const val ACTION_STATE_CHANGED = "com.haseeb.recorder.ACTION_STATE_CHANGED"
        const val EXTRA_STATE = "extra_state"
        const val STATE_START = "state_start"
        const val STATE_START_FAILED = "state_start_failed"
        const val STATE_STOP = "state_stop"
        const val STATE_PAUSE = "state_pause"
        const val STATE_RESUME = "state_resume"

        const val EXTRA_RESULT_CODE = "result_code"
        const val EXTRA_DATA = "data"

        @Volatile var isStarting = false
            private set
        @Volatile var isRecording = false
            private set
        @Volatile var isPaused = false
            private set
        @Volatile var isMuted = false
            private set

        @Volatile private var pauseStartTimeUs: Long = 0
        @Volatile private var totalPausedDurationUs: Long = 0
        
        @Volatile private var lastVideoWrittenPtsUs = 0L
        @Volatile private var lastAudioWrittenPtsUs = 0L

        @Volatile private var liveShowTouchesOverride: ShowTouchesOverride? = null

        /*
         * Applies a Show Taps change made from the settings sheet during an active
         * recording, keeping the same ownership/restore rules as a session start.
         */
        fun onShowTouchesOptionChanged(enabled: Boolean) {
            val override = liveShowTouchesOverride ?: return
            if (enabled) override.enableForRecording() else override.restore()
        }
    }

    @Volatile private var serviceDestroyed = false
    private var startupPending = false
    private var startAttemptActive = false
    private var sessionBackend = ConfigManager.BACKEND_SHIZUKU
    private var mediaProjection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private val mainHandler = Handler(Looper.getMainLooper())
    private lateinit var configManager: ConfigManager

    private var screenWidth = 0
    private var screenHeight = 0
    private var screenDensity = 0
    private var scaledDensity = 0

    private val showTouchesOverride = ShowTouchesOverride(
        readEnabled = {
            try {
                Settings.System.getInt(contentResolver, "show_touches", 0) != 0
            } catch (e: Exception) {
                Log.w(TAG, "Cannot read Show Taps; leaving the setting unchanged", e)
                null
            }
        },
        writeEnabled = PrivilegedAccessManager::setShowTouches,
        onOwnershipChanged = { configManager.showTouchesOwnedByRecording = it }
    )
    private var hasChangedImmersive = false
    private var wakeLock: PowerManager.WakeLock? = null

    private var outputFilePath: String = ""
    private var stoppedForLowMemory = false

    private var videoEncoder: MediaCodec? = null
    private var audioEncoder: MediaCodec? = null
    private var mediaMuxer: MediaMuxer? = null
    private var videoTrackIndex = -1
    private var audioTrackIndex = -1
    private var muxerStarted = false
    private var inputSurface: Surface? = null
    private var rotationRenderer: AutoRotationRenderer? = null
    private val trackHealth = RecordingTrackHealth()
    private var captureScale = 1.0
    private var captureWidth = 0
    private var captureHeight = 0
    private var displayListenerRegistered = false
    private val displayListener = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(displayId: Int) {}
        override fun onDisplayRemoved(displayId: Int) {}
        override fun onDisplayChanged(displayId: Int) {
            if (displayId == android.view.Display.DEFAULT_DISPLAY) {
                updateDisplaySleepState()
                if (configManager.videoOrientation == ConfigManager.ORIENTATION_AUTO && Build.VERSION.SDK_INT < 34) {
                    val metrics = DisplayMetrics()
                    @Suppress("DEPRECATION")
                    (getSystemService(WINDOW_SERVICE) as WindowManager).defaultDisplay.getRealMetrics(metrics)
                    resizeCapture(metrics.widthPixels, metrics.heightPixels)
                }
            }
        }
    }

    private var micRecord: AudioRecord? = null
    private var microphoneEffects: MicrophoneEffects? = null
    private var cancelMicrophoneEcho = false
    private var micUsesVoiceCommunication = false
    @Volatile private var forceStandardMic = false
    private var sysRecord: AudioRecord? = null
    @Volatile private var privilegedCapture: PrivilegedAudioCapture? = null
    @Volatile private var privilegedCaptureRequested = false
    @Volatile private var privilegedCaptureAttempted = false
    @Volatile private var systemAudioRequested = false
    @Volatile private var hasNonZeroSystemAudio = false
    @Volatile private var observedCallMode = false
    private val observedPlaybackSnapshots = Collections.synchronizedList(mutableListOf<EnhancedAudioDiagnostics.PlaybackSnapshot>())
    private val observedPlaybackEntries = Collections.synchronizedList(mutableListOf<VoipAudioDiagnostics.PlaybackEntry>())
    private var audioCaptureStartMs = 0L
    private var lastPlaybackPollMs = 0L
    private var lastEnhancedAudioCapabilities = EnhancedAudioDiagnostics.CapabilitySummary(false, false, false, false)

    @Volatile private var audioRecordingThread: Thread? = null
    @Volatile private var videoEncoderThread: Thread? = null
    @Volatile private var stopRequested = false
    @Volatile private var stopping = false
    private var hasAnyAudio = false
    private var isScreenOffPaused = false
    private var isScreenStateReceiverRegistered = false

    private val screenStateReceiver = object : android.content.BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            try {
                when (intent?.action) {
                    Intent.ACTION_SCREEN_OFF -> {
                        if (configManager.isPauseOnScreenOff && isRecording && !isPaused) {
                            isScreenOffPaused = true
                            pauseRecording()
                        } else if (isRecording && !isPaused) {
                            rotationRenderer?.setDisplayOff(true)
                        }
                    }
                    Intent.ACTION_SCREEN_ON, Intent.ACTION_USER_PRESENT -> {
                        if (configManager.isPauseOnScreenOff && isRecording && isPaused && isScreenOffPaused) {
                            isScreenOffPaused = false
                            resumeRecording()
                        } else if (isRecording) {
                            updateDisplaySleepState(forceInteractive = intent.action == Intent.ACTION_USER_PRESENT)
                        }
                    }
                }
            } catch (t: Throwable) {
                Log.e(TAG, "Screen state handling failed", t)
            }
        }
    }

    private val projectionCallback = object : MediaProjection.Callback() {
        override fun onCapturedContentResize(width: Int, height: Int) {
            resizeCapture(width, height)
        }

        override fun onStop() {
            Log.i(TAG, "MediaProjection stopped by system")
            mainHandler.post {
                try {
                    stopRecording()
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                } catch (t: Throwable) {
                    Log.e(TAG, "Projection stop handling failed", t)
                }
            }
        }
    }

    /*
     * Returns null as binding is not supported for this foreground service.
     */
    override fun onBind(intent: Intent?): IBinder? = null

    /*
     * Initializes configuration and calculates the exact target resolution and scaled density.
     */
    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        configManager = ConfigManager(this)
        liveShowTouchesOverride = showTouchesOverride

        val wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val metrics = DisplayMetrics()
        @Suppress("DEPRECATION")
        wm.defaultDisplay.getRealMetrics(metrics)
        screenDensity = metrics.densityDpi

        val physicalMaxRes = configManager.getMaxSupportedResolution()
        val targetRes = configManager.getScaledResolution()
        
        screenWidth = targetRes.first
        screenHeight = targetRes.second

        val widthRatio = screenWidth.toFloat() / physicalMaxRes.first.toFloat()
        scaledDensity = (screenDensity * widthRatio).toInt().coerceAtLeast(120)
    }

    /*
     * Intercepts service commands to control the recording lifecycle.
     */
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        try {
            when (intent?.action) {
            ACTION_START -> {
                try {
                    val resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, -1)
                    val data: Intent? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        intent.getParcelableExtra(EXTRA_DATA, Intent::class.java)
                    } else {
                        @Suppress("DEPRECATION")
                        intent.getParcelableExtra(EXTRA_DATA)
                    }
                    if (data != null) {
                        startRecordingSession(resultCode, data)
                    } else if (!isRecording && !isStarting) {
                        RecordingStateManager.setCountingDown(false)
                        sendStateBroadcast(STATE_START_FAILED)
                        promoteForegroundForImmediateStop()
                        stopSelf()
                    }
                } catch (t: Throwable) {
                    Log.e(TAG, "Recording service start failed", t)
                    resetStartupState()
                    RecordingSessionStore.abandonStartAsync(this)
                    promoteForegroundForImmediateStop()
                    stopSelf()
                }
            }
            ACTION_PAUSE -> pauseRecording()
            ACTION_RESUME -> resumeRecording()
            ACTION_TOGGLE_MUTE -> {
                if (!isRecording) return START_NOT_STICKY
                if (isMuted) {
                    val hasAudioPerm = checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
                    if (!hasAudioPerm) {
                        return START_NOT_STICKY
                    }
                    // Mic override: if Record Audio was off at start, enable it now and apply settings.
                    if (!micCaptureWanted) {
                        if (audioEncoder == null) {
                            Log.w(TAG, "Cannot enable microphone mid-recording: no audio track was configured")
                            return START_NOT_STICKY
                        }
                        micCaptureWanted = true
                        configManager.isMicEnabled = true
                        micRetryAfterMs = 0L
                        if (configManager.isShizukuEnhancedAudioEnabled) {
                            privilegedCaptureRequested = true
                            if (PrivilegedAccessManager.isPermissionGranted()) {
                                val appCtx = applicationContext
                                PrivilegedAccessManager.runAsync(sessionBackend) {
                                    if (PrivilegedAccessManager.canControlEnhancedAudio()) {
                                        PrivilegedAccessManager.grantEnhancedAudioPermission(appCtx)
                                    }
                                }
                            }
                        }
                    }
                    isMuted = false
                } else {
                    isMuted = true
                }
                RecordingStateManager.onMuteToggled(isMuted)
                updateNotification()
                sendStateBroadcast("state_mute_changed")
            }
            ACTION_TOGGLE_DRAW -> {
                if (DrawOverlayService.isDrawRunning) {
                    stopService(Intent(this, DrawOverlayService::class.java))
                } else {
                    startService(Intent(this, DrawOverlayService::class.java))
                }
                mainHandler.postDelayed({
                    updateNotification()
                    RecordingStateManager.notifyListeners()
                    sendStateBroadcast("state_draw_changed")
                }, 150)
            }
            ACTION_TOGGLE_CAMERA -> {
                if (CameraOverlayService.isCameraRunning) {
                    stopService(Intent(this, CameraOverlayService::class.java))
                } else {
                    if (isRecording) CameraPermissionActivity.launch(this)
                }
                mainHandler.postDelayed({
                    updateNotification()
                    RecordingStateManager.notifyListeners()
                    sendStateBroadcast("state_camera_changed")
                }, 150)
            }
            ACTION_REFRESH_CAMERA -> if (isRecording) updateNotification()
            ACTION_STOP -> {
                stopRecording()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
            }
        } catch (t: Throwable) {
            Log.e(TAG, "Service command failed: ${intent?.action}", t)
        }
        return START_NOT_STICKY
    }

    /*
     * Triggers the foreground notification and initializes data before recording starts.
     */
    private fun startRecordingSession(resultCode: Int, data: Intent) {
        if (isRecording || isStarting || startAttemptActive) return
        if (RecordingSessionStore.isBusy(this)) {
            RecordingSessionStore.recoverInterruptedSession(this)
            android.widget.Toast.makeText(this, R.string.RecordingSessionStore_busy, android.widget.Toast.LENGTH_LONG).show()
            sendStateBroadcast(STATE_START_FAILED)
            promoteForegroundForImmediateStop()
            stopSelf()
            return
        }
        try {
            stoppedForLowMemory = false
            startAttemptActive = true
            isStarting = true
            startupPending = true
            sessionBackend = PrivilegedAccessManager.backend
            RecordingStateManager.setCountingDown(false)
            RecordingStateManager.notifyListeners()
            val hasAudioPerm = checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
            val wantsMic = configManager.isMicEnabled && hasAudioPerm
            val wantsSystemAudio = configManager.isSystemAudioEnabled && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
            // Include microphone FGS type when permission is granted so the floating mic override can
            // start capture mid-session without violating foreground-service type requirements.
            val canRecordAudio = hasAudioPerm && (wantsMic || wantsSystemAudio || configManager.isMicEnabled)

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                var fgsTypes = android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
                if (canRecordAudio) fgsTypes = fgsTypes or android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
                startForeground(NOTIFICATION_ID, buildRecordingNotification(), fgsTypes)
            } else {
                startForeground(NOTIFICATION_ID, buildRecordingNotification())
            }

            if (FloatingBarPolicy.shouldRunOverlayService(
                    isRecording = true,
                    isStarting = true,
                    isOverlayEnabledDuringRecording = configManager.isRecordingOverlayEnabled,
                    isAlwaysShowEnabled = configManager.isAlwaysShowFloatingBarEnabled,
                    hasOverlayPermission = Settings.canDrawOverlays(this)
                )
            ) {
                try {
                    startService(Intent(this, RecordingOverlayService::class.java))
                } catch (t: Throwable) {
                    Log.w(TAG, "Cannot start recording overlay", t)
                }
            }

            acquireWakeLock()

            totalPausedDurationUs = 0
            lastVideoWrittenPtsUs = 0
            lastAudioWrittenPtsUs = 0

            if (!PrivilegedAccessManager.isPermissionGranted()) {
                isStarting = false
                startupPending = false
                startRecording(resultCode, data)
                return
            }
            PrivilegedAccessManager.runAsync(sessionBackend) {
                try {
                    if (!serviceDestroyed) applyPrivilegedFeaturesOnStart()
                } catch (t: Throwable) {
                    Log.w(TAG, "Privileged setup failed; continuing without it", t)
                }
                mainHandler.post {
                    startupPending = false
                    if (!serviceDestroyed) {
                        isStarting = false
                        startRecording(resultCode, data)
                    }
                    RecordingStateManager.notifyListeners()
                }
            }
        } catch (t: Throwable) {
            Log.e(TAG, "Unable to initialize recording session", t)
            startAttemptActive = false
            resetStartupState()
            RecordingSessionStore.abandonStartAsync(this)
            promoteForegroundForImmediateStop()
            stopSelf()
        }
    }

    private fun resetStartupState() {
        isStarting = false
        startupPending = false
        RecordingStateManager.setCountingDown(false)
        RecordingStateManager.notifyListeners()
        sendStateBroadcast(STATE_START_FAILED)
    }

    /*
     * Stops a recording without letting any teardown fault crash the app.
     */
    private fun safeStopRecording() {
        try {
            stopRecording()
        } catch (t: Throwable) {
            Log.e(TAG, "Recording stop failed", t)
        }
    }

    private fun promoteForegroundForImmediateStop() {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(
                    NOTIFICATION_ID,
                    buildRecordingNotification(),
                    android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
                )
            } else {
                startForeground(NOTIFICATION_ID, buildRecordingNotification())
            }
            stopForeground(STOP_FOREGROUND_REMOVE)
        } catch (t: Throwable) {
            Log.w(TAG, "Cannot promote service before stopping", t)
        }
    }

    /*
     * Acquires partial wake lock to maintain CPU execution during lock screen capture.
     */
    private fun acquireWakeLock() {
        try {
            val powerManager = getSystemService(Context.POWER_SERVICE) as PowerManager
            wakeLock = powerManager.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "ScreenRecorder:ActiveRecording").apply {
                acquire(4 * 60 * 60 * 1000L)
            }
        } catch (e: Exception) {
            Log.e(TAG, "WakeLock acquisition failed: ${e.message}")
        }
    }

    /*
     * Releases active wake lock when recording concludes.
     */
    private fun releaseWakeLock() {
        try {
            if (wakeLock?.isHeld == true) {
                wakeLock?.release()
            }
        } catch (e: Exception) {
            Log.e(TAG, "WakeLock release failed: ${e.message}")
        } finally {
            wakeLock = null
        }
    }

    /*
     * Sets up encoders, creates the virtual display with calculated resolutions, and starts background threads.
     */
    @SuppressLint("Range")
    private fun startRecording(resultCode: Int, data: Intent) {
        if (serviceDestroyed) return
        val projectionManager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as? MediaProjectionManager
            ?: run {
                abandonFailedStart("Media projection manager is unavailable", null)
                return
            }
        mediaProjection = try {
            projectionManager.getMediaProjection(resultCode, data)
        } catch (t: Throwable) {
            Log.e(TAG, "Cannot obtain media projection", t)
            null
        }
        val projection = mediaProjection
        if (projection == null) {
            abandonFailedStart("Media projection consent was rejected or expired", null)
            return
        }
        try {
            projection.registerCallback(projectionCallback, mainHandler)
        } catch (t: Throwable) {
            Log.e(TAG, "Cannot register media projection callback", t)
            abandonFailedStart("Media projection is no longer valid", t)
            return
        }

        val physicalMaxRes = configManager.getMaxSupportedResolution()
        val targetRes = configManager.getScaledResolution()
        screenWidth = targetRes.first
        screenHeight = targetRes.second
        val widthRatio = screenWidth.toFloat() / physicalMaxRes.first.toFloat()
        scaledDensity = (screenDensity * widthRatio).toInt().coerceAtLeast(120)

        val timestamp = SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.US).format(Date())
        val fileName = "ScreenRecord_$timestamp.mp4"

        val hasMicPerm = checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        val wantMic = configManager.isMicEnabled && hasMicPerm
        val wantSysAudio = configManager.isSystemAudioEnabled && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
        micCaptureWanted = wantMic
        systemAudioRequested = wantSysAudio
        hasNonZeroSystemAudio = false
        observedPlaybackSnapshots.clear()
        observedPlaybackEntries.clear()
        observedCallMode = VoipAudioDiagnostics.isCallAudioMode(currentAudioMode())
        forceStandardMic = false
        micUsesVoiceCommunication = false
        privilegedCaptureAttempted = false
        // Enhanced audio is gated by the primary Record Audio setting.
        privilegedCaptureRequested = wantMic && configManager.isShizukuEnhancedAudioEnabled
        lastEnhancedAudioCapabilities = PrivilegedAccessManager.getEnhancedAudioCapabilities(this, sessionBackend)
        audioCaptureStartMs = SystemClock.elapsedRealtime()
        lastPlaybackPollMs = 0L
        // Keep an audio track when mic permission is available so floating mic override can start immediately.
        hasAnyAudio = wantMic || wantSysAudio || hasMicPerm
        stopRequested = false
        trackHealth.reset()

        try {
            configManager.normalizeRecordingSettings()
            outputFilePath = RecordingSessionStore.begin(this, fileName,
                configManager.customStorageUri?.takeIf { it.isNotEmpty() }).absolutePath
            val requestedFps = configManager.getEffectiveVideoFps()
            var effectiveFps = requestedFps
            val encoderCandidates = VideoEncoderCatalog.fallbackCandidates(
                configManager.videoEncoder,
                Build.VERSION.SDK_INT,
                VideoEncoderCatalog.deviceEncoders()
            )
            var startedEncoder: MediaCodec? = null
            var lastCodecError: Exception? = null
            for (candidate in encoderCandidates) {
                var codec: MediaCodec? = null
                try {
                    val codecMaxFps = VideoEncoderCatalog.maxSupportedFps(candidate, screenWidth, screenHeight)
                    val candidateFps = if (codecMaxFps > 0) minOf(requestedFps, codecMaxFps) else requestedFps
                    val videoFormat = MediaFormat.createVideoFormat(candidate.mimeType, screenWidth, screenHeight).apply {
                        setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
                        setInteger(MediaFormat.KEY_BIT_RATE, configManager.getOptimalVideoBitrate())
                        setInteger(MediaFormat.KEY_FRAME_RATE, candidateFps)
                        setFloat(MediaFormat.KEY_MAX_FPS_TO_ENCODER, candidateFps.toFloat())
                        setInteger(MediaFormat.KEY_CAPTURE_RATE, candidateFps)
                        setLong(MediaFormat.KEY_REPEAT_PREVIOUS_FRAME_AFTER, (1_000_000L / candidateFps).coerceAtLeast(1000L))
                        setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
                        if (candidate.supportsVbr) {
                            setInteger(MediaFormat.KEY_BITRATE_MODE, MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_VBR)
                        }
                    }
                    codec = MediaCodec.createByCodecName(candidate.name).apply {
                        configure(videoFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                        inputSurface = createInputSurface()
                        start()
                    }
                    startedEncoder = codec
                    effectiveFps = candidateFps
                    break
                } catch (e: Exception) {
                    lastCodecError = e
                    Log.w(TAG, "Encoder ${candidate.name} (${candidate.mimeType}) failed; trying fallback", e)
                    try { inputSurface?.release() } catch (_: Exception) {}
                    inputSurface = null
                    try { codec?.release() } catch (_: Exception) {}
                }
            }
            videoEncoder = startedEncoder ?: throw (lastCodecError ?: IllegalStateException("No supported video encoder"))

            captureScale = screenWidth.toDouble() / physicalMaxRes.first
            captureWidth = screenWidth
            captureHeight = screenHeight
            try {
                rotationRenderer = AutoRotationRenderer(
                    checkNotNull(inputSurface),
                    screenWidth,
                    screenHeight,
                    staticFrameIntervalNs = 1_000_000_000L / effectiveFps.coerceAtLeast(1)
                ) { error ->
                    mainHandler.post {
                        Log.e(TAG, "Frame rendering failed", error)
                        safeStopRecording()
                        stopForeground(STOP_FOREGROUND_REMOVE)
                        stopSelf()
                    }
                }
            } catch (e: Exception) {
                if (configManager.videoOrientation == ConfigManager.ORIENTATION_AUTO) throw e
                Log.w(TAG, "Falling back to direct encoder surface", e)
            }

            if (hasAnyAudio) {
                setupAudioEncoders(wantMic, wantSysAudio)
                val canStartMicLater = hasMicPerm
                if (micRecord == null && sysRecord == null && privilegedCapture == null && !canStartMicLater) {
                    hasAnyAudio = false
                    try { audioEncoder?.stop() } catch (_: Exception) {}
                    try { audioEncoder?.release() } catch (_: Exception) {}
                    audioEncoder = null
                }
            }

            mediaMuxer = MediaMuxer(outputFilePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)

            virtualDisplay = mediaProjection?.createVirtualDisplay(
                getString(R.string.ScreenRecordService_virtual_display_name),
                screenWidth, screenHeight, scaledDensity,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, rotationRenderer?.surface ?: inputSurface, null, null
            ) ?: throw IllegalStateException("Capture display could not be created")

            if (rotationRenderer != null) {
                getSystemService(DisplayManager::class.java).registerDisplayListener(displayListener, mainHandler)
                displayListenerRegistered = true
            }

            if (hasAnyAudio) {
                micRecord?.startRecording()
                sysRecord?.startRecording()
                privilegedCapture?.startIfInProcess()
                audioRecordingThread = Thread({ drainSafely { drainAudioEncoder() } }, "AudioThread").apply { start() }
            }
            videoEncoderThread = Thread({ drainSafely { drainVideoEncoder() } }, "VideoThread").apply { start() }

            isRecording = true
            startAttemptActive = false
            isPaused = false
            val initialMuted = !(wantMic || wantSysAudio)
            isMuted = initialMuted
            RecordingSessionStore.markStarted(this)
            RecordingStateManager.onRecordingStarted(SystemClock.elapsedRealtime(), initialMuted)
            sendStateBroadcast(STATE_START)

            registerScreenStateReceiver()
            updateDisplaySleepState()

        } catch (e: Throwable) {
            if (isRecording) {
                Log.e(TAG, "Recording failed after capture started", e)
                try { stopRecording() } catch (t: Throwable) { Log.e(TAG, "Stop after failure", t) }
                try { stopForeground(STOP_FOREGROUND_REMOVE) } catch (_: Throwable) {}
                stopSelf()
            } else {
                abandonFailedStart("Recording setup failed: ${e.message}", e)
            }
        }
    }

    /*
     * Rolls back a startup that never produced a valid recording. The session marker is
     * cleared without a recovery notice so the next attempt starts cleanly.
     */
    private fun abandonFailedStart(reason: String, error: Throwable?) {
        Log.e(TAG, "Start failed: $reason", error)
        startAttemptActive = false
        stopRequested = true
        resetStartupState()
        try { audioRecordingThread?.join(1000) } catch (_: Exception) {}
        try { videoEncoderThread?.join(1000) } catch (_: Exception) {}
        try {
            PrivilegedAccessManager.runAsync(sessionBackend) {
                try { restorePrivilegedFeaturesOnStop() } catch (t: Throwable) {
                    Log.w(TAG, "Privileged rollback failed", t)
                }
            }
        } catch (_: Throwable) {}
        try { cleanup() } catch (t: Throwable) { Log.w(TAG, "Cleanup after failed start", t) }
        RecordingSessionStore.abandonStartAsync(this)
        try { stopForeground(STOP_FOREGROUND_REMOVE) } catch (_: Throwable) {}
        stopSelf()
    }

    private fun resizeCapture(width: Int, height: Int) {
        if (configManager.videoOrientation != ConfigManager.ORIENTATION_AUTO) return
        val renderer = rotationRenderer ?: return
        val display = virtualDisplay ?: return
        if (stopRequested || width <= 0 || height <= 0) return
        val (newWidth, newHeight) = RecordingFrameLayout.captureSize(width, height, captureScale)
        if (captureWidth == newWidth && captureHeight == newHeight) return
        try {
            display.setSurface(null)
            renderer.resize(newWidth, newHeight)
            display.resize(newWidth, newHeight, scaledDensity)
            captureWidth = newWidth
            captureHeight = newHeight
            if (!isPaused) display.setSurface(renderer.surface)
        } catch (e: Exception) {
            Log.e(TAG, "Capture resize failed", e)
            safeStopRecording()
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    private fun updateDisplaySleepState(forceInteractive: Boolean = false) {
        val powerManager = getSystemService(Context.POWER_SERVICE) as PowerManager
        val displayManager = getSystemService(DisplayManager::class.java)
        val defaultDisplay = displayManager?.getDisplay(android.view.Display.DEFAULT_DISPLAY)
        val displayOff = !forceInteractive && (!powerManager.isInteractive ||
            (defaultDisplay != null && defaultDisplay.state != android.view.Display.STATE_ON))
        rotationRenderer?.setDisplayOff(displayOff)
    }

    /*
     * Registers screen state broadcast receiver for lock screen and display power events.
     */
    private fun registerScreenStateReceiver() {
        if (!isScreenStateReceiverRegistered) {
            val filter = android.content.IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_OFF)
                addAction(Intent.ACTION_SCREEN_ON)
                addAction(Intent.ACTION_USER_PRESENT)
            }
            registerReceiver(screenStateReceiver, filter)
            isScreenStateReceiverRegistered = true
        }
    }

    /*
     * Unregisters screen state broadcast receiver cleanly on recording termination.
     */
    private fun unregisterScreenStateReceiver() {
        if (isScreenStateReceiverRegistered) {
            try {
                unregisterReceiver(screenStateReceiver)
            } catch (_: Exception) {}
            isScreenStateReceiverRegistered = false
        }
    }

    /*
     * Applies advanced settings through the selected backend before capture starts.
     */
    private fun applyPrivilegedFeaturesOnStart() {
        if (PrivilegedAccessManager.isPermissionGranted()) {
            if (configManager.isShizukuShowTouchesEnabled &&
                PrivilegedAccessManager.canControlSystemSettings()
            ) {
                showTouchesOverride.enableForRecording()
            }
            if (configManager.isShizukuHideSystemBarsEnabled &&
                PrivilegedAccessManager.canControlSystemSettings()
            ) {
                val success = PrivilegedAccessManager.setImmersiveMode(true)
                if (success) hasChangedImmersive = true
            }
            if (configManager.isMicEnabled &&
                configManager.isShizukuEnhancedAudioEnabled &&
                PrivilegedAccessManager.canControlEnhancedAudio()
            ) {
                PrivilegedAccessManager.grantEnhancedAudioPermission(this)
            }
            if (configManager.isShizukuDirectRecordingEnabled &&
                PrivilegedAccessManager.canControlProjectMedia()
            ) {
                PrivilegedAccessManager.grantProjectMediaPermission(this)
            }
        }
    }

    /*
     * Restores system settings through the backend that started this session.
     */
    private fun restorePrivilegedFeaturesOnStop(onlyChanged: Boolean = false) {
        showTouchesOverride.restore()
        if (PrivilegedAccessManager.isPermissionGranted()) {
            if (hasChangedImmersive || (!onlyChanged && configManager.isShizukuHideSystemBarsEnabled)) {
                PrivilegedAccessManager.setImmersiveMode(false)
                hasChangedImmersive = false
            }
        }
    }

    /*
     * Configures the audio encoders based on selected sources.
     */
    private fun setupAudioEncoders(wantMic: Boolean, wantSysAudio: Boolean) {
        val sampleRate = 48000
        val audioFormat = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, sampleRate, 1).apply {
            setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            setInteger(MediaFormat.KEY_BIT_RATE, 192_000)
        }
        audioEncoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC).apply {
            configure(audioFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            start()
        }

        cancelMicrophoneEcho = wantMic && wantSysAudio
        if (wantMic) micRecord = createAudioRecord(isMic = true)
        if (wantSysAudio) {
            try {
                sysRecord = createAudioRecord(isMic = false)
            } catch (e: Exception) {
                Log.w(TAG, "Standard system audio init failed; trying privileged fallback", e)
                sysRecord = null
                if (privilegedCaptureRequested) {
                    privilegedCaptureAttempted = true
                    privilegedCapture = createBestPrivilegedCapture()
                }
            }
        }
    }

    private fun currentAudioMode(): Int =
        (getSystemService(Context.AUDIO_SERVICE) as? AudioManager)?.mode ?: AudioManager.MODE_NORMAL

    private fun createAudioRecord(isMic: Boolean): AudioRecord {
        val sampleRate = 48_000
        val minBuf = AudioRecord.getMinBufferSize(sampleRate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        check(minBuf > 0) { "Unsupported audio capture format" }
        val record = if (isMic) {
            createMicrophoneRecord(sampleRate, minBuf * 4)
        } else {
            check(Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q)
            val voipCaps = PrivilegedAccessManager.getVoipAudioCapability(this)
            val configBuilder = AudioPlaybackCaptureConfiguration.Builder(mediaProjection!!)
                .excludeUid(Process.myUid())
            for (usage in VoipAudioDiagnostics.playbackUsagesForCapture(voipCaps)) {
                configBuilder.addMatchingUsage(usage)
            }
            if (voipCaps.hasVoiceCommCapturePermission) {
                try {
                    PrivilegedAudioCapture.applyMixingRuleFlag(configBuilder, "voiceCommunicationCaptureAllowed")
                } catch (t: Throwable) {
                    Log.w(TAG, "Could not enable privileged VoIP capture rule: ${t.message}")
                }
            }
            val captureConfig = configBuilder.build()
            AudioRecord.Builder()
                .setAudioPlaybackCaptureConfig(captureConfig)
                .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(sampleRate).setChannelMask(AudioFormat.CHANNEL_IN_MONO).build())
                .setBufferSizeInBytes(minBuf * 4)
                .build()
        }
        if (record.state != AudioRecord.STATE_INITIALIZED) {
            record.release()
            error("Audio capture did not initialize")
        }
        if (isMic) {
            microphoneEffects?.close()
            microphoneEffects = MicrophoneEffects(record.audioSessionId, cancelMicrophoneEcho)
        }
        return record
    }

    private fun createMicrophoneRecord(sampleRate: Int, bufferSize: Int): AudioRecord {
        val sources = VoipAudioDiagnostics.selectMicrophoneSources(
            simultaneousSystemAudio = cancelMicrophoneEcho,
            audioMode = currentAudioMode(),
            manufacturer = Build.MANUFACTURER ?: "",
            brand = Build.BRAND ?: "",
            forceStandardMic = forceStandardMic
        )
        for (source in sources) {
            try {
                val record = AudioRecord(source, sampleRate, AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT, bufferSize)
                if (record.state == AudioRecord.STATE_INITIALIZED) {
                    micUsesVoiceCommunication = (source == MediaRecorder.AudioSource.VOICE_COMMUNICATION)
                    return record
                }
                record.release()
            } catch (e: RuntimeException) {
                Log.w(TAG, "Microphone source $source unavailable", e)
            }
        }
        error("Microphone capture did not initialize")
    }

    private var micRetryAfterMs = 0L
    private var systemRetryAfterMs = 0L
    @Volatile private var micCaptureWanted = false

    private fun readAudioSource(isMic: Boolean, buffer: ShortArray, offset: Int, count: Int): Int {
        if (stopRequested) return 0
        val now = SystemClock.elapsedRealtime()
        if (!isMic) {
            val priv = privilegedCapture
            if (priv != null) {
                val read = priv.readSamples(buffer, offset, count)
                if (read > 0 && !hasNonZeroSystemAudio && PcmResampler.containsNonZeroSamples(buffer, offset, read)) {
                    hasNonZeroSystemAudio = true
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && now - lastPlaybackPollMs >= 1_000L) {
                    lastPlaybackPollMs = now
                    pollPlaybackSnapshots(now)
                }
                return read
            }
        }
        var record = if (isMic) micRecord else sysRecord
        val retryAfter = if (isMic) micRetryAfterMs else systemRetryAfterMs
        if (record == null && now >= retryAfter) {
            try {
                record = createAudioRecord(isMic)
                if (stopRequested) {
                    record.release()
                    return 0
                }
                record.startRecording()
                if (isMic) micRecord = record else sysRecord = record
            } catch (e: Exception) {
                if (isMic) { microphoneEffects?.close(); microphoneEffects = null }
                try { record?.release() } catch (_: Exception) {}
                Log.w(TAG, "Audio source restart failed (mic=$isMic)", e)
                if (isMic) micRetryAfterMs = now + 1000 else systemRetryAfterMs = now + 1000
                return 0
            }
        }
        record ?: return 0
        val samples = try {
            record.read(buffer, offset, count, AudioRecord.READ_NON_BLOCKING)
        } catch (e: Exception) {
            if (!stopRequested) Log.w(TAG, "Audio source read failed (mic=$isMic)", e)
            AudioRecord.ERROR_DEAD_OBJECT
        }
        if (samples < 0 && !stopRequested) {
            Log.w(TAG, "Audio source returned $samples (mic=$isMic); recreating capture")
            try { record.stop() } catch (_: Exception) {}
            try { record.release() } catch (_: Exception) {}
            if (isMic) {
                microphoneEffects?.close(); microphoneEffects = null
                micRecord = null
                micRetryAfterMs = now + 1000
            } else {
                sysRecord = null
                systemRetryAfterMs = now + 1000
            }
        }
        if (samples > 0 && !isMic && !hasNonZeroSystemAudio && PcmResampler.containsNonZeroSamples(buffer, offset, samples)) {
            hasNonZeroSystemAudio = true
        }
        if (!isMic && !stopRequested && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && now - lastPlaybackPollMs >= 1_000L) {
            lastPlaybackPollMs = now
            pollPlaybackSnapshots(now)
        }
        return samples.coerceAtLeast(0)
    }

    private fun pollPlaybackSnapshots(nowMs: Long) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q || stopRequested) return
        val audioManager = getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
        if (VoipAudioDiagnostics.isCallAudioMode(audioManager.mode)) {
            observedCallMode = true
            if (micUsesVoiceCommunication) {
                Log.w(TAG, "Active VoIP call detected; switching mic capture from VOICE_COMMUNICATION to MIC")
                forceStandardMic = true
                micUsesVoiceCommunication = false
                microphoneEffects?.close(); microphoneEffects = null
                try { micRecord?.stop() } catch (_: Exception) {}
                try { micRecord?.release() } catch (_: Exception) {}
                micRecord = null
                micRetryAfterMs = 0L
            }
        }
        val snapshots = try {
            audioManager.activePlaybackConfigurations.map { config ->
                EnhancedAudioDiagnostics.PlaybackSnapshot(
                    usage = config.audioAttributes.usage,
                    allowedCapturePolicy = config.audioAttributes.allowedCapturePolicy
                )
            }
        } catch (_: Exception) {
            emptyList()
        }
        if (micUsesVoiceCommunication &&
            !hasNonZeroSystemAudio &&
            nowMs - audioCaptureStartMs >= 2_000L &&
            snapshots.any {
                EnhancedAudioDiagnostics.isStandardCapturableUsage(it.usage) &&
                    it.allowedCapturePolicy == AudioAttributes.ALLOW_CAPTURE_BY_ALL
            }
        ) {
            Log.w(TAG, "Switching microphone source from VOICE_COMMUNICATION to MIC to restore system audio capture")
            forceStandardMic = true
            micUsesVoiceCommunication = false
            microphoneEffects?.close(); microphoneEffects = null
            try { micRecord?.stop() } catch (_: Exception) {}
            try { micRecord?.release() } catch (_: Exception) {}
            micRecord = null
            micRetryAfterMs = 0L
        }
        if (snapshots.isNotEmpty()) {
            synchronized(observedPlaybackSnapshots) {
                if (observedPlaybackSnapshots.size < 32) {
                    observedPlaybackSnapshots.addAll(snapshots)
                }
            }
            synchronized(observedPlaybackEntries) {
                if (observedPlaybackEntries.size < 32) {
                    observedPlaybackEntries.addAll(snapshots.map {
                        VoipAudioDiagnostics.PlaybackEntry(it.usage, it.allowedCapturePolicy)
                    })
                }
            }
        }
        if (EnhancedAudioDiagnostics.shouldAttemptPrivilegedFallback(
                enhancedAudioEnabled = privilegedCaptureRequested,
                hasNonZeroSystemAudio = hasNonZeroSystemAudio,
                elapsedMs = nowMs - audioCaptureStartMs,
                snapshots = snapshots,
                privilegedCaptureAttempted = privilegedCaptureAttempted
            )
        ) {
            privilegedCaptureAttempted = true
            PrivilegedAccessManager.runAsync(sessionBackend) {
                val upgraded = createBestPrivilegedCapture() ?: return@runAsync
                if (stopRequested) {
                    upgraded.stopAndRelease()
                    return@runAsync
                }
                try { sysRecord?.stop() } catch (_: Exception) {}
                try { sysRecord?.release() } catch (_: Exception) {}
                sysRecord = null
                upgraded.startIfInProcess()
                privilegedCapture = upgraded
                Log.i(TAG, "Switched to privileged playback capture fallback for ALLOW_CAPTURE_BY_SYSTEM")
            }
        }
    }

    private fun createBestPrivilegedCapture(): PrivilegedAudioCapture? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null
        val projection = mediaProjection
        val caps = PrivilegedAccessManager.getEnhancedAudioCapabilities(this, sessionBackend)
        lastEnhancedAudioCapabilities = caps
        if (caps.hasAppPrivilegedCapture && projection != null) {
            PrivilegedAudioCapture.tryCreateInProcess(projection, Process.myUid())?.let { return it }
        }
        if (sessionBackend == ConfigManager.BACKEND_SHIZUKU && caps.hasRemotePrivilegedCapture) {
            PrivilegedAudioCapture.tryCreateShizukuPipe(this, Process.myUid(), sessionBackend)?.let { return it }
        }
        return null
    }

    /*
     * Continuously processes and multiplexes audio from system and microphone streams.
     */
    private fun drainAudioEncoder() {
        val bufferInfo = MediaCodec.BufferInfo()
        val encoder = audioEncoder ?: return
        val pump = AudioFramePump(
            readMic = { buffer, offset, count -> if (micCaptureWanted) readAudioSource(true, buffer, offset, count) else 0 },
            readSystem = { buffer, offset, count -> if (systemAudioRequested) readAudioSource(false, buffer, offset, count) else 0 },
            submit = { pcm, ptsUs ->
                val inputIndex = encoder.dequeueInputBuffer(0)
                if (inputIndex < 0) {
                    false
                } else {
                    val input = checkNotNull(encoder.getInputBuffer(inputIndex))
                    input.clear()
                    input.put(pcm)
                    encoder.queueInputBuffer(inputIndex, 0, pcm.size, ptsUs, 0)
                    true
                }
            }
        )
        while (!stopRequested) {
            // Drain independently of source availability, pauses and codec backpressure.
            drainEncoderOutput(encoder, bufferInfo, isAudio = true)
            pump.step(System.nanoTime() / 1000, isPaused, isMuted)
            SystemClock.sleep(2)
        }
        val eosIndex = encoder.dequeueInputBuffer(10_000)
        if (eosIndex >= 0) encoder.queueInputBuffer(eosIndex, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
        drainEncoderOutput(encoder, bufferInfo, isAudio = true, untilEos = true)
    }

    /*
     * Triggers the video encoding queue to be written to the muxer continuously.
     */
    private fun drainVideoEncoder() {
        val bufferInfo = MediaCodec.BufferInfo()
        val encoder = videoEncoder ?: return
        while (!stopRequested) {
            drainEncoderOutput(encoder, bufferInfo, isAudio = false)
            SystemClock.sleep(5)
        }
        encoder.signalEndOfInputStream()
        drainEncoderOutput(encoder, bufferInfo, isAudio = false, untilEos = true)
    }

    private fun drainSafely(drain: () -> Unit) {
        try {
            drain()
        } catch (e: Exception) {
            if (!stopRequested) {
                Log.e(TAG, "Encoding failed", e)
                mainHandler.post {
                    safeStopRecording()
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                }
            }
        }
    }

    /*
     * Dispatches processed audio and video streams efficiently to the final MP4 file.
     */
    private fun drainEncoderOutput(encoder: MediaCodec, bufferInfo: MediaCodec.BufferInfo, isAudio: Boolean, untilEos: Boolean = false) {
        val timeout = if (untilEos) 10_000L else 0L
        while (true) {
            val outputIndex = encoder.dequeueOutputBuffer(bufferInfo, timeout)
            when {
                outputIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    synchronized(this) {
                        val muxer = mediaMuxer ?: return@synchronized
                        try {
                            val format = encoder.outputFormat
                            if (isAudio) audioTrackIndex = muxer.addTrack(format)
                            else videoTrackIndex = muxer.addTrack(format)
                            if (!muxerStarted && videoTrackIndex >= 0 && (!hasAnyAudio || audioTrackIndex >= 0)) {
                                muxer.start()
                                muxerStarted = true
                            }
                        } catch (e: Exception) {
                            Log.e(TAG, "Muxer track setup failed: ${e.message}")
                        }
                    }
                }
                outputIndex >= 0 -> {
                    val outputBuf = encoder.getOutputBuffer(outputIndex)
                    if (outputBuf != null && (bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0) {
                        synchronized(this) {
                            if (muxerStarted && bufferInfo.size > 0) {
                                var pts = bufferInfo.presentationTimeUs - totalPausedDurationUs
                                
                                if (isAudio) {
                                    if (pts <= lastAudioWrittenPtsUs) pts = lastAudioWrittenPtsUs + 10
                                    if (trackHealth.shouldDropTrailingAudioSample(pts, stopRequested)) {
                                        encoder.releaseOutputBuffer(outputIndex, false)
                                        if (bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return
                                        continue
                                    }
                                    lastAudioWrittenPtsUs = pts
                                    trackHealth.recordAudioSample(pts)
                                } else {
                                    if (pts <= lastVideoWrittenPtsUs) pts = lastVideoWrittenPtsUs + 10
                                    lastVideoWrittenPtsUs = pts
                                    trackHealth.recordVideoSample(pts)
                                }
                                
                                bufferInfo.presentationTimeUs = pts
                                val muxer = mediaMuxer
                                val trackIndex = if (isAudio) audioTrackIndex else videoTrackIndex
                                if (muxer != null && trackIndex >= 0) {
                                    try {
                                        muxer.writeSampleData(trackIndex, outputBuf, bufferInfo)
                                    } catch (e: Exception) {
                                        Log.e(TAG, "Muxer write failed: ${e.message}")
                                    }
                                }
                            }
                        }
                    }
                    encoder.releaseOutputBuffer(outputIndex, false)
                    if (bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return
                }
                else -> return
            }
        }
    }

    /*
     * Ensures proper shutdown process by terminating operations seamlessly.
     */
    private fun stopRecording() {
        if (!isRecording || stopping) return
        stopping = true
        var finalized = false
        var stateNotified = false
        try {
            if (isPaused) {
                totalPausedDurationUs += (System.nanoTime() / 1000 - pauseStartTimeUs).coerceAtLeast(0L)
            } else {
                try { rotationRenderer?.emitClosingFrame() } catch (t: Throwable) {
                    Log.w(TAG, "Closing frame failed", t)
                }
            }
            stopRequested = true
            try { virtualDisplay?.setSurface(null) } catch (_: Throwable) {}
            try { rotationRenderer?.close() } catch (_: Throwable) {}
            rotationRenderer = null
            isPaused = false
            isMuted = false
            RecordingStateManager.onRecordingStopped()
            stateNotified = true

            if (FloatingBarPolicy.shouldStopOverlayOnRecordingEnd(
                    isAlwaysShowEnabled = configManager.isAlwaysShowFloatingBarEnabled,
                    hasOverlayPermission = Settings.canDrawOverlays(this)
                )
            ) {
                try { stopService(Intent(this, RecordingOverlayService::class.java)) } catch (_: Throwable) {}
            } else {
                try { startService(Intent(this, RecordingOverlayService::class.java)) } catch (_: Throwable) {}
            }
            try { stopService(Intent(this, CameraOverlayService::class.java)) } catch (_: Throwable) {}
            try { stopService(Intent(this, DrawOverlayService::class.java)) } catch (_: Throwable) {}

            PrivilegedAccessManager.runAsync(sessionBackend) {
                try { restorePrivilegedFeaturesOnStop() } catch (t: Throwable) {
                    Log.w(TAG, "Privileged restore failed", t)
                }
            }
            unregisterScreenStateReceiver()
            releaseWakeLock()

            try { micRecord?.stop() } catch (_: Throwable) {}
            try { sysRecord?.stop() } catch (_: Throwable) {}
            val hadPrivilegedCapture = privilegedCapture != null
            try { privilegedCapture?.stopAndRelease() } catch (_: Throwable) {}
            privilegedCapture = null
            try { audioRecordingThread?.join(5000) } catch (_: Throwable) {}
            try { videoEncoderThread?.join(5000) } catch (_: Throwable) {}

            val dropWarning = try {
                trackHealth.evaluate(muxerStarted, hasAnyAudio)
            } catch (t: Throwable) {
                Log.w(TAG, "Track health evaluation failed", t)
                RecordingTrackHealth.Warning.NONE
            }
            finalized = finalizeMuxer()

            val caps = try {
                PrivilegedAccessManager.getEnhancedAudioCapabilities(this, sessionBackend)
            } catch (t: Throwable) {
                Log.w(TAG, "Audio capability check failed", t)
                null
            }
            cleanup()
            if (dropWarning != RecordingTrackHealth.Warning.NONE) {
                try { RecordingWarningStore.reportVideoDrop(this, dropWarning) } catch (_: Throwable) {}
            }
            val voipIssue = try {
                VoipAudioDiagnostics.evaluateIssue(
                    systemAudioRequested = systemAudioRequested,
                    hasNonZeroSystemAudio = hasNonZeroSystemAudio,
                    observedCallMode = observedCallMode,
                    snapshots = synchronized(observedPlaybackEntries) { observedPlaybackEntries.toList() }
                )
            } catch (t: Throwable) {
                Log.w(TAG, "VoIP audio evaluation failed", t)
                VoipAudioDiagnostics.CaptureIssue.NONE
            }
            val blockReason = if (caps == null) EnhancedAudioDiagnostics.BlockReason.NONE else try {
                EnhancedAudioDiagnostics.evaluateBlockReason(
                    systemAudioRequested = systemAudioRequested,
                    enhancedAudioEnabled = privilegedCaptureRequested,
                    hasNonZeroSystemAudio = hasNonZeroSystemAudio,
                    snapshots = synchronized(observedPlaybackSnapshots) { observedPlaybackSnapshots.toList() },
                    capabilities = caps,
                    privilegedCaptureActive = hadPrivilegedCapture
                )
            } catch (t: Throwable) {
                Log.w(TAG, "Audio block evaluation failed", t)
                EnhancedAudioDiagnostics.BlockReason.NONE
            }
            try {
                when {
                    voipIssue == VoipAudioDiagnostics.CaptureIssue.VOICE_CALL_RESTRICTED ->
                        VoipAudioWarningStore.report(this, voipIssue)
                    blockReason != EnhancedAudioDiagnostics.BlockReason.NONE ->
                        EnhancedAudioWarningStore.report(this, blockReason)
                    voipIssue != VoipAudioDiagnostics.CaptureIssue.NONE ->
                        VoipAudioWarningStore.report(this, voipIssue)
                }
            } catch (t: Throwable) {
                Log.w(TAG, "Audio warning notification failed", t)
            }
        } catch (t: Throwable) {
            Log.e(TAG, "Recording stop failed", t)
        } finally {
            isRecording = false
            try {
                if (finalized) {
                    RecordingSessionStore.finishAsync(this, lowMemory = stoppedForLowMemory)
                } else {
                    RecordingSessionStore.abandonStartAsync(this)
                }
            } catch (t: Throwable) {
                Log.e(TAG, "Recording session finalization dispatch failed", t)
            }
            try { sendStateBroadcast(STATE_STOP) } catch (_: Throwable) {}
            if (!stateNotified) RecordingStateManager.onRecordingStopped()
            stopping = false
        }
    }

    private fun finalizeMuxer(): Boolean {
        synchronized(this) {
            val muxer = mediaMuxer ?: return false
            if (!muxerStarted) return false
            for (attempt in 0..1) {
                try {
                    muxer.stop()
                    return true
                } catch (t: Throwable) {
                    Log.w(TAG, "Muxer stop attempt ${attempt + 1} failed", t)
                    if (attempt == 0) {
                        try { Thread.sleep(200) } catch (_: InterruptedException) {}
                    }
                }
            }
            return false
        }
    }

    /*
     * Thoroughly frees system memory objects required by projection services.
     */
    private fun cleanup() {
        microphoneEffects?.close(); microphoneEffects = null
        if (displayListenerRegistered) {
            getSystemService(DisplayManager::class.java).unregisterDisplayListener(displayListener)
            displayListenerRegistered = false
        }
        try { virtualDisplay?.release() } catch (_: Exception) {}; virtualDisplay = null
        try { rotationRenderer?.close() } catch (_: Exception) {}; rotationRenderer = null
        try { micRecord?.release() } catch (_: Exception) {}; micRecord = null
        try { sysRecord?.release() } catch (_: Exception) {}; sysRecord = null
        try { privilegedCapture?.stopAndRelease() } catch (_: Exception) {}; privilegedCapture = null
        try { audioEncoder?.stop() } catch (_: Exception) {}
        try { audioEncoder?.release() } catch (_: Exception) {}; audioEncoder = null
        try { videoEncoder?.stop() } catch (_: Exception) {}
        try { videoEncoder?.release() } catch (_: Exception) {}; videoEncoder = null
        try { inputSurface?.release() } catch (_: Exception) {} ; inputSurface = null
        synchronized(this) {
            try { mediaMuxer?.release() } catch (_: Exception) {}; mediaMuxer = null
            muxerStarted = false
        }
        try { mediaProjection?.stop() } catch (_: Exception) {}; mediaProjection = null
        releaseWakeLock()
    }

    @Suppress("DEPRECATION")
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        Log.d(TAG, "onTrimMemory level=$level")
        // Background and UI_HIDDEN trims occur routinely on lock screen / app switching; only stop on critical pressure.
        if (level == TRIM_MEMORY_RUNNING_CRITICAL || level == TRIM_MEMORY_COMPLETE) {
            stopForMemoryPressure()
        }
    }

    @Suppress("DEPRECATION")
    override fun onLowMemory() {
        super.onLowMemory()
        stopForMemoryPressure()
    }

    private fun stopForMemoryPressure() {
        if (!isRecording && !isStarting) return
        val stop = {
            stoppedForLowMemory = true
            safeStopRecording()
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
        if (Looper.myLooper() == Looper.getMainLooper()) stop() else mainHandler.post { stop() }
    }

    /*
     * Dispatches intent to app components signaling recording phase change.
     */
    private fun sendStateBroadcast(state: String) {
        try {
            sendBroadcast(Intent(ACTION_STATE_CHANGED).apply {
                putExtra(EXTRA_STATE, state)
                setPackage(packageName)
            })
        } catch (t: Throwable) {
            Log.w(TAG, "Cannot broadcast recording state $state", t)
        }
    }

    /*
     * Intercepts continuous screen drawing temporarily allowing zero-waste pause mechanisms.
     */
    private fun pauseRecording() {
        if (!isRecording || isPaused) return
        isPaused = true
        pauseStartTimeUs = System.nanoTime() / 1000
        rotationRenderer?.setPaused(true)
        virtualDisplay?.setSurface(null)
        RecordingStateManager.onRecordingPaused()
        sendStateBroadcast(STATE_PAUSE)
        updateNotification()
    }

    /*
     * Continues display capture sequence avoiding time jump glitches within final output.
     */
    private fun resumeRecording() {
        if (!isRecording || !isPaused) return
        val resumeTimeUs = System.nanoTime() / 1000
        totalPausedDurationUs += (resumeTimeUs - pauseStartTimeUs)
        isPaused = false
        rotationRenderer?.setPaused(false)
        updateDisplaySleepState()
        (rotationRenderer?.surface ?: inputSurface)?.let { virtualDisplay?.setSurface(it) }
        RecordingStateManager.onRecordingResumed()
        sendStateBroadcast(STATE_RESUME)
        updateNotification()
    }

    /*
     * Formats duration in milliseconds to HH:mm:ss or mm:ss display format.
     */
    private fun formatDuration(millis: Long): String {
        val totalSeconds = (millis / 1000).coerceAtLeast(0)
        val minutes = totalSeconds / 60
        val seconds = totalSeconds % 60
        val hours = minutes / 60
        return if (hours > 0) {
            String.format(Locale.getDefault(), "%02d:%02d:%02d", hours, minutes % 60, seconds)
        } else {
            String.format(Locale.getDefault(), "%02d:%02d", minutes, seconds)
        }
    }

    /*
     * Crafts the continuous system notification with dynamic pause, draw, mute, camera, and stop controls.
     */
    private fun buildRecordingNotification(): Notification {
        val stopIntent = PendingIntent.getService(this, 0, Intent(this, ScreenRecordService::class.java).apply { action = ACTION_STOP }, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val pauseResumeIntent = PendingIntent.getService(this, 1, Intent(this, ScreenRecordService::class.java).apply { action = if (isPaused) ACTION_RESUME else ACTION_PAUSE }, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val muteIntent = PendingIntent.getService(this, 2, Intent(this, ScreenRecordService::class.java).apply { action = ACTION_TOGGLE_MUTE }, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val cameraIntent = PendingIntent.getActivity(this, 3, Intent(this, CameraPermissionActivity::class.java), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val drawIntent = PendingIntent.getService(this, 4, Intent(this, ScreenRecordService::class.java).apply { action = ACTION_TOGGLE_DRAW }, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

        val contentIntent = PendingIntent.getActivity(
            this,
            5,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val pauseTitle = if (isPaused) getString(R.string.ScreenRecordService_notif_btn_resume) else getString(R.string.ScreenRecordService_notif_btn_pause)
        val pauseIcon = if (isPaused) R.drawable.ic_play else R.drawable.ic_pause

        val muteTitle = if (isMuted) getString(R.string.ScreenRecordService_notif_btn_unmute) else getString(R.string.ScreenRecordService_notif_btn_mute)
        val muteIcon = if (isMuted) R.drawable.ic_mic_off else R.drawable.ic_mic

        val cameraTitle = if (CameraOverlayService.isCameraRunning) getString(R.string.ScreenRecordService_notif_btn_camera_off) else getString(R.string.ScreenRecordService_notif_btn_camera_on)
        val drawTitle = if (DrawOverlayService.isDrawRunning) getString(R.string.ScreenRecordService_notif_btn_draw_off) else getString(R.string.ScreenRecordService_notif_btn_draw_on)

        val activeElapsedMs = RecordingStateManager.getElapsedMillis()
        val formattedPausedTime = formatDuration(activeElapsedMs)
        val notifText = if (isPaused) {
            getString(R.string.ScreenRecordService_notif_text_paused_format, formattedPausedTime)
        } else {
            getString(R.string.ScreenRecordService_notif_text)
        }

        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle(getString(R.string.ScreenRecordService_notif_title))
            .setContentText(notifText)
            .setStyle(NotificationCompat.BigTextStyle().bigText(notifText))
            .setSmallIcon(R.drawable.ic_screen_record)
            .setContentIntent(contentIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .addAction(pauseIcon, pauseTitle, pauseResumeIntent)
            .addAction(R.drawable.ic_stop, getString(R.string.ScreenRecordService_notif_btn_stop), stopIntent)
            .addAction(muteIcon, muteTitle, muteIntent)
            .addAction(R.drawable.ic_camera, cameraTitle, cameraIntent)
            .addAction(R.drawable.ic_draw, drawTitle, drawIntent)

        if (isPaused) {
            builder.setUsesChronometer(false)
            builder.setShowWhen(false)
        } else {
            val chronometerWhen = System.currentTimeMillis() - activeElapsedMs
            builder.setUsesChronometer(true)
            builder.setChronometerCountDown(false)
            builder.setShowWhen(true)
            builder.setWhen(chronometerWhen)
        }

        return builder.build()
    }

    /*
     * Updates the foreground notification dynamically when states change.
     */
    private fun updateNotification() {
        try {
            val manager = getSystemService(NotificationManager::class.java)
            manager.notify(NOTIFICATION_ID, buildRecordingNotification())
        } catch (t: Throwable) {
            Log.w(TAG, "Cannot update recording notification", t)
        }
    }

    /*
     * Generates a modern Notification Channel mandatory for foreground functionality.
     */
    private fun createNotificationChannel() {
        val channel = NotificationChannel(CHANNEL_ID, getString(R.string.ScreenRecordService_notif_title), NotificationManager.IMPORTANCE_LOW)
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    /*
     * Ensures all services, receivers, and hardware captures are cleanly released on destroy.
     */
    override fun onDestroy() {
        serviceDestroyed = true
        liveShowTouchesOverride = null
        RecordingStateManager.setCountingDown(false)
        if (!::configManager.isInitialized) {
            super.onDestroy()
            return
        }
        if (startupPending) {
            // Enqueue rollback before a later session can enqueue its startup commands.
            PrivilegedAccessManager.runAsync(sessionBackend) { restorePrivilegedFeaturesOnStop(onlyChanged = true) }
        }
        if (startAttemptActive && !isRecording) {
            // The service was destroyed before the first frame; never report this as interrupted.
            isStarting = false
            sendStateBroadcast(STATE_START_FAILED)
            RecordingSessionStore.abandonStartAsync(this)
        }
        startAttemptActive = false
        isStarting = false
        safeStopRecording()
        releaseWakeLock()
        if (FloatingBarPolicy.shouldStopOverlayOnRecordingEnd(
                isAlwaysShowEnabled = configManager.isAlwaysShowFloatingBarEnabled,
                hasOverlayPermission = Settings.canDrawOverlays(this)
            )
        ) {
            try { stopService(Intent(this, RecordingOverlayService::class.java)) } catch (_: Throwable) {}
        } else {
            try { startService(Intent(this, RecordingOverlayService::class.java)) } catch (_: Throwable) {}
        }
        RecordingStateManager.notifyListeners()
        super.onDestroy()
    }
}

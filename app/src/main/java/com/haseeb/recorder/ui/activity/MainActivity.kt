package com.haseeb.recorder.ui.activity

import android.annotation.SuppressLint
import android.content.*
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.net.Uri
import android.os.*
import android.provider.MediaStore
import android.provider.Settings
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.ViewGroup

import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import com.haseeb.recorder.R
import com.haseeb.recorder.data.ConfigManager
import com.haseeb.recorder.data.VideoFile
import com.haseeb.recorder.recording.RecordingWarningStore
import com.haseeb.recorder.overlay.FloatingBarPolicy
import com.haseeb.recorder.overlay.RecordingOverlayService
import com.haseeb.recorder.recording.EnhancedAudioWarningStore
import com.haseeb.recorder.recording.ScreenRecordService
import com.haseeb.recorder.recording.RecordingSessionStore
import com.haseeb.recorder.recording.VoipAudioWarningStore
import com.haseeb.recorder.privileged.PrivilegedAccessManager
import com.haseeb.recorder.shizuku.ShizukuManager
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.haseeb.recorder.ui.adapter.VideoAdapter
import com.haseeb.recorder.ui.dialog.SettingsBottomSheet
import com.haseeb.recorder.util.*
import com.haseeb.recorder.databinding.ActivityMainBinding
import kotlinx.coroutines.*

/*
 * Main activity of the Screen Recorder app.
 * Manages permissions, video list display, recording controls,
 * and edge-to-edge window insets.
 */
class MainActivity : AppCompatActivity() {

    companion object {
        private const val REQUEST_PERMISSIONS_CODE = 2001
    }

    private lateinit var binding: ActivityMainBinding
    private lateinit var configManager: ConfigManager
    private lateinit var adapter: VideoAdapter
    private var recoveryDialog: androidx.appcompat.app.AlertDialog? = null
    private var warningDialog: androidx.appcompat.app.AlertDialog? = null
    private var enhancedAudioDialog: androidx.appcompat.app.AlertDialog? = null
    private var voipWarningDialog: androidx.appcompat.app.AlertDialog? = null
    private var autoGrantAttempted = false
    private var overlaySettingsLaunched = false
    private var startupShizukuFlowResolved = false
    private var waitingForShizukuStartup = false
    private val shizukuStartupListener: (Boolean) -> Unit = { _ ->
        binding.root.post {
            if (waitingForShizukuStartup) {
                waitingForShizukuStartup = false
                startupShizukuFlowResolved = true
                // If Shizuku was granted, let it auto-grant supported permissions first.
                if (ShizukuManager.isPermissionGranted()) {
                    autoGrantAttempted = false
                }
                performFullPermissionCheck()
            }
        }
    }

    private val privilegedPermissionListener: (Boolean) -> Unit = { granted ->
        if (granted) {
            autoGrantAttempted = false
            binding.root.post { performFullPermissionCheck() }
        }
    }

    private val recordingStateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == ScreenRecordService.ACTION_STATE_CHANGED) {
                syncRecordingUi()
                loadVideos()
                showRecoveryNotice()
                showWarningNotice()
                showEnhancedAudioWarning()
                showVoipAudioWarning()
            }
        }
    }

    private val videoObserver = object : ContentObserver(Handler(Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean) {
            super.onChange(selfChange)
            loadVideos()
        }
    }

    /*
     * Wraps the base context with the user-selected locale configuration.
     */
    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(LocaleHelper.wrapContext(newBase))
    }

    /*
     * Sets up edge-to-edge drawing, binds the layout, initializes all components,
     * applies window insets, and triggers the permission check flow.
     */
    override fun onCreate(savedInstanceState: Bundle?) {

        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)
        
        binding.root.applyTopInsets()
        binding.appBarLayout.applySystemBarInsets()
        binding.nestedScrollView.applyBottomInsets()
        binding.fabRecord.applyBottomMargin()
        
        initializeComponents()
        setupRecyclerView()
        setupClickListeners()
        registerSystemObservers()
        performFullPermissionCheck()
        handleIncomingIntent(intent)
    }

    /*
     * Handles new incoming intent to open settings when launched via system shortcuts.
     */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    /*
     * Inspects the intent action and displays the settings sheet if requested.
     */
    private fun handleIncomingIntent(intent: Intent?) {
        if (intent?.action == Intent.ACTION_APPLICATION_PREFERENCES) {
            val existing = supportFragmentManager.findFragmentByTag("SettingsBottomSheet")
            if (existing == null) {
                SettingsBottomSheet.newInstance().show(supportFragmentManager, "SettingsBottomSheet")
            }
        }
    }

    /*
     * Initializes ConfigManager and sets the support action bar.
     */
    private fun initializeComponents() {
        configManager = ConfigManager(this)
        setSupportActionBar(binding.toolbar)
    }

    /*
     * Sets up the RecyclerView with a LinearLayoutManager and the video adapter.
     */
    private fun setupRecyclerView() {
        adapter = VideoAdapter(onVideosChanged = { loadVideos() })
        binding.recyclerView.layoutManager = LinearLayoutManager(this)
        binding.recyclerView.adapter = adapter
    }

    /*
     * Attaches click listeners to the record FAB and settings button.
     */
    private fun setupClickListeners() {
        binding.fabRecord.setOnClickListener {
            it.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
            handleRecordAction()
        }

        binding.btnSettings.setOnClickListener {
            it.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
            SettingsBottomSheet.newInstance().show(supportFragmentManager, "SettingsBottomSheet")
        }
    }

    /*
     * Starts the sequential permission validation flow.
     * Only loads videos if all permissions are already granted.
     */
    private fun performFullPermissionCheck() {
        if (isFinishing || isDestroyed) return

        if (!startupShizukuFlowResolved) {
            when {
                ShizukuManager.isPermissionGranted() -> {
                    startupShizukuFlowResolved = true
                }
                ShizukuManager.isShizukuRunning() -> {
                    waitingForShizukuStartup = true
                    ShizukuManager.requestPermissionExplicit()
                    binding.root.postDelayed({
                        if (waitingForShizukuStartup && !isFinishing && !isDestroyed) {
                            waitingForShizukuStartup = false
                            startupShizukuFlowResolved = true
                            performFullPermissionCheck()
                        }
                    }, 60000)
                    return
                }
                else -> {
                    startupShizukuFlowResolved = true
                }
            }
        }

        if (PrivilegedAccessManager.isPermissionGranted() &&
            !autoGrantAttempted &&
            !PrivilegedAccessManager.hasRequiredAppPermissions(this, includeCamera = true)
        ) {
            autoGrantAttempted = true
            PrivilegedAccessManager.runAsync {
                try {
                    PrivilegedAccessManager.grantRequiredPermissions(this)
                } finally {
                    runOnUiThread {
                        if (!isFinishing && !isDestroyed) performFullPermissionCheck()
                    }
                }
            }
            return
        }
        if (!checkAndRequestRuntimePermissions()) return
        if (!checkOverlayPermission()) return
        syncAlwaysOnFloatingBar()
        loadVideos()
    }

    /*
     * Checks and requests runtime permissions adapted for the current Android version.
     * A privileged backend grant is applied before the system prompt is shown.
     */
    private fun checkAndRequestRuntimePermissions(): Boolean {
        val permissions = PrivilegedAccessManager.requiredRuntimePermissions(includeCamera = true)

        val missing = permissions.filter {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }

        return if (missing.isNotEmpty()) {
            ActivityCompat.requestPermissions(this, missing.toTypedArray(), REQUEST_PERMISSIONS_CODE)
            false
        } else {
            true
        }
    }

    /*
     * Checks overlay permission and opens the system settings page once if it is missing.
     */
    private fun checkOverlayPermission(): Boolean {
        if (Settings.canDrawOverlays(this)) return true
        if (overlaySettingsLaunched) return false
        overlaySettingsLaunched = true
        try {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
        } catch (_: Exception) {
            overlaySettingsLaunched = false
        }
        return false
    }

    /*
     * Continues the permission flow after the runtime prompt has been answered.
     */
    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQUEST_PERMISSIONS_CODE &&
            grantResults.isNotEmpty() &&
            grantResults.all { it == PackageManager.PERMISSION_GRANTED }
        ) {
            performFullPermissionCheck()
        }
    }

    /*
     * Starts or stops recording based on the current service state.
     */
    private fun handleRecordAction() {
        if (!ScreenRecordService.isRecording && RecordingSessionStore.isBusy(this)) {
            if (!RecordingSessionStore.isFinishing) RecordingSessionStore.recoverInterruptedSession(this)
            android.widget.Toast.makeText(this, R.string.RecordingSessionStore_busy, android.widget.Toast.LENGTH_LONG).show()
            return
        }
        if (ScreenRecordService.isRecording) {
            startService(Intent(this, ScreenRecordService::class.java).apply {
                action = ScreenRecordService.ACTION_STOP
            })
        } else {
            val intent = Intent(this, MediaProjectionPermissionActivity::class.java).apply {
                putExtra("RECORD_MIC", configManager.isMicEnabled)
                putExtra("RECORD_SYSTEM_AUDIO", configManager.isSystemAudioEnabled)
            }
            startActivity(intent)
        }
    }

    /*
     * Updates the FAB icon and label to match the current recording state.
     */
    private fun syncRecordingUi() {
        val isRecording = ScreenRecordService.isRecording
        binding.fabRecord.apply {
            setIconResource(if (isRecording) R.drawable.ic_stop else R.drawable.ic_screen_record)
            text = if (isRecording) getString(R.string.MainActivity_record_stop) else getString(R.string.MainActivity_record_start)
        }
    }

    /*
     * Loads screen recordings rapidly from MediaStore and immediately populates the user interface.
     */
    @SuppressLint("Range")
    private fun loadVideos() {
        lifecycleScope.launch(Dispatchers.IO) {
            val videos = mutableListOf<VideoFile>()
            val projection = arrayOf(
                MediaStore.Video.Media._ID,
                MediaStore.Video.Media.DISPLAY_NAME,
                MediaStore.Video.Media.DURATION,
                MediaStore.Video.Media.SIZE,
                MediaStore.Video.Media.DATE_ADDED,
                MediaStore.Video.Media.WIDTH,
                MediaStore.Video.Media.HEIGHT
            )

            val selection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                "(${MediaStore.Video.Media.DISPLAY_NAME} LIKE ? OR ${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ?) AND ${MediaStore.MediaColumns.IS_PENDING} = 0"
            } else {
                "${MediaStore.Video.Media.DISPLAY_NAME} LIKE ?"
            }
            val selectionArgs = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                arrayOf("ScreenRecord_%.mp4", "DCIM/ScreenRecorder%")
            } else {
                arrayOf("ScreenRecord_%.mp4")
            }

            contentResolver.query(
                MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                projection,
                selection,
                selectionArgs,
                "${MediaStore.Video.Media.DATE_ADDED} DESC"
            )?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media._ID)
                val nameCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DISPLAY_NAME)
                val durCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DURATION)
                val sizeCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.SIZE)
                val dateCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DATE_ADDED)
                val widthCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.WIDTH)
                val heightCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.HEIGHT)

                while (cursor.moveToNext()) {
                    val id = cursor.getLong(idCol)
                    val name = cursor.getString(nameCol) ?: ""
                    val duration = cursor.getLong(durCol)
                    val size = cursor.getLong(sizeCol)
                    val dateAdded = cursor.getLong(dateCol)
                    val width = cursor.getInt(widthCol)
                    val height = cursor.getInt(heightCol)

                    if (size > 0L) {
                        val uri = Uri.withAppendedPath(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, id.toString())
                        val fallbackQuality = if (width > 0 && height > 0) getString(R.string.video_quality_p_format, kotlin.math.min(width, height)) else null
                        videos.add(VideoFile(id, uri, name, duration, size, dateAdded, fallbackQuality))
                    }
                }
            }

            val customUriString = configManager.customStorageUri
            if (!customUriString.isNullOrEmpty()) {
                try {
                    val treeUri = Uri.parse(customUriString)
                    val pickedDir = androidx.documentfile.provider.DocumentFile.fromTreeUri(this@MainActivity, treeUri)
                    if (pickedDir != null && pickedDir.isDirectory) {
                        val docFiles = pickedDir.listFiles()
                        for (docFile in docFiles) {
                            val docName = docFile.name ?: continue
                            if (docFile.isFile && docName.endsWith(".mp4", ignoreCase = true)) {
                                val alreadyAdded = videos.any { it.name == docName }
                                if (!alreadyAdded && docFile.length() > 0L) {
                                    val generatedId = docName.hashCode().toLong()
                                    videos.add(
                                        VideoFile(
                                            id = generatedId,
                                            uri = docFile.uri,
                                            name = docName,
                                            duration = 0L,
                                            size = docFile.length(),
                                            dateAdded = docFile.lastModified() / 1000,
                                            qualityFps = null
                                        )
                                    )
                                }
                            }
                        }
                    }
                } catch (_: Exception) {
                }
            }

            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
                val directory = java.io.File(getExternalFilesDir(Environment.DIRECTORY_MOVIES) ?: filesDir, "ScreenRecorder")
                directory.listFiles()?.filter { it.extension.equals("mp4", ignoreCase = true) && it.length() > 0 }
                    ?.forEach { file ->
                        if (videos.none { it.name == file.name }) {
                            val uri = androidx.core.content.FileProvider.getUriForFile(this@MainActivity,
                                "$packageName.recording_files", file)
                            videos.add(VideoFile(file.name.hashCode().toLong(), uri, file.name,
                                0L, file.length(), file.lastModified() / 1000, null))
                        }
                    }
            }
            videos.sortByDescending { it.dateAdded }

            val initialList = ArrayList(videos)
            withContext(Dispatchers.Main) {
                adapter.submitList(initialList)
                val isEmpty = initialList.isEmpty()
                binding.emptyView.visibility = if (isEmpty) View.VISIBLE else View.GONE
                binding.recyclerView.visibility = if (isEmpty) View.GONE else View.VISIBLE
            }

            if (videos.isNotEmpty()) {
                var hasUpdates = false
                val enrichedVideos = videos.map { video ->
                    val (extractedDuration, qualityFps) = VideoMetadataUtils.extractMetadata(this@MainActivity, video.uri)
                    val finalDuration = if (extractedDuration > 0L) extractedDuration else video.duration
                    if (finalDuration != video.duration || qualityFps != video.qualityFps) {
                        hasUpdates = true
                        video.copy(duration = finalDuration, qualityFps = qualityFps ?: video.qualityFps)
                    } else {
                        video
                    }
                }
                if (hasUpdates) {
                    withContext(Dispatchers.Main) {
                        adapter.submitList(enrichedVideos)
                    }
                }
            }
        }
    }

    /*
     * Registers the MediaStore content observer and the recording state broadcast receiver.
     */
    @SuppressLint("UnspecifiedRegisterReceiverFlag")
    private fun registerSystemObservers() {
        contentResolver.registerContentObserver(
            MediaStore.Video.Media.EXTERNAL_CONTENT_URI, true, videoObserver
        )
        val filter = IntentFilter(ScreenRecordService.ACTION_STATE_CHANGED)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(recordingStateReceiver, filter, Context.RECEIVER_EXPORTED)
        } else {
            registerReceiver(recordingStateReceiver, filter)
        }
    }

    override fun onStart() {
        super.onStart()
        PrivilegedAccessManager.addPermissionListener(privilegedPermissionListener)
        ShizukuManager.addPermissionListener(shizukuStartupListener)
    }

    override fun onStop() {
        ShizukuManager.removePermissionListener(shizukuStartupListener)
        PrivilegedAccessManager.removePermissionListener(privilegedPermissionListener)
        super.onStop()
    }

    /*
     * Syncs the FAB state whenever the activity comes to the foreground.
     */
    override fun onResume() {
        super.onResume()
        syncRecordingUi()
        syncAlwaysOnFloatingBar()
        if (overlaySettingsLaunched && Settings.canDrawOverlays(this)) {
            // Continue the permission flow after the user returns from the overlay settings page.
            overlaySettingsLaunched = false
            autoGrantAttempted = false
            performFullPermissionCheck()
        }
        if (waitingForShizukuStartup) {
            binding.root.postDelayed({
                if (waitingForShizukuStartup && !isFinishing && !isDestroyed) {
                    // Dialog dismissed/returned without a resolved grant; continue startup flow.
                    waitingForShizukuStartup = false
                    startupShizukuFlowResolved = true
                    performFullPermissionCheck()
                }
            }, 500)
        }
    }

    private fun syncAlwaysOnFloatingBar() {
        val shouldRun = FloatingBarPolicy.shouldRunOverlayService(
            isRecording = ScreenRecordService.isRecording,
            isStarting = ScreenRecordService.isStarting,
            isOverlayEnabledDuringRecording = configManager.isRecordingOverlayEnabled,
            isAlwaysShowEnabled = configManager.isAlwaysShowFloatingBarEnabled,
            hasOverlayPermission = Settings.canDrawOverlays(this)
        )
        if (shouldRun) {
            startService(Intent(this, RecordingOverlayService::class.java))
        } else {
            stopService(Intent(this, RecordingOverlayService::class.java))
        }
    }

    override fun onPostResume() {
        super.onPostResume()
        if (!ScreenRecordService.isRecording && !ScreenRecordService.isStarting &&
            !RecordingSessionStore.isFinishing && RecordingSessionStore.hasSession(this)) {
            RecordingSessionStore.recoverInterruptedSession(this)
        }
        showRecoveryNotice()
        showWarningNotice()
        showEnhancedAudioWarning()
        showVoipAudioWarning()
    }

    private fun showRecoveryNotice() {
        if (!lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED) || recoveryDialog != null) return
        val message = RecordingSessionStore.notice(this) ?: return
        recoveryDialog = MaterialAlertDialogBuilder(this)
            .setTitle(R.string.RecordingSessionStore_title)
            .setMessage(message)
            .setPositiveButton(android.R.string.ok) { _, _ -> RecordingSessionStore.acknowledgeNotice(this, message) }
            .setOnDismissListener {
                recoveryDialog = null
                if (RecordingSessionStore.notice(this) != message) showRecoveryNotice()
            }
            .show()
    }

    private fun showWarningNotice() {
        if (!lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED) || warningDialog != null) return
        val message = RecordingWarningStore.pendingWarning(this) ?: return
        warningDialog = MaterialAlertDialogBuilder(this)
            .setTitle(R.string.ScreenRecordService_warn_video_title)
            .setMessage(message)
            .setPositiveButton(android.R.string.ok) { _, _ -> RecordingWarningStore.acknowledgeWarning(this, message) }
            .setOnDismissListener {
                warningDialog = null
                if (RecordingWarningStore.pendingWarning(this) != message) showWarningNotice()
            }
            .show()
    }

    private fun showEnhancedAudioWarning() {
        if (!lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED) || enhancedAudioDialog != null) return
        val message = EnhancedAudioWarningStore.pendingWarning(this) ?: return
        enhancedAudioDialog = MaterialAlertDialogBuilder(this)
            .setTitle(R.string.EnhancedAudio_warn_title)
            .setMessage(message)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                EnhancedAudioWarningStore.acknowledgeWarning(this, message)
            }
            .setOnDismissListener {
                enhancedAudioDialog = null
                if (EnhancedAudioWarningStore.pendingWarning(this) != message) showEnhancedAudioWarning()
            }
            .show()
    }

    private fun showVoipAudioWarning() {
        if (!lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED) || voipWarningDialog != null) return
        val message = VoipAudioWarningStore.pendingWarning(this) ?: return
        voipWarningDialog = MaterialAlertDialogBuilder(this)
            .setTitle(R.string.VoipAudio_warn_title)
            .setMessage(message)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                VoipAudioWarningStore.acknowledgeWarning(this, message)
            }
            .setOnDismissListener {
                voipWarningDialog = null
                if (VoipAudioWarningStore.pendingWarning(this) != message) showVoipAudioWarning()
            }
            .show()
    }

    /*
     * Unregisters the content observer and broadcast receiver to prevent memory leaks.
     */
    override fun onDestroy() {
        super.onDestroy()
        contentResolver.unregisterContentObserver(videoObserver)
        unregisterReceiver(recordingStateReceiver)
    }
}

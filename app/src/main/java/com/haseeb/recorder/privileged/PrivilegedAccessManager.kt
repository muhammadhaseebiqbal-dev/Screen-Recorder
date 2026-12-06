package com.haseeb.recorder.privileged

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import androidx.core.app.NotificationCompat
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.provider.Settings
import android.os.Looper
import android.util.Log
import com.haseeb.recorder.data.ConfigManager
import com.haseeb.recorder.dhizuku.DhizukuManager
import com.haseeb.recorder.R
import com.haseeb.recorder.recording.EnhancedAudioDiagnostics
import com.haseeb.recorder.recording.VoipAudioDiagnostics
import com.haseeb.recorder.shizuku.ShizukuManager
import com.haseeb.recorder.ui.activity.MainActivity
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors

/** Routes advanced controls through the backend explicitly selected in settings. */
object PrivilegedAccessManager {
    private const val TAG = "PrivilegedAccess"
    private const val ALL_GRANTED_CHANNEL = "privileged_all_permissions_granted"
    private const val ALL_GRANTED_NOTIFICATION_ID = 7
    private val worker = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())
    private val listeners = CopyOnWriteArrayList<(Boolean) -> Unit>()
    private val runner = ShellCommandRunner()
    private val root = RootShell(runner::run)
    private val router = PrivilegedBackendRouter(
        rootGranted = { root.isGranted },
        shizukuGranted = ShizukuManager::isPermissionGranted,
        rootCommand = root::execute,
        shizukuCommand = ShizukuManager::executeShell,
        rootCommandResult = root::executeForResult,
        shizukuCommandResult = ShizukuManager::executeShellResult,
        dhizukuGranted = DhizukuManager::isPermissionGranted,
        dhizukuCommand = DhizukuManager::executeShell,
        dhizukuCommandResult = DhizukuManager::executeShellResult
    )
    private val taskBackend = ThreadLocal<String>()
    private val autoGrantRunning = java.util.concurrent.atomic.AtomicBoolean(false)
    private lateinit var config: ConfigManager
    private lateinit var appContext: Context
    @Volatile var isRequestingPermission = false
        private set

    val backend: String get() = config.privilegedBackend

    val usesRoot: Boolean get() = backend == ConfigManager.BACKEND_ROOT

    val usesDhizuku: Boolean get() = backend == ConfigManager.BACKEND_DHIZUKU

    var immersivePolicyControlOriginal: String?
        get() = config.immersivePolicyControlOriginal
        set(value) { config.immersivePolicyControlOriginal = value }

    fun init(context: Context) {
        appContext = context.applicationContext
        config = ConfigManager(appContext)
        ShizukuManager.addPermissionListener {
            if (backend == ConfigManager.BACKEND_SHIZUKU) {
                notifyListeners()
                autoGrantPermissionsIfGranted()
            }
        }
        ShizukuManager.addBinderListener { if (backend == ConfigManager.BACKEND_SHIZUKU) notifyListeners() }
        ShizukuManager.init { backend == ConfigManager.BACKEND_SHIZUKU }
        DhizukuManager.addPermissionListener {
            if (backend == ConfigManager.BACKEND_DHIZUKU) {
                notifyListeners()
                autoGrantPermissionsIfGranted()
            }
        }
        DhizukuManager.init(appContext)
        if (backend == ConfigManager.BACKEND_ROOT) requestPermission()
        autoGrantPermissionsIfGranted()
    }

    fun isPermissionGranted(): Boolean =
        router.isGranted(taskBackend.get() ?: backend)

    fun addPermissionListener(listener: (Boolean) -> Unit) { listeners.addIfAbsent(listener) }
    fun removePermissionListener(listener: (Boolean) -> Unit) { listeners.remove(listener) }

    fun selectBackend(backend: String) {
        config.privilegedBackend = backend
        notifyListeners()
        requestPermission()
        autoGrantPermissionsIfGranted()
    }

    fun requestPermission() {
        if (isRequestingPermission) return
        when (backend) {
            ConfigManager.BACKEND_ROOT -> requestRootPermission()
            ConfigManager.BACKEND_DHIZUKU -> requestDhizukuPermission()
            else -> {
                ShizukuManager.requestPermissionExplicit()
                notifyListeners()
            }
        }
    }

    private fun requestRootPermission() {
        isRequestingPermission = true
        notifyListeners()
        runAsync(ConfigManager.BACKEND_ROOT) {
            try { root.requestPermission() }
            finally {
                isRequestingPermission = false
                autoGrantPermissionsIfGranted()
                notifyListeners()
            }
        }
    }

    private fun requestDhizukuPermission() {
        isRequestingPermission = true
        notifyListeners()
        DhizukuManager.requestPermission {
            isRequestingPermission = false
            autoGrantPermissionsIfGranted()
            notifyListeners()
        }
    }

    /*
     * Grants every permission this app needs as soon as the selected backend becomes available.
     * Shell-capable backends can grant runtime, app-op, and secure-setting access without dialogs.
     */
    private fun autoGrantPermissionsIfGranted() {
        if (!::appContext.isInitialized || !::config.isInitialized) return
        if (!isPermissionGranted()) return
        if (::config.isInitialized && config.hasNotifiedAllPermissionsGranted) return
        if (!autoGrantRunning.compareAndSet(false, true)) return
        runAsync {
            try {
                val hadAllRequiredBefore = hasRequiredAppPermissions(appContext, includeCamera = true)
                val allGranted = grantRequiredPermissions(appContext)
                // Only notify when the selected automated backend completed the grant flow;
                // never for permissions that were already manually satisfied.
                if (!hadAllRequiredBefore && allGranted) {
                    notifyAllPermissionsGranted(appContext)
                }
            } catch (t: Throwable) {
                Log.w(TAG, "Automatic permission grant failed: ${t.message}")
            } finally {
                autoGrantRunning.set(false)
            }
        }
    }

    /*
     * Confirms that the automatic grant completed by notifying the user once all required
     * recording permissions are available.
     */
    fun notifyAllPermissionsGranted(context: Context) {
        if (!isPermissionGranted()) return
        if (::config.isInitialized && config.hasNotifiedAllPermissionsGranted) return
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(
                ALL_GRANTED_CHANNEL,
                context.getString(R.string.privileged_permissions_granted_title),
                NotificationManager.IMPORTANCE_LOW
            )
        )
        val intent = PendingIntent.getActivity(context, ALL_GRANTED_NOTIFICATION_ID, Intent(context, MainActivity::class.java)
            .addFlags(android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        try {
            manager.notify(
                ALL_GRANTED_NOTIFICATION_ID,
                NotificationCompat.Builder(context, ALL_GRANTED_CHANNEL)
                    .setSmallIcon(R.drawable.ic_screen_record)
                    .setContentTitle(context.getString(R.string.privileged_permissions_granted_title))
                    .setContentText(context.getString(R.string.privileged_permissions_granted_text))
                    .setStyle(NotificationCompat.BigTextStyle().bigText(context.getString(R.string.privileged_permissions_granted_text)))
                    .setContentIntent(intent)
                    .setAutoCancel(true)
                    .build()
            )
            if (::config.isInitialized) config.hasNotifiedAllPermissionsGranted = true
        } catch (t: Throwable) {
            Log.w(TAG, "Cannot notify automatic permission grant", t)
        }
    }

    /*
     * Returns the runtime permissions the recorder needs before it can start a session.
     */
    fun requiredRuntimePermissions(includeCamera: Boolean = true): List<String> {
        val permissions = mutableListOf(Manifest.permission.RECORD_AUDIO)
        if (includeCamera) permissions.add(Manifest.permission.CAMERA)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            permissions.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        return permissions
    }

    fun hasRequiredAppPermissions(context: Context, includeCamera: Boolean = false): Boolean {
        val runtimeGranted = requiredRuntimePermissions(includeCamera).all {
            context.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED
        }
        return runtimeGranted && Settings.canDrawOverlays(context)
    }

    /*
     * Grants overlay, runtime, secure-settings, media-projection, and optional capture access
     * through the selected backend. Verification happens locally so callers can retry only
     * when something is still missing.
     */
    fun grantRequiredPermissions(context: Context): Boolean {
        if (!isPermissionGranted()) return false
        val app = context.packageName
        val commands = mutableListOf(
            "pm grant $app ${Manifest.permission.RECORD_AUDIO}",
            "pm grant $app ${Manifest.permission.CAMERA}",
            "cmd appops set $app RECORD_AUDIO allow",
            "cmd appops set $app CAMERA allow",
            "cmd appops set $app SYSTEM_ALERT_WINDOW allow",
            "appops set $app SYSTEM_ALERT_WINDOW allow"
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            commands.add("pm grant $app ${Manifest.permission.POST_NOTIFICATIONS}")
        }
        commands.add("pm grant $app ${Manifest.permission.WRITE_SECURE_SETTINGS}")
        for (command in commands) {
            try {
                executeShell(command)
            } catch (t: Throwable) {
                Log.w(TAG, "Permission command failed '$command': ${t.message}")
            }
        }
        if (config.isShizukuDirectRecordingEnabled) {
            try { grantProjectMediaPermission(context) } catch (_: Throwable) {}
        }
        if (config.isShizukuEnhancedAudioEnabled) {
            try { grantEnhancedAudioPermission(context) } catch (_: Throwable) {}
        }
        return hasRequiredAppPermissions(context, includeCamera = false)
    }

    private fun notifyListeners() {
        mainHandler.post { listeners.forEach { it(isPermissionGranted()) } }
    }

    fun runAsync(backend: String = this.backend, task: () -> Unit) {
        worker.execute {
            taskBackend.set(backend)
            try { task() } finally { taskBackend.remove() }
        }
    }

    fun executeShell(command: String): Boolean {
        val selectedBackend = taskBackend.get() ?: backend
        val wasGranted = router.isGranted(selectedBackend)
        val success = router.execute(selectedBackend, command)
        if (wasGranted && !router.isGranted(selectedBackend)) notifyListeners()
        return success
    }

    fun readGlobalSetting(key: String): String? = try {
        Settings.Global.getString(appContext.contentResolver, key)
    } catch (_: Exception) {
        null
    }

    fun writeGlobalSetting(key: String, value: String?): Boolean = try {
        Settings.Global.putString(appContext.contentResolver, key, value)
        true
    } catch (_: Exception) {
        false
    }

    fun hasSecureSettingsPermission(): Boolean =
        appContext.checkSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS) ==
            PackageManager.PERMISSION_GRANTED

    fun ensureSecureSettingsPermission(): Boolean {
        if (hasSecureSettingsPermission()) return true
        executeShell("pm grant ${appContext.packageName} ${Manifest.permission.WRITE_SECURE_SETTINGS}")
        return hasSecureSettingsPermission()
    }

    /*
     * All supported privileged backends execute shell commands. Dhizuku is device-owner based
     * and may be able to apply settings/appops through its shell; do not gate UI on stale
     * Shizuku/root-granted local permission state.
     */
    fun canControlSystemSettings(backend: String = taskBackend.get() ?: this.backend): Boolean = when (backend) {
        ConfigManager.BACKEND_ROOT, ConfigManager.BACKEND_SHIZUKU, ConfigManager.BACKEND_DHIZUKU -> true
        else -> hasSecureSettingsPermission()
    }

    fun canControlEnhancedAudio(backend: String = taskBackend.get() ?: this.backend): Boolean = when (backend) {
        ConfigManager.BACKEND_ROOT, ConfigManager.BACKEND_SHIZUKU, ConfigManager.BACKEND_DHIZUKU -> true
        else -> false
    }

    fun canControlProjectMedia(backend: String = taskBackend.get() ?: this.backend): Boolean = when (backend) {
        ConfigManager.BACKEND_ROOT, ConfigManager.BACKEND_SHIZUKU, ConfigManager.BACKEND_DHIZUKU -> true
        else -> false
    }

    @Suppress("DEPRECATION")
    private fun isProjectMediaAllowed(): Boolean = try {
        val appOps = appContext.getSystemService(Context.APP_OPS_SERVICE) as? android.app.AppOpsManager
        val mode = when {
            appOps == null -> android.app.AppOpsManager.MODE_ERRORED
            android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q ->
                appOps.unsafeCheckOpNoThrow(
                    "android:project_media",
                    android.os.Process.myUid(),
                    appContext.packageName
                )
            else -> appOps.checkOpNoThrow(
                "android:project_media",
                android.os.Process.myUid(),
                appContext.packageName
            )
        }
        mode == android.app.AppOpsManager.MODE_ALLOWED
    } catch (_: Throwable) {
        false
    }

    fun setShowTouches(enabled: Boolean): Boolean {
        val value = if (enabled) 1 else 0
        // A previous Shizuku/root grant survives a switch to Dhizuku, so prefer the
        // in-process write whenever this app itself is allowed to change secure settings.
        if (hasSecureSettingsPermission()) {
            val written = try {
                Settings.System.putInt(appContext.contentResolver, "show_touches", value)
            } catch (_: Exception) {
                false
            }
            if (written) return true
        }
        val result = executeShellForOutput("settings put system show_touches $value")
        return result.success
    }

    fun executeShellForOutput(command: String): ShellResult {
        val selectedBackend = taskBackend.get() ?: backend
        if (!router.isGranted(selectedBackend)) return ShellResult(null)
        return router.executeForResult(selectedBackend, command)
    }

    fun setImmersiveMode(enabled: Boolean): Boolean = ImmersiveModeState.setEnabled(enabled)

    internal fun getEnhancedAudioCapabilities(
        context: Context,
        backend: String = taskBackend.get() ?: this.backend
    ): EnhancedAudioDiagnostics.CapabilitySummary {
        val pm = android.content.pm.PackageManager.PERMISSION_GRANTED
        val appAudioOutput = context.checkSelfPermission("android.permission.CAPTURE_AUDIO_OUTPUT") == pm
        val appMediaOutput = context.checkSelfPermission("android.permission.CAPTURE_MEDIA_OUTPUT") == pm
        val remoteMedia = backend == ConfigManager.BACKEND_SHIZUKU &&
            ShizukuManager.hasRemotePermission("android.permission.CAPTURE_MEDIA_OUTPUT")
        val remoteAudio = backend == ConfigManager.BACKEND_SHIZUKU &&
            ShizukuManager.hasRemotePermission("android.permission.CAPTURE_AUDIO_OUTPUT")
        return EnhancedAudioDiagnostics.CapabilitySummary(
            appHasCaptureAudioOutput = appAudioOutput,
            appHasCaptureMediaOutput = appMediaOutput,
            shizukuRemoteHasCaptureMedia = remoteMedia,
            shizukuRemoteHasCaptureAudio = remoteAudio
        )
    }

    internal fun getVoipAudioCapability(context: Context): VoipAudioDiagnostics.VoipCapability {
        val pm = android.content.pm.PackageManager.PERMISSION_GRANTED
        val voiceComm = context.checkSelfPermission("android.permission.CAPTURE_VOICE_COMMUNICATION_OUTPUT") == pm
        val privileged = context.checkSelfPermission("android.permission.CAPTURE_AUDIO_OUTPUT") == pm ||
            context.checkSelfPermission("android.permission.CAPTURE_MEDIA_OUTPUT") == pm
        return VoipAudioDiagnostics.VoipCapability(voiceComm, privileged)
    }

    fun grantEnhancedAudioPermission(context: Context): Boolean {
        if (getEnhancedAudioCapabilities(context).hasAnyPrivilegedCapture ||
            getVoipAudioCapability(context).hasVoiceCommCapturePermission
        ) return true
        val app = context.packageName
        executeShell("pm grant $app android.permission.CAPTURE_AUDIO_OUTPUT")
        executeShell("pm grant $app android.permission.CAPTURE_MEDIA_OUTPUT")
        executeShell("pm grant $app android.permission.CAPTURE_VOICE_COMMUNICATION_OUTPUT")
        executeShell("cmd appops set $app CAPTURE_AUDIO_OUTPUT allow")
        executeShell("cmd appops set $app CAPTURE_MEDIA_OUTPUT allow")
        executeShell("cmd appops set $app PROJECT_MEDIA allow")
        executeShell("cmd appops set $app RECORD_AUDIO allow")
        return getEnhancedAudioCapabilities(context).hasAnyPrivilegedCapture ||
            getVoipAudioCapability(context).hasVoiceCommCapturePermission
    }

    fun grantProjectMediaPermission(context: Context): Boolean {
        if (isProjectMediaAllowed()) return true
        val app = context.packageName
        val permission = executeShell("pm grant $app android.permission.PROJECT_MEDIA")
        val project = executeShell("cmd appops set $app PROJECT_MEDIA allow")
        val legacy = executeShell("appops set $app 46 allow")
        return permission || project || legacy || isProjectMediaAllowed()
    }
}

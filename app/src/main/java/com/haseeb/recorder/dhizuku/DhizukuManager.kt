package com.haseeb.recorder.dhizuku

import android.content.Context
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.haseeb.recorder.privileged.ShellCommandRunner
import com.haseeb.recorder.privileged.ShellResult
import com.rosan.dhizuku.api.Dhizuku
import com.rosan.dhizuku.api.DhizukuRequestPermissionListener
import java.util.concurrent.CopyOnWriteArrayList

/*
 * Manages Dhizuku device-owner service discovery, permission prompts, and remote shell execution.
 */
object DhizukuManager {

    private const val TAG = "DhizukuManager"

    private val runner = ShellCommandRunner()
    private val mainHandler = Handler(Looper.getMainLooper())
    private val permissionListeners = CopyOnWriteArrayList<() -> Unit>()

    @Volatile private var appContext: Context? = null
    @Volatile private var lastPermission = false

    /*
     * Initializes Dhizuku once for the application context.
     */
    fun init(context: Context) {
        appContext = context.applicationContext
        try {
            val initialized = Dhizuku.init(appContext ?: context.applicationContext)
            lastPermission = if (initialized) safelyReadPermission() else false
        } catch (t: Throwable) {
            Log.w(TAG, "Dhizuku init failed: ${t.message}")
            lastPermission = false
        }
    }

    /*
     * Returns whether Dhizuku is installed, activated, and reachable.
     */
    fun isAvailable(): Boolean {
        val context = appContext ?: return false
        return try {
            Dhizuku.init(context) && Dhizuku.isAvailable()
        } catch (t: Throwable) {
            Log.w(TAG, "Dhizuku availability check failed: ${t.message}")
            false
        }
    }

    /*
     * Checks the current API permission grant without throwing.
     */
    fun isPermissionGranted(): Boolean {
        if (!isAvailable()) {
            lastPermission = false
            return false
        }
        return safelyReadPermission()
    }

    private fun safelyReadPermission(): Boolean = try {
        Dhizuku.isPermissionGranted().also { lastPermission = it }
    } catch (t: Throwable) {
        Log.w(TAG, "Dhizuku permission check failed: ${t.message}")
        lastPermission = false
        false
    }

    /*
     * Requests Dhizuku API permission, notifying the callback with the final result.
     */
    fun requestPermission(onResult: (Boolean) -> Unit = {}) {
        if (!isAvailable()) {
            notifyListeners()
            onResult(false)
            return
        }
        if (isPermissionGranted()) {
            notifyListeners()
            onResult(true)
            return
        }
        try {
            Dhizuku.requestPermission(object : DhizukuRequestPermissionListener() {
                override fun onRequestPermission(grantResult: Int) {
                    val granted = grantResult == PackageManager.PERMISSION_GRANTED
                    lastPermission = granted
                    mainHandler.post {
                        notifyListeners()
                        onResult(granted)
                    }
                }
            })
        } catch (t: Throwable) {
            Log.w(TAG, "Dhizuku permission request failed: ${t.message}")
            notifyListeners()
            onResult(false)
        }
    }

    fun addPermissionListener(listener: () -> Unit) {
        permissionListeners.addIfAbsent(listener)
    }

    fun removePermissionListener(listener: () -> Unit) {
        permissionListeners.remove(listener)
    }

    private fun notifyListeners() {
        mainHandler.post { permissionListeners.forEach { it() } }
    }

    /*
     * Executes a command inside the Dhizuku device-owner process.
     */
    fun executeShell(command: String): Boolean = executeShellResult(command).success

    fun executeShellResult(command: String): ShellResult {
        if (!isPermissionGranted()) return ShellResult(null)
        return try {
            val process = Dhizuku.newProcess(arrayOf("sh", "-c", command), null, null)
            runner.runProcess(process)
        } catch (t: Throwable) {
            Log.w(TAG, "Dhizuku command failed '$command': ${t.message}")
            ShellResult(null)
        }
    }

    /*
     * Returns the Dhizuku server version for diagnostics, or 0 when unavailable.
     */
    fun versionCode(): Int = try {
        if (isAvailable()) Dhizuku.getVersionCodeOr(0) else 0
    } catch (_: Throwable) {
        0
    }

    internal fun snapshotPermission(): Boolean = lastPermission
}

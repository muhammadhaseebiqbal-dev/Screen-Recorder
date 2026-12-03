package com.haseeb.recorder.privileged

import com.haseeb.recorder.data.ConfigManager

/** Never falls back to a different privilege provider without a settings change. */
internal class PrivilegedBackendRouter(
    private val rootGranted: () -> Boolean,
    private val shizukuGranted: () -> Boolean,
    private val rootCommand: (String) -> Boolean,
    private val shizukuCommand: (String) -> Boolean,
    private val rootCommandResult: (String) -> ShellResult = { ShellResult(null) },
    private val shizukuCommandResult: (String) -> ShellResult = { ShellResult(null) },
    private val dhizukuGranted: () -> Boolean = { false },
    private val dhizukuCommand: (String) -> Boolean = { false },
    private val dhizukuCommandResult: (String) -> ShellResult = { ShellResult(null) }
) {
    fun isGranted(backend: String): Boolean = when (backend) {
        ConfigManager.BACKEND_ROOT -> rootGranted()
        ConfigManager.BACKEND_DHIZUKU -> dhizukuGranted()
        else -> shizukuGranted()
    }

    fun execute(backend: String, command: String): Boolean {
        if (!isGranted(backend)) return false
        return when (backend) {
            ConfigManager.BACKEND_ROOT -> rootCommand(command)
            ConfigManager.BACKEND_DHIZUKU -> dhizukuCommand(command)
            else -> shizukuCommand(command)
        }
    }

    fun executeForResult(backend: String, command: String): ShellResult {
        if (!isGranted(backend)) return ShellResult(null)
        return when (backend) {
            ConfigManager.BACKEND_ROOT -> rootCommandResult(command)
            ConfigManager.BACKEND_DHIZUKU -> dhizukuCommandResult(command)
            else -> shizukuCommandResult(command)
        }
    }
}

package com.haseeb.recorder.privileged

object ImmersiveModeState {
    @Synchronized
    fun setEnabled(enabled: Boolean): Boolean {
        if (enabled) {
            if (PrivilegedAccessManager.immersivePolicyControlOriginal == null) {
                val value = PrivilegedAccessManager.readGlobalSetting("policy_control")?.trim()
                PrivilegedAccessManager.immersivePolicyControlOriginal =
                    if (value.isNullOrEmpty() || value == "null") "" else value
            }
            val applied = when {
                PrivilegedAccessManager.ensureSecureSettingsPermission() ->
                    PrivilegedAccessManager.writeGlobalSetting("policy_control", "immersive.full=*")
                else -> PrivilegedAccessManager.executeShell(
                    "settings put global policy_control ${shellQuote("immersive.full=*")}"
                )
            }
            return applied
        }

        val original = PrivilegedAccessManager.immersivePolicyControlOriginal ?: return true
        val success = when {
            PrivilegedAccessManager.ensureSecureSettingsPermission() ->
                PrivilegedAccessManager.writeGlobalSetting("policy_control", original.ifEmpty { null })
            else -> if (original.isEmpty()) {
                PrivilegedAccessManager.executeShell("settings delete global policy_control")
            } else {
                PrivilegedAccessManager.executeShell(
                    "settings put global policy_control ${shellQuote(original)}"
                )
            }
        }
        if (success) PrivilegedAccessManager.immersivePolicyControlOriginal = null
        return success
    }

    private fun shellQuote(value: String): String = "'" + value.replace("'", "'\\''") + "'"
}

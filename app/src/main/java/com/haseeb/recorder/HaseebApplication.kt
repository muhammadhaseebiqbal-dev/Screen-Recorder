package com.haseeb.recorder

import android.app.Application
import android.content.Context
import android.provider.Settings
import androidx.appcompat.app.AppCompatDelegate
import com.google.android.material.color.DynamicColors
import com.google.android.material.color.DynamicColorsOptions
import com.haseeb.recorder.data.ConfigManager
import com.haseeb.recorder.privileged.PrivilegedAccessManager
import com.haseeb.recorder.recording.RecordingSessionStore
import com.haseeb.recorder.util.LocaleHelper

/*
 * Application class that runs before any activity.
 * Applies the saved theme mode, language locale, and registers dynamic colors with a precondition.
 */
class HaseebApplication : Application() {

    /*
     * Wraps application base context with saved locale.
     */
    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(LocaleHelper.wrapContext(base))
    }

    /*
     * Sets up theme, dynamic color registration, locale, and silent Shizuku manager initialization.
     */
    override fun onCreate() {
        super.onCreate()
        RecordingSessionStore.recoverInterruptedSession(this)
        val config = ConfigManager(this)
        config.applyDefaults()

        AppCompatDelegate.setDefaultNightMode(config.getThemeModeValue())
        LocaleHelper.applyLanguage(config.appLanguage)
        DynamicColors.applyToActivitiesIfAvailable(
            this,
            DynamicColorsOptions.Builder()
                .setPrecondition { _, _ ->
                    config.isDynamicColorsEnabled
                }
                .build()
        )

        PrivilegedAccessManager.init(this)
        recoverShowTouches(config)
    }

    /*
     * Restores Show Taps if a previous recording process died before it could undo
     * its own off-to-on change. A manually changed setting is left untouched.
     */
    private fun recoverShowTouches(config: ConfigManager) {
        if (!config.showTouchesOwnedByRecording) return
        PrivilegedAccessManager.runAsync {
            val enabled = try {
                Settings.System.getInt(contentResolver, "show_touches", 0) != 0
            } catch (_: Exception) {
                null
            }
            when (enabled) {
                false -> config.showTouchesOwnedByRecording = false
                true -> if (PrivilegedAccessManager.setShowTouches(false)) {
                    config.showTouchesOwnedByRecording = false
                }
                null -> Unit
            }
        }
    }
}

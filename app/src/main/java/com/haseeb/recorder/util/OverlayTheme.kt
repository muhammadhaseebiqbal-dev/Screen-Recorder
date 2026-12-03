package com.haseeb.recorder.util

import android.content.Context
import android.content.res.Configuration
import androidx.appcompat.view.ContextThemeWrapper
import com.google.android.material.color.DynamicColors
import com.haseeb.recorder.R
import com.haseeb.recorder.data.ConfigManager

/*
 * Builds a consistent themed context for every floating overlay so the saved
 * light/dark mode and dynamic-color setting also apply outside activities.
 */
object OverlayTheme {

    fun wrap(context: Context, config: ConfigManager): Context {
        val configuration = Configuration(context.resources.configuration)
        configuration.uiMode = forcedUiMode(config.themeMode, configuration.uiMode)
        val themed = ContextThemeWrapper(
            context.createConfigurationContext(configuration),
            R.style.Theme_ScreenRecorder
        )
        return if (config.isDynamicColorsEnabled && DynamicColors.isDynamicColorAvailable()) {
            DynamicColors.wrapContextIfAvailable(themed)
        } else {
            themed
        }
    }

    internal fun forcedUiMode(themeMode: String, currentUiMode: Int): Int {
        val nightMode = when (themeMode) {
            ConfigManager.THEME_LIGHT -> Configuration.UI_MODE_NIGHT_NO
            ConfigManager.THEME_DARK -> Configuration.UI_MODE_NIGHT_YES
            else -> currentUiMode and Configuration.UI_MODE_NIGHT_MASK
        }
        return (currentUiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or nightMode
    }
}

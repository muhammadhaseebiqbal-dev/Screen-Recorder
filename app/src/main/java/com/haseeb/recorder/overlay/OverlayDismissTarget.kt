package com.haseeb.recorder.overlay

import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import androidx.core.content.ContextCompat
import com.haseeb.recorder.R
import kotlin.math.abs

internal class OverlayDismissTarget(
    private val context: Context,
    private val windowManager: WindowManager
) {
    private var view: View? = null
    private var shown = false
    private var highlighted = false
    private val density = context.resources.displayMetrics.density
    private val size = (72 * density).toInt()
    private val bottomMargin = (90 * density).toInt()

    fun show() {
        if (shown) return
        val target = FrameLayout(context).apply {
            layoutParams = FrameLayout.LayoutParams(size, size)
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.argb(210, 55, 55, 62))
            }
            clipToOutline = true
            outlineProvider = android.view.ViewOutlineProvider.BACKGROUND
            contentDescription = context.getString(R.string.overlay_floating_desc_close)
            alpha = 0f
        }
        val icon = ImageView(context).apply {
            layoutParams = FrameLayout.LayoutParams(
                (32 * density).toInt(), (32 * density).toInt(), Gravity.CENTER
            )
            val drawable = ContextCompat.getDrawable(context, R.drawable.ic_close)?.mutate()
            drawable?.setTint(Color.WHITE)
            setImageDrawable(drawable)
        }
        target.addView(icon)
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }
        val params = WindowManager.LayoutParams(
            size, size, type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            y = bottomMargin
        }
        shown = try {
            windowManager.addView(target, params)
            view = target
            target.animate().alpha(1f).setDuration(160).start()
            true
        } catch (_: Exception) {
            false
        }
    }

    fun hide() {
        val target = view ?: return
        view = null
        shown = false
        highlighted = false
        try {
            windowManager.removeView(target)
        } catch (_: Exception) {}
    }

    fun setHighlighted(value: Boolean) {
        if (highlighted == value) return
        highlighted = value
        val target = view ?: return
        try {
            target.animate().cancel()
            target.animate().scaleX(if (value) 1.12f else 1f).scaleY(if (value) 1.12f else 1f)
                .setDuration(120).start()
            (target.background as? GradientDrawable)?.apply {
                shape = GradientDrawable.OVAL
                setColor(if (value) Color.argb(235, 211, 47, 47) else Color.argb(210, 55, 55, 62))
                setStroke(0, Color.TRANSPARENT)
            }
        } catch (_: Exception) {}
    }

    fun contains(rawX: Float, rawY: Float): Boolean {
        val metrics = try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) windowManager.currentWindowMetrics.bounds else null
        } catch (_: Exception) {
            null
        }
        val width = metrics?.width()?.takeIf { it > 0 } ?: context.resources.displayMetrics.widthPixels
        val height = metrics?.height()?.takeIf { it > 0 } ?: context.resources.displayMetrics.heightPixels
        val centerX = width / 2f
        val centerY = height - bottomMargin - size / 2f
        val radius = size / 2f
        val dx = rawX - centerX
        val dy = rawY - centerY
        return dx * dx + dy * dy <= radius * radius
    }
}

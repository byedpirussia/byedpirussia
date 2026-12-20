package io.github.dovecoteescapee.byedpi.utility

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.view.ViewAnimationUtils
import android.view.ViewGroup
import android.widget.ImageView
import androidx.core.view.doOnPreDraw
import kotlin.math.hypot

/**
 * Telegram-style circular reveal transition when switching app theme.
 * Captures the previous screen into a Bitmap, places it directly beneath the recreated content view,
 * and reveals the new themed content outward in a smooth expanding circle from the tapped button.
 */
object ThemeRevealHelper {

    private var pendingBitmap: Bitmap? = null
    private var revealCenterX: Int = 0
    private var revealCenterY: Int = 0

    fun captureAndRecreate(activity: Activity, anchorView: View?, applyThemeChange: () -> Unit) {
        if (!AppearanceManager.isAnimationsEnabled(activity)) {
            applyThemeChange()
            activity.recreate()
            return
        }

        val decor = activity.window?.decorView
        if (decor == null || decor.width <= 0 || decor.height <= 0) {
            applyThemeChange()
            activity.recreate()
            return
        }

        try {
            pendingBitmap?.recycle()
            val bmp = Bitmap.createBitmap(decor.width, decor.height, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bmp)
            decor.draw(canvas)
            pendingBitmap = bmp

            if (anchorView != null && anchorView.isAttachedToWindow) {
                val loc = IntArray(2)
                anchorView.getLocationInWindow(loc)
                revealCenterX = loc[0] + anchorView.width / 2
                revealCenterY = loc[1] + anchorView.height / 2
            } else {
                revealCenterX = decor.width / 2
                revealCenterY = decor.height / 2
            }
        } catch (_: Throwable) {
            pendingBitmap = null
        }

        applyThemeChange()
        activity.recreate()
        @Suppress("DEPRECATION")
        activity.overridePendingTransition(0, 0)
    }

    fun playIfPending(activity: Activity) {
        val bmp = pendingBitmap ?: return
        pendingBitmap = null

        val decor = activity.window?.decorView as? ViewGroup ?: run {
            bmp.recycle()
            return
        }
        val content = decor.findViewById<View>(android.R.id.content) ?: run {
            bmp.recycle()
            return
        }

        val oldScreenOverlay = ImageView(activity).apply {
            setImageBitmap(bmp)
            scaleType = ImageView.ScaleType.FIT_XY
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            isClickable = false
            isFocusable = false
        }

        // Place old screen snapshot right beneath the recreated activity content
        decor.addView(oldScreenOverlay, 0)

        content.doOnPreDraw {
            if (!content.isAttachedToWindow || activity.isFinishing || activity.isDestroyed) {
                decor.removeView(oldScreenOverlay)
                bmp.recycle()
                return@doOnPreDraw
            }
            val cx = revealCenterX.coerceIn(0, content.width)
            val cy = revealCenterY.coerceIn(0, content.height)
            val maxRadius = hypot(
                maxOf(cx, content.width - cx).toDouble(),
                maxOf(cy, content.height - cy).toDouble()
            ).toFloat()

            try {
                val anim = ViewAnimationUtils.createCircularReveal(content, cx, cy, 0f, maxRadius).apply {
                    duration = 520L
                    interpolator = ExpressiveMotion.EMPHASIZED_DECELERATE
                    addListener(object : AnimatorListenerAdapter() {
                        override fun onAnimationEnd(animation: Animator) {
                            decor.removeView(oldScreenOverlay)
                            if (!bmp.isRecycled) bmp.recycle()
                        }

                        override fun onAnimationCancel(animation: Animator) {
                            decor.removeView(oldScreenOverlay)
                            if (!bmp.isRecycled) bmp.recycle()
                        }
                    })
                }
                anim.start()
            } catch (_: Throwable) {
                decor.removeView(oldScreenOverlay)
                if (!bmp.isRecycled) bmp.recycle()
            }
        }
    }
}

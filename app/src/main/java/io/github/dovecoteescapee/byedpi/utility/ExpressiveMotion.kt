package io.github.dovecoteescapee.byedpi.utility

import android.animation.ArgbEvaluator
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.content.res.ColorStateList
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.animation.PathInterpolator
import android.widget.ImageView
import androidx.dynamicanimation.animation.DynamicAnimation
import androidx.dynamicanimation.animation.SpringAnimation
import androidx.dynamicanimation.animation.SpringForce
import androidx.transition.AutoTransition
import androidx.transition.TransitionManager
import com.google.android.material.card.MaterialCardView
import io.github.dovecoteescapee.byedpi.R

/**
 * Material 3 Expressive Motion & Spring Physics toolkit.
 * Uses AndroidX SpringAnimation with M3 Expressive stiffness/damping tokens
 * and Emphasized cubic-bezier curves, respecting AppearanceManager.isAnimationsEnabled().
 */
object ExpressiveMotion {

    // M3 Expressive Spatial Spring tokens
    const val STIFFNESS_SPATIAL_FAST = 1400f
    const val DAMPING_SPATIAL_FAST = 0.90f

    const val STIFFNESS_SPATIAL_DEFAULT = 700f
    const val DAMPING_SPATIAL_DEFAULT = 0.85f

    const val STIFFNESS_EXPRESSIVE_BOUNCE = 420f
    const val DAMPING_EXPRESSIVE_BOUNCE = 0.62f

    // M3 Emphasized transition curves
    val EMPHASIZED_DECELERATE = PathInterpolator(0.05f, 0.7f, 0.1f, 1.0f)
    val EMPHASIZED_ACCELERATE = PathInterpolator(0.3f, 0.0f, 0.8f, 0.15f)
    val EMPHASIZED_STANDARD = PathInterpolator(0.2f, 0.0f, 0.0f, 1.0f)

    fun isEnabled(context: Context): Boolean = AppearanceManager.isAnimationsEnabled(context)

    /**
     * Attaches tactile M3 Expressive spring press feedback (scale down on press, bounce back on release).
     */
    @SuppressLint("ClickableViewAccessibility")
    fun attachSpringPress(view: View, pressedScale: Float = 0.94f) {
        if (view.getTag(R.id.tag_spring_attached) == true) return
        view.setTag(R.id.tag_spring_attached, true)

        view.setOnTouchListener { v, event ->
            if (!isEnabled(v.context)) return@setOnTouchListener false
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    animateScaleSpring(v, pressedScale, STIFFNESS_SPATIAL_FAST, DAMPING_SPATIAL_FAST)
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    animateScaleSpring(v, 1f, STIFFNESS_EXPRESSIVE_BOUNCE, DAMPING_EXPRESSIVE_BOUNCE)
                }
            }
            false
        }
    }

    /**
     * Plays a quick expressive spring pop on a view (e.g. active tab or toggled button).
     */
    fun springPop(view: View, fromScale: Float = 0.90f) {
        if (!isEnabled(view.context)) return
        view.scaleX = fromScale
        view.scaleY = fromScale
        animateScaleSpring(view, 1f, STIFFNESS_EXPRESSIVE_BOUNCE, DAMPING_EXPRESSIVE_BOUNCE)
    }

    fun animateScaleSpring(
        view: View,
        targetScale: Float,
        stiffness: Float = STIFFNESS_SPATIAL_DEFAULT,
        dampingRatio: Float = DAMPING_SPATIAL_DEFAULT
    ) {
        val sx = (view.getTag(R.id.tag_spring_x) as? SpringAnimation)
            ?: SpringAnimation(view, DynamicAnimation.SCALE_X, targetScale).also {
                view.setTag(R.id.tag_spring_x, it)
            }
        val sy = (view.getTag(R.id.tag_spring_y) as? SpringAnimation)
            ?: SpringAnimation(view, DynamicAnimation.SCALE_Y, targetScale).also {
                view.setTag(R.id.tag_spring_y, it)
            }
        sx.spring = SpringForce(targetScale).setStiffness(stiffness).setDampingRatio(dampingRatio)
        sy.spring = SpringForce(targetScale).setStiffness(stiffness).setDampingRatio(dampingRatio)
        sx.animateToFinalPosition(targetScale)
        sy.animateToFinalPosition(targetScale)
    }

    /**
     * Smooth M3 Expressive shape morph (squircle <-> circle) and tonal fill transition for the hero button.
     */
    fun morphHeroButton(
        card: MaterialCardView,
        targetRadiusPx: Float,
        targetBgColor: Int,
        animatePop: Boolean
    ) {
        val currentRadius = card.radius
        val currentColor = card.cardBackgroundColor.defaultColor

        if (!isEnabled(card.context)) {
            card.radius = targetRadiusPx
            card.setCardBackgroundColor(targetBgColor)
            return
        }

        if (kotlin.math.abs(currentRadius - targetRadiusPx) > 0.5f) {
            (card.getTag(R.id.tag_radius_anim) as? ValueAnimator)?.cancel()
            val anim = ValueAnimator.ofFloat(currentRadius, targetRadiusPx).apply {
                duration = 420L
                interpolator = EMPHASIZED_DECELERATE
                addUpdateListener { card.radius = it.animatedValue as Float }
                start()
            }
            card.setTag(R.id.tag_radius_anim, anim)
        }

        if (currentColor != targetBgColor) {
            (card.getTag(R.id.tag_color_anim) as? ValueAnimator)?.cancel()
            val colorAnim = ValueAnimator.ofObject(ArgbEvaluator(), currentColor, targetBgColor).apply {
                duration = 320L
                interpolator = EMPHASIZED_STANDARD
                addUpdateListener { card.setCardBackgroundColor(it.animatedValue as Int) }
                start()
            }
            card.setTag(R.id.tag_color_anim, colorAnim)
        }

        if (animatePop) {
            springPop(card, 0.90f)
        }
    }

    /**
     * Smooth icon swap with M3 Expressive scale-in bounce.
     */
    fun swapIconExpressive(imageView: ImageView, newResId: Int, tintList: ColorStateList?) {
        val prevRes = imageView.getTag(R.id.tag_icon_res) as? Int
        imageView.imageTintList = tintList
        if (prevRes == newResId) return
        imageView.setTag(R.id.tag_icon_res, newResId)
        imageView.setImageResource(newResId)
        if (!isEnabled(imageView.context) || prevRes == null) return

        imageView.scaleX = 0.68f
        imageView.scaleY = 0.68f
        imageView.alpha = 0.4f
        imageView.animate()
            .alpha(1f)
            .setDuration(220L)
            .setInterpolator(EMPHASIZED_DECELERATE)
            .start()
        animateScaleSpring(imageView, 1f, STIFFNESS_EXPRESSIVE_BOUNCE, DAMPING_EXPRESSIVE_BOUNCE)
    }

    /**
     * Smoothly switches between mutually exclusive mode panels while morphing the parent card height
     * (small <-> tall) with M3 Emphasized Decelerate, without any ViewOverlay ghosting.
     */
    fun switchPanelExpressive(card: ViewGroup, activePanel: View, allPanels: List<View>) {
        val animated = isEnabled(card.context)
        val wasVisible = activePanel.visibility == View.VISIBLE

        if (wasVisible && allPanels.none { it !== activePanel && it.visibility == View.VISIBLE }) {
            return
        }

        val startHeight = card.height
        (card.getTag(R.id.tag_height_anim) as? ValueAnimator)?.cancel()

        for (panel in allPanels) {
            panel.animate().cancel()
            if (panel !== activePanel) {
                panel.visibility = View.GONE
                panel.alpha = 1f
                panel.translationY = 0f
            }
        }
        activePanel.visibility = View.VISIBLE

        if (!animated || startHeight <= 0 || card.width <= 0) {
            card.layoutParams = card.layoutParams.apply { height = ViewGroup.LayoutParams.WRAP_CONTENT }
            activePanel.alpha = 1f
            activePanel.translationY = 0f
            return
        }

        // Measure target height with WRAP_CONTENT
        val widthSpec = View.MeasureSpec.makeMeasureSpec(card.width, View.MeasureSpec.EXACTLY)
        val heightSpec = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        card.measure(widthSpec, heightSpec)
        val targetHeight = card.measuredHeight

        if (targetHeight > 0 && targetHeight != startHeight) {
            val lp = card.layoutParams
            lp.height = startHeight
            card.layoutParams = lp

            val heightAnim = ValueAnimator.ofInt(startHeight, targetHeight).apply {
                duration = 320L
                interpolator = EMPHASIZED_DECELERATE
                addUpdateListener { anim ->
                    val params = card.layoutParams
                    params.height = anim.animatedValue as Int
                    card.layoutParams = params
                }
                addListener(object : android.animation.AnimatorListenerAdapter() {
                    override fun onAnimationEnd(animation: android.animation.Animator) {
                        val params = card.layoutParams
                        params.height = ViewGroup.LayoutParams.WRAP_CONTENT
                        card.layoutParams = params
                    }
                })
                start()
            }
            card.setTag(R.id.tag_height_anim, heightAnim)
        } else {
            val params = card.layoutParams
            params.height = ViewGroup.LayoutParams.WRAP_CONTENT
            card.layoutParams = params
        }

        val offsetPx = 10f * activePanel.resources.displayMetrics.density
        activePanel.alpha = 0f
        activePanel.translationY = offsetPx
        activePanel.animate()
            .alpha(1f)
            .translationY(0f)
            .setDuration(240L)
            .setInterpolator(EMPHASIZED_DECELERATE)
            .start()
    }

    /**
     * Smoothly animates layout bounds and visibility changes inside a container.
     */
    fun beginExpressiveLayoutTransition(container: ViewGroup, durationMs: Long = 280L) {
        if (!isEnabled(container.context)) return
        TransitionManager.endTransitions(container)
        val transition = AutoTransition().apply {
            duration = durationMs
            interpolator = EMPHASIZED_DECELERATE
        }
        TransitionManager.beginDelayedTransition(container, transition)
    }

    /**
     * Subtle M3 Emphasized Decelerate staggered entrance for direct children of a vertical container.
     */
    fun animateStaggeredEntrance(container: ViewGroup, maxItems: Int = 8) {
        if (!isEnabled(container.context)) return
        val density = container.resources.displayMetrics.density
        val offsetPx = 18f * density
        var animatedIndex = 0
        for (i in 0 until container.childCount) {
            if (animatedIndex >= maxItems) break
            val child = container.getChildAt(i)
            if (child.visibility != View.VISIBLE) continue
            child.alpha = 0f
            child.translationY = offsetPx
            child.animate()
                .alpha(1f)
                .translationY(0f)
                .setStartDelay(animatedIndex * 35L)
                .setDuration(360L)
                .setInterpolator(EMPHASIZED_DECELERATE)
                .start()
            animatedIndex++
        }
    }
}

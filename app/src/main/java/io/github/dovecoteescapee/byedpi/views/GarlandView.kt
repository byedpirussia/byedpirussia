package io.github.dovecoteescapee.byedpi.views

import android.content.Context
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import android.util.AttributeSet
import android.view.View
import io.github.dovecoteescapee.byedpi.utility.AppearanceManager
import kotlin.math.PI
import kotlin.math.sin

/**
 * Праздничная гирлянда вверху главного экрана:
 * плавная провисающая еловая веточка-провод, реалистичные каплевидные лампочки с цоколем,
 * мягким радиальным свечением, стеклянным бликом и бегущей волной мерцания.
 */
class GarlandView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private val wirePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val pinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val socketPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val bulbPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val highlightPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.FILL
    }

    private val bulbColors = intArrayOf(
        Color.rgb(255, 82, 82),   // Festive Ruby
        Color.rgb(255, 213, 79),  // Champagne Gold
        Color.rgb(105, 240, 174), // Aurora Mint
        Color.rgb(64, 196, 255),  // Ice Cyan
        Color.rgb(255, 171, 64),  // Warm Amber
        Color.rgb(255, 128, 171)  // Berry Rose
    )

    private val wirePath = Path()
    private val bulbPath = Path()

    private var lastFrameNs = 0L
    private var elapsedSec = 0f

    private fun isNightTheme(): Boolean {
        val mode = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
        return mode == Configuration.UI_MODE_NIGHT_YES
    }

    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        if (visibility == VISIBLE) {
            lastFrameNs = 0L
            postInvalidateOnAnimation()
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (visibility != VISIBLE || width == 0 || height == 0) return

        val animate = AppearanceManager.isAnimationsEnabled(context)
        val now = System.nanoTime()
        if (animate) {
            val dt = if (lastFrameNs == 0L) 0.016f else ((now - lastFrameNs) / 1_000_000_000f).coerceIn(0.004f, 0.05f)
            elapsedSec += dt
        }
        lastFrameNs = now

        val density = resources.displayMetrics.density
        val dark = isNightTheme()
        val w = width.toFloat()

        wirePaint.strokeWidth = 2.0f * density
        wirePaint.color = if (dark) Color.argb(175, 58, 92, 74) else Color.argb(185, 42, 82, 62)

        pinePaint.strokeWidth = 1.4f * density
        pinePaint.color = if (dark) Color.argb(135, 56, 142, 60) else Color.argb(150, 46, 125, 50)

        socketPaint.color = if (dark) Color.rgb(66, 78, 92) else Color.rgb(55, 68, 82)

        // Two graceful catenary swags spanning left-to-center and center-to-right
        val anchorY = 5f * density
        val swagDepth = 15f * density
        val swagCount = 2
        val swagW = w / swagCount

        wirePath.reset()
        wirePath.moveTo(0f, anchorY)
        for (s in 0 until swagCount) {
            val x0 = s * swagW
            val x1 = (s + 1) * swagW
            val cx = (x0 + x1) * 0.5f
            wirePath.quadTo(cx, anchorY + swagDepth * 2f, x1, anchorY)
        }

        // Draw subtle evergreen pine needles along the wire
        val needleSteps = 34
        for (n in 1 until needleSteps) {
            val frac = n.toFloat() / needleSteps
            val px = frac * w
            val py = wireYAt(frac, swagCount, anchorY, swagDepth)
            val len = 4.2f * density
            val tilt = if (n % 2 == 0) 1f else -1f
            canvas.drawLine(px, py, px + tilt * len * 0.55f, py - len * 0.8f, pinePaint)
            canvas.drawLine(px, py, px - tilt * len * 0.65f, py + len * 0.65f, pinePaint)
        }

        canvas.drawPath(wirePath, wirePaint)

        // Draw 11 glowing teardrop fairy-light bulbs along the curve
        val bulbCount = 11
        val glowR = 14.5f * density
        val bulbW = 4.0f * density
        val bulbH = 9.2f * density

        for (i in 1..bulbCount) {
            val frac = i.toFloat() / (bulbCount + 1)
            val bx = frac * w
            val wireY = wireYAt(frac, swagCount, anchorY, swagDepth)

            val color = bulbColors[(i - 1) % bulbColors.size]
            val r = Color.red(color)
            val g = Color.green(color)
            val b = Color.blue(color)

            // Smooth chasing shimmer wave + organic twinkle
            val wave = 0.5f + 0.5f * sin(elapsedSec * 2.9f - i * 0.72f)
            val pulse = 0.5f + 0.5f * sin(elapsedSec * 1.4f + i * 1.55f)
            val brightness = (0.48f + 0.34f * wave + 0.18f * pulse).coerceIn(0.45f, 1.0f)

            // Subtle sway of hanging bulb
            val swayDeg = sin(elapsedSec * 1.7f + i * 0.9f) * 3.5f

            canvas.save()
            canvas.translate(bx, wireY)
            canvas.rotate(swayDeg)

            // Miniature socket
            canvas.drawRoundRect(
                -2.1f * density, -0.5f * density,
                2.1f * density, 3.0f * density,
                1.0f * density, 1.0f * density,
                socketPaint
            )

            val bulbCenterY = 3.0f * density + bulbH * 0.55f

            // Soft radial light bloom halo
            val haloAlpha = (brightness * (if (dark) 120f else 82f)).toInt().coerceIn(0, 255)
            glowPaint.shader = RadialGradient(
                0f, bulbCenterY, glowR,
                Color.argb(haloAlpha, r, g, b),
                Color.TRANSPARENT,
                Shader.TileMode.CLAMP
            )
            canvas.drawCircle(0f, bulbCenterY, glowR, glowPaint)
            glowPaint.shader = null

            // Teardrop bulb silhouette
            bulbPath.reset()
            val topB = 2.6f * density
            val botB = topB + bulbH
            bulbPath.moveTo(-1.8f * density, topB)
            bulbPath.cubicTo(
                -bulbW * 1.15f, topB + bulbH * 0.45f,
                -bulbW * 0.85f, botB,
                0f, botB
            )
            bulbPath.cubicTo(
                bulbW * 0.85f, botB,
                bulbW * 1.15f, topB + bulbH * 0.45f,
                1.8f * density, topB
            )
            bulbPath.close()

            bulbPaint.color = Color.argb((185 + brightness * 70).toInt().coerceIn(0, 255), r, g, b)
            canvas.drawPath(bulbPath, bulbPaint)

            // Crisp white glass specular reflection dot
            highlightPaint.alpha = (135 + brightness * 110).toInt().coerceIn(0, 255)
            canvas.drawCircle(-1.1f * density, topB + bulbH * 0.48f, 1.15f * density, highlightPaint)

            canvas.restore()
        }

        if (animate && isAttachedToWindow) {
            postInvalidateOnAnimation()
        }
    }

    private fun wireYAt(frac: Float, swagCount: Int, anchorY: Float, swagDepth: Float): Float {
        val local = (frac * swagCount) % 1f
        // Quadratic Bezier at t=local with control point at anchorY + 2*swagDepth
        return anchorY + 4f * swagDepth * local * (1f - local)
    }
}

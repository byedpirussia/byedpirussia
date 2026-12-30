package io.github.dovecoteescapee.byedpi.views

import android.content.Context
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import android.util.AttributeSet
import android.view.View
import io.github.dovecoteescapee.byedpi.utility.AppearanceManager
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

/**
 * Премиальное зимнее оформление поверх главного экрана:
 * - 3-слойный параллакс-снегопад (мягкие боке-кружки, плотные снежинки, вращающиеся 6-лучевые кристаллы);
 * - плавные порывы зимнего ветра;
 * - деликатный морозный иней в верхних углах экрана (не мешает интерфейсу);
 * - объёмные двухслойные сугробы внизу с ледяной кромкой и мерцающими блестками.
 */
class WinterOverlayView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private data class Snowflake(
        var x: Float,
        var y: Float,
        val radius: Float,
        val speedY: Float,
        val swayAmp: Float,
        val swaySpeed: Float,
        var phase: Float,
        var angle: Float,
        val spinSpeed: Float,
        val alpha: Int,
        val layer: Int // 0 = far bokeh, 1 = mid crisp dot, 2 = near 6-point crystal
    )

    private data class SnowSparkle(
        val xFrac: Float,
        val yOffsetDp: Float,
        val phase: Float,
        val speed: Float
    )

    private val flakes = ArrayList<Snowflake>(68)
    private val sparkles = ArrayList<SnowSparkle>(14)

    private val snowFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val crystalPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val frostGlowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val frostLinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val backDriftPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val frontDriftPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val driftRimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val sparklePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.WHITE
    }

    private val backDriftPath = Path()
    private val frontDriftPath = Path()
    private val rimPath = Path()

    private var topLeftFrostShader: RadialGradient? = null
    private var topRightFrostShader: RadialGradient? = null

    private var driftProgress = 0.25f
    private var lastFrameNs = 0L
    private var elapsedSec = 0f

    init {
        repeat(14) {
            sparkles.add(
                SnowSparkle(
                    xFrac = 0.05f + Random.nextFloat() * 0.90f,
                    yOffsetDp = 3f + Random.nextFloat() * 11f,
                    phase = Random.nextFloat() * (2f * PI.toFloat()),
                    speed = 1.8f + Random.nextFloat() * 2.6f
                )
            )
        }
    }

    private fun isNightTheme(): Boolean {
        val mode = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
        return mode == Configuration.UI_MODE_NIGHT_YES
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w <= 0 || h <= 0) return

        val density = resources.displayMetrics.density
        val dark = isNightTheme()

        // Delicate frost corner glows
        val frostRadius = (minOf(w, h) * 0.34f).coerceAtLeast(110f * density)
        val frostCoreColor = if (dark) Color.argb(38, 128, 216, 255) else Color.argb(46, 130, 196, 248)
        topLeftFrostShader = RadialGradient(
            0f, 0f, frostRadius,
            frostCoreColor, Color.TRANSPARENT, Shader.TileMode.CLAMP
        )
        topRightFrostShader = RadialGradient(
            w.toFloat(), 0f, frostRadius,
            frostCoreColor, Color.TRANSPARENT, Shader.TileMode.CLAMP
        )

        // Two-layer shaded snowdrift paints
        val driftHeight = 28f * density
        backDriftPaint.shader = LinearGradient(
            0f, h - driftHeight, 0f, h.toFloat(),
            if (dark) Color.argb(115, 130, 185, 235) else Color.argb(135, 178, 212, 244),
            if (dark) Color.argb(150, 95, 145, 200) else Color.argb(175, 155, 196, 236),
            Shader.TileMode.CLAMP
        )
        frontDriftPaint.shader = LinearGradient(
            0f, h - driftHeight * 0.85f, 0f, h.toFloat(),
            if (dark) Color.argb(195, 232, 244, 255) else Color.argb(235, 248, 252, 255),
            if (dark) Color.argb(225, 196, 224, 248) else Color.argb(245, 226, 240, 252),
            Shader.TileMode.CLAMP
        )
        driftRimPaint.strokeWidth = 1.6f * density
        driftRimPaint.color = if (dark) Color.argb(175, 255, 255, 255) else Color.argb(210, 150, 205, 248)

        // Always repopulate flakes across the new screen bounds (handles rotation & split-screen)
        flakes.clear()
        repeat(64) { i ->
            val layer = when {
                i < 26 -> 0 // Far bokeh
                i < 50 -> 1 // Mid crisp snow
                else -> 2   // Foreground 6-point rotating crystal snowflakes
            }
            val radius = when (layer) {
                0 -> (1.3f + Random.nextFloat() * 1.5f) * density
                1 -> (2.0f + Random.nextFloat() * 1.7f) * density
                else -> (4.2f + Random.nextFloat() * 3.0f) * density
            }
            val speedY = when (layer) {
                0 -> (18f + Random.nextFloat() * 18f) * density
                1 -> (32f + Random.nextFloat() * 26f) * density
                else -> (42f + Random.nextFloat() * 28f) * density
            }
            val alpha = when (layer) {
                0 -> if (dark) 80 + Random.nextInt(55) else 105 + Random.nextInt(60)
                1 -> if (dark) 140 + Random.nextInt(70) else 160 + Random.nextInt(65)
                else -> if (dark) 170 + Random.nextInt(70) else 185 + Random.nextInt(60)
            }
            flakes.add(
                Snowflake(
                    x = Random.nextFloat() * w,
                    y = Random.nextFloat() * h,
                    radius = radius,
                    speedY = speedY,
                    swayAmp = (6f + layer * 6f + Random.nextFloat() * 10f) * density,
                    swaySpeed = 0.75f + Random.nextFloat() * 1.35f,
                    phase = Random.nextFloat() * (2f * PI.toFloat()),
                    angle = Random.nextFloat() * 60f,
                    spinSpeed = (if (Random.nextBoolean()) 1f else -1f) * (14f + Random.nextFloat() * 24f),
                    alpha = alpha,
                    layer = layer
                )
            )
        }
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
        val dt = if (!animate || lastFrameNs == 0L) {
            0.016f
        } else {
            ((now - lastFrameNs) / 1_000_000_000f).coerceIn(0.004f, 0.045f)
        }
        lastFrameNs = now
        if (animate) {
            elapsedSec += dt
            driftProgress = (driftProgress + dt * 0.06f).coerceAtMost(1.0f)
        } else {
            driftProgress = 1.0f
        }

        val dark = isNightTheme()
        drawCornerFrost(canvas, dark)
        drawSnowdrifts(canvas, dark)
        drawSnow(canvas, if (animate) dt else 0f, dark)

        if (animate && isAttachedToWindow) {
            postInvalidateOnAnimation()
        }
    }

    private fun drawCornerFrost(canvas: Canvas, dark: Boolean) {
        val density = resources.displayMetrics.density
        val frostRadius = (minOf(width, height) * 0.34f).coerceAtLeast(110f * density)

        topLeftFrostShader?.let {
            frostGlowPaint.shader = it
            canvas.drawCircle(0f, 0f, frostRadius, frostGlowPaint)
        }
        topRightFrostShader?.let {
            frostGlowPaint.shader = it
            canvas.drawCircle(width.toFloat(), 0f, frostRadius, frostGlowPaint)
        }
        frostGlowPaint.shader = null

        // Subtle crystalline frost twigs in top corners
        frostLinePaint.strokeWidth = 1.1f * density
        frostLinePaint.color = if (dark) Color.argb(42, 190, 232, 255) else Color.argb(54, 110, 178, 235)
        drawCornerCrystal(canvas, 18f * density, 22f * density, 16f * density, 15f)
        drawCornerCrystal(canvas, width - 20f * density, 24f * density, 15f * density, -12f)
    }

    private fun drawCornerCrystal(canvas: Canvas, cx: Float, cy: Float, r: Float, rotDeg: Float) {
        canvas.save()
        canvas.translate(cx, cy)
        canvas.rotate(rotDeg)
        for (k in 0 until 6) {
            canvas.drawLine(0f, 0f, 0f, -r, frostLinePaint)
            val bY = -r * 0.58f
            val bLen = r * 0.28f
            canvas.drawLine(0f, bY, -bLen, bY - bLen * 0.7f, frostLinePaint)
            canvas.drawLine(0f, bY, bLen, bY - bLen * 0.7f, frostLinePaint)
            canvas.rotate(60f)
        }
        canvas.restore()
    }

    private fun drawSnowdrifts(canvas: Canvas, dark: Boolean) {
        val w = width.toFloat()
        val h = height.toFloat()
        val density = resources.displayMetrics.density
        val maxDrift = 17f * density * driftProgress

        // Back cool glacier snowbank
        backDriftPath.reset()
        backDriftPath.moveTo(0f, h)
        backDriftPath.lineTo(0f, h - maxDrift * 1.15f)
        backDriftPath.cubicTo(
            w * 0.22f, h - maxDrift * 1.95f,
            w * 0.48f, h - maxDrift * 0.85f,
            w * 0.72f, h - maxDrift * 1.75f
        )
        backDriftPath.quadTo(w * 0.88f, h - maxDrift * 2.1f, w, h - maxDrift * 1.0f)
        backDriftPath.lineTo(w, h)
        backDriftPath.close()
        canvas.drawPath(backDriftPath, backDriftPaint)

        // Front bright snowbank
        frontDriftPath.reset()
        frontDriftPath.moveTo(0f, h)
        frontDriftPath.lineTo(0f, h - maxDrift * 0.75f)
        frontDriftPath.cubicTo(
            w * 0.28f, h - maxDrift * 1.45f,
            w * 0.55f, h - maxDrift * 0.55f,
            w * 0.80f, h - maxDrift * 1.35f
        )
        frontDriftPath.quadTo(w * 0.92f, h - maxDrift * 1.55f, w, h - maxDrift * 0.65f)
        frontDriftPath.lineTo(w, h)
        frontDriftPath.close()
        canvas.drawPath(frontDriftPath, frontDriftPaint)

        // Icy highlight rim along front hill crest
        rimPath.reset()
        rimPath.moveTo(0f, h - maxDrift * 0.75f)
        rimPath.cubicTo(
            w * 0.28f, h - maxDrift * 1.45f,
            w * 0.55f, h - maxDrift * 0.55f,
            w * 0.80f, h - maxDrift * 1.35f
        )
        rimPath.quadTo(w * 0.92f, h - maxDrift * 1.55f, w, h - maxDrift * 0.65f)
        canvas.drawPath(rimPath, driftRimPaint)

        // Tiny twinkling snow crystals on the snowdrift
        sparklePaint.color = if (dark) Color.WHITE else Color.rgb(120, 188, 246)
        for (sp in sparkles) {
            val pulse = 0.5f + 0.5f * sin(elapsedSec * sp.speed + sp.phase)
            if (pulse < 0.35f) continue
            val sx = sp.xFrac * w
            val sy = h - sp.yOffsetDp * density * driftProgress
            sparklePaint.alpha = ((pulse - 0.35f) / 0.65f * 230).toInt().coerceIn(0, 230)
            val sr = (1.1f + pulse * 1.2f) * density
            canvas.drawCircle(sx, sy, sr, sparklePaint)
        }
    }

    private fun drawSnow(canvas: Canvas, dt: Float, dark: Boolean) {
        val w = width.toFloat()
        val h = height.toFloat()
        val density = resources.displayMetrics.density
        val windX = sin(elapsedSec * 0.42f) * 14f * density

        val baseColor = if (dark) Color.rgb(242, 250, 255) else Color.rgb(165, 208, 248)
        val crystalColor = if (dark) Color.rgb(225, 245, 255) else Color.rgb(126, 186, 242)

        for (f in flakes) {
            if (dt > 0f) {
                f.y += f.speedY * dt
                f.x += windX * (0.35f + f.layer * 0.35f) * dt
                f.phase += f.swaySpeed * dt
                f.angle = (f.angle + f.spinSpeed * dt) % 360f
            }

            if (f.x < -f.radius * 3f) f.x = w + f.radius * 2f
            if (f.x > w + f.radius * 3f) f.x = -f.radius * 2f
            if (f.y - f.radius * 2f > h) {
                f.y = -f.radius * 2.5f
                f.x = Random.nextFloat() * w
            }

            val drawX = f.x + sin(f.phase) * f.swayAmp

            if (f.layer == 2) {
                // Crisp rotating 6-point snowflake crystal
                crystalPaint.color = crystalColor
                crystalPaint.alpha = f.alpha
                crystalPaint.strokeWidth = (1.05f * density).coerceAtLeast(1.4f)
                drawSnowCrystal(canvas, drawX, f.y, f.radius, f.angle)
            } else {
                snowFillPaint.color = baseColor
                snowFillPaint.alpha = f.alpha
                canvas.drawCircle(drawX, f.y, f.radius, snowFillPaint)
            }
        }
    }

    private fun drawSnowCrystal(canvas: Canvas, cx: Float, cy: Float, r: Float, angleDeg: Float) {
        canvas.save()
        canvas.translate(cx, cy)
        canvas.rotate(angleDeg)
        val bPos = r * 0.56f
        val bLen = r * 0.30f
        for (i in 0 until 3) {
            canvas.drawLine(0f, -r, 0f, r, crystalPaint)
            // Tiny V-branches near both tips
            canvas.drawLine(0f, -bPos, -bLen, -bPos - bLen * 0.65f, crystalPaint)
            canvas.drawLine(0f, -bPos, bLen, -bPos - bLen * 0.65f, crystalPaint)
            canvas.drawLine(0f, bPos, -bLen, bPos + bLen * 0.65f, crystalPaint)
            canvas.drawLine(0f, bPos, bLen, bPos + bLen * 0.65f, crystalPaint)
            canvas.rotate(60f)
        }
        canvas.restore()
    }
}

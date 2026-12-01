package io.github.dovecoteescapee.byedpi.views

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.util.AttributeSet
import android.view.View
import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random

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
        val alpha: Int
    )

    private val flakes = mutableListOf<Snowflake>()
    private val snowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.FILL
    }
    private val wirePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(140, 80, 95, 110)
        style = Paint.Style.STROKE
        strokeWidth = 3f
    }
    private val bulbPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }

    private val bulbColors = intArrayOf(
        Color.rgb(255, 82, 82),   // Red
        Color.rgb(255, 215, 64),  // Gold
        Color.rgb(105, 240, 174), // Mint Green
        Color.rgb(64, 196, 255),  // Ice Blue
        Color.rgb(255, 128, 171)  // Pink
    )

    private val wirePath = Path()
    private val driftPath = Path()
    private val driftPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(215, 240, 248, 255)
        style = Paint.Style.FILL
    }
    private var driftProgress = 0.2f
    private var lastFrameTime = 0L

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w > 0 && h > 0 && flakes.isEmpty()) {
            val density = resources.displayMetrics.density
            repeat(42) {
                flakes.add(
                    Snowflake(
                        x = Random.nextFloat() * w,
                        y = Random.nextFloat() * h,
                        radius = (1.5f + Random.nextFloat() * 3.0f) * density,
                        speedY = (28f + Random.nextFloat() * 48f) * density,
                        swayAmp = (6f + Random.nextFloat() * 14f) * density,
                        swaySpeed = 1.0f + Random.nextFloat() * 1.8f,
                        phase = Random.nextFloat() * (2f * PI.toFloat()),
                        alpha = 110 + Random.nextInt(120)
                    )
                )
            }
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (visibility != VISIBLE || width == 0 || height == 0) return

        val now = System.nanoTime()
        val dt = if (lastFrameTime == 0L) 0.016f else ((now - lastFrameTime) / 1_000_000_000f).coerceIn(0.001f, 0.05f)
        lastFrameTime = now
        val timeSec = now / 1_000_000_000f

        driftProgress = (driftProgress + dt * 0.045f).coerceAtMost(1.0f)

        drawSnowdrifts(canvas)
        drawSnow(canvas, dt)

        postInvalidateOnAnimation()
    }

    private fun drawGarlandRow(canvas: Canvas, timeSec: Float, topY: Float, bulbCount: Int, phaseOffset: Float) {
        val density = resources.displayMetrics.density
        val sag = 16f * density
        val stepX = width.toFloat() / (bulbCount + 1)

        wirePath.reset()
        wirePath.moveTo(0f, topY)
        for (i in 0..bulbCount) {
            val x1 = i * stepX
            val x2 = (i + 1) * stepX
            val midX = (x1 + x2) / 2f
            wirePath.quadTo(midX, topY + sag, x2, topY + (if (i % 2 == 0) 4f * density else 0f))
        }
        canvas.drawPath(wirePath, wirePaint)

        for (i in 1..bulbCount) {
            val bx = i * stepX
            val by = topY + (if (i % 2 == 1) sag * 0.55f else sag * 0.25f)
            val color = bulbColors[i % bulbColors.size]
            val twinkle = 0.55f + 0.45f * sin(timeSec * 2.6f + i * 0.9f + phaseOffset)

            glowPaint.color = color
            glowPaint.alpha = (twinkle * 75).toInt()
            canvas.drawCircle(bx, by + 4f * density, 11f * density, glowPaint)

            bulbPaint.color = color
            bulbPaint.alpha = (170 + twinkle * 85).toInt()
            canvas.drawCircle(bx, by + 4f * density, 4.2f * density, bulbPaint)
        }
    }

    private fun drawSnowdrifts(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val density = resources.displayMetrics.density
        val maxDrift = 14f * density * driftProgress

        // Bottom snowdrift
        driftPath.reset()
        driftPath.moveTo(0f, h)
        driftPath.lineTo(0f, h - maxDrift * 0.8f)
        driftPath.quadTo(w * 0.25f, h - maxDrift * 1.6f, w * 0.5f, h - maxDrift * 0.9f)
        driftPath.quadTo(w * 0.78f, h - maxDrift * 1.8f, w, h - maxDrift * 0.7f)
        driftPath.lineTo(w, h)
        driftPath.close()
        canvas.drawPath(driftPath, driftPaint)
    }

    private fun drawSnow(canvas: Canvas, dt: Float) {
        val w = width.toFloat()
        val h = height.toFloat()
        for (f in flakes) {
            f.y += f.speedY * dt
            f.phase += f.swaySpeed * dt
            val drawX = f.x + sin(f.phase) * f.swayAmp

            if (f.y - f.radius > h) {
                f.y = -f.radius * 2f
                f.x = Random.nextFloat() * w
            }

            snowPaint.alpha = f.alpha
            canvas.drawCircle(drawX, f.y, f.radius, snowPaint)
        }
    }
}

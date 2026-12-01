package io.github.dovecoteescapee.byedpi.views

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.util.AttributeSet
import android.view.View
import kotlin.math.sin

class GarlandView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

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

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (visibility != VISIBLE || width == 0 || height == 0) return

        val timeSec = System.nanoTime() / 1_000_000_000f
        val density = resources.displayMetrics.density
        val topY = 4f * density
        val sag = 14f * density
        val bulbCount = 10
        val stepX = width.toFloat() / (bulbCount + 1)

        wirePath.reset()
        wirePath.moveTo(0f, topY)
        for (i in 0..bulbCount) {
            val x1 = i * stepX
            val x2 = (i + 1) * stepX
            val midX = (x1 + x2) / 2f
            wirePath.quadTo(midX, topY + sag, x2, topY + (if (i % 2 == 0) 3f * density else 0f))
        }
        canvas.drawPath(wirePath, wirePaint)

        for (i in 1..bulbCount) {
            val bx = i * stepX
            val by = topY + (if (i % 2 == 1) sag * 0.55f else sag * 0.25f)
            val color = bulbColors[i % bulbColors.size]
            val twinkle = 0.55f + 0.45f * sin(timeSec * 2.6f + i * 0.9f)

            glowPaint.color = color
            glowPaint.alpha = (twinkle * 75).toInt()
            canvas.drawCircle(bx, by + 4f * density, 10f * density, glowPaint)

            bulbPaint.color = color
            bulbPaint.alpha = (170 + twinkle * 85).toInt()
            canvas.drawCircle(bx, by + 4f * density, 4f * density, bulbPaint)
        }

        postInvalidateOnAnimation()
    }
}

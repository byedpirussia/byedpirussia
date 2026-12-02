package io.github.dovecoteescapee.byedpi.views

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.util.AttributeSet
import android.view.View

class SignalBarsView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private var pingMs: Long = -1L
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val inactiveColor = Color.argb(65, 140, 140, 140)

    fun setPing(ms: Long) {
        pingMs = ms
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (width == 0 || height == 0) return

        val activeBars: Int
        val activeColor: Int
        when {
            pingMs <= 0L -> {
                activeBars = 0
                activeColor = inactiveColor
            }
            pingMs < 100L -> {
                activeBars = 3
                activeColor = Color.rgb(76, 175, 80) // Green
            }
            pingMs < 300L -> {
                activeBars = 2
                activeColor = Color.rgb(255, 193, 7) // Yellow
            }
            else -> {
                activeBars = 1
                activeColor = Color.rgb(244, 67, 54) // Red
            }
        }

        val barWidth = width / 5f
        val gap = barWidth * 0.7f
        val heights = floatArrayOf(height * 0.38f, height * 0.68f, height * 0.96f)

        for (i in 0 until 3) {
            val left = i * (barWidth + gap)
            val top = height - heights[i]
            paint.color = if (i < activeBars) activeColor else inactiveColor
            canvas.drawRoundRect(left, top, left + barWidth, height.toFloat(), barWidth / 2f, barWidth / 2f, paint)
        }
    }
}

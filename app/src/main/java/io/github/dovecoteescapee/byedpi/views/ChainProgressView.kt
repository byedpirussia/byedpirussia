package io.github.dovecoteescapee.byedpi.views

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.util.AttributeSet
import android.view.View

class ChainProgressView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private var activeSegment = 0 // 0: Device->Gateway, 1: Gateway->WARP, 2: WARP->Internet, 3: All done
    private var failed = false
    private var pulsePos = 0f
    private var pulseDir = 1f
    private var lastTime = 0L

    private val grayPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(90, 140, 160, 170)
        style = Paint.Style.FILL
    }
    private val greenPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(0, 230, 118)
        style = Paint.Style.FILL
    }
    private val bigDotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(64, 196, 255)
        style = Paint.Style.FILL
    }
    private val errorPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(255, 82, 82)
        style = Paint.Style.FILL
    }

    fun setStage(segment: Int, isFailed: Boolean = false) {
        activeSegment = segment
        failed = isFailed
        if (segment < 3 && !isFailed) {
            pulsePos = 0f
        }
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (width == 0 || height == 0) return

        val now = System.nanoTime()
        val dt = if (lastTime == 0L) 0.016f else ((now - lastTime) / 1_000_000_000f).coerceIn(0.001f, 0.05f)
        lastTime = now

        if (activeSegment in 0..2 && !failed) {
            pulsePos += dt * 1.6f * pulseDir
            if (pulsePos >= 1.0f) {
                pulsePos = 1.0f
                pulseDir = -1f
            } else if (pulsePos <= 0.0f) {
                pulsePos = 0.0f
                pulseDir = 1f
            }
            postInvalidateOnAnimation()
        }

        val density = resources.displayMetrics.density
        val cy = height / 2f
        val dotCount = 10
        val smallR = 2.5f * density
        val bigR = 5.5f * density
        val pad = bigR + 2f * density
        val usableW = (width - pad * 2f).coerceAtLeast(1f)

        for (i in 0 until dotCount) {
            val frac = i.toFloat() / (dotCount - 1)
            val x = pad + frac * usableW
            val paint = when {
                failed -> errorPaint
                activeSegment >= 3 -> greenPaint
                else -> grayPaint
            }
            canvas.drawCircle(x, cy, smallR, paint)
        }

        if (activeSegment in 0..2 && !failed) {
            val bigX = pad + pulsePos * usableW
            canvas.drawCircle(bigX, cy, bigR, bigDotPaint)
        }
    }
}

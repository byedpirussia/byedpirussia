package io.github.dovecoteescapee.byedpi.views

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View

class WifiConnectingView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private val grayPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(90, 150, 150, 150)
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val activePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(105, 240, 174)
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(105, 240, 174)
        style = Paint.Style.FILL
    }
    private val oval = RectF()
    private var step = 0
    private var lastStepTime = 0L

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (visibility != VISIBLE || width == 0 || height == 0) return

        val now = System.currentTimeMillis()
        if (now - lastStepTime >= 220L) {
            step = (step + 1) % 4
            lastStepTime = now
        }

        val cx = width / 2f
        val cy = height * 0.78f
        val stroke = width * 0.1f
        grayPaint.strokeWidth = stroke
        activePaint.strokeWidth = stroke

        // Base dot
        canvas.drawCircle(cx, cy, stroke * 0.65f, dotPaint)

        // 3 arcs: 1 (inner), 2 (mid), 3 (outer)
        val radii = floatArrayOf(width * 0.20f, width * 0.34f, width * 0.48f)
        for (i in radii.indices) {
            val r = radii[i]
            oval.set(cx - r, cy - r, cx + r, cy + r)
            val paint = if (i < step) activePaint else grayPaint
            canvas.drawArc(oval, -135f, 90f, false, paint)
        }

        postInvalidateDelayed(60L)
    }
}

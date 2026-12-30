package io.github.dovecoteescapee.byedpi.views

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import android.util.AttributeSet
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

/**
 * Полноэкранный праздничный 60fps-холст для новогоднего поздравления:
 * ночное небо с северным сиянием, мерцающие звёзды, 3-слойный параллакс-снегопад,
 * праздничная гирлянда сверху и интерактивные фейерверки с физикой и шлейфами.
 */
class NewYearFireworksView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private data class Star(
        val xFrac: Float,
        val yFrac: Float,
        val radius: Float,
        val phase: Float,
        val speed: Float
    )

    private data class SnowFlake(
        var x: Float,
        var y: Float,
        val radius: Float,
        val speedY: Float,
        val swayAmp: Float,
        val swaySpeed: Float,
        var phase: Float,
        val alpha: Int
    )

    private data class Rocket(
        var x: Float,
        var y: Float,
        var prevX: Float,
        var prevY: Float,
        var vx: Float,
        var vy: Float,
        val targetY: Float,
        val color: Int,
        val secondaryColor: Int,
        val burstStyle: Int // 0 = classic starburst, 1 = double ring, 2 = golden willow
    )

    private data class Spark(
        var x: Float,
        var y: Float,
        var prevX: Float,
        var prevY: Float,
        var vx: Float,
        var vy: Float,
        val color: Int,
        var life: Float,
        val maxLife: Float,
        val size: Float,
        val drag: Float,
        val gravityMul: Float,
        val twinkle: Boolean
    )

    private data class Flash(
        val x: Float,
        val y: Float,
        val color: Int,
        var life: Float,
        val maxRadius: Float
    )

    private val palette = intArrayOf(
        Color.parseColor("#FFD54F"), // Champagne Gold
        Color.parseColor("#FFAB40"), // Warm Amber
        Color.parseColor("#FF5252"), // Festive Ruby
        Color.parseColor("#69F0AE"), // Aurora Mint
        Color.parseColor("#40C4FF"), // Ice Cyan
        Color.parseColor("#FF80AB"), // Rose Spark
        Color.parseColor("#CE93D8"), // Soft Violet
        Color.parseColor("#FFF8E1")  // Starlight Cream
    )

    private val stars = ArrayList<Star>(56)
    private val flakes = ArrayList<SnowFlake>(64)
    private val rockets = ArrayList<Rocket>(12)
    private val sparks = ArrayList<Spark>(420)
    private val flashes = ArrayList<Flash>(10)

    private val skyPaint = Paint()
    private val auroraPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val starPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    private val snowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    private val trailPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val corePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val wirePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(130, 148, 175, 210)
        style = Paint.Style.STROKE
    }

    private val wirePath = Path()
    private val auroraPath = Path()

    private var running = true
    private var lastFrameNs = 0L
    private var elapsedSec = 0f
    private var nextAutoLaunchSec = 0.25f
    var topInsetPx: Int = 0

    init {
        val density = resources.displayMetrics.density
        wirePaint.strokeWidth = 1.6f * density
        repeat(56) {
            stars.add(
                Star(
                    xFrac = Random.nextFloat(),
                    yFrac = Random.nextFloat() * 0.62f,
                    radius = (0.7f + Random.nextFloat() * 1.4f) * density,
                    phase = Random.nextFloat() * (2f * PI.toFloat()),
                    speed = 1.1f + Random.nextFloat() * 2.4f
                )
            )
        }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w <= 0 || h <= 0) return

        skyPaint.shader = LinearGradient(
            0f, 0f, 0f, h.toFloat(),
            intArrayOf(
                Color.parseColor("#050918"),
                Color.parseColor("#0B1638"),
                Color.parseColor("#132352"),
                Color.parseColor("#091128")
            ),
            floatArrayOf(0f, 0.38f, 0.76f, 1f),
            Shader.TileMode.CLAMP
        )

        flakes.clear()
        val density = resources.displayMetrics.density
        repeat(60) { idx ->
            val layer = idx % 3 // 0=far, 1=mid, 2=near
            val r = when (layer) {
                0 -> (1.0f + Random.nextFloat() * 1.2f) * density
                1 -> (1.8f + Random.nextFloat() * 1.5f) * density
                else -> (2.8f + Random.nextFloat() * 1.9f) * density
            }
            val speed = when (layer) {
                0 -> (18f + Random.nextFloat() * 18f) * density
                1 -> (32f + Random.nextFloat() * 24f) * density
                else -> (50f + Random.nextFloat() * 32f) * density
            }
            val alpha = when (layer) {
                0 -> 65 + Random.nextInt(50)
                1 -> 115 + Random.nextInt(65)
                else -> 165 + Random.nextInt(70)
            }
            flakes.add(
                SnowFlake(
                    x = Random.nextFloat() * w,
                    y = Random.nextFloat() * h,
                    radius = r,
                    speedY = speed,
                    swayAmp = (6f + layer * 6f + Random.nextFloat() * 8f) * density,
                    swaySpeed = 0.8f + Random.nextFloat() * 1.4f,
                    phase = Random.nextFloat() * (2f * PI.toFloat()),
                    alpha = alpha
                )
            )
        }
    }

    fun start() {
        running = true
        lastFrameNs = 0L
        postInvalidateOnAnimation()
    }

    fun stop() {
        running = false
    }

    override fun onDetachedFromWindow() {
        running = false
        super.onDetachedFromWindow()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.action == MotionEvent.ACTION_DOWN) {
            launchBurstAt(event.x, event.y)
            performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            return true
        }
        return super.onTouchEvent(event)
    }

    fun launchRandomRocket() {
        if (width <= 0 || height <= 0) return
        val density = resources.displayMetrics.density
        val startX = width * (0.14f + Random.nextFloat() * 0.72f)
        val startY = height.toFloat() + 10f * density
        val targetY = height * (0.12f + Random.nextFloat() * 0.34f)
        val c1 = palette[Random.nextInt(palette.size)]
        val c2 = palette[Random.nextInt(palette.size)]
        val travelDist = (startY - targetY).coerceAtLeast(180f * density)
        val speedY = -(travelDist * (1.25f + Random.nextFloat() * 0.35f))
        val driftX = (Random.nextFloat() - 0.5f) * 90f * density
        rockets.add(
            Rocket(
                x = startX,
                y = startY,
                prevX = startX,
                prevY = startY,
                vx = driftX,
                vy = speedY,
                targetY = targetY,
                color = c1,
                secondaryColor = c2,
                burstStyle = Random.nextInt(3)
            )
        )
    }

    fun launchBurstAt(x: Float, y: Float) {
        if (width <= 0 || height <= 0) return
        val c1 = palette[Random.nextInt(palette.size)]
        val c2 = palette[Random.nextInt(palette.size)]
        spawnExplosion(x, y, c1, c2, Random.nextInt(3))
    }

    fun launchSalvo(count: Int = 5) {
        if (width <= 0 || height <= 0) {
            post { launchSalvo(count) }
            return
        }
        for (i in 0 until count) {
            postDelayed({
                if (running && width > 0 && height > 0) {
                    val x = width * (0.15f + Random.nextFloat() * 0.70f)
                    val y = height * (0.12f + Random.nextFloat() * 0.36f)
                    val c1 = palette[Random.nextInt(palette.size)]
                    val c2 = palette[Random.nextInt(palette.size)]
                    spawnExplosion(x, y, c1, c2, i % 3)
                }
            }, i * 170L)
        }
    }

    private fun spawnExplosion(cx: Float, cy: Float, color1: Int, color2: Int, style: Int) {
        val density = resources.displayMetrics.density
        // Cap max total sparks to stay rock-solid 60fps even on rapid multi-taps
        if (sparks.size > 460) {
            sparks.subList(0, sparks.size - 320).clear()
        }

        flashes.add(
            Flash(
                x = cx,
                y = cy,
                color = color1,
                life = 0.28f,
                maxRadius = (76f + Random.nextFloat() * 34f) * density
            )
        )

        val count = when (style) {
            1 -> 54 // double ring
            2 -> 46 // golden willow
            else -> 58 // classic lush starburst
        }
        val baseSpeed = (115f + Random.nextFloat() * 70f) * density

        for (i in 0 until count) {
            val angle = (i.toFloat() / count) * (2f * PI.toFloat()) + (Random.nextFloat() - 0.5f) * 0.14f
            val speedMul = when (style) {
                1 -> if (i % 2 == 0) 1.0f else 0.56f
                2 -> 0.55f + Random.nextFloat() * 0.65f
                else -> 0.40f + Random.nextFloat() * 0.78f
            }
            val spd = baseSpeed * speedMul
            val sparkColor = when {
                style == 2 -> if (i % 4 == 0) Color.parseColor("#FFF8E1") else Color.parseColor("#FFD54F")
                style == 1 -> if (i % 2 == 0) color1 else color2
                else -> if (i % 3 == 0) color2 else color1
            }
            val maxLife = when (style) {
                2 -> 1.45f + Random.nextFloat() * 0.55f
                else -> 0.95f + Random.nextFloat() * 0.55f
            }
            sparks.add(
                Spark(
                    x = cx,
                    y = cy,
                    prevX = cx,
                    prevY = cy,
                    vx = cos(angle) * spd,
                    vy = sin(angle) * spd,
                    color = sparkColor,
                    life = maxLife,
                    maxLife = maxLife,
                    size = (1.8f + Random.nextFloat() * 1.8f) * density,
                    drag = if (style == 2) 0.955f else 0.968f,
                    gravityMul = if (style == 2) 1.35f else 0.85f,
                    twinkle = (i % 2 == 0)
                )
            )
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val now = System.nanoTime()
        val dt = if (lastFrameNs == 0L) 0.016f else ((now - lastFrameNs) / 1_000_000_000f).coerceIn(0.004f, 0.045f)
        lastFrameNs = now
        elapsedSec += dt

        // 1. Night sky gradient
        canvas.drawRect(0f, 0f, w, h, skyPaint)

        // 2. Subtle northern lights aurora wave
        drawAurora(canvas, w, h)

        // 3. Twinkling stars
        drawStars(canvas, w, h)

        // 4. Auto-launch fireworks smoothly
        if (elapsedSec >= nextAutoLaunchSec) {
            launchRandomRocket()
            nextAutoLaunchSec = elapsedSec + (0.72f + Random.nextFloat() * 0.85f)
        }

        // 5. Update & draw flashes, rockets, sparks
        updateAndDrawFlashes(canvas, dt)
        updateAndDrawRockets(canvas, dt)
        updateAndDrawSparks(canvas, dt)

        // 6. Parallax snowfall
        updateAndDrawSnow(canvas, w, h, dt)

        // 7. Festive glowing garland along top edge
        drawTopGarland(canvas, w)

        if (running) {
            postInvalidateOnAnimation()
        }
    }

    private fun drawAurora(canvas: Canvas, w: Float, h: Float) {
        val waveShift = sin(elapsedSec * 0.45f) * h * 0.03f
        val yBase = h * 0.24f + waveShift

        auroraPath.reset()
        auroraPath.moveTo(0f, yBase)
        auroraPath.cubicTo(
            w * 0.28f, yBase - h * 0.09f,
            w * 0.65f, yBase + h * 0.08f,
            w, yBase - h * 0.04f
        )
        auroraPath.lineTo(w, 0f)
        auroraPath.lineTo(0f, 0f)
        auroraPath.close()

        auroraPaint.color = Color.argb(24, 56, 189, 248) // Soft ice-cyan aurora
        canvas.drawPath(auroraPath, auroraPaint)

        val wave2 = cos(elapsedSec * 0.35f) * h * 0.025f
        auroraPath.reset()
        auroraPath.moveTo(0f, h * 0.16f + wave2)
        auroraPath.cubicTo(
            w * 0.36f, h * 0.26f + wave2,
            w * 0.72f, h * 0.10f - wave2,
            w, h * 0.20f + wave2
        )
        auroraPath.lineTo(w, 0f)
        auroraPath.lineTo(0f, 0f)
        auroraPath.close()

        auroraPaint.color = Color.argb(18, 105, 240, 174) // Soft emerald aurora
        canvas.drawPath(auroraPath, auroraPaint)
    }

    private fun drawStars(canvas: Canvas, w: Float, h: Float) {
        for (s in stars) {
            val twinkle = 0.35f + 0.65f * (0.5f + 0.5f * sin(elapsedSec * s.speed + s.phase))
            starPaint.alpha = (twinkle * 210).toInt()
            canvas.drawCircle(s.xFrac * w, s.yFrac * h, s.radius, starPaint)
        }
    }

    private fun updateAndDrawFlashes(canvas: Canvas, dt: Float) {
        val it = flashes.iterator()
        while (it.hasNext()) {
            val f = it.next()
            f.life -= dt
            if (f.life <= 0f) {
                it.remove()
                continue
            }
            val ratio = (f.life / 0.28f).coerceIn(0f, 1f)
            val rad = f.maxRadius * (1.25f - ratio * 0.55f)
            glowPaint.shader = RadialGradient(
                f.x, f.y, rad.coerceAtLeast(4f),
                Color.argb((ratio * 115).toInt(), Color.red(f.color), Color.green(f.color), Color.blue(f.color)),
                Color.TRANSPARENT,
                Shader.TileMode.CLAMP
            )
            canvas.drawCircle(f.x, f.y, rad, glowPaint)
            glowPaint.shader = null
        }
    }

    private fun updateAndDrawRockets(canvas: Canvas, dt: Float) {
        val density = resources.displayMetrics.density
        val gravity = 220f * density
        val it = rockets.iterator()
        while (it.hasNext()) {
            val r = it.next()
            r.prevX = r.x
            r.prevY = r.y
            r.vy += gravity * dt
            r.x += r.vx * dt
            r.y += r.vy * dt

            // Draw rising rocket trail
            trailPaint.color = Color.argb(190, Color.red(r.color), Color.green(r.color), Color.blue(r.color))
            trailPaint.strokeWidth = 2.4f * density
            canvas.drawLine(r.prevX, r.prevY, r.x, r.y, trailPaint)

            corePaint.color = Color.WHITE
            corePaint.alpha = 240
            canvas.drawCircle(r.x, r.y, 2.2f * density, corePaint)

            if (r.y <= r.targetY || r.vy >= -30f * density) {
                spawnExplosion(r.x, r.y, r.color, r.secondaryColor, r.burstStyle)
                it.remove()
            }
        }
    }

    private fun updateAndDrawSparks(canvas: Canvas, dt: Float) {
        val density = resources.displayMetrics.density
        val gravity = 155f * density
        val frameDragPow = dt * 60f
        val it = sparks.iterator()
        while (it.hasNext()) {
            val s = it.next()
            s.life -= dt
            if (s.life <= 0f) {
                it.remove()
                continue
            }
            s.prevX = s.x
            s.prevY = s.y
            val dragFactor = Math.pow(s.drag.toDouble(), frameDragPow.toDouble()).toFloat()
            s.vx *= dragFactor
            s.vy = s.vy * dragFactor + gravity * s.gravityMul * dt
            s.x += s.vx * dt
            s.y += s.vy * dt

            val lifeRatio = (s.life / s.maxLife).coerceIn(0f, 1f)
            val flicker = if (s.twinkle && lifeRatio < 0.45f) {
                0.35f + 0.65f * (0.5f + 0.5f * sin(elapsedSec * 28f + s.x))
            } else {
                1f
            }
            val alpha = (lifeRatio * lifeRatio * flicker * 255f).toInt().coerceIn(0, 255)
            val r = Color.red(s.color)
            val g = Color.green(s.color)
            val b = Color.blue(s.color)

            // Glowing trail
            trailPaint.color = Color.argb((alpha * 0.72f).toInt(), r, g, b)
            trailPaint.strokeWidth = s.size * (0.45f + 0.55f * lifeRatio)
            canvas.drawLine(s.prevX, s.prevY, s.x, s.y, trailPaint)

            // Halo + hot center
            glowPaint.color = Color.argb((alpha * 0.30f).toInt(), r, g, b)
            canvas.drawCircle(s.x, s.y, s.size * 2.1f, glowPaint)

            corePaint.color = Color.argb(alpha, r, g, b)
            canvas.drawCircle(s.x, s.y, s.size * 0.75f, corePaint)
        }
    }

    private fun updateAndDrawSnow(canvas: Canvas, w: Float, h: Float, dt: Float) {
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

    private fun drawTopGarland(canvas: Canvas, w: Float) {
        val density = resources.displayMetrics.density
        val topY = topInsetPx + 6f * density
        val sag = 15f * density
        val bulbCount = 11
        val stepX = w / (bulbCount + 1)

        wirePath.reset()
        wirePath.moveTo(0f, topY)
        for (i in 0..bulbCount) {
            val x1 = i * stepX
            val x2 = (i + 1) * stepX
            val midX = (x1 + x2) / 2f
            wirePath.quadTo(midX, topY + sag, x2, topY + if (i % 2 == 0) 3f * density else 0f)
        }
        canvas.drawPath(wirePath, wirePaint)

        for (i in 1..bulbCount) {
            val bx = i * stepX
            val by = topY + if (i % 2 == 1) sag * 0.58f else sag * 0.28f
            val color = palette[i % palette.size]
            val twinkle = 0.52f + 0.48f * sin(elapsedSec * 2.8f + i * 0.85f)

            glowPaint.color = Color.argb((twinkle * 95).toInt(), Color.red(color), Color.green(color), Color.blue(color))
            canvas.drawCircle(bx, by + 4f * density, 12f * density, glowPaint)

            corePaint.color = Color.argb((175 + twinkle * 80).toInt(), Color.red(color), Color.green(color), Color.blue(color))
            canvas.drawCircle(bx, by + 4f * density, 4.2f * density, corePaint)
        }
    }
}

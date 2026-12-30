package io.github.dovecoteescapee.byedpi.utility

import android.animation.ObjectAnimator
import android.animation.PropertyValuesHolder
import android.app.Activity
import android.app.Dialog
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import com.google.android.material.button.MaterialButton
import com.google.android.material.materialswitch.MaterialSwitch
import io.github.dovecoteescapee.byedpi.R
import io.github.dovecoteescapee.byedpi.views.NewYearFireworksView
import java.util.Calendar
import java.util.Locale

/**
 * Полноэкранное интерактивное новогоднее поздравление ByeDPI Россия:
 * живой салют (запускается и по тапу на небо!), северное сияние, обратный отсчёт до Нового года
 * в реальном времени, генератор пожеланий и переключатель зимнего оформления.
 */
object NewYearGreetingDialog {

    fun isAvailableNow(cal: Calendar = Calendar.getInstance()): Boolean {
        val month = cal.get(Calendar.MONTH)
        val day = cal.get(Calendar.DAY_OF_MONTH)
        return (month == Calendar.DECEMBER && day == 31) ||
            (month == Calendar.JANUARY && day <= 5)
    }

    private val WISHES = listOf(
        "Пусть пинг будет минимальным, YouTube летает в 4K, а любимые сервисы открываются мгновенно.",
        "Желаем стабильного коннекта с близкими в любой точке мира — без лагов и обрывов.",
        "Пусть новый год принесёт больше ярких встреч, тёплых вечеров и свободного интернета.",
        "Желаем скорости, как на идеальном узле, и лёгкости во всех начинаниях нового года.",
        "Пусть ни одна блокировка и ни одна помеха не встанут на пути к вашим планам!",
        "Здоровья, вдохновения, крутых проектов и всегда зелёного статуса соединения.",
        "Пусть рядом будут те, с кем тепло даже в самые морозные зимние вечера.",
        "Побольше удачных совпадений, спокойных дней и только хороших новостей в ленте."
    )

    fun show(
        activity: Activity,
        initialWinterChecked: Boolean = true,
        onComplete: (keepWinterMode: Boolean) -> Unit
    ) {
        if (activity.isFinishing || activity.isDestroyed) return

        val density = activity.resources.displayMetrics.density
        fun dp(v: Float): Int = (v * density).toInt()

        val cal = Calendar.getInstance()
        val month = cal.get(Calendar.MONTH)
        val currentYear = cal.get(Calendar.YEAR)
        val isCountdownPhase = (month == Calendar.DECEMBER)
        val targetYear = if (isCountdownPhase) currentYear + 1 else currentYear

        val dialog = Dialog(activity, android.R.style.Theme_Black_NoTitleBar_Fullscreen)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.setCancelable(true)

        dialog.window?.let { w ->
            w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            w.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            w.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS)
            w.statusBarColor = Color.TRANSPARENT
            w.navigationBarColor = Color.TRANSPARENT
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                w.attributes = w.attributes.apply {
                    layoutInDisplayCutoutMode =
                        WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                }
            }
            WindowCompat.setDecorFitsSystemWindows(w, false)
            WindowCompat.getInsetsController(w, w.decorView).apply {
                isAppearanceLightStatusBars = false
                isAppearanceLightNavigationBars = false
            }
        }

        val root = FrameLayout(activity).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }

        // 1. Live 60fps Fireworks + Aurora + Snowfall + Garland background
        val fireworksView = NewYearFireworksView(activity).apply {
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        }
        root.addView(fireworksView)

        // 2. Centered Scrollable Glass Card Container
        val scroll = ScrollView(activity).apply {
            isFillViewport = true
            overScrollMode = View.OVER_SCROLL_NEVER
            isVerticalScrollBarEnabled = false
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        }

        val centerWrap = FrameLayout(activity).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
            setPadding(dp(20f), dp(64f), dp(20f), dp(32f))
        }

        val glassCard = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(22f), dp(26f), dp(22f), dp(22f))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 28f * density
                setColor(Color.parseColor("#CC0D1730"))
                setStroke(dp(1.25f).coerceAtLeast(2), Color.parseColor("#66FFD54F"))
            }
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER
            ).apply {
                // Keep card sleek on tablets / TVs
                val maxW = dp(430f)
                val screenW = activity.resources.displayMetrics.widthPixels - dp(40f)
                width = minOf(screenW, maxW)
            }
        }

        // Glowing Tree Medallion (interactive!)
        val medallionWrap = FrameLayout(activity).apply {
            layoutParams = LinearLayout.LayoutParams(dp(88f), dp(88f)).apply {
                bottomMargin = dp(14f)
            }
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor("#24FFD54F"))
                setStroke(dp(1.5f).coerceAtLeast(2), Color.parseColor("#88FFD54F"))
            }
            isClickable = true
            isFocusable = true
        }
        val ivTree = ImageView(activity).apply {
            setImageResource(R.drawable.ic_winter_tree_on)
            layoutParams = FrameLayout.LayoutParams(dp(54f), dp(54f), Gravity.CENTER)
        }
        medallionWrap.addView(ivTree)
        glassCard.addView(medallionWrap)

        // Subtle pulse on tree crest
        val pulseAnim = ObjectAnimator.ofPropertyValuesHolder(
            medallionWrap,
            PropertyValuesHolder.ofFloat(View.SCALE_X, 1f, 1.06f, 1f),
            PropertyValuesHolder.ofFloat(View.SCALE_Y, 1f, 1.06f, 1f)
        ).apply {
            duration = 2600L
            repeatCount = ObjectAnimator.INFINITE
        }

        // Countdown / Holiday Status Pill
        val tvCountdownPill = TextView(activity).apply {
            textSize = 12.5f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor("#FFE082"))
            setPadding(dp(14f), dp(6f), dp(14f), dp(6f))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 16f * density
                setColor(Color.parseColor("#24FFD54F"))
                setStroke(dp(1f).coerceAtLeast(1), Color.parseColor("#55FFD54F"))
            }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = dp(14f)
            }
        }
        glassCard.addView(tvCountdownPill)

        // Hero Greeting Title
        val tvTitle = TextView(activity).apply {
            text = if (isCountdownPhase) "С наступающим $targetYear!" else "С прошедшим Новым $targetYear годом!"
            textSize = 24f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setShadowLayer(12f, 0f, 2f, Color.parseColor("#66FFD54F"))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = dp(10f)
            }
        }
        glassCard.addView(tvTitle)

        // Heartfelt Greeting Message
        val tvMessage = TextView(activity).apply {
            text = "Спасибо, что весь этот год остаётесь с ByeDPI Россия.\n\n" +
                "Пусть в $targetYear году интернет всегда остаётся быстрым и свободным, " +
                "соединение не подводит в нужный момент, а каждый день приносит тепло и хорошие поводы для улыбки."
            textSize = 14.5f
            setLineSpacing(3f * density, 1.15f)
            setTextColor(Color.parseColor("#DCE6FF"))
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = dp(16f)
            }
        }
        glassCard.addView(tvMessage)

        // Interactive Holiday Wish Card
        var wishIndex = (System.currentTimeMillis() % WISHES.size).toInt().coerceIn(0, WISHES.lastIndex)
        val wishBox = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(15f), dp(12f), dp(15f), dp(12f))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 18f * density
                setColor(Color.parseColor("#18FFFFFF"))
                setStroke(dp(1f).coerceAtLeast(1), Color.parseColor("#33FFFFFF"))
            }
            isClickable = true
            isFocusable = true
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = dp(14f)
            }
        }

        val tvWishLabel = TextView(activity).apply {
            text = "🎁 Пожелание на $targetYear год · нажмите для нового"
            textSize = 11.5f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor("#80D8FF"))
        }
        val tvWishText = TextView(activity).apply {
            text = WISHES[wishIndex]
            textSize = 13.5f
            setLineSpacing(2f * density, 1.12f)
            setTextColor(Color.WHITE)
            setPadding(0, dp(5f), 0, 0)
        }
        wishBox.addView(tvWishLabel)
        wishBox.addView(tvWishText)
        glassCard.addView(wishBox)

        fun cycleWishAndLaunchSalvo() {
            wishIndex = (wishIndex + 1) % WISHES.size
            tvWishText.animate().alpha(0f).setDuration(110L).withEndAction {
                tvWishText.text = WISHES[wishIndex]
                tvWishText.animate().alpha(1f).setDuration(180L).start()
            }.start()
            fireworksView.launchSalvo(3)
            wishBox.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        }

        wishBox.setOnClickListener { cycleWishAndLaunchSalvo() }
        medallionWrap.setOnClickListener {
            fireworksView.launchSalvo(4)
            medallionWrap.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        }

        // Winter Mode Switch Row
        val winterRow = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12f), dp(6f), dp(8f), dp(6f))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 16f * density
                setColor(Color.parseColor("#12FFFFFF"))
            }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = dp(16f)
            }
        }
        val tvWinterLabel = TextView(activity).apply {
            text = "❄️ Новогоднее оформление (снег и гирлянда)"
            textSize = 12.5f
            setTextColor(Color.parseColor("#E3ECFF"))
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = dp(8f)
            }
        }
        val switchWinter = MaterialSwitch(activity).apply {
            isChecked = initialWinterChecked
            thumbTintList = ColorStateList.valueOf(Color.parseColor("#FFD54F"))
            trackTintList = ColorStateList(
                arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
                intArrayOf(Color.parseColor("#55FFD54F"), Color.parseColor("#33FFFFFF"))
            )
        }
        winterRow.setOnClickListener { switchWinter.toggle() }
        winterRow.addView(tvWinterLabel)
        winterRow.addView(switchWinter)
        glassCard.addView(winterRow)

        // Action Buttons Row: Secondary Firework button + Primary Golden CTA
        val btnSalvo = MaterialButton(activity).apply {
            text = "🎆 Запустить салют"
            textSize = 13.5f
            isAllCaps = false
            setTextColor(Color.parseColor("#FFE082"))
            backgroundTintList = ColorStateList.valueOf(Color.parseColor("#1FFFD54F"))
            strokeColor = ColorStateList.valueOf(Color.parseColor("#66FFD54F"))
            strokeWidth = dp(1f).coerceAtLeast(1)
            cornerRadius = dp(20f)
            elevation = 0f
            stateListAnimator = null
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(46f)
            ).apply {
                bottomMargin = dp(10f)
            }
            setOnClickListener {
                fireworksView.launchSalvo(6)
                performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            }
        }
        glassCard.addView(btnSalvo)

        var completed = false
        fun finishGreeting() {
            if (completed) return
            completed = true
            val keepWinter = switchWinter.isChecked
            dialog.dismiss()
            onComplete(keepWinter)
        }

        val btnPrimary = MaterialButton(activity).apply {
            text = "✨ В Новый $targetYear год!"
            textSize = 15f
            setTypeface(null, Typeface.BOLD)
            isAllCaps = false
            setTextColor(Color.parseColor("#0A1128"))
            backgroundTintList = ColorStateList.valueOf(Color.parseColor("#FFD54F"))
            cornerRadius = dp(24f)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(52f)
            )
            setOnClickListener {
                performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                finishGreeting()
            }
        }
        glassCard.addView(btnPrimary)

        val tvTapHint = TextView(activity).apply {
            text = "Нажмите на небо вокруг карточки, чтобы запустить свой фейерверк"
            textSize = 11f
            setTextColor(Color.parseColor("#88B8C7E8"))
            gravity = Gravity.CENTER
            setPadding(0, dp(10f), 0, 0)
        }
        glassCard.addView(tvTapHint)

        centerWrap.addView(glassCard)
        scroll.addView(centerWrap)
        root.addView(scroll)

        // Tap outside glassCard inside scroll still fires sky fireworks!
        centerWrap.setOnTouchListener { _, ev ->
            fireworksView.onTouchEvent(ev)
        }

        // Top-right discrete frosted Close button
        val btnClose = TextView(activity).apply {
            text = "✕"
            textSize = 16f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor("#44000000"))
                setStroke(dp(1f).coerceAtLeast(1), Color.parseColor("#44FFFFFF"))
            }
            isClickable = true
            isFocusable = true
            layoutParams = FrameLayout.LayoutParams(dp(38f), dp(38f), Gravity.TOP or Gravity.END).apply {
                topMargin = dp(44f)
                marginEnd = dp(16f)
            }
            setOnClickListener { finishGreeting() }
        }
        root.addView(btnClose)

        // Proper edge-to-edge insets
        ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            val sys = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            fireworksView.topInsetPx = sys.top
            centerWrap.setPadding(dp(20f), sys.top + dp(56f), dp(20f), sys.bottom + dp(28f))
            (btnClose.layoutParams as FrameLayout.LayoutParams).topMargin = sys.top + dp(18f)
            btnClose.requestLayout()
            insets
        }

        // Live 1-second countdown ticker (with automatic midnight celebration!)
        val handler = Handler(Looper.getMainLooper())
        var midnightCelebrated = false
        val nextNewYearMillis = Calendar.getInstance().apply {
            set(Calendar.YEAR, targetYear)
            set(Calendar.MONTH, Calendar.JANUARY)
            set(Calendar.DAY_OF_MONTH, 1)
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis

        val ticker = object : Runnable {
            override fun run() {
                if (!dialog.isShowing) return
                val diffMs = nextNewYearMillis - System.currentTimeMillis()
                if (diffMs > 0L && isCountdownPhase) {
                    val totalSec = diffMs / 1000L
                    val days = totalSec / 86400L
                    val hours = (totalSec % 86400L) / 3600L
                    val mins = (totalSec % 3600L) / 60L
                    val secs = totalSec % 60L
                    val formatted = if (days > 0) {
                        String.format(Locale.US, "⏳ До %d: %dд %02d:%02d:%02d", targetYear, days, hours, mins, secs)
                    } else {
                        String.format(Locale.US, "⏳ До %d: %02d:%02d:%02d", targetYear, hours, mins, secs)
                    }
                    tvCountdownPill.text = formatted
                    handler.postDelayed(this, 1000L)
                } else {
                    tvCountdownPill.text = "✨ С прошедшим Новым $targetYear годом!"
                    tvTitle.text = "С прошедшим Новым $targetYear годом!"
                    if (isCountdownPhase && !midnightCelebrated) {
                        midnightCelebrated = true
                        fireworksView.launchSalvo(9)
                    }
                }
            }
        }

        dialog.setContentView(root)
        dialog.setOnDismissListener {
            handler.removeCallbacks(ticker)
            pulseAnim.cancel()
            fireworksView.stop()
            if (!completed) {
                completed = true
                onComplete(switchWinter.isChecked)
            }
        }

        // Choreographed entrance animation
        glassCard.alpha = 0f
        glassCard.scaleX = 0.90f
        glassCard.scaleY = 0.90f
        glassCard.translationY = 26f * density

        dialog.show()
        fireworksView.start()
        fireworksView.launchSalvo(5)
        pulseAnim.start()
        ticker.run()

        glassCard.animate()
            .alpha(1f)
            .scaleX(1f)
            .scaleY(1f)
            .translationY(0f)
            .setDuration(420L)
            .setInterpolator(OvershootInterpolator(1.06f))
            .start()

        btnClose.alpha = 0f
        btnClose.animate()
            .alpha(1f)
            .setStartDelay(220L)
            .setDuration(260L)
            .setInterpolator(DecelerateInterpolator())
            .start()
    }
}

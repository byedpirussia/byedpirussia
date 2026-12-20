package io.github.dovecoteescapee.byedpi.activities

import android.content.Context
import android.content.res.Configuration
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import io.github.dovecoteescapee.byedpi.utility.AppearanceManager
import java.util.Locale

abstract class BaseActivity : AppCompatActivity() {
    override fun attachBaseContext(newBase: Context) {
        val lang = AppearanceManager.getLanguage(newBase)
        val config = Configuration(newBase.resources.configuration)
        config.fontScale = AppearanceManager.getFontScale(newBase)
        if (lang != "system") {
            val locale = Locale.forLanguageTag(lang)
            Locale.setDefault(locale)
            config.setLocale(locale)
        }
        super.attachBaseContext(newBase.createConfigurationContext(config))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        AppearanceManager.applyThemeAndLocale(this)
        super.onCreate(savedInstanceState)
    }

    override fun onPostCreate(savedInstanceState: Bundle?) {
        super.onPostCreate(savedInstanceState)
        AppearanceManager.applyPostInflation(this)
        io.github.dovecoteescapee.byedpi.utility.ThemeRevealHelper.playIfPending(this)
        if (this !is MainActivity && savedInstanceState == null) {
            val contentRoot = window.decorView.findViewById<android.view.ViewGroup>(android.R.id.content)
            findFirstScrollLinearLayout(contentRoot)?.let { listContainer ->
                io.github.dovecoteescapee.byedpi.utility.ExpressiveMotion.animateStaggeredEntrance(listContainer, maxItems = 7)
            }
        }
    }

    private fun findFirstScrollLinearLayout(view: android.view.View?): android.widget.LinearLayout? {
        if (view is androidx.core.widget.NestedScrollView || view is android.widget.ScrollView) {
            val group = view as android.view.ViewGroup
            if (group.childCount > 0 && group.getChildAt(0) is android.widget.LinearLayout) {
                return group.getChildAt(0) as android.widget.LinearLayout
            }
        }
        if (view is android.view.ViewGroup) {
            for (i in 0 until view.childCount) {
                val found = findFirstScrollLinearLayout(view.getChildAt(i))
                if (found != null) return found
            }
        }
        return null
    }

    override fun finish() {
        super.finish()
        @Suppress("DEPRECATION")
        if (AppearanceManager.isAnimationsEnabled(this)) {
            overridePendingTransition(
                io.github.dovecoteescapee.byedpi.R.anim.m3_screen_enter,
                io.github.dovecoteescapee.byedpi.R.anim.m3_screen_exit
            )
        }
    }
}

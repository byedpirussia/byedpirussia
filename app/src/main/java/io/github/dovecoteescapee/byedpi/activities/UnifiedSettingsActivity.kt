package io.github.dovecoteescapee.byedpi.activities

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.Toast
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import io.github.dovecoteescapee.byedpi.data.AppStatus
import io.github.dovecoteescapee.byedpi.data.Mode
import io.github.dovecoteescapee.byedpi.services.ServiceManager
import io.github.dovecoteescapee.byedpi.services.appStatus
import io.github.dovecoteescapee.byedpi.strategy.Strategy
import io.github.dovecoteescapee.byedpi.strategy.StrategyBenchmark
import kotlinx.coroutines.delay
import io.github.dovecoteescapee.byedpi.R
import io.github.dovecoteescapee.byedpi.databinding.ActivityUnifiedSettingsBinding
import io.github.dovecoteescapee.byedpi.splittunnel.SplitTunnelActivity
import io.github.dovecoteescapee.byedpi.tgproxy.TgWsProxyService
import io.github.dovecoteescapee.byedpi.utility.applyAccentTheme
import io.github.dovecoteescapee.byedpi.warp.WarpConfigManager
import io.github.dovecoteescapee.byedpi.warp.WarpGenerator
import io.github.dovecoteescapee.byedpi.warp.WarpVpnService
import io.github.dovecoteescapee.byedpi.warp.loader.WarpLoaderManager
import io.github.dovecoteescapee.byedpi.warp.loader.WarpLoaderVersion
import kotlinx.coroutines.launch

class UnifiedSettingsActivity : BaseActivity() {

    private lateinit var binding: ActivityUnifiedSettingsBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        applyAccentTheme(noActionBar = true)
        super.onCreate(savedInstanceState)
        binding = ActivityUnifiedSettingsBinding.inflate(layoutInflater)
        setContentView(binding.root)

        ViewCompat.setOnApplyWindowInsetsListener(binding.coordinatorLayout) { _, insets ->
            val statusBars = insets.getInsets(WindowInsetsCompat.Type.statusBars())
            val navBars = insets.getInsets(WindowInsetsCompat.Type.navigationBars())
            binding.appBarLayout.setPadding(0, statusBars.top, 0, 0)
            binding.scrollContent.setPadding(16, 16, 16, navBars.bottom + 32)
            insets
        }

        binding.toolbar.setNavigationOnClickListener { finish() }
        io.github.dovecoteescapee.byedpi.utility.BottomNavHelper.setup(
            this,
            io.github.dovecoteescapee.byedpi.utility.BottomNavHelper.Tab.SETTINGS
        )

        binding.chipGroupCategory.setOnCheckedStateChangeListener { _, checkedIds ->
            val id = checkedIds.firstOrNull()
            binding.sectionByedpi.visibility = if (id == R.id.chip_cat_byedpi) View.VISIBLE else View.GONE
            binding.sectionAwg.visibility = if (id == R.id.chip_cat_awg) View.VISIBLE else View.GONE
            binding.sectionTg.visibility = if (id == R.id.chip_cat_tg) View.VISIBLE else View.GONE
            binding.sectionOther.visibility = if (id == R.id.chip_cat_other) View.VISIBLE else View.GONE
        }

        if (intent?.getStringExtra("open_tab") == "awg") {
            binding.chipCatAwg.isChecked = true
        }

        binding.btnWarpSelectLoader.setOnClickListener {
            showWarpLoaderSelectorDialog()
        }

        binding.btnOpenCoreSettings.setOnClickListener {
            startActivity(Intent(this, SettingsActivity::class.java))
        }
        binding.btnOpenAdvancedLegacy.setOnClickListener {
            showByeDpiToolsDialog()
        }

        binding.btnWarpNotWorking.setOnClickListener {
            val loader = WarpLoaderManager.getActiveLoader(this)
            if (!loader.capabilities.supportsJunkPresets) {
                Toast.makeText(this, "Пресеты Jc не поддерживаются в загрузчике v${loader.versionName}", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            val (idx, preset) = WarpConfigManager.cycleNextJunkPreset(this)
            val total = WarpConfigManager.JUNK_PRESETS.size
            updateWarpPresetInfo()
            renderWarpTunnelsList()
            val reconnectMsg = if (WarpVpnService.isRunning.value) " Переподключаю..." else ""
            Toast.makeText(
                this,
                "Пресет ${idx + 1}/$total: ${preset.name} (Jc=${preset.jc}, Jmin=${preset.jmin}, Jmax=${preset.jmax}).$reconnectMsg",
                Toast.LENGTH_LONG
            ).show()
            restartWarpIfRunning()
        }

        binding.btnWarpChoosePreset.setOnClickListener {
            val loader = WarpLoaderManager.getActiveLoader(this)
            if (!loader.capabilities.supportsJunkPresets) {
                Toast.makeText(this, "Выбор пресетов Jc не поддерживается в загрузчике v${loader.versionName}", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            showWarpJunkPresetsDialog()
        }

        binding.btnAwgGenLocal.setOnClickListener {
            val loader = WarpLoaderManager.getActiveLoader(this)
            if (!loader.capabilities.supportsLocalAwgGen) {
                Toast.makeText(this, "Локальный генератор не поддерживается в загрузчике v${loader.versionName}", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            val prefs = getSharedPreferences("io.github.dovecoteescapee.byedpi_preferences", MODE_PRIVATE)
            val socksPort = prefs.getString("byedpi_proxy_port", "1080")?.toIntOrNull() ?: 1080
            binding.btnAwgGenLocal.isEnabled = false
            lifecycleScope.launch {
                val res = WarpGenerator.generateLocalAwgConfig(socksPort)
                binding.btnAwgGenLocal.isEnabled = true
                res.onSuccess { conf ->
                    WarpConfigManager.saveConfig(this@UnifiedSettingsActivity, conf)
                    WarpConfigManager.addWarpToHistory(this@UnifiedSettingsActivity, conf, "Локально")
                    updateWarpPresetInfo()
                    renderWarpTunnelsList()
                    Toast.makeText(this@UnifiedSettingsActivity, "Локальный WARP сгенерирован!", Toast.LENGTH_SHORT).show()
                    restartWarpIfRunning()
                }.onFailure { err ->
                    Toast.makeText(this@UnifiedSettingsActivity, err.message ?: "Ошибка", Toast.LENGTH_LONG).show()
                }
            }
        }

        binding.btnAwgGenExt.setOnClickListener {
            io.github.dovecoteescapee.byedpi.warp.WarpGenOptionsDialog.show(this) { genOptions ->
                binding.btnAwgGenExt.isEnabled = false
                lifecycleScope.launch {
                    val res = WarpGenerator.generateConfig(genOptions)
                    binding.btnAwgGenExt.isEnabled = true
                    res.onSuccess { profile ->
                        val conf = profile.toAmneziaWgConfig()
                        val ep = WarpConfigManager.extractEndpoint(conf)
                        val label = "WARP (${genOptions.regionMode.tag}) • $ep"
                        WarpConfigManager.saveConfig(this@UnifiedSettingsActivity, conf)
                        WarpConfigManager.addWarpToHistory(this@UnifiedSettingsActivity, conf, label)
                        updateWarpPresetInfo()
                        renderWarpTunnelsList()
                        Toast.makeText(this@UnifiedSettingsActivity, "Новый WARP (${genOptions.regionMode.tag}) сгенерирован!", Toast.LENGTH_SHORT).show()
                        restartWarpIfRunning()
                    }.onFailure { err ->
                        Toast.makeText(this@UnifiedSettingsActivity, err.message ?: "Ошибка", Toast.LENGTH_LONG).show()
                    }
                }
            }
        }

        binding.btnAwgImport.setOnClickListener {
            showImportWarpDialog()
        }

        binding.btnAwgMore.setOnClickListener {
            showAwgToolsDialog()
        }

        binding.btnTgToggle.setOnClickListener {
            if (TgWsProxyService.isRunning.value) {
                TgWsProxyService.stop(this)
            } else {
                TgWsProxyService.start(this)
            }
        }

        binding.btnOtherAppearance.setOnClickListener {
            startActivity(Intent(this, AppearanceActivity::class.java))
        }

        binding.btnOtherTgProxy.setOnClickListener {
            val prefs = getSharedPreferences("tg_proxy_prefs", MODE_PRIVATE)
            val pad = (20 * resources.displayMetrics.density).toInt()
            val root = android.widget.LinearLayout(this).apply {
                orientation = android.widget.LinearLayout.VERTICAL
                setPadding(pad, pad / 2, pad, pad / 2)
            }
            val etFakeTls = com.google.android.material.textfield.TextInputEditText(this).apply {
                hint = "FakeTLS SNI домен (напр. google.com)"
                setText(prefs.getString("fake_tls_domain", "google.com"))
            }
            val etPoolSize = com.google.android.material.textfield.TextInputEditText(this).apply {
                hint = "Размер пула соединений (по умолчанию 4)"
                inputType = android.text.InputType.TYPE_CLASS_NUMBER
                setText(prefs.getInt("pool_size", 4).toString())
            }
            val etBufferKb = com.google.android.material.textfield.TextInputEditText(this).apply {
                hint = "Размер буфера в КБ (по умолчанию 64)"
                inputType = android.text.InputType.TYPE_CLASS_NUMBER
                setText(prefs.getInt("buffer_kb", 64).toString())
            }
            val etCfDomain = com.google.android.material.textfield.TextInputEditText(this).apply {
                hint = "Свой домен Cloudflare Worker (опционально)"
                setText(prefs.getString("cf_user_domain", ""))
            }
            val cbCfEnabled = com.google.android.material.checkbox.MaterialCheckBox(this).apply {
                text = "Включить Cloudflare Proxy"
                isChecked = prefs.getBoolean("cf_enabled", false)
            }
            val cbDisableSecure = com.google.android.material.checkbox.MaterialCheckBox(this).apply {
                text = "Отключить Secure-проверку"
                isChecked = prefs.getBoolean("disable_secure", false)
            }
            val cbForceTestDc = com.google.android.material.checkbox.MaterialCheckBox(this).apply {
                text = "Принудительно Test DC"
                isChecked = prefs.getBoolean("force_test_dc", false)
            }
            listOf(etFakeTls, etPoolSize, etBufferKb, etCfDomain, cbCfEnabled, cbDisableSecure, cbForceTestDc).forEach {
                root.addView(it)
            }
            MaterialAlertDialogBuilder(this)
                .setTitle("✈️ Настройки ядра TG-прокси")
                .setView(root)
                .setPositiveButton("Сохранить") { _, _ ->
                    val domain = etFakeTls.text?.toString()?.trim().orEmpty().ifEmpty { "google.com" }
                    val pool = etPoolSize.text?.toString()?.toIntOrNull()?.coerceIn(1, 32) ?: 4
                    val buf = etBufferKb.text?.toString()?.toIntOrNull()?.coerceIn(8, 1024) ?: 64
                    val cfDom = etCfDomain.text?.toString()?.trim().orEmpty()
                    prefs.edit()
                        .putString("fake_tls_domain", domain)
                        .putInt("pool_size", pool)
                        .putInt("buffer_kb", buf)
                        .putString("cf_user_domain", cfDom)
                        .putBoolean("cf_enabled", cbCfEnabled.isChecked)
                        .putBoolean("disable_secure", cbDisableSecure.isChecked)
                        .putBoolean("force_test_dc", cbForceTestDc.isChecked)
                        .apply()
                    try {
                        io.github.dovecoteescapee.byedpi.tgproxy.NativeTgWsProxy.setPoolSize(pool)
                        io.github.dovecoteescapee.byedpi.tgproxy.NativeTgWsProxy.setBufferSizeKb(buf)
                        io.github.dovecoteescapee.byedpi.tgproxy.NativeTgWsProxy.setCfProxyConfig(cbCfEnabled.isChecked, true, cfDom)
                        io.github.dovecoteescapee.byedpi.tgproxy.NativeTgWsProxy.setDisableSecure(cbDisableSecure.isChecked)
                        io.github.dovecoteescapee.byedpi.tgproxy.NativeTgWsProxy.setForceTestDc(cbForceTestDc.isChecked)
                    } catch (_: Throwable) {}
                    Toast.makeText(this, "Настройки TG-прокси сохранены ✓", Toast.LENGTH_SHORT).show()
                }
                .setNegativeButton("Отмена", null)
                .show()
        }
        binding.btnOtherGuide.setOnClickListener {
            val rawMd = try {
                assets.open("guide.md").bufferedReader().use { it.readText() }
            } catch (_: Exception) {
                "Инструкция временно недоступна."
            }
            val html = rawMd.lines().joinToString("<br>") { line ->
                var l = line
                    .replace("&", "&amp;")
                    .replace("<", "&lt;")
                    .replace(">", "&gt;")
                l = Regex("\\*\\*(.+?)\\*\\*").replace(l, "<b>$1</b>")
                l = Regex("\\*(.+?)\\*").replace(l, "<i>$1</i>")
                l = Regex("`(.+?)`").replace(l, "<tt>$1</tt>")
                l = Regex("\\[(.+?)\\]\\((.+?)\\)").replace(l) { m ->
                    val label = m.groupValues[1]
                    val target = m.groupValues[2]
                    if (target.startsWith("http")) "<a href=\"$target\">$label</a>" else "<b>$label</b>"
                }
                when {
                    l.startsWith("### ") -> "<br><b>${l.removePrefix("### ")}</b>"
                    l.startsWith("## ") -> "<br><big><b>${l.removePrefix("## ")}</b></big>"
                    l.startsWith("# ") -> "<big><b>${l.removePrefix("# ")}</b></big>"
                    l.startsWith("--- ") || l == "---" -> ""
                    l.startsWith("- ") -> "• ${l.removePrefix("- ")}"
                    else -> l
                }
            }
            val pad = (18 * resources.displayMetrics.density).toInt()
            val sv = android.widget.ScrollView(this).apply {
                setPadding(pad, pad / 2, pad, pad / 2)
            }
            val tv = android.widget.TextView(this).apply {
                text = androidx.core.text.HtmlCompat.fromHtml(
                    html,
                    androidx.core.text.HtmlCompat.FROM_HTML_MODE_LEGACY
                )
                textSize = 14f
                setLineSpacing(0f, 1.25f)
                movementMethod = android.text.method.LinkMovementMethod.getInstance()
                android.text.util.Linkify.addLinks(this, android.text.util.Linkify.WEB_URLS)
            }
            sv.addView(tv)
            MaterialAlertDialogBuilder(this)
                .setTitle("📖 Инструкция (1.7.4)")
                .setView(sv)
                .setPositiveButton("Понятно", null)
                .show()
        }
        binding.btnOtherCamouflage.setOnClickListener {
            val modes = io.github.dovecoteescapee.byedpi.security.CamouflageManager.DisguiseMode.entries.toTypedArray()
            val labels = modes.map { io.github.dovecoteescapee.byedpi.security.CamouflageManager.getDisguiseTitle(this, it) }.toTypedArray()
            val current = io.github.dovecoteescapee.byedpi.security.CamouflageManager.getCurrentDisguise(this)
            val checkedIndex = modes.indexOf(current).coerceAtLeast(0)
            MaterialAlertDialogBuilder(this)
                .setTitle(R.string.disguise_dialog_title)
                .setSingleChoiceItems(labels, checkedIndex) { dialog, which ->
                    val selectedMode = modes[which]
                    val success = io.github.dovecoteescapee.byedpi.security.CamouflageManager.applyDisguise(this, selectedMode)
                    if (success) {
                        Toast.makeText(this, getString(R.string.disguise_applied_toast, labels[which]), Toast.LENGTH_SHORT).show()
                    }
                    dialog.dismiss()
                }
                .setNegativeButton("Отмена", null)
                .show()
        }
        binding.btnOtherSplit.setOnClickListener {
            val items = arrayOf(
                "Раздельное туннелирование приложений",
                "Экспериментальные настройки"
            )
            com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
                .setTitle("Прочие инструменты")
                .setItems(items) { _, which ->
                    when (which) {
                        0 -> startActivity(Intent(this, SplitTunnelActivity::class.java))
                        1 -> startActivity(Intent(this, ExperimentalSettingsActivity::class.java))
                    }
                }
                .show()
        }

        updateWarpPresetInfo()
        renderWarpTunnelsList()
    }

    override fun onResume() {
        super.onResume()
        updateWarpPresetInfo()
        renderWarpTunnelsList()
    }

    private fun restartWarpIfRunning() {
        if (!WarpVpnService.isRunning.value) return
        lifecycleScope.launch {
            WarpVpnService.restartSafely(this@UnifiedSettingsActivity)
        }
    }

    private fun showWarpLoaderSelectorDialog() {
        val versions = WarpLoaderVersion.entries.toTypedArray()
        val current = WarpLoaderManager.getActiveLoader(this)
        val checkedIdx = versions.indexOf(current).coerceAtLeast(0)
        val labels = versions.map { v ->
            "v${v.versionName} — ${v.shortDescription}"
        }.toTypedArray()

        MaterialAlertDialogBuilder(this)
            .setTitle("Выбор загрузчика WARP")
            .setSingleChoiceItems(labels, checkedIdx) { dialog, which ->
                val chosen = versions[which]
                if (chosen != current) {
                    lifecycleScope.launch {
                        val wasRunning = WarpVpnService.isRunning.value
                        if (wasRunning) {
                            WarpVpnService.stopAndAwait(this@UnifiedSettingsActivity)
                        }
                        WarpConfigManager.switchLoader(this@UnifiedSettingsActivity, chosen)
                        updateWarpPresetInfo()
                        renderWarpTunnelsList()
                        Toast.makeText(
                            this@UnifiedSettingsActivity,
                            if (wasRunning) "Загрузчик v${chosen.versionName} выбран (туннель остановлен)" else "Загрузчик WARP: v${chosen.versionName}",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                }
                dialog.dismiss()
            }
            .setNegativeButton("Закрыть", null)
            .show()
    }

    private fun updateWarpPresetInfo() {
        val loader = WarpLoaderManager.getActiveLoader(this)
        val caps = loader.capabilities

        binding.tvWarpLoaderTitle.text = "Версия ${loader.versionName}"
        binding.tvWarpLoaderDesc.text = loader.shortDescription

        // Индикация неподдерживаемых функций для выбранного загрузчика
        binding.cardWarpPresets.alpha = if (caps.supportsJunkPresets) 1.0f else 0.48f
        binding.btnAwgGenLocal.alpha = if (caps.supportsLocalAwgGen) 1.0f else 0.45f
        binding.btnAwgGenLocal.text = if (caps.supportsLocalAwgGen) "Локальный WARP" else "Локальный (нет в v${loader.versionName})"

        val (jc, jmin, jmax) = WarpConfigManager.extractJunkParams(WarpConfigManager.currentConfig.value)
        if (!caps.supportsJunkPresets) {
            binding.tvWarpActivePreset.text = "Не поддерживается в загрузчике v${loader.versionName} (текущий конфиг: Jc=$jc, Jmin=$jmin, Jmax=$jmax)"
        } else {
            val presets = WarpConfigManager.JUNK_PRESETS
            val idx = presets.indexOfFirst { it.jc == jc && it.jmin == jmin && it.jmax == jmax }
            binding.tvWarpActivePreset.text = if (idx >= 0) {
                val preset = presets[idx]
                "Пресет #${idx + 1}/${presets.size}: ${preset.name} • Jc=$jc, Jmin=$jmin, Jmax=$jmax"
            } else {
                "Свои параметры • Jc=$jc, Jmin=$jmin, Jmax=$jmax"
            }
        }
    }

    private fun showWarpJunkPresetsDialog() {
        val presets = WarpConfigManager.JUNK_PRESETS
        val currentIdx = WarpConfigManager.getCurrentJunkPresetIndex(this)
        val labels = presets.mapIndexed { idx, p ->
            "#${idx + 1} ${p.name} (Jc=${p.jc}, Jmin=${p.jmin}, Jmax=${p.jmax}) — ${p.description}"
        }.toTypedArray()
        MaterialAlertDialogBuilder(this)
            .setTitle("Пресеты WARP (Jc / Jmin / Jmax)")
            .setSingleChoiceItems(labels, currentIdx) { dialog, which ->
                val preset = WarpConfigManager.applyJunkPreset(this, which)
                updateWarpPresetInfo()
                renderWarpTunnelsList()
                val reconnectMsg = if (WarpVpnService.isRunning.value) " Переподключаю..." else ""
                Toast.makeText(
                    this,
                    "Выбран пресет #${which + 1}: ${preset.name}.$reconnectMsg",
                    Toast.LENGTH_SHORT
                ).show()
                restartWarpIfRunning()
                dialog.dismiss()
            }
            .setNegativeButton("Закрыть", null)
            .show()
    }

    private fun showImportWarpDialog() {
        val pad = (20 * resources.displayMetrics.density).toInt()
        val container = android.widget.LinearLayout(this).apply {
            orientation = android.widget.LinearLayout.VERTICAL
            setPadding(pad, pad / 2, pad, pad / 2)
        }
        val et = com.google.android.material.textfield.TextInputEditText(this).apply {
            hint = "[Interface]\nPrivateKey = ...\n..."
            minLines = 5
            maxLines = 12
            gravity = android.view.Gravity.TOP or android.view.Gravity.START
        }
        container.addView(et)
        MaterialAlertDialogBuilder(this)
            .setTitle("Импорт конфига WARP")
            .setView(container)
            .setPositiveButton("Сохранить") { _, _ ->
                val txt = et.text?.toString()?.trim().orEmpty()
                if (txt.contains("[Interface]")) {
                    WarpConfigManager.saveConfig(this, txt)
                    WarpConfigManager.addWarpToHistory(this, txt, "Импорт")
                    updateWarpPresetInfo()
                    renderWarpTunnelsList()
                    Toast.makeText(this, "Конфиг импортирован!", Toast.LENGTH_SHORT).show()
                    restartWarpIfRunning()
                } else {
                    Toast.makeText(this, "Неверный формат конфига (нет [Interface])", Toast.LENGTH_SHORT).show()
                }
            }
            .setNegativeButton("Отмена", null)
            .show()
    }

    private fun showEditWarpEntryDialog(index: Int, entry: WarpConfigManager.SavedWarpEntry) {
        val pad = (20 * resources.displayMetrics.density).toInt()
        val container = android.widget.LinearLayout(this).apply {
            orientation = android.widget.LinearLayout.VERTICAL
            setPadding(pad, pad / 2, pad, pad / 2)
        }
        val et = com.google.android.material.textfield.TextInputEditText(this).apply {
            setText(entry.config)
            textSize = 12f
            typeface = android.graphics.Typeface.MONOSPACE
            minLines = 8
            maxLines = 14
            gravity = android.view.Gravity.TOP or android.view.Gravity.START
        }
        container.addView(et)
        MaterialAlertDialogBuilder(this)
            .setTitle("Редактировать WARP #${index + 1}")
            .setView(container)
            .setPositiveButton("Сохранить") { _, _ ->
                val txt = et.text?.toString()?.trim().orEmpty()
                if (txt.contains("[Interface]")) {
                    WarpConfigManager.updateHistoryEntry(this, index, txt)
                    updateWarpPresetInfo()
                    renderWarpTunnelsList()
                    Toast.makeText(this, "Конфиг обновлён", Toast.LENGTH_SHORT).show()
                    val activeKey = WarpConfigManager.extractPrivateKey(WarpConfigManager.currentConfig.value)
                    if (activeKey.isNotBlank() && activeKey == WarpConfigManager.extractPrivateKey(txt)) {
                        restartWarpIfRunning()
                    }
                } else {
                    Toast.makeText(this, "Неверный формат конфига", Toast.LENGTH_SHORT).show()
                }
            }
            .setNegativeButton("Отмена", null)
            .show()
    }

    private fun renderWarpTunnelsList() {
        WarpConfigManager.ensureCurrentInHistory(this)
        val container = binding.warpTunnelsList
        container.removeAllViews()
        val history = WarpConfigManager.getWarpHistory(this)
        val currentConf = WarpConfigManager.currentConfig.value
        val currentKey = WarpConfigManager.extractPrivateKey(currentConf)
        val accent = io.github.dovecoteescapee.byedpi.utility.AppearanceManager.getAccentColor(this)
        val density = resources.displayMetrics.density

        binding.tvWarpTunnelsCount.text = "${history.size}"
        binding.tvWarpTunnelsCount.background = android.graphics.drawable.GradientDrawable().apply {
            cornerRadius = 12 * density
            setColor((accent and 0x00FFFFFF) or 0x22000000)
        }
        binding.tvWarpTunnelsCount.setTextColor(accent)

        if (history.isEmpty()) {
            val emptyTv = android.widget.TextView(this).apply {
                text = "Список пуст — сгенерируйте или импортируйте конфиг"
                textSize = 13f
                alpha = 0.7f
            }
            container.addView(emptyTv)
            return
        }

        val sdf = java.text.SimpleDateFormat("dd.MM HH:mm", java.util.Locale.getDefault())

        history.forEachIndexed { index, entry ->
            val entryKey = WarpConfigManager.extractPrivateKey(entry.config)
            val isActive = if (currentKey.isNotBlank() && entryKey.isNotBlank()) {
                entryKey == currentKey
            } else {
                entry.config.trim() == currentConf.trim()
            }

            val card = com.google.android.material.card.MaterialCardView(this).apply {
                layoutParams = android.widget.LinearLayout.LayoutParams(
                    android.widget.LinearLayout.LayoutParams.MATCH_PARENT,
                    android.widget.LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    if (index < history.lastIndex) bottomMargin = (10 * density).toInt()
                }
                radius = 16 * density
                cardElevation = 0f
                strokeWidth = ((if (isActive) 2 else 1) * density).toInt()
                strokeColor = if (isActive) accent else 0x33888888
                setCardBackgroundColor(
                    if (isActive) ((accent and 0x00FFFFFF) or 0x12000000) else android.graphics.Color.TRANSPARENT
                )
                if (!isActive) {
                    setOnClickListener {
                        WarpConfigManager.saveConfig(this@UnifiedSettingsActivity, entry.config)
                        updateWarpPresetInfo()
                        renderWarpTunnelsList()
                        Toast.makeText(this@UnifiedSettingsActivity, "Туннель #${index + 1} активирован", Toast.LENGTH_SHORT).show()
                        restartWarpIfRunning()
                    }
                }
            }

            val inner = android.widget.LinearLayout(this).apply {
                orientation = android.widget.LinearLayout.VERTICAL
                val p = (14 * density).toInt()
                setPadding(p, p, p, p)
            }

            // Строка 1: заголовок + бейдж "Активен"
            val headerRow = android.widget.LinearLayout(this).apply {
                orientation = android.widget.LinearLayout.HORIZONTAL
                gravity = android.view.Gravity.CENTER_VERTICAL
            }
            val dotSize = (10 * density).toInt()
            val dot = View(this).apply {
                layoutParams = android.widget.LinearLayout.LayoutParams(dotSize, dotSize).apply {
                    marginEnd = (10 * density).toInt()
                }
                background = android.graphics.drawable.GradientDrawable().apply {
                    shape = android.graphics.drawable.GradientDrawable.OVAL
                    setColor(if (isActive) accent else 0xFF888888.toInt())
                }
            }
            val titleTv = android.widget.TextView(this).apply {
                layoutParams = android.widget.LinearLayout.LayoutParams(0, android.widget.LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                text = "WARP #${index + 1} • ${entry.source}"
                textSize = 15f
                setTypeface(typeface, android.graphics.Typeface.BOLD)
            }
            headerRow.addView(dot)
            headerRow.addView(titleTv)

            if (isActive) {
                val badgeTv = android.widget.TextView(this).apply {
                    text = "Активен"
                    textSize = 11f
                    setTypeface(typeface, android.graphics.Typeface.BOLD)
                    setTextColor(accent)
                    setPadding((8 * density).toInt(), (3 * density).toInt(), (8 * density).toInt(), (3 * density).toInt())
                    background = android.graphics.drawable.GradientDrawable().apply {
                        cornerRadius = 10 * density
                        setColor((accent and 0x00FFFFFF) or 0x24000000)
                    }
                }
                headerRow.addView(badgeTv)
            }

            // Строка 2: метаданные (endpoint, Jc/Jmin/Jmax, ключ, время)
            val ep = WarpConfigManager.extractEndpoint(entry.config)
            val (jc, jmin, jmax) = WarpConfigManager.extractJunkParams(entry.config)
            val maskedKey = if (entryKey.length > 10) {
                "${entryKey.take(6)}…${entryKey.takeLast(4)}"
            } else {
                entryKey.ifBlank { "—" }
            }
            val time = if (entry.timestampMs > 0) sdf.format(java.util.Date(entry.timestampMs)) else "—"

            val metaTv = android.widget.TextView(this).apply {
                layoutParams = android.widget.LinearLayout.LayoutParams(
                    android.widget.LinearLayout.LayoutParams.MATCH_PARENT,
                    android.widget.LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    topMargin = (6 * density).toInt()
                    bottomMargin = (10 * density).toInt()
                }
                text = "$ep  •  Jc=$jc Jmin=$jmin Jmax=$jmax\nКлюч: $maskedKey  •  $time"
                textSize = 12f
                alpha = 0.78f
                setLineSpacing(0f, 1.2f)
            }

            // Строка 3: кнопки действий
            val actionsScroll = android.widget.HorizontalScrollView(this).apply {
                isHorizontalScrollBarEnabled = false
            }
            val actionsRow = android.widget.LinearLayout(this).apply {
                orientation = android.widget.LinearLayout.HORIZONTAL
                gravity = android.view.Gravity.CENTER_VERTICAL
            }

            fun makeActionButton(label: String, isPrimary: Boolean, enabled: Boolean = true, onClick: () -> Unit): com.google.android.material.button.MaterialButton {
                val styleAttr = if (isPrimary) {
                    com.google.android.material.R.attr.materialButtonStyle
                } else {
                    com.google.android.material.R.attr.materialButtonOutlinedStyle
                }
                return com.google.android.material.button.MaterialButton(this, null, styleAttr).apply {
                    layoutParams = android.widget.LinearLayout.LayoutParams(
                        android.widget.LinearLayout.LayoutParams.WRAP_CONTENT,
                        android.widget.LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply {
                        marginEnd = (6 * density).toInt()
                    }
                    text = label
                    textSize = 12f
                    isAllCaps = false
                    this.isEnabled = enabled
                    minHeight = (36 * density).toInt()
                    insetTop = 0
                    insetBottom = 0
                    cornerRadius = (12 * density).toInt()
                    setOnClickListener { onClick() }
                }
            }

            val btnSelect = makeActionButton(
                label = if (isActive) "Подключён ✓" else "Выбрать",
                isPrimary = true,
                enabled = !isActive
            ) {
                WarpConfigManager.saveConfig(this, entry.config)
                updateWarpPresetInfo()
                renderWarpTunnelsList()
                Toast.makeText(this, "Туннель #${index + 1} активирован", Toast.LENGTH_SHORT).show()
                restartWarpIfRunning()
            }

            val btnCopy = makeActionButton("Копировать", isPrimary = false) {
                val clipboard = getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                clipboard.setPrimaryClip(android.content.ClipData.newPlainText("WARP Config", entry.config))
                Toast.makeText(this, "Конфиг скопирован", Toast.LENGTH_SHORT).show()
            }

            val btnEdit = makeActionButton("Ред.", isPrimary = false) {
                showEditWarpEntryDialog(index, entry)
            }

            val btnDelete = makeActionButton("Удалить", isPrimary = false, enabled = history.size > 1) {
                MaterialAlertDialogBuilder(this)
                    .setTitle("Удалить туннель #${index + 1}?")
                    .setMessage("${entry.source} ($ep)")
                    .setPositiveButton("Удалить") { _, _ ->
                        WarpConfigManager.deleteWarpFromHistory(this, index)
                        val updatedHistory = WarpConfigManager.getWarpHistory(this)
                        if (isActive && updatedHistory.isNotEmpty()) {
                            WarpConfigManager.saveConfig(this, updatedHistory.first().config)
                            restartWarpIfRunning()
                        }
                        updateWarpPresetInfo()
                        renderWarpTunnelsList()
                        Toast.makeText(this, "Туннель удалён", Toast.LENGTH_SHORT).show()
                    }
                    .setNegativeButton("Отмена", null)
                    .show()
            }

            actionsRow.addView(btnSelect)
            actionsRow.addView(btnCopy)
            actionsRow.addView(btnEdit)
            actionsRow.addView(btnDelete)
            actionsScroll.addView(actionsRow)

            inner.addView(headerRow)
            inner.addView(metaTv)
            inner.addView(actionsScroll)
            card.addView(inner)
            container.addView(card)
        }
    }

    private fun showByeDpiToolsDialog() {
        val items = arrayOf(
            "Автоподбор стратегии (Бенчмарк)",
            "Выбрать готовую стратегию",
            "Конструктор стратегий",
            "Ввести свою стратегию вручную"
        )
        com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
            .setTitle("Стратегии ByeDPI")
            .setItems(items) { _, which ->
                when (which) {
                    0 -> runAutoBenchmark()
                    1 -> showPresetStrategiesDialog()
                    2 -> showStrategyBuilderDialog()
                    3 -> showCustomStrategyDialog()
                }
            }
            .show()
    }

    private fun runAutoBenchmark() {
        val dialogView = android.widget.LinearLayout(this).apply {
            orientation = android.widget.LinearLayout.VERTICAL
            val pad = (24 * resources.displayMetrics.density).toInt()
            setPadding(pad, pad, pad, pad)
        }
        val tvStatus = android.widget.TextView(this).apply {
            text = "Подготовка автоподбора стратегий..."
            textSize = 14f
        }
        val progressBar = android.widget.ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            isIndeterminate = true
            setPadding(0, (12 * resources.displayMetrics.density).toInt(), 0, 0)
        }
        dialogView.addView(tvStatus)
        dialogView.addView(progressBar)

        val dialog = com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
            .setTitle("Автоподбор стратегий (YouTube & Discord)")
            .setView(dialogView)
            .setCancelable(false)
            .setNegativeButton("Закрыть", null)
            .show()

        lifecycleScope.launch {
            try {
                val benchmark = io.github.dovecoteescapee.byedpi.strategy.StrategyBenchmark(this@UnifiedSettingsActivity)
                benchmark.runBenchmark(
                    onProgress = { current, total, _, status ->
                        tvStatus.text = "$status ($current/$total)"
                    }
                )
                tvStatus.text = "Готово! Лучшая стратегия выбрана и сохранена."
                progressBar.visibility = View.GONE
            } catch (e: Exception) {
                tvStatus.text = "Ошибка: ${e.message ?: "неизвестно"}"
                progressBar.visibility = View.GONE
            }
        }
    }

    private fun showPresetStrategiesDialog() {
        val strategies = io.github.dovecoteescapee.byedpi.strategy.StrategyCatalog.strategies
        val names = strategies.mapIndexed { idx, s -> "${idx + 1}. ${s.name}" }.toTypedArray()
        MaterialAlertDialogBuilder(this)
            .setTitle("Готовые стратегии (${strategies.size})")
            .setItems(names) { _, idx ->
                val selected = strategies[idx]
                StrategyBenchmark(this).applyStrategy(selected)
                Toast.makeText(this, "Применено: ${selected.name}", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Отмена", null)
            .show()
    }

    private fun showStrategyBuilderDialog() {
        val dialogView = layoutInflater.inflate(R.layout.dialog_strategy_builder, null)
        val tvPreview = dialogView.findViewById<android.widget.TextView>(R.id.tv_preview_cmd)
        val tvTtl = dialogView.findViewById<android.widget.TextView>(R.id.tv_ttl_val)
        val tvSplit = dialogView.findViewById<android.widget.TextView>(R.id.tv_split_val)
        val tvDisorder = dialogView.findViewById<android.widget.TextView>(R.id.tv_disorder_val)
        val tvTestResult = dialogView.findViewById<android.widget.TextView>(R.id.tv_test_result)

        val chipGroupPresets = dialogView.findViewById<com.google.android.material.chip.ChipGroup>(R.id.chip_group_presets)
        val switchFake = dialogView.findViewById<com.google.android.material.materialswitch.MaterialSwitch>(R.id.switch_fake)
        val sliderTtl = dialogView.findViewById<com.google.android.material.slider.Slider>(R.id.slider_ttl)
        val etFakeSni = dialogView.findViewById<com.google.android.material.textfield.TextInputEditText>(R.id.et_fake_sni)

        val sliderSplit = dialogView.findViewById<com.google.android.material.slider.Slider>(R.id.slider_split)
        val switchSplitSni = dialogView.findViewById<com.google.android.material.materialswitch.MaterialSwitch>(R.id.switch_split_sni)

        val sliderDisorder = dialogView.findViewById<com.google.android.material.slider.Slider>(R.id.slider_disorder)
        val switchDisorderSni = dialogView.findViewById<com.google.android.material.materialswitch.MaterialSwitch>(R.id.switch_disorder_sni)

        val switchTlsRec = dialogView.findViewById<com.google.android.material.materialswitch.MaterialSwitch>(R.id.switch_tlsrec)
        val switchOob = dialogView.findViewById<com.google.android.material.materialswitch.MaterialSwitch>(R.id.switch_oob)
        val switchSack = dialogView.findViewById<com.google.android.material.materialswitch.MaterialSwitch>(R.id.switch_sack)
        val switchFakeUdp = dialogView.findViewById<com.google.android.material.materialswitch.MaterialSwitch>(R.id.switch_fake_udp)

        val btnTest = dialogView.findViewById<com.google.android.material.button.MaterialButton>(R.id.btn_test_strategy)
        val btnApply = dialogView.findViewById<com.google.android.material.button.MaterialButton>(R.id.btn_apply_strategy)

        fun updatePreview(): String {
            val parts = mutableListOf<String>()

            if (switchFake.isChecked) {
                parts.add("-f-1")
                val ttl = sliderTtl.value.toInt()
                parts.add("-t$ttl")
                val sni = etFakeSni.text?.toString()?.trim().orEmpty()
                if (sni.isNotEmpty()) {
                    parts.add("-n $sni")
                }
            }

            val splitVal = sliderSplit.value.toInt()
            val splitSuffix = if (switchSplitSni.isChecked) "+s" else ""
            parts.add("-s$splitVal$splitSuffix")

            val disorderVal = sliderDisorder.value.toInt()
            if (disorderVal > 0) {
                val disSuffix = if (switchDisorderSni.isChecked) "+s" else ""
                parts.add("-d$disorderVal$disSuffix")
            }

            if (switchTlsRec.isChecked) {
                parts.add("-r1+s")
            }
            if (switchOob.isChecked) {
                parts.add("-o1")
            }
            if (switchSack.isChecked) {
                parts.add("-S")
            }
            if (switchFakeUdp.isChecked) {
                parts.add("-a1")
            }

            val result = parts.joinToString(" ")
            tvPreview.text = result
            return result
        }

        sliderTtl.addOnChangeListener { _, value, _ ->
            tvTtl.text = value.toInt().toString()
            updatePreview()
        }
        sliderSplit.addOnChangeListener { _, value, _ ->
            val suffix = if (switchSplitSni.isChecked) "+s" else ""
            tvSplit.text = "${value.toInt()}$suffix"
            updatePreview()
        }
        switchSplitSni.setOnCheckedChangeListener { _, isChecked ->
            val suffix = if (isChecked) "+s" else ""
            tvSplit.text = "${sliderSplit.value.toInt()}$suffix"
            updatePreview()
        }
        sliderDisorder.addOnChangeListener { _, value, _ ->
            val suffix = if (switchDisorderSni.isChecked) "+s" else ""
            tvDisorder.text = if (value.toInt() == 0) "Выкл" else "${value.toInt()}$suffix"
            updatePreview()
        }
        switchDisorderSni.setOnCheckedChangeListener { _, isChecked ->
            val suffix = if (isChecked) "+s" else ""
            val v = sliderDisorder.value.toInt()
            tvDisorder.text = if (v == 0) "Выкл" else "$v$suffix"
            updatePreview()
        }

        switchFake.setOnCheckedChangeListener { _, _ -> updatePreview() }
        switchTlsRec.setOnCheckedChangeListener { _, _ -> updatePreview() }
        switchOob.setOnCheckedChangeListener { _, _ -> updatePreview() }
        switchSack.setOnCheckedChangeListener { _, _ -> updatePreview() }
        switchFakeUdp.setOnCheckedChangeListener { _, _ -> updatePreview() }
        etFakeSni.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) { updatePreview() }
            override fun afterTextChanged(s: android.text.Editable?) {}
        })

        chipGroupPresets.setOnCheckedStateChangeListener { _, checkedIds ->
            when {
                checkedIds.contains(R.id.chip_preset_tspu) -> {
                    switchFake.isChecked = true
                    sliderTtl.value = 3f
                    etFakeSni.setText("www.google.com")
                    sliderSplit.value = 2f
                    switchSplitSni.isChecked = true
                    sliderDisorder.value = 1f
                    switchDisorderSni.isChecked = false
                    switchTlsRec.isChecked = false
                    switchOob.isChecked = false
                    switchSack.isChecked = true
                    switchFakeUdp.isChecked = true
                }
                checkedIds.contains(R.id.chip_preset_yt) -> {
                    switchFake.isChecked = true
                    sliderTtl.value = 4f
                    etFakeSni.setText("youtube.com")
                    sliderSplit.value = 3f
                    switchSplitSni.isChecked = true
                    sliderDisorder.value = 2f
                    switchDisorderSni.isChecked = false
                    switchTlsRec.isChecked = true
                    switchOob.isChecked = false
                    switchSack.isChecked = true
                    switchFakeUdp.isChecked = true
                }
                checkedIds.contains(R.id.chip_preset_discord) -> {
                    switchFake.isChecked = false
                    sliderSplit.value = 3f
                    switchSplitSni.isChecked = true
                    sliderDisorder.value = 2f
                    switchDisorderSni.isChecked = true
                    switchTlsRec.isChecked = true
                    switchOob.isChecked = true
                    switchSack.isChecked = true
                    switchFakeUdp.isChecked = true
                }
                checkedIds.contains(R.id.chip_preset_cascade) -> {
                    switchFake.isChecked = false
                    sliderSplit.value = 6f
                    switchSplitSni.isChecked = true
                    sliderDisorder.value = 3f
                    switchDisorderSni.isChecked = true
                    switchTlsRec.isChecked = true
                    switchOob.isChecked = false
                    switchSack.isChecked = true
                    switchFakeUdp.isChecked = true
                }
            }
            updatePreview()
        }

        updatePreview()

        val dialog = MaterialAlertDialogBuilder(this)
            .setView(dialogView)
            .setCancelable(true)
            .create()

        btnTest.setOnClickListener {
            val cmd = updatePreview()
            tvTestResult.text = "⏳ Проверка доступности YouTube и Discord..."
            btnTest.isEnabled = false

            lifecycleScope.launch {
                try {
                    val (ytPing, discordPing) = StrategyBenchmark.testCustomArgs(cmd)
                    val ytStr = if (ytPing != null) "YouTube: OK (${ytPing}ms)" else "YouTube: Ошибка"
                    val dcStr = if (discordPing != null) "Discord: OK (${discordPing}ms)" else "Discord: Ошибка"
                    tvTestResult.text = "Результат теста:\n$ytStr | $dcStr"
                } catch (e: Exception) {
                    tvTestResult.text = "Ошибка проверки: ${e.message}"
                } finally {
                    btnTest.isEnabled = true
                }
            }
        }

        btnApply.setOnClickListener {
            val finalArgs = updatePreview()
            val customStrategy = Strategy(
                id = "custom",
                name = "Конструктор ByeDPI",
                description = "Пользовательская сборка правил",
                args = finalArgs,
                recommendedFor = "Индивидуальный профиль"
            )
            StrategyBenchmark(this).applyStrategy(customStrategy)
            

            val (status, _) = appStatus
            if (status == AppStatus.Running) {
                MaterialAlertDialogBuilder(this)
                    .setTitle("Перезапуск службы")
                    .setMessage("Служба ByeDPI активна. Перезапустить её для применения новой стратегии?")
                    .setPositiveButton("Перезапустить") { _, _ ->
                        lifecycleScope.launch {
                            ServiceManager.stop(this@UnifiedSettingsActivity)
                            delay(500)
                            ServiceManager.start(this@UnifiedSettingsActivity, Mode.VPN)
                        }
                    }
                    .setNegativeButton("Позже", null)
                    .show()
            } else {
                Toast.makeText(this, "Стратегия применена!", Toast.LENGTH_SHORT).show()
            }

            dialog.dismiss()
        }

        dialog.show()
    }


    private fun showCustomStrategyDialog() {
        val prefs = getSharedPreferences("io.github.dovecoteescapee.byedpi_preferences", MODE_PRIVATE)
        val et = android.widget.EditText(this).apply {
            setText(prefs.getString("byedpi_cmd_args", ""))
            hint = "--split 1 --disorder 1"
        }
        com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
            .setTitle("Своя стратегия ByeDPI")
            .setView(et)
            .setPositiveButton("Сохранить") { _, _ ->
                prefs.edit()
                    .putString("byedpi_cmd_args", et.text.toString().trim())
                    .putBoolean("byedpi_enable_cmd_settings", true)
                    .apply()
                Toast.makeText(this, "Стратегия сохранена", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Отмена", null)
            .show()
    }

    private fun showAwgToolsDialog() {
        val loader = WarpLoaderManager.getActiveLoader(this)
        val caps = loader.capabilities
        val failoverState = if (!caps.supportsAutoFailoverToggle) {
            "не поддерживается (v${loader.versionName})"
        } else if (WarpConfigManager.isAutoFailoverEnabled(this)) "Вкл" else "Выкл"
        val autoGenState = if (!caps.supportsAutoGen24h) {
            "не поддерживается (v${loader.versionName})"
        } else if (WarpConfigManager.isAutoGen24hEnabled(this)) "Вкл" else "Выкл"
        val masqueLabel = if (caps.supportsMasque) {
            "Сгенерировать WARP MASQUE"
        } else {
            "Сгенерировать WARP MASQUE (не поддерживается в v${loader.versionName})"
        }
        val items = arrayOf(
            "Список конфигов WARP (выбрать)",
            "Автогенерация каждые 24ч: $autoGenState",
            "Автосмена узлов: $failoverState",
            "Подобрать лучший узел WARP",
            masqueLabel,
            "Открыть конфиг в AmneziaWG",
            "Импортировать конфиг WARP (вставить)",
            "Копировать текущий конфиг WARP"
        )
        com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
            .setTitle("Инструменты WARP v${loader.versionName}")
            .setItems(items) { _, which ->
                when (which) {
                    0 -> showWarpHistoryDialog()
                    1 -> {
                        if (!caps.supportsAutoGen24h) {
                            Toast.makeText(this, "Автогенерация 24ч не поддерживается в загрузчике v${loader.versionName}", Toast.LENGTH_SHORT).show()
                            return@setItems
                        }
                        val next = !WarpConfigManager.isAutoGen24hEnabled(this)
                        WarpConfigManager.setAutoGen24hEnabled(this, next)
                        Toast.makeText(this, if (next) "Автогенерация 24ч включена" else "Автогенерация 24ч отключена", Toast.LENGTH_SHORT).show()
                    }
                    2 -> {
                        if (!caps.supportsAutoFailoverToggle) {
                            Toast.makeText(this, "Переключатель автосмены узлов не поддерживается в загрузчике v${loader.versionName}", Toast.LENGTH_SHORT).show()
                            return@setItems
                        }
                        val next = !WarpConfigManager.isAutoFailoverEnabled(this)
                        WarpConfigManager.setAutoFailoverEnabled(this, next)
                        Toast.makeText(this, if (next) "Автосмена узлов включена" else "Автосмена узлов отключена", Toast.LENGTH_SHORT).show()
                    }
                    3 -> {
                        Toast.makeText(this, "Подбор лучшего узла...", Toast.LENGTH_SHORT).show()
                        lifecycleScope.launch {
                            val best = io.github.dovecoteescapee.byedpi.warp.WarpEndpointOptimizer.findBestEndpoint(2000)
                            val updated = io.github.dovecoteescapee.byedpi.warp.WarpEndpointOptimizer.optimizeConfigString(
                                WarpConfigManager.currentConfig.value,
                                best.first
                            )
                            WarpConfigManager.saveConfig(this@UnifiedSettingsActivity, updated)
                            renderWarpTunnelsList()
                            Toast.makeText(this@UnifiedSettingsActivity, "Выбран узел: ${best.first} (${best.second}ms)", Toast.LENGTH_SHORT).show()
                        }
                    }
                    4 -> {
                        if (!caps.supportsMasque) {
                            Toast.makeText(this, "WARP MASQUE не поддерживается в загрузчике v${loader.versionName}", Toast.LENGTH_SHORT).show()
                            return@setItems
                        }
                        Toast.makeText(this, "Генерация MASQUE...", Toast.LENGTH_SHORT).show()
                        lifecycleScope.launch {
                            val res = WarpGenerator.generateMasqueConfig()
                            res.onSuccess { p ->
                                WarpConfigManager.saveMasqueProfile(this@UnifiedSettingsActivity, p)
                                Toast.makeText(this@UnifiedSettingsActivity, "MASQUE профиль сохранён!", Toast.LENGTH_SHORT).show()
                            }.onFailure { err ->
                                Toast.makeText(this@UnifiedSettingsActivity, "Ошибка: ${err.message}", Toast.LENGTH_LONG).show()
                            }
                        }
                    }
                    5 -> {
                        val sendIntent = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_TEXT, WarpConfigManager.currentConfig.value)
                        }
                        startActivity(Intent.createChooser(sendIntent, "Открыть конфиг WARP"))
                    }
                    6 -> showImportWarpDialog()
                    7 -> {
                        val clipboard = getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                        clipboard.setPrimaryClip(android.content.ClipData.newPlainText("WARP Config", WarpConfigManager.currentConfig.value))
                        Toast.makeText(this, "Конфиг WARP скопирован в буфер", Toast.LENGTH_SHORT).show()
                    }
                }
            }
            .show()
    }

    private fun showWarpHistoryDialog() {
        val history = WarpConfigManager.getWarpHistory(this)
        if (history.isEmpty()) {
            Toast.makeText(this, "Список конфигов пуст — сгенерируйте или импортируйте WARP", Toast.LENGTH_SHORT).show()
            return
        }
        val sdf = java.text.SimpleDateFormat("dd.MM HH:mm", java.util.Locale.getDefault())
        val labels = history.map { entry ->
            val time = if (entry.timestampMs > 0) sdf.format(java.util.Date(entry.timestampMs)) else "—"
            val ep = WarpConfigManager.extractEndpoint(entry.config)
            "$time • ${entry.source}\n$ep"
        }.toTypedArray()

        com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
            .setTitle("Сохранённые конфиги WARP")
            .setItems(labels) { _, idx ->
                WarpConfigManager.saveConfig(this, history[idx].config)
                updateWarpPresetInfo()
                renderWarpTunnelsList()
                Toast.makeText(this, "Конфиг переключён!", Toast.LENGTH_SHORT).show()
                restartWarpIfRunning()
            }
            .setNegativeButton("Закрыть", null)
            .show()
    }
}

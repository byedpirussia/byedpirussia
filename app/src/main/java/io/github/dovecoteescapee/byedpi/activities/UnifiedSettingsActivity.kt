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

        binding.btnOpenCoreSettings.setOnClickListener {
            startActivity(Intent(this, SettingsActivity::class.java))
        }
        binding.btnOpenAdvancedLegacy.setOnClickListener {
            showByeDpiToolsDialog()
        }

        binding.btnAwgGenLocal.setOnClickListener {
            binding.btnAwgGenLocal.isEnabled = false
            lifecycleScope.launch {
                val res = WarpGenerator.generateLocalAwgConfig(1080)
                binding.btnAwgGenLocal.isEnabled = true
                res.onSuccess { conf ->
                    WarpConfigManager.saveConfig(this@UnifiedSettingsActivity, conf)
                    WarpConfigManager.addWarpToHistory(this@UnifiedSettingsActivity, conf, "Вручную (локально)")
                    Toast.makeText(this@UnifiedSettingsActivity, "Локальный WARP сгенерирован!", Toast.LENGTH_SHORT).show()
                }.onFailure { err ->
                    Toast.makeText(this@UnifiedSettingsActivity, err.message ?: "Ошибка", Toast.LENGTH_LONG).show()
                }
            }
        }

        binding.btnAwgGenExt.setOnClickListener {
            binding.btnAwgGenExt.isEnabled = false
            lifecycleScope.launch {
                val res = WarpGenerator.generateConfig()
                binding.btnAwgGenExt.isEnabled = true
                res.onSuccess { profile ->
                    val conf = profile.toAmneziaWgConfig()
                    WarpConfigManager.saveConfig(this@UnifiedSettingsActivity, conf)
                    WarpConfigManager.addWarpToHistory(this@UnifiedSettingsActivity, conf, "Вручную")
                    Toast.makeText(this@UnifiedSettingsActivity, "Новый WARP сгенерирован!", Toast.LENGTH_SHORT).show()
                }.onFailure { err ->
                    Toast.makeText(this@UnifiedSettingsActivity, err.message ?: "Ошибка", Toast.LENGTH_LONG).show()
                }
            }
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
                .setTitle("📖 Инструкция (1.7.1 beta1)")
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

        renderWarpTunnelsList()
    }

    private fun renderWarpTunnelsList() {
        val container = binding.warpTunnelsList
        container.removeAllViews()
        val history = WarpConfigManager.getWarpHistory(this)
        val currentConf = WarpConfigManager.currentConfig.value
        val accent = io.github.dovecoteescapee.byedpi.utility.AppearanceManager.getAccentColor(this)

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
        val padV = (10 * resources.displayMetrics.density).toInt()
        val dotSize = (10 * resources.displayMetrics.density).toInt()

        history.forEach { entry ->
            val isActive = entry.config == currentConf
            val row = android.widget.LinearLayout(this).apply {
                orientation = android.widget.LinearLayout.HORIZONTAL
                gravity = android.view.Gravity.CENTER_VERTICAL
                setPadding(0, padV, 0, padV)
                setOnClickListener {
                    WarpConfigManager.saveConfig(this@UnifiedSettingsActivity, entry.config)
                    renderWarpTunnelsList()
                    Toast.makeText(this@UnifiedSettingsActivity, "Туннель переключён!", Toast.LENGTH_SHORT).show()
                }
            }
            val dot = View(this).apply {
                layoutParams = android.widget.LinearLayout.LayoutParams(dotSize, dotSize).apply {
                    marginEnd = (12 * resources.displayMetrics.density).toInt()
                }
                background = android.graphics.drawable.GradientDrawable().apply {
                    shape = android.graphics.drawable.GradientDrawable.OVAL
                    setColor(if (isActive) accent else 0xFF888888.toInt())
                }
            }
            val time = if (entry.timestampMs > 0) sdf.format(java.util.Date(entry.timestampMs)) else "—"
            val ep = WarpConfigManager.extractEndpoint(entry.config)
            val tv = android.widget.TextView(this).apply {
                text = "$ep  •  $time (${entry.source})"
                textSize = 14f
                if (isActive) setTypeface(typeface, android.graphics.Typeface.BOLD)
            }
            row.addView(dot)
            row.addView(tv)
            container.addView(row)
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
        val failoverState = if (WarpConfigManager.isAutoFailoverEnabled(this)) "Вкл" else "Выкл"
        val autoGenState = if (WarpConfigManager.isAutoGen24hEnabled(this)) "Вкл" else "Выкл"
        val items = arrayOf(
            "Список конфигов WARP (выбрать)",
            "Автогенерация каждые 24ч: $autoGenState",
            "Автосмена узлов: $failoverState",
            "Подобрать лучший узел WARP",
            "Сгенерировать WARP MASQUE",
            "Открыть конфиг в AmneziaWG",
            "Импортировать конфиг WARP (вставить)",
            "Копировать текущий конфиг WARP"
        )
        com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
            .setTitle("Инструменты AWG 3.1 / WARP")
            .setItems(items) { _, which ->
                when (which) {
                    0 -> showWarpHistoryDialog()
                    1 -> {
                        val next = !WarpConfigManager.isAutoGen24hEnabled(this)
                        WarpConfigManager.setAutoGen24hEnabled(this, next)
                        Toast.makeText(this, if (next) "Автогенерация 24ч включена" else "Автогенерация 24ч отключена", Toast.LENGTH_SHORT).show()
                    }
                    2 -> {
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
                            Toast.makeText(this@UnifiedSettingsActivity, "Выбран узел: ${best.first} (${best.second}ms)", Toast.LENGTH_SHORT).show()
                        }
                    }
                    4 -> {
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
                    6 -> {
                        val et = android.widget.EditText(this).apply {
                            hint = "Вставьте текст конфига [Interface]..."
                        }
                        com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
                            .setTitle("Импорт конфига WARP")
                            .setView(et)
                            .setPositiveButton("Сохранить") { _, _ ->
                                val txt = et.text.toString().trim()
                                if (txt.contains("[Interface]")) {
                                    WarpConfigManager.saveConfig(this, txt)
                                    WarpConfigManager.addWarpToHistory(this, txt, "Импорт")
                                    Toast.makeText(this, "Конфиг импортирован!", Toast.LENGTH_SHORT).show()
                                } else {
                                    Toast.makeText(this, "Неверный формат конфига", Toast.LENGTH_SHORT).show()
                                }
                            }
                            .setNegativeButton("Отмена", null)
                            .show()
                    }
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
                Toast.makeText(this, "Конфиг переключён!", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Закрыть", null)
            .show()
    }
}

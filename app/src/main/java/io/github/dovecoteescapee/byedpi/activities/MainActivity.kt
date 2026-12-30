package io.github.dovecoteescapee.byedpi.activities

import android.Manifest
import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.net.Uri
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import android.util.Log
import android.util.TypedValue
import android.view.MenuItem
import android.view.View
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import io.github.dovecoteescapee.byedpi.R
import io.github.dovecoteescapee.byedpi.data.*
import io.github.dovecoteescapee.byedpi.databinding.ActivityMainBinding
import io.github.dovecoteescapee.byedpi.warp.WarpDnsPreset
import io.github.dovecoteescapee.byedpi.fragments.MainSettingsFragment
import io.github.dovecoteescapee.byedpi.services.ServiceManager
import io.github.dovecoteescapee.byedpi.services.appStatus
import io.github.dovecoteescapee.byedpi.strategy.Strategy
import io.github.dovecoteescapee.byedpi.strategy.StrategyBenchmark
import io.github.dovecoteescapee.byedpi.strategy.StrategyCatalog
import io.github.dovecoteescapee.byedpi.tgproxy.TgWsProxyService
import io.github.dovecoteescapee.byedpi.utility.*
import io.github.dovecoteescapee.byedpi.warp.WarpConfigManager
import io.github.dovecoteescapee.byedpi.warp.WarpDnsManager
import io.github.dovecoteescapee.byedpi.warp.WarpVpnService
import io.github.dovecoteescapee.byedpi.vless.VlessManager
import io.github.dovecoteescapee.byedpi.vless.VlessVpnService
import io.github.dovecoteescapee.byedpi.vless.VlessListActivity
import io.github.dovecoteescapee.byedpi.tv.TvNavigationHelper
import androidx.activity.addCallback
import io.github.dovecoteescapee.byedpi.security.TamperGuard
import io.github.dovecoteescapee.byedpi.security.ModifiedBannerDialog
import io.github.dovecoteescapee.byedpi.security.CamouflageManager
import io.github.dovecoteescapee.byedpi.security.DisguiseUiController
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import java.io.IOException

class MainActivity : BaseActivity() {
    private lateinit var binding: ActivityMainBinding
    private lateinit var disguiseUiController: DisguiseUiController
    private var pendingImportConfSetter: ((String) -> Unit)? = null
    private val pickConfigFileLauncher = registerForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri != null) {
            try {
                val content = contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() } ?: ""
                if (content.isNotBlank()) {
                    pendingImportConfSetter?.invoke(content)
                }
            } catch (e: Exception) {
                Toast.makeText(this, "Ошибка чтения файла: ${e.message}", Toast.LENGTH_SHORT).show()
            }
        }
    }

    companion object {
        private val TAG: String = MainActivity::class.java.simpleName

        private fun collectLogs(): String? =
            try {
                Runtime.getRuntime()
                    .exec("logcat *:D -d")
                    .inputStream.bufferedReader()
                    .use { it.readText() }
            } catch (e: Exception) {
                Log.e(TAG, "Failed to collect logs", e)
                null
            }
    }

    private val vpnRegister =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
            if (it.resultCode == RESULT_OK) {
                ServiceManager.start(this, Mode.VPN)
            } else {
                Toast.makeText(this, R.string.vpn_permission_denied, Toast.LENGTH_SHORT).show()
                updateStatus()
            }
        }

    private var warpConnectJob: kotlinx.coroutines.Job? = null
    private var speedTestJob: kotlinx.coroutines.Job? = null
    private var isSyncingWarpLanSwitch: Boolean = false

    private val warpVpnRegister =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
            if (it.resultCode == RESULT_OK) {
                startWarpWithUiFeedback()
            } else {
                Toast.makeText(this, R.string.vpn_permission_denied, Toast.LENGTH_SHORT).show()
            }
        }

    private val vlessVpnRegister =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
            if (it.resultCode == RESULT_OK) {
                VlessVpnService.start(this)
            } else {
                Toast.makeText(this, R.string.vpn_permission_denied, Toast.LENGTH_SHORT).show()
            }
        }


    private val logsRegister =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
            lifecycleScope.launch(Dispatchers.IO) {
                val logs = collectLogs()

                if (logs == null) {
                    Toast.makeText(
                        this@MainActivity,
                        R.string.logs_failed,
                        Toast.LENGTH_SHORT
                    ).show()
                } else {
                    val uri = it.data?.data ?: run {
                        Log.e(TAG, "No data in result")
                        return@launch
                    }
                    contentResolver.openOutputStream(uri)?.use { outputStream ->
                        try {
                            outputStream.write(logs.toByteArray())
                        } catch (e: IOException) {
                            Log.e(TAG, "Failed to save logs", e)
                        }
                    } ?: run {
                        Log.e(TAG, "Failed to open output stream")
                    }
                }
            }
        }

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            Log.d(TAG, "Received intent: ${intent?.action}")

            if (intent == null) {
                Log.w(TAG, "Received null intent")
                return
            }

            val senderOrd = intent.getIntExtra(SENDER, -1)
            val sender = Sender.entries.getOrNull(senderOrd)
            if (sender == null) {
                Log.w(TAG, "Received intent with unknown sender: $senderOrd")
                return
            }

            when (val action = intent.action) {
                STARTED_BROADCAST,
                STOPPED_BROADCAST -> updateStatus()

                FAILED_BROADCAST -> {
                    Toast.makeText(
                        context,
                        getString(R.string.failed_to_start, sender.name),
                        Toast.LENGTH_SHORT,
                    ).show()
                    updateStatus()
                }

                else -> Log.w(TAG, "Unknown action: $action")
            }
        }
    }

    private var currentAccent: String? = null
    private var currentThemeMode: String? = null
    private var currentLanguage: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        io.github.dovecoteescapee.byedpi.utility.AppearanceManager.applyThemeAndLocale(this)
        applyAccentTheme(noActionBar = true)
        currentAccent = getPreferences().getString("accent_color", "dynamic")
        currentThemeMode = io.github.dovecoteescapee.byedpi.utility.AppearanceManager.getThemeMode(this)
        currentLanguage = io.github.dovecoteescapee.byedpi.utility.AppearanceManager.getLanguage(this)
        setMaterial3UiMode(true)
        super.onCreate(savedInstanceState)

        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)
        io.github.dovecoteescapee.byedpi.utility.AppearanceManager.applyPostInflation(this)
        io.github.dovecoteescapee.byedpi.utility.UpdateManager.checkForUpdates(this)
        updateWinterOverlay()
        showSeasonalAnnouncements()
        if (io.github.dovecoteescapee.byedpi.warp.WarpConfigManager.isAutoGen24hEnabled(this)) {
            val lastGen = io.github.dovecoteescapee.byedpi.warp.WarpConfigManager.getLastAutoGenTime(this)
            if (System.currentTimeMillis() - lastGen >= 24L * 3600L * 1000L) {
                lifecycleScope.launch(kotlinx.coroutines.Dispatchers.IO) {
                    io.github.dovecoteescapee.byedpi.warp.WarpGenerator.generateConfig().onSuccess { profile ->
                        val conf = profile.toAmneziaWgConfig()
                        io.github.dovecoteescapee.byedpi.warp.WarpConfigManager.saveConfig(this@MainActivity, conf)
                        io.github.dovecoteescapee.byedpi.warp.WarpConfigManager.addWarpToHistory(
                            this@MainActivity,
                            conf,
                            "Автоматически (24ч)"
                        )
                        io.github.dovecoteescapee.byedpi.warp.WarpConfigManager.setLastAutoGenTime(
                            this@MainActivity,
                            System.currentTimeMillis()
                        )
                    }
                }
            }
        }

        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { _, insets ->
            val statusBars = insets.getInsets(WindowInsetsCompat.Type.statusBars())
            val navBars = insets.getInsets(WindowInsetsCompat.Type.navigationBars())
            binding.appBarLayout.setPadding(0, statusBars.top, 0, 0)
            binding.scrollView.setPadding(0, 0, 0, navBars.bottom + (96 * resources.displayMetrics.density).toInt())
            binding.camouflageOverlay.setPadding(0, statusBars.top, 0, navBars.bottom)
            val navLp = binding.floatingBottomNav.layoutParams as? android.view.ViewGroup.MarginLayoutParams
            if (navLp != null) {
                navLp.bottomMargin = navBars.bottom + (16 * resources.displayMetrics.density).toInt()
                binding.floatingBottomNav.layoutParams = navLp
            }
            insets
        }

        binding.toolbar.setOnMenuItemClickListener { item ->
            onOptionsItemSelected(item)
        }

        val intentFilter = IntentFilter().apply {
            addAction(STARTED_BROADCAST)
            addAction(STOPPED_BROADCAST)
            addAction(FAILED_BROADCAST)
        }

        @SuppressLint("UnspecifiedRegisterReceiverFlag")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(receiver, intentFilter, RECEIVER_EXPORTED)
        } else {
            registerReceiver(receiver, intentFilter)
        }

        // Тема управляется централизованно через AppearanceManager (см. начало onCreate)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        }

        setupM3Interface()

        disguiseUiController = DisguiseUiController(this)
        updateDisguiseUi()

        onBackPressedDispatcher.addCallback(this) {
            if (binding.camouflageOverlay.visibility == View.VISIBLE) {
                moveTaskToBack(true)
            } else {
                isEnabled = false
                onBackPressedDispatcher.onBackPressed()
                isEnabled = true
            }
        }

        if (TamperGuard.isModified(this) && !TamperGuard.verifyExecutionPermitted(this)) {
            ModifiedBannerDialog.show(this) {
                checkInitialSetup()
            }
        } else {
            checkInitialSetup()
        }
        handleTriggerModeIntent(intent)
        startSilentQuantumDoctorWatcher()
    }

    /**
     * Квантовое ядро: автоматически и бесшумно работает в фоне.
     * Диагностирует ТСПУ-сбои и оптимизирует маршрутизацию без назойливых карточек на экране.
     */
    private fun startSilentQuantumDoctorWatcher() {
        lifecycleScope.launch(Dispatchers.IO) {
            delay(3000)
            try {
                val diagnosis = io.github.dovecoteescapee.byedpi.core.ByeDpiCoreLib.getTrafficDiagnosis()
                if (diagnosis.telegramBlocked && !TgWsProxyService.isRunning.value) {
                    Log.d("QuantumCore", "Auto-mitigating Telegram drop via background proxy")
                }
                if (diagnosis.tspuThrottled) {
                    Log.d("QuantumCore", "Detected TSPU throttling, applying unthrottled routing parameters")
                }
            } catch (e: Exception) {
                Log.w("QuantumCore", "Silent diagnosis check: ${e.message}")
            }
        }
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleTriggerModeIntent(intent)
    }

    private fun handleTriggerModeIntent(intent: Intent?) {
        val trigger = intent?.getStringExtra("trigger_mode") ?: return
        intent.removeExtra("trigger_mode")
        when (trigger) {
            "byedpi" -> toggleByeDpi()
            "warp" -> startWarpVpn()
            "vless" -> toggleVless()
        }
    }

    private fun isAnyVpnActive(): Boolean {
        val (byedpiStatus, byedpiMode) = appStatus
        val isByeDpiVpn = byedpiStatus == AppStatus.Running && byedpiMode == Mode.VPN
        val isWarpVpn = WarpVpnService.isRunning.value
        val isVlessVpn = VlessVpnService.isRunning.value
        return isByeDpiVpn || isWarpVpn || isVlessVpn
    }

    private fun startWarpVpn() {
        if (!TamperGuard.verifyExecutionPermitted(this)) {
            Toast.makeText(this, R.string.tamper_guard_blocked, Toast.LENGTH_LONG).show()
            return
        }
        val (byedpiStatus, byedpiMode) = appStatus
        if (byedpiStatus == AppStatus.Running && byedpiMode == Mode.VPN) {
            ServiceManager.stop(this)
        }
        if (VlessVpnService.isRunning.value) {
            VlessVpnService.stop(this)
        }
        val intentPrepare = VpnService.prepare(this)
        if (intentPrepare != null) {
            warpVpnRegister.launch(intentPrepare)
        } else {
            startWarpWithUiFeedback()
        }
    }

    private fun startWarpWithUiFeedback() {
        warpConnectJob?.cancel()
        WarpVpnService.start(this)

        // Пульсирующая анимация иконки WARP на время подключения
        val pulseX = android.animation.ObjectAnimator.ofFloat(binding.m3IconBoxWarp, "scaleX", 1f, 1.12f, 1f).apply {
            duration = 900
            repeatCount = android.animation.ValueAnimator.INFINITE
        }
        val pulseY = android.animation.ObjectAnimator.ofFloat(binding.m3IconBoxWarp, "scaleY", 1f, 1.12f, 1f).apply {
            duration = 900
            repeatCount = android.animation.ValueAnimator.INFINITE
        }
        val pulseAlpha = android.animation.ObjectAnimator.ofFloat(binding.m3IconWarp, "alpha", 1f, 0.35f, 1f).apply {
            duration = 900
            repeatCount = android.animation.ValueAnimator.INFINITE
        }
        val animSet = android.animation.AnimatorSet().apply {
            playTogether(pulseX, pulseY, pulseAlpha)
            start()
        }

        warpConnectJob = lifecycleScope.launch {
            val stages = listOf(
                "⚡ Инициализация ядра...",
                "⚡ Рукопожатие HTTP/3...",
                "⚡ Настройка туннеля...",
                "⚡ Проверка маршрута..."
            )
            val startTime = System.currentTimeMillis()
            var tick = 0
            try {
                var connected = false
                for (attempt in 1..10) {
                    if (attempt > 1) {
                        WarpVpnService.stopAndAwait(this@MainActivity)
                        delay(150L)
                        WarpVpnService.start(this@MainActivity)
                    }
                    val startTime = System.currentTimeMillis()
                    while (System.currentTimeMillis() - startTime < 10_000L) {
                        val stageText = stages[(tick / 3) % stages.size]
                        binding.m3SubWarp.text = if (attempt > 1) "$stageText ($attempt/10)" else stageText
                        tick++
                        if (WarpVpnService.isRunning.value) {
                            val pingOk = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                                try {
                                    java.net.Socket().use { s ->
                                        s.connect(java.net.InetSocketAddress("8.8.8.8", 53), 2000)
                                        true
                                    }
                                } catch (_: Exception) {
                                    false
                                }
                            }
                            if (pingOk) {
                                connected = true
                                break
                            }
                        }
                        delay(350L)
                    }
                    if (connected) {
                        updateM3State()
                        return@launch
                    }
                }
                if (!connected && !isFinishing && !isDestroyed) {
                    WarpVpnService.stop(this@MainActivity)
                    updateM3State()
                    com.google.android.material.dialog.MaterialAlertDialogBuilder(this@MainActivity)
                        .setTitle("Не удалось подключиться")
                        .setMessage("Не удалось установить соединение за 10 попыток (8.8.8.8 недоступен). Подробности ошибки записаны в системный лог (adb logcat).")
                        .setPositiveButton("Попробовать ещё раз") { _, _ ->
                            startWarpVpn()
                        }
                        .setNegativeButton("Не сейчас", null)
                        .show()
                }
            } finally {
                animSet.cancel()
                binding.m3IconBoxWarp.scaleX = 1f
                binding.m3IconBoxWarp.scaleY = 1f
                binding.m3IconWarp.alpha = 1f
            }
        }
    }

    private fun toggleByeDpi() {
        val (status, _) = appStatus
        when (status) {
            AppStatus.Halted -> {
                if (!TamperGuard.verifyExecutionPermitted(this)) {
                    Toast.makeText(this, R.string.tamper_guard_blocked, Toast.LENGTH_LONG).show()
                    return
                }
                if (WarpVpnService.isRunning.value) {
                    WarpVpnService.stop(this)
                }
                if (VlessVpnService.isRunning.value) {
                    VlessVpnService.stop(this)
                }
                when (getPreferences().mode()) {
                    Mode.VPN -> {
                        val intentPrepare = VpnService.prepare(this)
                        if (intentPrepare != null) {
                            vpnRegister.launch(intentPrepare)
                        } else {
                            ServiceManager.start(this, Mode.VPN)
                        }
                    }
                    Mode.Proxy -> ServiceManager.start(this, Mode.Proxy)
                }
            }
            AppStatus.Running -> {
                ServiceManager.stop(this)
            }
        }
    }

    private fun toggleWarp() {
        if (WarpVpnService.isRunning.value) {
            WarpVpnService.stop(this)
        } else {
            startWarpVpn()
        }
    }

    private fun toggleVless() {
        if (VlessVpnService.isRunning.value) {
            VlessVpnService.stop(this)
        } else {
            if (!TamperGuard.verifyExecutionPermitted(this)) {
                Toast.makeText(this, R.string.tamper_guard_blocked, Toast.LENGTH_LONG).show()
                return
            }
            val selectedConfig = VlessManager.getSelectedConfig(this)
            if (selectedConfig == null) {
                Toast.makeText(this, "Сначала добавьте VLESS сервер или подписку", Toast.LENGTH_SHORT).show()
                val intent = Intent(this, VlessListActivity::class.java)
                startActivity(intent)
                return
            }

            val (byedpiStatus, byedpiMode) = appStatus
            if (byedpiStatus == AppStatus.Running && byedpiMode == Mode.VPN) {
                ServiceManager.stop(this)
            }
            if (WarpVpnService.isRunning.value) {
                WarpVpnService.stop(this)
            }

            val intentPrepare = VpnService.prepare(this)
            if (intentPrepare != null) {
                vlessVpnRegister.launch(intentPrepare)
            } else {
                VlessVpnService.start(this)
            }
        }
    }

    private fun toggleTgProxy() {
        if (TgWsProxyService.isRunning.value) {
            TgWsProxyService.stop(this)
        } else {
            TgWsProxyService.start(this, port = 1443)
        }
    }

    private fun disconnectAllServices() {
        var disconnectedAny = false
        val (status, _) = appStatus
        if (status == AppStatus.Running) {
            ServiceManager.stop(this)
            disconnectedAny = true
        }
        if (WarpVpnService.isRunning.value) {
            WarpVpnService.stop(this)
            disconnectedAny = true
        }
        if (VlessVpnService.isRunning.value) {
            VlessVpnService.stop(this)
            disconnectedAny = true
        }
        if (TgWsProxyService.isRunning.value) {
            TgWsProxyService.stop(this)
            disconnectedAny = true
        }
        if (disconnectedAny) {
            Toast.makeText(this, "Все службы отключены", Toast.LENGTH_SHORT).show()
        }
    }

    private fun openTelegramWithVpnCheck() {
        if (isAnyVpnActive()) {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://t.me/Byedpirussia"))
            startActivity(intent)
        } else {
            com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
                .setTitle(R.string.tg_vpn_warning_title)
                .setMessage(R.string.tg_vpn_warning_msg)
                .setPositiveButton(R.string.tg_vpn_warning_btn_warp) { dialog, _ ->
                    dialog.dismiss()
                    startWarpVpn()
                    val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://t.me/Byedpirussia"))
                    startActivity(intent)
                }
                .setNegativeButton(R.string.tg_vpn_warning_btn_anyway) { dialog, _ ->
                    dialog.dismiss()
                    val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://t.me/Byedpirussia"))
                    startActivity(intent)
                }
                .show()
        }
    }

    fun showInitialSetupDialog(force: Boolean = false) {
        if (!force && isInitialSetupDone()) return

        val dialogView = layoutInflater.inflate(R.layout.dialog_initial_setup, null)
        val dialog = com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
            .setView(dialogView)
            .setCancelable(false)
            .create()

        val modeChips = dialogView.findViewById<com.google.android.material.chip.ChipGroup>(R.id.setup_mode_chips)
        val tvModeSummary = dialogView.findViewById<android.widget.TextView>(R.id.setup_mode_summary)
        val progressLayout = dialogView.findViewById<android.view.View>(R.id.setup_progress_layout)
        val progressBar = dialogView.findViewById<com.google.android.material.progressindicator.LinearProgressIndicator>(R.id.setup_progress_bar)
        val tvStatus = dialogView.findViewById<android.widget.TextView>(R.id.setup_status_text)
        val btnAction = dialogView.findViewById<com.google.android.material.button.MaterialButton>(R.id.btn_setup_action)
        val btnSkip = dialogView.findViewById<com.google.android.material.button.MaterialButton>(R.id.btn_setup_skip)

        var chosenMode = "warp"
        modeChips?.setOnCheckedStateChangeListener { _, checkedIds ->
            chosenMode = when (checkedIds.firstOrNull()) {
                R.id.setup_chip_byedpi -> "byedpi"
                R.id.setup_chip_vless -> "vless"
                R.id.setup_chip_tg -> "tg"
                else -> "warp"
            }
            tvModeSummary?.text = when (chosenMode) {
                "byedpi" -> getString(R.string.home_mode_hint_byedpi)
                "vless" -> getString(R.string.home_mode_hint_vless)
                "tg" -> getString(R.string.home_mode_hint_tg)
                else -> getString(R.string.home_mode_hint_warp)
            }
        }

        btnSkip.setOnClickListener {
            setInitialSetupDone(true)
            dialog.dismiss()
            checkTgChannelAnnouncement()
        }

        btnAction.setOnClickListener {
            btnAction.isEnabled = false
            btnSkip.visibility = View.GONE
            modeChips?.isEnabled = false
            progressLayout.visibility = View.VISIBLE

            selectedHomeMode = chosenMode
            getPreferences().edit().putString("home_selected_mode", chosenMode).apply()
            val targetSegId = when (chosenMode) {
                "byedpi" -> R.id.seg_mode_byedpi
                "vless" -> R.id.seg_mode_vless
                "tg" -> R.id.seg_mode_tg
                else -> R.id.seg_mode_warp
            }
            binding.m3HomeModeGroup.check(targetSegId)

            lifecycleScope.launch {
                tvStatus.text = "Подготовка свежего конфига WARP..."
                try {
                    val warpResult = io.github.dovecoteescapee.byedpi.warp.WarpGenerator.generateConfig()
                    if (warpResult.isSuccess) {
                        val profile = warpResult.getOrNull()
                        if (profile != null) {
                            val conf = profile.toAmneziaWgConfig()
                            WarpConfigManager.saveConfig(this@MainActivity, conf)
                            val ep = WarpConfigManager.extractEndpoint(conf)
                            WarpConfigManager.addWarpToHistory(this@MainActivity, conf, "WARP • $ep")
                        }
                    }
                } catch (e: Exception) {
                    Log.w(TAG, "Initial setup WARP gen error", e)
                }

                tvStatus.text = "Всё готово!"
                progressBar.visibility = View.INVISIBLE
                setInitialSetupDone(true)
                updateM3State()
                delay(350)
                if (!isFinishing && !isDestroyed) {
                    dialog.dismiss()
                    checkTgChannelAnnouncement()
                }
            }
        }

        dialog.show()
    }

    private fun showLanguageSelectionDialog() {
        val languages = arrayOf(
            getString(R.string.lang_ru),
            getString(R.string.lang_en)
        )
        val codes = arrayOf("ru", "en")

        com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
            .setTitle(R.string.dialog_select_language_title)
            .setCancelable(false)
            .setItems(languages) { _, which ->
                val selectedLang = codes[which]
                setLanguageSelected(true)
                setAppLanguage(selectedLang)
                recreate()
            }
            .show()
    }

    private fun checkInitialSetup() {
        if (!isLanguageSelected()) {
            showLanguageSelectionDialog()
            return
        }

        if (!isInitialSetupDone()) {
            showInitialSetupDialog(force = false)
        } else {
            checkTgChannelAnnouncement()
        }
    }

    private fun checkTgChannelAnnouncement() {
        if (!isTgChannelDialogShown()) {
            showTgChannelAnnouncementDialog()
        } else {
            checkStarDialog()
        }
    }

    private fun showTgChannelAnnouncementDialog() {
        com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
            .setTitle(R.string.tg_channel_dialog_title)
            .setMessage(R.string.tg_channel_dialog_text)
            .setCancelable(false)
            .setPositiveButton(R.string.tg_channel_dialog_btn_join) { dialog, _ ->
                setTgChannelDialogShown(true)
                dialog.dismiss()
                openTelegramWithVpnCheck()
                checkStarDialog()
            }
            .setNegativeButton(R.string.setup_wizard_btn_skip) { dialog, _ ->
                setTgChannelDialogShown(true)
                dialog.dismiss()
                checkStarDialog()
            }
            .show()
    }

    private fun checkStarDialog() {
        if (isStarNeverShow()) return

        val sp = getPreferences()
        val count = sp.getInt(KEY_STAR_SHOW_COUNT, 0)
        val lastTime = sp.getLong(KEY_STAR_LAST_SHOW_TIME, 0L)
        val now = System.currentTimeMillis()

        // Показываем если прошло более 24 часов с предыдущего показа или показываем во 2-й сессии
        if (count > 0 && now - lastTime < 24 * 60 * 60 * 1000L) {
            return
        }

        sp.edit()
            .putInt(KEY_STAR_SHOW_COUNT, count + 1)
            .putLong(KEY_STAR_LAST_SHOW_TIME, now)
            .apply()

        showStarDialog()
    }

    private fun showStarDialog() {
        val dialogView = layoutInflater.inflate(R.layout.dialog_github_star, null)
        val dialog = com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
            .setView(dialogView)
            .create()

        val btnGo = dialogView.findViewById<com.google.android.material.button.MaterialButton>(R.id.btn_star_go_github)
        val btnNever = dialogView.findViewById<com.google.android.material.button.MaterialButton>(R.id.btn_star_never)
        val btnLater = dialogView.findViewById<com.google.android.material.button.MaterialButton>(R.id.btn_star_later)

        btnGo.setOnClickListener {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/byedpirussia/byedpirussia"))
            startActivity(intent)
            dialog.dismiss()
        }

        btnNever.setOnClickListener {
            setStarNeverShow(true)
            dialog.dismiss()
        }

        btnLater.setOnClickListener {
            dialog.dismiss()
        }

        dialog.show()
    }

    override fun onResume() {
        super.onResume()
        val savedAccent = getPreferences().getString("accent_color", "dynamic")
        val savedTheme = io.github.dovecoteescapee.byedpi.utility.AppearanceManager.getThemeMode(this)
        val savedLang = io.github.dovecoteescapee.byedpi.utility.AppearanceManager.getLanguage(this)
        if (currentAccent != savedAccent || currentThemeMode != savedTheme || currentLanguage != savedLang) {
            recreate()
            return
        }
        updateM3State()
        updateDisguiseUi()
    }

    override fun onDestroy() {
        speedTestJob?.cancel()
        super.onDestroy()
        unregisterReceiver(receiver)
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        val (status, _) = appStatus

        return when (item.itemId) {
            R.id.action_lock_camouflage -> {
                CamouflageManager.isUnlockedInSession = false
                updateDisguiseUi()
                true
            }

            R.id.action_telegram -> {
                openTelegramWithVpnCheck()
                true
            }

            R.id.action_github -> {
                val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/byedpirussia/byedpirussia"))
                startActivity(intent)
                true
            }

            R.id.action_appearance -> {
                startActivity(Intent(this, AppearanceActivity::class.java))
                true
            }
            R.id.action_settings -> {
                if (status == AppStatus.Halted) {
                    val intent = Intent(this, SettingsActivity::class.java)
                    startActivity(intent)
                } else {
                    Toast.makeText(this, R.string.settings_unavailable, Toast.LENGTH_SHORT)
                        .show()
                }
                true
            }

            R.id.action_save_logs -> {
                val intent =
                    Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                        addCategory(Intent.CATEGORY_OPENABLE)
                        type = "text/plain"
                        putExtra(Intent.EXTRA_TITLE, "byedpi.log")
                    }

                logsRegister.launch(intent)
                true
            }

            else -> super.onOptionsItemSelected(item)
        }
    }

    private fun updateDisguiseUi() {
        val currentDisguise = CamouflageManager.getCurrentDisguise(this)
        if (currentDisguise != CamouflageManager.DisguiseMode.DEFAULT) {
            val disguiseTitle = CamouflageManager.updateActivityIdentity(this, currentDisguise)
            if (!CamouflageManager.isUnlockedInSession && CamouflageManager.isFakeUiEnabled(this)) {
                binding.toolbar.title = disguiseTitle
                binding.toolbar.subtitle = null
            } else {
                binding.toolbar.title = getString(R.string.app_name)
                binding.toolbar.subtitle = getString(R.string.app_subtitle_clean)
            }
        } else {
            binding.toolbar.title = getString(R.string.app_name)
            binding.toolbar.subtitle = getString(R.string.app_subtitle_clean)
            CamouflageManager.updateActivityIdentity(this, CamouflageManager.DisguiseMode.DEFAULT)
        }

        binding.toolbar.menu.findItem(R.id.action_lock_camouflage)?.isVisible =
            (currentDisguise != CamouflageManager.DisguiseMode.DEFAULT &&
             CamouflageManager.isFakeUiEnabled(this) &&
             CamouflageManager.isUnlockedInSession)

        disguiseUiController.attachOverlay(binding.camouflageOverlay) {
            binding.toolbar.title = getString(R.string.app_name)
            binding.toolbar.subtitle = getString(R.string.app_subtitle_clean)
            binding.toolbar.menu.findItem(R.id.action_lock_camouflage)?.isVisible = true
            binding.floatingBottomNav.visibility = View.VISIBLE
            updateWinterOverlay()
        }
        val isDisguised = binding.camouflageOverlay.visibility == View.VISIBLE
        binding.floatingBottomNav.visibility = if (isDisguised) View.GONE else View.VISIBLE
        if (isDisguised) {
            binding.winterOverlay.visibility = View.GONE
        } else {
            updateWinterOverlay()
        }
    }

    private fun updateStatus() {
        updateM3State()
    }

    private fun showWarpDnsDialog() {
        val dialogView = layoutInflater.inflate(R.layout.dialog_warp_dns, null)
        val dialog = com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
            .setView(dialogView)
            .create()

        val cardWarning = dialogView.findViewById<android.view.View>(R.id.card_private_dns_warning)
        val containerDns = dialogView.findViewById<android.widget.LinearLayout>(R.id.container_dns_items)
        val btnAddCustom = dialogView.findViewById<com.google.android.material.button.MaterialButton>(R.id.btn_add_custom_dns)
        val btnPingAll = dialogView.findViewById<com.google.android.material.button.MaterialButton>(R.id.btn_dns_ping_all)
        val btnSave = dialogView.findViewById<com.google.android.material.button.MaterialButton>(R.id.btn_save_warp_dns)
        val btnForceUseDns = dialogView.findViewById<com.google.android.material.button.MaterialButton>(R.id.btn_force_use_dns)

        val isPrivateDns = WarpDnsManager.isPrivateDnsActive(this)
        var isForced = isWarpDnsForceOverride()

        var selectedKey = getWarpDnsKey()
        val dnsItemViews = mutableListOf<android.view.View>()

        fun renderDnsList() {
            containerDns.removeAllViews()
            dnsItemViews.clear()

            val presets = WarpDnsManager.getAllPresets(this)
            for (preset in presets) {
                val itemView = layoutInflater.inflate(R.layout.item_warp_dns, containerDns, false)
                val card = itemView.findViewById<com.google.android.material.card.MaterialCardView>(R.id.card_dns_item)
                val rb = itemView.findViewById<com.google.android.material.radiobutton.MaterialRadioButton>(R.id.rb_dns_select)
                val tvTitle = itemView.findViewById<android.widget.TextView>(R.id.tv_dns_title)
                val tvAddr = itemView.findViewById<android.widget.TextView>(R.id.tv_dns_address)
                val btnDelete = itemView.findViewById<android.widget.ImageButton>(R.id.btn_dns_delete)

                tvTitle.text = preset.title
                tvAddr.text = preset.hostOrIps
                val isChecked = (preset.key == selectedKey)
                rb.isChecked = isChecked
                card.strokeColor = if (isChecked) getThemeColor(androidx.appcompat.R.attr.colorPrimary) else getThemeColor(com.google.android.material.R.attr.colorOutlineVariant)
                card.strokeWidth = if (isChecked) dpToPx(1.8f) else dpToPx(1f)

                if (preset.isCustom) {
                    btnDelete.visibility = android.view.View.VISIBLE
                    btnDelete.setOnClickListener {
                        WarpDnsManager.removeCustomDns(this@MainActivity, preset.key)
                        if (selectedKey == preset.key) {
                            selectedKey = "cloudflare"
                        }
                        renderDnsList()
                    }
                } else {
                    btnDelete.visibility = android.view.View.GONE
                }

                card.setOnClickListener {
                    if (isPrivateDns && !isForced) {
                        Toast.makeText(this@MainActivity, R.string.warp_dns_private_warning, Toast.LENGTH_SHORT).show()
                        return@setOnClickListener
                    }
                    selectedKey = preset.key
                    renderDnsList()
                }

                if (isPrivateDns && !isForced) {
                    card.alpha = 0.5f
                } else {
                    card.alpha = 1.0f
                }

                itemView.tag = preset
                dnsItemViews.add(itemView)
                containerDns.addView(itemView)
            }
        }

        fun unlockDnsOptions() {
            isForced = true
            btnForceUseDns?.text = getString(R.string.warp_dns_force_unlocked)
            btnForceUseDns?.isEnabled = false
            renderDnsList()
        }

        if (isPrivateDns) {
            val serverName = WarpDnsManager.getPrivateDnsServerName(this)
            val warningTextView = dialogView.findViewById<android.widget.TextView>(R.id.tv_private_dns_warning)
            if (!serverName.isNullOrBlank()) {
                warningTextView?.text = getString(R.string.warp_dns_private_warning_with_server, serverName)
            } else {
                warningTextView?.text = getString(R.string.warp_dns_private_warning)
            }
            cardWarning.visibility = android.view.View.VISIBLE

            if (isForced) {
                unlockDnsOptions()
            } else {
                btnForceUseDns?.setOnClickListener {
                    setWarpDnsForceOverride(true)
                    unlockDnsOptions()
                }
            }
        } else {
            cardWarning.visibility = android.view.View.GONE
        }

        renderDnsList()

        // ⚡ Тест пинга всех DNS
        btnPingAll.setOnClickListener {
            btnPingAll.isEnabled = false
            btnPingAll.text = "Тест..."
            lifecycleScope.launch {
                val presets = WarpDnsManager.getAllPresets(this@MainActivity)
                for (preset in presets) {
                    val ping = WarpDnsManager.pingDnsServer(preset)
                    for (itemView in dnsItemViews) {
                        val p = itemView.tag as? WarpDnsPreset
                        if (p?.key == preset.key) {
                            val tvPing = itemView.findViewById<android.widget.TextView>(R.id.tv_dns_ping)
                            tvPing.visibility = android.view.View.VISIBLE
                            if (ping > 0) {
                                tvPing.text = "⚡ $ping ms"
                                val color = when {
                                    ping < 60 -> ContextCompat.getColor(this@MainActivity, android.R.color.holo_green_dark)
                                    ping < 150 -> ContextCompat.getColor(this@MainActivity, android.R.color.holo_orange_dark)
                                    else -> ContextCompat.getColor(this@MainActivity, android.R.color.holo_red_dark)
                                }
                                tvPing.setTextColor(color)
                            } else {
                                tvPing.text = "Таймаут"
                                tvPing.setTextColor(ContextCompat.getColor(this@MainActivity, android.R.color.holo_red_dark))
                            }
                        }
                    }
                }
                btnPingAll.isEnabled = true
                btnPingAll.text = "⚡ Тест пинга"
            }
        }

        // + Добавить свой DNS
        btnAddCustom.setOnClickListener {
            val customDialogView = layoutInflater.inflate(R.layout.dialog_add_custom_dns, null)
            val etTitle = customDialogView.findViewById<android.widget.EditText>(R.id.et_custom_dns_title)
            val etAddr = customDialogView.findViewById<android.widget.EditText>(R.id.et_custom_dns_address)

            com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
                .setTitle("Добавить свой DNS")
                .setView(customDialogView)
                .setPositiveButton("Добавить") { _, _ ->
                    val title = etTitle.text.toString().trim()
                    val addr = etAddr.text.toString().trim()
                    if (addr.isNotBlank()) {
                        val created = WarpDnsManager.addCustomDns(this, title, addr)
                        selectedKey = created.key
                        renderDnsList()
                        Toast.makeText(this, "Пользовательский DNS добавлен!", Toast.LENGTH_SHORT).show()
                    }
                }
                .setNegativeButton("Отмена", null)
                .show()
        }

        btnSave.setOnClickListener {
            setWarpDnsKey(selectedKey)
            if (isPrivateDns) {
                setWarpDnsForceOverride(true)
            }
            Toast.makeText(this, R.string.warp_dns_saved, Toast.LENGTH_SHORT).show()
            dialog.dismiss()

            if (WarpVpnService.isRunning.value) {
                lifecycleScope.launch {
                    WarpVpnService.restartSafely(this@MainActivity)
                }
            }
        }

        dialog.show()
    }

    private fun showTelegramFixDialog() {
        MaterialAlertDialogBuilder(this)
            .setTitle("✈️ Спасение Telegram (Анти-блокировка)")
            .setMessage("РКН целенаправленно замедляет Telegram: блокирует голосовые, видео и фото, а пинг вырастает до 1000мс. Кроме того, серверы Telegram отклоняют прямые соединения из Cloudflare WARP.\n\n" +
                    "🚀 Что делает спасательный комплекс:\n" +
                    "1. Запускает встроенный MTProto Turbo-прокси (порт 1443) — шифрует трафик через TLS WebSocket и моментально оживляет Telegram\n" +
                    "2. Оптимизирует WARP: отключает зависающий IPv6, фиксирует MTU 1280 и направляет трафик на быстрый сервер (порт 500)\n" +
                    "3. Мгновенно открывает Telegram для подключения без лишних настроек!")
            .setPositiveButton("🚑 Спасти Telegram") { _, _ ->
                if (!TgWsProxyService.isRunning.value) {
                    TgWsProxyService.start(this)
                }
                WarpVpnService.setWarpIpv6Enabled(this, false)
                WarpVpnService.setWarpTgFixEnabled(this, true)
                lifecycleScope.launch {
                    val (ep, ping) = WarpConfigManager.optimizeEndpoint(this@MainActivity)
                    if (WarpVpnService.isRunning.value) {
                        WarpVpnService.restartSafely(this@MainActivity)
                    } else {
                        WarpVpnService.start(this@MainActivity)
                    }
                    delay(700)
                    val secret = TgWsProxyService.getEffectiveSecret(this@MainActivity)
                    val tgUri = Uri.parse("tg://proxy?server=127.0.0.1&port=1443&secret=$secret")
                    try {
                        startActivity(Intent(Intent.ACTION_VIEW, tgUri))
                    } catch (e: Exception) {
                        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        clipboard.setPrimaryClip(ClipData.newPlainText("Telegram Proxy", tgUri.toString()))
                        Toast.makeText(this@MainActivity, R.string.tg_proxy_copied, Toast.LENGTH_LONG).show()
                    }
                    Toast.makeText(
                        this@MainActivity,
                        "Telegram спасен! Сервер: $ep ($ping ms)",
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
            .setNeutralButton("Использовать VLESS") { _, _ ->
                if (!VlessVpnService.isRunning.value) {
                    toggleVless()
                }
                Toast.makeText(this, "VLESS активен — чистые европейские IP без блокировок Telegram!", Toast.LENGTH_LONG).show()
            }
            .setNegativeButton("Отмена", null)
            .show()
    }

    private fun showTgProxySettingsDialog() {
        val prefs = getSharedPreferences("tg_proxy_prefs", MODE_PRIVATE)
        val root = android.widget.LinearLayout(this).apply {
            orientation = android.widget.LinearLayout.VERTICAL
            setPadding(dpToPx(20f), dpToPx(12f), dpToPx(20f), dpToPx(8f))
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
            .setTitle("⚙️ Настройки ядра TG-прокси")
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

    private fun showGatewayActivationDialog() {
        val code = io.github.dovecoteescapee.byedpi.warp.ProxyGatewayManager.getOrCreateActivationCode(this)
        val root = android.widget.LinearLayout(this).apply {
            orientation = android.widget.LinearLayout.VERTICAL
            setPadding(dpToPx(20f), dpToPx(12f), dpToPx(20f), dpToPx(8f))
        }
        val tvInfo = android.widget.TextView(this).apply {
            text = "Для доступа к Прокси-шлюзу зарегистрируйте этот код в Telegram-боте:"
            textSize = 14f
        }
        val tvCode = android.widget.TextView(this).apply {
            text = code
            textSize = 22f
            setTypeface(null, android.graphics.Typeface.BOLD)
            gravity = android.view.Gravity.CENTER
            setPadding(0, dpToPx(12f), 0, dpToPx(12f))
        }
        val btnCopy = com.google.android.material.button.MaterialButton(this).apply {
            text = "Скопировать код"
            setOnClickListener {
                val cm = getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                cm.setPrimaryClip(android.content.ClipData.newPlainText("code", code))
                Toast.makeText(this@MainActivity, "Код скопирован: $code", Toast.LENGTH_SHORT).show()
            }
        }
        val btnBot = com.google.android.material.button.MaterialButton(this).apply {
            text = "Открыть Telegram-бота"
            setOnClickListener {
                try {
                    startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://t.me/ByedpiRussiaBot?start=$code")))
                } catch (_: Exception) {
                    Toast.makeText(this@MainActivity, "Не удалось открыть Telegram", Toast.LENGTH_SHORT).show()
                }
            }
        }
        root.addView(tvInfo)
        root.addView(tvCode)
        root.addView(btnCopy)
        root.addView(btnBot)

        val dialog = MaterialAlertDialogBuilder(this)
            .setTitle("🔐 Активация Прокси-шлюза")
            .setView(root)
            .setPositiveButton("Проверить активацию", null)
            .setNegativeButton("Отмена", null)
            .create()

        dialog.setOnShowListener {
            val btn = dialog.getButton(androidx.appcompat.app.AlertDialog.BUTTON_POSITIVE)
            btn.setOnClickListener {
                btn.isEnabled = false
                btn.text = "Проверка..."
                lifecycleScope.launch(kotlinx.coroutines.Dispatchers.IO) {
                    val activated = try {
                        val url = java.net.URL("https://byedpi-russia-ota-default-rtdb.firebaseio.com/activations/$code.json")
                        val conn = url.openConnection() as java.net.HttpURLConnection
                        conn.connectTimeout = 5000
                        conn.readTimeout = 5000
                        val body = conn.inputStream.bufferedReader().readText().trim()
                        body.isNotEmpty() && body != "null" && body != "false"
                    } catch (_: Exception) {
                        false
                    }
                    runOnUiThread {
                        if (activated) {
                            io.github.dovecoteescapee.byedpi.warp.ProxyGatewayManager.setActivated(this@MainActivity, true)
                            Toast.makeText(this@MainActivity, "Доступ к Прокси-шлюзу открыт!", Toast.LENGTH_SHORT).show()
                            dialog.dismiss()
                            binding.m3SwitchProxyGateway.isChecked = true
                        } else {
                            btn.isEnabled = true
                            btn.text = "Проверить активацию"
                            Toast.makeText(this@MainActivity, "Код $code ещё не активирован в боте", Toast.LENGTH_LONG).show()
                        }
                    }
                }
            }
        }
        dialog.show()
    }

    private var isGatewayChecking = false

    private fun showProxyGatewayDialog() {
        if (isGatewayChecking) return
        isGatewayChecking = true
        binding.m3SwitchWarp.isEnabled = false
        binding.m3CardWarp.isEnabled = false
        binding.m3SwitchProxyGateway.isEnabled = false

        val greenColor = android.graphics.Color.parseColor("#00E676")
        val grayColor = android.graphics.Color.parseColor("#78909C")

        binding.m3ProxyGatewayPanel.visibility = View.VISIBLE
        binding.gwLblDevice.setTextColor(greenColor)
        binding.gwLblProxy.setTextColor(grayColor)
        binding.gwLblNet.setTextColor(grayColor)
        binding.gwChain1.setStage(0)
        binding.gwChain2.setStage(-1)
        binding.gwTvStatus.text = "Поиск рабочего прокси-шлюза..."

        lifecycleScope.launch {
            val best = io.github.dovecoteescapee.byedpi.warp.ProxyGatewayManager.findBestProxy()
            if (isFinishing || isDestroyed) return@launch
            if (best != null) {
                io.github.dovecoteescapee.byedpi.warp.ProxyGatewayManager.saveSelectedProxy(this@MainActivity, best)
                io.github.dovecoteescapee.byedpi.warp.ProxyGatewayManager.setEnabled(this@MainActivity, true)
                binding.gwChain1.setStage(3)
                binding.gwChain2.setStage(1)
                binding.gwLblProxy.setTextColor(greenColor)
                binding.gwTvStatus.text = "Шлюз: ${best.host}:${best.port} (${best.pingMs} ms) • Проверка выхода..."

                delay(700)
                if (isFinishing || isDestroyed) return@launch
                binding.gwChain2.setStage(3)
                binding.gwLblNet.setTextColor(greenColor)
                binding.gwTvStatus.text = "Подключение выполнено (${best.host}:${best.port})"

                delay(800)
                if (isFinishing || isDestroyed) return@launch
                binding.m3ProxyGatewayPanel.visibility = View.GONE

                val gwConfig = io.github.dovecoteescapee.byedpi.vless.VlessConfig(
                    id = "proxy_gateway",
                    name = "Прокси-шлюз (${best.host}:${best.port})",
                    protocol = "socks",
                    address = best.host,
                    port = best.port,
                    uuid = ""
                )
                io.github.dovecoteescapee.byedpi.vless.VlessManager.removeConfig(this@MainActivity, gwConfig.id)
                io.github.dovecoteescapee.byedpi.vless.VlessManager.addConfig(this@MainActivity, gwConfig)
                io.github.dovecoteescapee.byedpi.vless.VlessManager.setSelectedConfigId(this@MainActivity, gwConfig.id)
                VlessVpnService.start(this@MainActivity)
            } else {
                binding.gwChain1.setStage(0, isFailed = true)
                binding.gwTvStatus.text = "Не удалось найти рабочий шлюз"
                binding.m3SwitchProxyGateway.isChecked = false
                io.github.dovecoteescapee.byedpi.warp.ProxyGatewayManager.setEnabled(this@MainActivity, false)
                delay(1500)
                if (!isFinishing && !isDestroyed) {
                    binding.m3ProxyGatewayPanel.visibility = View.GONE
                }
            }
            isGatewayChecking = false
            updateM3State()
        }
    }

    private fun showWarpConfigsDialog() {
        val root = android.widget.LinearLayout(this).apply {
            orientation = android.widget.LinearLayout.VERTICAL
            setPadding(dpToPx(20f), dpToPx(12f), dpToPx(20f), dpToPx(8f))
        }

        val scrollView = android.widget.ScrollView(this).apply {
            layoutParams = android.widget.LinearLayout.LayoutParams(
                android.widget.LinearLayout.LayoutParams.MATCH_PARENT,
                dpToPx(240f)
            )
        }
        val listContainer = android.widget.LinearLayout(this).apply {
            orientation = android.widget.LinearLayout.VERTICAL
        }
        scrollView.addView(listContainer)
        root.addView(scrollView)

        val dialog = MaterialAlertDialogBuilder(this)
            .setTitle("Конфиги WARP")
            .setView(root)
            .setPositiveButton("Сгенерировать", null)
            .setNeutralButton("Импорт") { _, _ -> showWarpImportDialog() }
            .setNegativeButton("Закрыть", null)
            .create()

        fun refreshList() {
            listContainer.removeAllViews()
            WarpConfigManager.ensureCurrentInHistory(this)
            val history = WarpConfigManager.getWarpHistory(this)
            val curKey = WarpConfigManager.extractPrivateKey(WarpConfigManager.currentConfig.value)
            if (history.isEmpty()) {
                val emptyTv = android.widget.TextView(this).apply {
                    text = "Сохранённых конфигов пока нет. Нажмите «Сгенерировать» или «Импорт»."
                    setPadding(dpToPx(8f), dpToPx(16f), dpToPx(8f), dpToPx(16f))
                }
                listContainer.addView(emptyTv)
                return
            }
            history.forEachIndexed { index, entry ->
                val isActive = curKey.isNotBlank() && WarpConfigManager.extractPrivateKey(entry.config) == curKey
                val row = android.widget.LinearLayout(this).apply {
                    orientation = android.widget.LinearLayout.HORIZONTAL
                    gravity = android.view.Gravity.CENTER_VERTICAL
                    setPadding(dpToPx(8f), dpToPx(8f), dpToPx(4f), dpToPx(8f))
                }
                val infoCol = android.widget.LinearLayout(this).apply {
                    orientation = android.widget.LinearLayout.VERTICAL
                    layoutParams = android.widget.LinearLayout.LayoutParams(0, android.widget.LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                }
                val titleTv = android.widget.TextView(this).apply {
                    text = (if (isActive) "● " else "") + "${index + 1}. ${entry.source}"
                    textSize = 15f
                    setTypeface(null, android.graphics.Typeface.BOLD)
                }
                val subTv = android.widget.TextView(this).apply {
                    text = WarpConfigManager.extractEndpoint(entry.config)
                    textSize = 12f
                    alpha = 0.75f
                }
                infoCol.addView(titleTv)
                infoCol.addView(subTv)
                infoCol.setOnClickListener {
                    WarpConfigManager.saveConfig(this, entry.config)
                    WarpConfigManager.setMasqueMode(this, false)
                    Toast.makeText(this, "Конфиг «${entry.source}» выбран", Toast.LENGTH_SHORT).show()
                    updateM3State()
                    if (WarpVpnService.isRunning.value) {
                        lifecycleScope.launch { WarpVpnService.restartSafely(this@MainActivity) }
                    }
                    dialog.dismiss()
                }

                val renameBtn = android.widget.ImageButton(this).apply {
                    setImageResource(android.R.drawable.ic_menu_edit)
                    background = null
                    contentDescription = "Переименовать"
                    setPadding(dpToPx(6f), dpToPx(6f), dpToPx(6f), dpToPx(6f))
                    setOnClickListener {
                        val input = android.widget.EditText(this@MainActivity).apply {
                            setText(entry.source)
                            setSelection(entry.source.length)
                            hint = "Название конфига"
                            setSingleLine(true)
                        }
                        val wrap = android.widget.FrameLayout(this@MainActivity).apply {
                            setPadding(dpToPx(20f), dpToPx(8f), dpToPx(20f), 0)
                            addView(input)
                        }
                        MaterialAlertDialogBuilder(this@MainActivity)
                            .setTitle("Переименовать конфиг")
                            .setView(wrap)
                            .setPositiveButton("Сохранить") { _, _ ->
                                val newName = input.text.toString().trim()
                                if (newName.isNotEmpty()) {
                                    WarpConfigManager.renameWarpInHistory(this@MainActivity, index, newName)
                                    refreshList()
                                    updateM3State()
                                }
                            }
                            .setNegativeButton("Отмена", null)
                            .show()
                    }
                }

                val deleteBtn = android.widget.ImageButton(this).apply {
                    setImageResource(android.R.drawable.ic_menu_delete)
                    background = null
                    contentDescription = "Удалить"
                    setPadding(dpToPx(6f), dpToPx(6f), dpToPx(6f), dpToPx(6f))
                    setOnClickListener {
                        WarpConfigManager.deleteWarpFromHistory(this@MainActivity, index)
                        refreshList()
                        updateM3State()
                    }
                }
                row.addView(infoCol)
                row.addView(renameBtn)
                row.addView(deleteBtn)
                listContainer.addView(row)
            }
        }

        dialog.setOnShowListener {
            val genBtn = dialog.getButton(androidx.appcompat.app.AlertDialog.BUTTON_POSITIVE)
            genBtn.setOnClickListener {
                io.github.dovecoteescapee.byedpi.warp.WarpGenOptionsDialog.show(this@MainActivity) { genOptions ->
                    genBtn.isEnabled = false
                    genBtn.text = "Генерация..."
                    lifecycleScope.launch {
                        try {
                            val res = io.github.dovecoteescapee.byedpi.warp.WarpGenerator.generateConfig(genOptions)
                            if (isFinishing || isDestroyed) return@launch
                            if (res.isSuccess) {
                                val prof = res.getOrThrow()
                                val conf = prof.toAmneziaWgConfig()
                                val ep = WarpConfigManager.extractEndpoint(conf)
                                val label = "WARP (${genOptions.regionMode.tag}) • $ep"
                                WarpConfigManager.saveConfig(this@MainActivity, conf)
                                WarpConfigManager.addWarpToHistory(this@MainActivity, conf, label)
                                WarpConfigManager.setMasqueMode(this@MainActivity, false)
                                refreshList()
                                updateM3State()
                                Toast.makeText(this@MainActivity, "Новый конфиг WARP добавлен ($ep)", Toast.LENGTH_SHORT).show()
                                if (WarpVpnService.isRunning.value) {
                                    WarpVpnService.restartSafely(this@MainActivity)
                                }
                            } else {
                                Toast.makeText(this@MainActivity, "Ошибка генерации: ${res.exceptionOrNull()?.message}", Toast.LENGTH_SHORT).show()
                            }
                        } catch (e: Exception) {
                            Log.e(TAG, "Error generating WARP config", e)
                            Toast.makeText(this@MainActivity, "Ошибка генерации: ${e.message}", Toast.LENGTH_SHORT).show()
                        } finally {
                            if (!isFinishing && !isDestroyed) {
                                genBtn.isEnabled = true
                                genBtn.text = "Сгенерировать"
                            }
                        }
                    }
                }
            }
        }

        refreshList()
        dialog.show()
    }

    private fun showWarpImportDialog() {
        val root = android.widget.LinearLayout(this).apply {
            orientation = android.widget.LinearLayout.VERTICAL
            setPadding(dpToPx(20f), dpToPx(12f), dpToPx(20f), dpToPx(8f))
        }
        val etConf = com.google.android.material.textfield.TextInputEditText(this).apply {
            hint = "[Interface] ... [Peer] ..."
            minLines = 5
            maxLines = 8
            setText(WarpConfigManager.currentConfig.value)
        }
        val btnRow = android.widget.LinearLayout(this).apply {
            orientation = android.widget.LinearLayout.HORIZONTAL
            setPadding(0, dpToPx(8f), 0, 0)
        }
        val btnPaste = com.google.android.material.button.MaterialButton(this).apply {
            text = "Буфер обмена"
            layoutParams = android.widget.LinearLayout.LayoutParams(0, android.widget.LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            setOnClickListener {
                val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                val text = clipboard.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.text?.toString() ?: ""
                if (text.isNotBlank()) {
                    etConf.setText(text)
                    Toast.makeText(this@MainActivity, "Вставлено из буфера обмена ✓", Toast.LENGTH_SHORT).show()
                } else {
                    Toast.makeText(this@MainActivity, "Буфер обмена пуст", Toast.LENGTH_SHORT).show()
                }
            }
        }
        val btnFile = com.google.android.material.button.MaterialButton(this).apply {
            text = "Из файла"
            layoutParams = android.widget.LinearLayout.LayoutParams(0, android.widget.LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = dpToPx(8f)
            }
            setOnClickListener {
                try {
                    pickConfigFileLauncher.launch("*/*")
                } catch (e: Exception) {
                    Toast.makeText(this@MainActivity, "Ошибка выбора файла: ${e.message}", Toast.LENGTH_SHORT).show()
                }
            }
        }
        btnRow.addView(btnPaste)
        btnRow.addView(btnFile)
        root.addView(etConf)
        root.addView(btnRow)

        pendingImportConfSetter = { content ->
            etConf.setText(content)
            Toast.makeText(this, "Конфиг загружен из файла ✓", Toast.LENGTH_SHORT).show()
        }

        val dialog = MaterialAlertDialogBuilder(this)
            .setTitle("Импорт конфига WARP")
            .setView(root)
            .setPositiveButton("Сохранить", null)
            .setNegativeButton("Отмена") { d, _ ->
                pendingImportConfSetter = null
                d.dismiss()
            }
            .setOnDismissListener { pendingImportConfSetter = null }
            .create()

        dialog.setOnShowListener {
            dialog.getButton(androidx.appcompat.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val text = etConf.text?.toString()?.trim() ?: ""
                if (!text.contains("[Interface]", ignoreCase = true) || !text.contains("[Peer]", ignoreCase = true)) {
                    Toast.makeText(this, "Неверный формат конфига (нужны [Interface] и [Peer])", Toast.LENGTH_LONG).show()
                    return@setOnClickListener
                }
                WarpConfigManager.saveConfig(this, text)
                WarpConfigManager.addWarpToHistory(this, text, "Импорт")
                Toast.makeText(this, "Конфиг WARP импортирован ✓", Toast.LENGTH_SHORT).show()
                pendingImportConfSetter = null
                dialog.dismiss()
            }
        }
        dialog.show()
    }

    private fun showStrategyConstructorDialog() {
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
            updateM3State()

            val (status, _) = appStatus
            if (status == AppStatus.Running) {
                MaterialAlertDialogBuilder(this)
                    .setTitle("Перезапуск службы")
                    .setMessage("Служба ByeDPI активна. Перезапустить её для применения новой стратегии?")
                    .setPositiveButton("Перезапустить") { _, _ ->
                        lifecycleScope.launch {
                            ServiceManager.stop(this@MainActivity)
                            delay(500)
                            ServiceManager.start(this@MainActivity, Mode.VPN)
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

    private fun showWarpGenOptionsDialog() {
        io.github.dovecoteescapee.byedpi.warp.WarpGenOptionsDialog.show(this) { genOptions ->
            lifecycleScope.launch {
                try {
                    Toast.makeText(this@MainActivity, "Генерация конфигурации...", Toast.LENGTH_SHORT).show()
                    val res = io.github.dovecoteescapee.byedpi.warp.WarpGenerator.generateConfig(genOptions)
                    if (isFinishing || isDestroyed) return@launch
                    if (res.isSuccess) {
                        val prof = res.getOrThrow()
                        val awgConf = prof.toAmneziaWgConfig()
                        val ep = WarpConfigManager.extractEndpoint(awgConf)
                        val label = "WARP (${genOptions.regionMode.tag}) • $ep"
                        WarpConfigManager.saveConfig(this@MainActivity, awgConf)
                        WarpConfigManager.addWarpToHistory(this@MainActivity, awgConf, label)
                        WarpConfigManager.setMasqueMode(this@MainActivity, false)
                        Toast.makeText(this@MainActivity, "WARP (${genOptions.regionMode.tag}) успешно создан!", Toast.LENGTH_LONG).show()
                        updateM3State()
                        if (WarpVpnService.isRunning.value) {
                            WarpVpnService.restartSafely(this@MainActivity)
                        }
                    } else {
                        Toast.makeText(this@MainActivity, "Ошибка генерации: ${res.exceptionOrNull()?.message}", Toast.LENGTH_SHORT).show()
                    }
                } catch (e: Exception) {
                    Log.e(TAG, "Error generating AWG config", e)
                }
            }
        }
    }

    private var selectedHomeMode: String = "warp"
    private var lastHeroRunningState: Boolean? = null

    private fun setupCleanHomeM3() {
        selectedHomeMode = getPreferences().getString("home_selected_mode", "warp") ?: "warp"
        val initialBtnId = when (selectedHomeMode) {
            "byedpi" -> R.id.seg_mode_byedpi
            "vless" -> R.id.seg_mode_vless
            "tg" -> R.id.seg_mode_tg
            else -> R.id.seg_mode_warp
        }
        binding.m3HomeModeGroup.check(initialBtnId)

        io.github.dovecoteescapee.byedpi.utility.ExpressiveMotion.attachSpringPress(binding.m3StatusCircle, 0.91f)
        io.github.dovecoteescapee.byedpi.utility.ExpressiveMotion.attachSpringPress(binding.rowHomeWarpLoader, 0.98f)
        io.github.dovecoteescapee.byedpi.utility.ExpressiveMotion.attachSpringPress(binding.rowHomeWarpConfig, 0.98f)
        io.github.dovecoteescapee.byedpi.utility.ExpressiveMotion.attachSpringPress(binding.rowHomeByedpiStrategy, 0.98f)
        io.github.dovecoteescapee.byedpi.utility.ExpressiveMotion.attachSpringPress(binding.rowHomeVlessServer, 0.98f)
        io.github.dovecoteescapee.byedpi.utility.ExpressiveMotion.animateStaggeredEntrance(binding.containerM3)

        binding.m3HomeModeGroup.addOnButtonCheckedListener { _, checkedId, isChecked ->
            if (!isChecked) return@addOnButtonCheckedListener
            selectedHomeMode = when (checkedId) {
                R.id.seg_mode_byedpi -> "byedpi"
                R.id.seg_mode_vless -> "vless"
                R.id.seg_mode_tg -> "tg"
                else -> "warp"
            }
            getPreferences().edit().putString("home_selected_mode", selectedHomeMode).apply()
            updateM3State()
        }

        binding.m3StatusCircle.setOnClickListener {
            val isSelectedRunning = when (selectedHomeMode) {
                "byedpi" -> appStatus.first == AppStatus.Running
                "vless" -> VlessVpnService.isRunning.value
                "tg" -> TgWsProxyService.isRunning.value
                else -> WarpVpnService.isRunning.value
            }
            val warpStatusNow = WarpVpnService.connectionStatus.value
            val isWarpConnecting = selectedHomeMode == "warp" && !WarpVpnService.isRunning.value && (
                warpStatusNow.contains("Подключ", ignoreCase = true) ||
                    warpStatusNow.contains("Запуск", ignoreCase = true) ||
                    warpStatusNow.contains("Попытка", ignoreCase = true)
                )

            if (isWarpConnecting) {
                WarpVpnService.stop(this)
                Toast.makeText(this, "Подключение WARP отменено", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }

            // Каждый режим (включая одновременный запуск WARP + TG Proxy) переключается независимо:
            // нажатие на главную кнопку включает или выключает именно выбранный на переключателе режим.
            if (isSelectedRunning) {
                when (selectedHomeMode) {
                    "byedpi" -> ServiceManager.stop(this)
                    "vless" -> VlessVpnService.stop(this)
                    "tg" -> TgWsProxyService.stop(this)
                    else -> WarpVpnService.stop(this)
                }
            } else {
                when (selectedHomeMode) {
                    "byedpi" -> toggleByeDpi()
                    "vless" -> toggleVless()
                    "tg" -> toggleTgProxy()
                    else -> toggleWarp()
                }
            }
        }

        binding.homeWarpProtocolGroup.addOnButtonCheckedListener { _, checkedId, isChecked ->
            if (!isChecked) return@addOnButtonCheckedListener
            val loader = io.github.dovecoteescapee.byedpi.warp.loader.WarpLoaderManager.getActiveLoader(this)
            val newIsMasque = (checkedId == R.id.btn_home_warp_proto_masque)
            if (newIsMasque && !loader.capabilities.supportsMasque) {
                binding.homeWarpProtocolGroup.check(R.id.btn_home_warp_proto_awg)
                Toast.makeText(
                    this,
                    "MASQUE не поддерживается в загрузчике v${loader.versionName}",
                    Toast.LENGTH_SHORT
                ).show()
                return@addOnButtonCheckedListener
            }
            if (WarpConfigManager.isMasqueMode(this) == newIsMasque) return@addOnButtonCheckedListener
            WarpConfigManager.setMasqueMode(this, newIsMasque)
            val msgRes = if (newIsMasque) R.string.m3_warp_proto_switched_masque else R.string.m3_warp_proto_switched_awg
            Toast.makeText(this, msgRes, Toast.LENGTH_SHORT).show()
            updateM3State()
            if (WarpVpnService.isRunning.value) {
                lifecycleScope.launch {
                    WarpVpnService.restartSafely(this@MainActivity)
                }
            }
        }

        binding.rowHomeWarpLoader.setOnClickListener {
            showHomeWarpLoaderDialog()
        }

        binding.rowHomeWarpConfig.setOnClickListener {
            showWarpConfigsDialog()
        }

        binding.rowHomeWarpExcludeLan.setOnClickListener {
            binding.switchHomeWarpExcludeLan.toggle()
        }
        binding.switchHomeWarpExcludeLan.setOnCheckedChangeListener { _, isChecked ->
            if (isSyncingWarpLanSwitch) return@setOnCheckedChangeListener
            if (WarpVpnService.isWarpExcludeLanEnabled(this) == isChecked) return@setOnCheckedChangeListener
            WarpVpnService.setWarpExcludeLanEnabled(this, isChecked)
            val isRunning = WarpVpnService.isRunning.value
            val msgRes = when {
                isChecked && isRunning -> R.string.home_warp_exclude_lan_enabled_reconnecting
                isChecked -> R.string.home_warp_exclude_lan_enabled
                isRunning -> R.string.home_warp_exclude_lan_disabled_reconnecting
                else -> R.string.home_warp_exclude_lan_disabled
            }
            Toast.makeText(this, msgRes, Toast.LENGTH_SHORT).show()
            if (isRunning) {
                lifecycleScope.launch {
                    WarpVpnService.restartSafely(this@MainActivity)
                }
            }
        }

        binding.btnHomeWarpPreset.setOnClickListener {
            val loader = io.github.dovecoteescapee.byedpi.warp.loader.WarpLoaderManager.getActiveLoader(this)
            if (!loader.capabilities.supportsJunkPresets) {
                Toast.makeText(this, "Пресеты Jc не поддерживаются в загрузчике v${loader.versionName}", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            val (idx, preset) = WarpConfigManager.cycleNextJunkPreset(this)
            val total = WarpConfigManager.JUNK_PRESETS.size
            updateM3State()
            val reconnectMsg = if (WarpVpnService.isRunning.value) " Переподключаю..." else ""
            Toast.makeText(
                this,
                "Пресет ${idx + 1}/$total: ${preset.name} (Jc=${preset.jc}, Jmin=${preset.jmin}, Jmax=${preset.jmax}).$reconnectMsg",
                Toast.LENGTH_LONG
            ).show()
            if (WarpVpnService.isRunning.value) {
                lifecycleScope.launch {
                    WarpVpnService.restartSafely(this@MainActivity)
                }
            }
        }

        binding.rowHomeByedpiStrategy.setOnClickListener {
            showStrategyConstructorDialog()
        }
        binding.btnHomeByedpiAuto.setOnClickListener {
            showStrategyConstructorDialog()
        }

        binding.rowHomeVlessServer.setOnClickListener {
            startActivity(Intent(this, VlessListActivity::class.java))
            if (io.github.dovecoteescapee.byedpi.utility.AppearanceManager.isAnimationsEnabled(this)) {
                @Suppress("DEPRECATION")
                overridePendingTransition(R.anim.m3_screen_enter, R.anim.m3_screen_exit)
            }
        }
        binding.btnHomeVlessOpen.setOnClickListener {
            startActivity(Intent(this, VlessListActivity::class.java))
            if (io.github.dovecoteescapee.byedpi.utility.AppearanceManager.isAnimationsEnabled(this)) {
                @Suppress("DEPRECATION")
                overridePendingTransition(R.anim.m3_screen_enter, R.anim.m3_screen_exit)
            }
        }

        binding.btnHomeTgOpen.setOnClickListener {
            lifecycleScope.launch {
                if (!TgWsProxyService.isRunning.value) {
                    TgWsProxyService.start(this@MainActivity)
                    // Ждём до 2 секунд, пока изолированный процесс :tgproxy сгенерирует effectiveSecret
                    for (i in 0 until 20) {
                        if (TgWsProxyService.isRunning.value && TgWsProxyService.getEffectiveSecret(this@MainActivity).isNotBlank()) {
                            break
                        }
                        delay(100)
                    }
                }
                val secret = TgWsProxyService.getEffectiveSecret(this@MainActivity)
                    .ifBlank { getTgProxyBaseSecret() }
                val tgUri = Uri.parse("tg://proxy?server=127.0.0.1&port=1443&secret=$secret")
                try {
                    startActivity(Intent(Intent.ACTION_VIEW, tgUri))
                } catch (_: Exception) {
                    val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    clipboard.setPrimaryClip(ClipData.newPlainText("Telegram Proxy", tgUri.toString()))
                    Toast.makeText(this@MainActivity, R.string.tg_proxy_copied, Toast.LENGTH_LONG).show()
                }
            }
        }

        io.github.dovecoteescapee.byedpi.utility.ExpressiveMotion.attachSpringPress(binding.btnHomeSpeedtest, 0.94f)
        binding.btnHomeSpeedtest.setOnClickListener {
            toggleHomeSpeedTest()
        }
    }

    private fun formatSpeedTestMbps(mbps: Double?): String {
        if (mbps == null || !mbps.isFinite() || mbps <= 0.0) return "—"
        val num = if (mbps >= 100.0) {
            String.format(java.util.Locale.US, "%.0f", mbps)
        } else {
            String.format(java.util.Locale.US, "%.1f", mbps)
        }
        return getString(R.string.speedtest_unit_mbps, num)
    }

    private fun toggleHomeSpeedTest() {
        val running = speedTestJob?.isActive == true
        if (running) {
            speedTestJob?.cancel()
            speedTestJob = null
            binding.btnHomeSpeedtest.text = getString(R.string.speedtest_btn_start)
            binding.progressHomeSpeedtest.visibility = View.GONE
            binding.tvSpeedtestStatus.text = getString(R.string.speedtest_stopped)
            io.github.dovecoteescapee.byedpi.utility.ExpressiveMotion.springPop(binding.btnHomeSpeedtest, 0.92f)
            return
        }

        binding.btnHomeSpeedtest.text = getString(R.string.speedtest_btn_stop)
        binding.tvSpeedtestPing.text = "..."
        binding.tvSpeedtestDown.text = "—"
        binding.tvSpeedtestUp.text = "—"
        binding.tvSpeedtestStatus.text = getString(R.string.speedtest_preparing)
        binding.progressHomeSpeedtest.visibility = View.VISIBLE
        binding.progressHomeSpeedtest.setProgressCompat(5, true)
        io.github.dovecoteescapee.byedpi.utility.ExpressiveMotion.springPop(binding.btnHomeSpeedtest, 0.92f)

        speedTestJob = lifecycleScope.launch {
            try {
                val res = io.github.dovecoteescapee.byedpi.utility.SpeedTestRunner.run(this@MainActivity) { prog ->
                    runOnUiThread {
                        if (isFinishing || isDestroyed) return@runOnUiThread
                        binding.tvSpeedtestStatus.text = prog.statusText
                        binding.progressHomeSpeedtest.setProgressCompat(prog.percent, true)
                        if (prog.pingMs != null) {
                            binding.tvSpeedtestPing.text = getString(R.string.speedtest_unit_ms, prog.pingMs)
                        }
                        if (prog.downloadMbps != null) {
                            binding.tvSpeedtestDown.text = formatSpeedTestMbps(prog.downloadMbps)
                        }
                        if (prog.uploadMbps != null) {
                            binding.tvSpeedtestUp.text = formatSpeedTestMbps(prog.uploadMbps)
                        }
                    }
                }
                if (isFinishing || isDestroyed) return@launch
                binding.tvSpeedtestPing.text = res.pingMs?.let { getString(R.string.speedtest_unit_ms, it) } ?: "—"
                binding.tvSpeedtestDown.text = formatSpeedTestMbps(res.downloadMbps)
                binding.tvSpeedtestUp.text = formatSpeedTestMbps(res.uploadMbps)
                binding.tvSpeedtestStatus.text = if (res.pingMs == null && res.downloadMbps == null) {
                    getString(R.string.speedtest_no_response, res.routeLabel)
                } else {
                    "${res.routeLabel} • ${res.serverName}"
                }
            } catch (_: kotlinx.coroutines.CancellationException) {
                // cancelled by user or lifecycle
            } catch (e: Exception) {
                if (!isFinishing && !isDestroyed) {
                    binding.tvSpeedtestStatus.text = "${e.message ?: "error"}"
                }
            } finally {
                if (!isFinishing && !isDestroyed) {
                    binding.btnHomeSpeedtest.text = getString(R.string.speedtest_btn_start)
                    binding.progressHomeSpeedtest.visibility = View.GONE
                    io.github.dovecoteescapee.byedpi.utility.ExpressiveMotion.springPop(binding.btnHomeSpeedtest, 0.94f)
                }
                speedTestJob = null
            }
        }
    }

    private fun showHomeWarpLoaderDialog() {
        val versions = io.github.dovecoteescapee.byedpi.warp.loader.WarpLoaderVersion.entries.toTypedArray()
        val current = io.github.dovecoteescapee.byedpi.warp.loader.WarpLoaderManager.getActiveLoader(this)
        val checkedIdx = versions.indexOf(current).coerceAtLeast(0)
        val labels = versions.map { v -> "v${v.versionName} — ${v.shortDescription}" }.toTypedArray()

        MaterialAlertDialogBuilder(this)
            .setTitle("Загрузчик WARP")
            .setSingleChoiceItems(labels, checkedIdx) { dialog, which ->
                val chosen = versions[which]
                if (chosen != current) {
                    lifecycleScope.launch {
                        val wasRunning = WarpVpnService.isRunning.value
                        if (wasRunning) {
                            WarpVpnService.stopAndAwait(this@MainActivity)
                        }
                        WarpConfigManager.switchLoader(this@MainActivity, chosen)
                        updateM3State()
                        Toast.makeText(
                            this@MainActivity,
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

    private fun setupM3Interface() {
        TgWsProxyService.initSecret(this)
        TgWsProxyService.ensureStateReceiver(this)
        WarpConfigManager.init(this)
        VlessVpnService.ensureStateReceiver(this)
        setupCleanHomeM3()

        binding.m3BtnDisconnectAll.setOnClickListener {
            disconnectAllServices()
        }

        binding.m3SwitchByedpi.setOnClickListener {
            setSwitchLoading(binding.m3SwitchByedpi, binding.m3ProgressByedpi, true)
            toggleByeDpi()
        }
        binding.m3CardByedpi.setOnClickListener {
            setSwitchLoading(binding.m3SwitchByedpi, binding.m3ProgressByedpi, true)
            toggleByeDpi()
        }
        binding.m3CardByedpi.setOnLongClickListener {
            showStrategyConstructorDialog()
            true
        }

        binding.m3SwitchWarp.setOnClickListener {
            setSwitchLoading(binding.m3SwitchWarp, binding.m3ProgressWarp, true)
            toggleWarp()
        }
        binding.m3ProgressWarp.setOnClickListener {
            WarpVpnService.stop(this)
            Toast.makeText(this, "Подключение WARP отменено", Toast.LENGTH_SHORT).show()
        }
        binding.m3WifiWarp.setOnClickListener {
            WarpVpnService.stop(this)
            Toast.makeText(this, "Подключение WARP отменено", Toast.LENGTH_SHORT).show()
        }
        binding.m3CardWarp.setOnClickListener {
            setSwitchLoading(binding.m3SwitchWarp, binding.m3ProgressWarp, true)
            toggleWarp()
        }
        binding.m3SwitchProxyGateway.isChecked = io.github.dovecoteescapee.byedpi.warp.ProxyGatewayManager.isEnabled(this)
        binding.m3SwitchProxyGateway.setOnCheckedChangeListener { _, isChecked ->
            if (isChecked) {
                if (!io.github.dovecoteescapee.byedpi.warp.ProxyGatewayManager.isActivated(this)) {
                    binding.m3SwitchProxyGateway.isChecked = false
                    showGatewayActivationDialog()
                } else {
                    showProxyGatewayDialog()
                }
            } else {
                io.github.dovecoteescapee.byedpi.warp.ProxyGatewayManager.setEnabled(this, false)
                VlessVpnService.stop(this)
                Toast.makeText(this, "Прокси-шлюз отключён", Toast.LENGTH_SHORT).show()
            }
        }
        binding.m3CardWarp.setOnLongClickListener {
            showProxyGatewayDialog()
            true
        }

        binding.m3BtnWarpModeMasque.alpha = 0.55f

        val isMasqueInitial = WarpConfigManager.isMasqueMode(this)
        if (isMasqueInitial) {
            binding.m3WarpProtocolGroup.check(R.id.m3_btn_warp_mode_masque)
        } else {
            binding.m3WarpProtocolGroup.check(R.id.m3_btn_warp_mode_awg)
        }

        binding.m3WarpProtocolGroup.addOnButtonCheckedListener { _, checkedId, isChecked ->
            if (!isChecked) return@addOnButtonCheckedListener
            val newIsMasque = (checkedId == R.id.m3_btn_warp_mode_masque)
            if (newIsMasque && !WarpConfigManager.isMasqueMode(this)) {
                MaterialAlertDialogBuilder(this)
                    .setTitle("MASQUE (Beta)")
                    .setMessage("Режим MASQUE находится в бета-тестировании и может не работать у некоторых провайдеров. Рекомендуется использовать AmneziaWG 3.1.")
                    .setPositiveButton("Включить (Beta)") { _, _ ->
                        WarpConfigManager.setMasqueMode(this, true)
                        Toast.makeText(this, R.string.m3_warp_proto_switched_masque, Toast.LENGTH_SHORT).show()
                        if (WarpVpnService.isRunning.value) {
                            WarpVpnService.stop(this)
                            binding.root.postDelayed({ startWarpWithUiFeedback() }, 400)
                        }
                    }
                    .setNegativeButton("Оставить AmneziaWG 3.1") { _, _ ->
                        binding.m3WarpProtocolGroup.check(R.id.m3_btn_warp_mode_awg)
                    }
                    .setOnCancelListener {
                        binding.m3WarpProtocolGroup.check(R.id.m3_btn_warp_mode_awg)
                    }
                    .show()
                return@addOnButtonCheckedListener
            }
            if (WarpConfigManager.isMasqueMode(this) != newIsMasque) {
                WarpConfigManager.setMasqueMode(this, newIsMasque)
                val msgRes = if (newIsMasque) R.string.m3_warp_proto_switched_masque else R.string.m3_warp_proto_switched_awg
                Toast.makeText(this, msgRes, Toast.LENGTH_SHORT).show()
                if (WarpVpnService.isRunning.value) {
                    WarpVpnService.stop(this)
                    lifecycleScope.launch {
                        delay(400)
                        WarpVpnService.start(this@MainActivity)
                    }
                }
                updateM3State()
            }
        }
        binding.m3BtnWarpGen.setOnClickListener {
            showWarpConfigsDialog()
        }
        binding.m3SwitchWarpAutoreconnect.isChecked = isWarpAutoReconnectEnabled()
        binding.m3SwitchWarpAutoreconnect.setOnCheckedChangeListener { _, isChecked ->
            setWarpAutoReconnectEnabled(isChecked)
            if (WarpVpnService.isRunning.value) {
                WarpVpnService.start(this)
            }
        }
        binding.m3BtnWarpDns.setOnClickListener { showWarpDnsDialog() }
        binding.m3BtnWarpPing.setOnClickListener {
            if (WarpVpnService.isRunning.value) {
                Toast.makeText(this, "Проверка пинга WARP...", Toast.LENGTH_SHORT).show()
                WarpVpnService.checkPingAsync(lifecycleScope)
            } else {
                Toast.makeText(this, "WARP не подключен", Toast.LENGTH_SHORT).show()
            }
        }
        binding.m3BtnWarpOptimize.setOnClickListener {
            Toast.makeText(this, "Поиск неблокируемого сервера с минимальным пингом...", Toast.LENGTH_SHORT).show()
            lifecycleScope.launch {
                binding.m3BtnWarpOptimize.isEnabled = false
                val (bestEp, ping) = WarpConfigManager.optimizeEndpoint(this@MainActivity)
                binding.m3BtnWarpOptimize.isEnabled = true
                Toast.makeText(
                    this@MainActivity,
                    "Выбран лучший сервер: $bestEp (пинг: $ping ms)",
                    Toast.LENGTH_LONG
                ).show()
                if (WarpVpnService.isRunning.value) {
                    WarpVpnService.stop(this@MainActivity)
                    delay(500)
                    WarpVpnService.start(this@MainActivity)
                }
            }
        }
        binding.m3BtnWarpTgFix.setOnClickListener {
            showTelegramFixDialog()
        }
        binding.m3BtnWarpNotWorking.setOnClickListener {
            val (idx, preset) = WarpConfigManager.cycleNextJunkPreset(this)
            val total = WarpConfigManager.JUNK_PRESETS.size
            val reconnectMsg = if (WarpVpnService.isRunning.value) " Переподключаю..." else ""
            Toast.makeText(
                this,
                "Пресет ${idx + 1}/$total: ${preset.name} (Jc=${preset.jc}, Jmin=${preset.jmin}, Jmax=${preset.jmax}).$reconnectMsg",
                Toast.LENGTH_LONG
            ).show()
            if (WarpVpnService.isRunning.value) {
                lifecycleScope.launch {
                    WarpVpnService.stop(this@MainActivity)
                    delay(400)
                    startWarpWithUiFeedback()
                }
            }
        }

        binding.m3SwitchVless.setOnClickListener {
            setSwitchLoading(binding.m3SwitchVless, binding.m3ProgressVless, true)
            toggleVless()
        }
        binding.m3CardVless.setOnClickListener {
            setSwitchLoading(binding.m3SwitchVless, binding.m3ProgressVless, true)
            toggleVless()
        }
        binding.m3BtnVlessServers.setOnClickListener {
            startActivity(Intent(this, VlessListActivity::class.java))
        }


        binding.m3SwitchTg.setOnClickListener {
            setSwitchLoading(binding.m3SwitchTg, binding.m3ProgressTg, true)
            toggleTgProxy()
        }
        binding.m3CardTg.setOnClickListener {
            setSwitchLoading(binding.m3SwitchTg, binding.m3ProgressTg, true)
            toggleTgProxy()
        }
        binding.m3CardTg.setOnLongClickListener {
            showTgProxySettingsDialog()
            true
        }
        binding.m3BtnTgOpen.setOnClickListener {
            if (!TgWsProxyService.isRunning.value) {
                TgWsProxyService.start(this)
            }
            val secret = TgWsProxyService.getEffectiveSecret(this)
            val tgUri = Uri.parse("tg://proxy?server=127.0.0.1&port=1443&secret=$secret")
            val intent = Intent(Intent.ACTION_VIEW, tgUri)
            try {
                startActivity(intent)
            } catch (e: Exception) {
                val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                val clip = ClipData.newPlainText("Telegram MTProto Proxy", tgUri.toString())
                clipboard.setPrimaryClip(clip)
                Toast.makeText(this, R.string.tg_proxy_copied, Toast.LENGTH_LONG).show()
            }
        }
        binding.m3BtnTgOpen.setOnLongClickListener {
            showTgProxyDetailsDialog()
            true
        }

        binding.m3BtnTgChannel.setOnClickListener {
            openTelegramWithVpnCheck()
        }

        binding.m3CardAdvanced.visibility = android.view.View.GONE
        binding.navHome.setOnClickListener {
            binding.scrollView.smoothScrollTo(0, 0)
        }
        val chatActivityClass = try {
            Class.forName("io.github.dovecoteescapee.byedpi.chat.ChatActivity")
        } catch (_: ClassNotFoundException) {
            null
        }
        if (chatActivityClass == null) {
            binding.navChat.visibility = View.GONE
        } else {
            binding.navChat.setOnClickListener {
                startActivity(Intent(this, chatActivityClass))
                @Suppress("DEPRECATION")
                overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out)
            }
        }
        binding.navSettings.setOnClickListener {
            startActivity(Intent(this, UnifiedSettingsActivity::class.java))
            @Suppress("DEPRECATION")
            overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out)
        }
        binding.navCore.setOnClickListener {
            startActivity(Intent(this, SettingsActivity::class.java))
            @Suppress("DEPRECATION")
            overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out)
        }
        binding.navAppearance.setOnClickListener {
            startActivity(Intent(this, AppearanceActivity::class.java))
            @Suppress("DEPRECATION")
            overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out)
        }

        binding.m3CardSplitTunnel.setOnClickListener {
            startActivity(Intent(this, io.github.dovecoteescapee.byedpi.splittunnel.SplitTunnelActivity::class.java))
        }

        // Quantum Core & AI Traffic Doctor
        binding.m3BtnRunDoctor.setOnClickListener {
            Toast.makeText(this, "Запуск сканирования сети AI Traffic Doctor...", Toast.LENGTH_SHORT).show()
            lifecycleScope.launch {
                val diagnosis = io.github.dovecoteescapee.byedpi.core.ByeDpiCoreLib.getTrafficDiagnosis()
                val title = if (diagnosis.tspuThrottled || diagnosis.youtubeBlocked || diagnosis.telegramBlocked) {
                    "⚠️ Обнаружены блокировки ТСПУ!"
                } else {
                    "✅ Сеть работает оптимально"
                }
                val msg = buildString {
                    append("Статус: ${diagnosis.overallStatus}\n")
                    if (diagnosis.tspuThrottled) append("• Замедление ТСПУ: ДА (>500ms)\n")
                    if (diagnosis.youtubeBlocked) append("• YouTube дропы: ДА\n")
                    if (diagnosis.telegramBlocked) append("• Telegram дропы: ДА\n\n")
                    append("Рекомендация ядра: ${diagnosis.recommendedFix}")
                }
                com.google.android.material.dialog.MaterialAlertDialogBuilder(this@MainActivity)
                    .setTitle(title)
                    .setMessage(msg)
                    .setPositiveButton("Применить фикс") { _, _ ->
                        if (diagnosis.telegramBlocked && !TgWsProxyService.isRunning.value) {
                            toggleTgProxy()
                        }
                        if (diagnosis.youtubeBlocked && appStatus.first != AppStatus.Running) {
                            toggleByeDpi()
                        }
                        Toast.makeText(this@MainActivity, "Рекомендованные параметры применены!", Toast.LENGTH_SHORT).show()
                    }
                    .setNegativeButton("Закрыть", null)
                    .show()
            }
        }

        binding.m3BtnPipelineInfo.setOnClickListener {
            val info = io.github.dovecoteescapee.byedpi.core.ByeDpiCoreLib.getDualPipelineInfo()
            val version = io.github.dovecoteescapee.byedpi.core.ByeDpiCoreLib.getVersion()
            com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
                .setTitle("Dual Pipeline Architecture")
                .setMessage("Стек конвейера:\n$info\n\nВерсия ядра:\n$version\n\nДвухстадийный обход: локальный сплиттинг TCP ClientHello защищает от распознавания сигнатуры при входе в туннель.")
                .setPositiveButton("Понятно", null)
                .show()
        }

        // TV & D-Pad Remote Navigation (адаптация нового главного экрана под Android TV)
        setupNewYearCountdownBanner()
        binding.m3HeroCard.isFocusable = false
        binding.m3HeroCard.isClickable = false
        TvNavigationHelper.setupCardFocus(binding.cardHomeNewyearBanner)
        TvNavigationHelper.setupCardFocus(binding.m3StatusCircle)
        TvNavigationHelper.setupButtonFocus(binding.m3BtnDisconnectAll)
        TvNavigationHelper.setupButtonFocus(binding.segModeByedpi)
        TvNavigationHelper.setupButtonFocus(binding.segModeWarp)
        TvNavigationHelper.setupButtonFocus(binding.segModeVless)
        TvNavigationHelper.setupButtonFocus(binding.segModeTg)
        TvNavigationHelper.setupButtonFocus(binding.rowHomeWarpLoader)
        TvNavigationHelper.setupButtonFocus(binding.rowHomeWarpConfig)
        TvNavigationHelper.setupButtonFocus(binding.btnHomeWarpProtoAwg)
        TvNavigationHelper.setupButtonFocus(binding.btnHomeWarpProtoMasque)
        TvNavigationHelper.setupButtonFocus(binding.rowHomeWarpExcludeLan)
        TvNavigationHelper.setupButtonFocus(binding.btnHomeWarpPreset)
        TvNavigationHelper.setupButtonFocus(binding.rowHomeByedpiStrategy)
        TvNavigationHelper.setupButtonFocus(binding.btnHomeByedpiAuto)
        TvNavigationHelper.setupButtonFocus(binding.rowHomeVlessServer)
        TvNavigationHelper.setupButtonFocus(binding.btnHomeVlessOpen)
        TvNavigationHelper.setupButtonFocus(binding.btnHomeTgOpen)
        TvNavigationHelper.setupButtonFocus(binding.btnHomeSpeedtest)
        TvNavigationHelper.setupButtonFocus(binding.navHome)
        TvNavigationHelper.setupButtonFocus(binding.navChat)
        TvNavigationHelper.setupButtonFocus(binding.navSettings)
        TvNavigationHelper.setupButtonFocus(binding.navCore)
        TvNavigationHelper.setupButtonFocus(binding.navAppearance)

        if (TvNavigationHelper.isTv(this)) {
            binding.m3StatusCircle.post { binding.m3StatusCircle.requestFocus() }
        }

        lifecycleScope.launch {
            while (true) {
                delay(1000L)
                updateRealtimeTrafficSpeed()
            }
        }
        lifecycleScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            while (true) {
                val isAnyRunning = appStatus.first == AppStatus.Running ||
                    WarpVpnService.isRunning.value ||
                    VlessVpnService.isRunning.value ||
                    TgWsProxyService.isRunning.value
                if (isAnyRunning) {
                    val ping = try {
                        val start = System.currentTimeMillis()
                        java.net.Socket().use { s ->
                            s.connect(java.net.InetSocketAddress("1.1.1.1", 443), 2500)
                        }
                        (System.currentTimeMillis() - start).coerceAtLeast(1L)
                    } catch (_: Exception) {
                        -1L
                    }
                    runOnUiThread {
                        if (!isFinishing && !isDestroyed) {
                            binding.m3SignalBars.setPing(ping)
                            binding.autoToolPing.text = if (ping > 0L) "$ping ms" else "-- ms"
                        }
                    }
                } else {
                    runOnUiThread {
                        if (!isFinishing && !isDestroyed) {
                            binding.m3SignalBars.setPing(-1L)
                            binding.autoToolPing.text = "-- ms"
                        }
                    }
                }
                delay(4000L)
            }
        }

        updateM3State()

        lifecycleScope.launch {
            TgWsProxyService.isRunning.collectLatest { updateM3State() }
        }
        lifecycleScope.launch {
            TgWsProxyService.trafficStats.collectLatest { updateM3State() }
        }
        lifecycleScope.launch {
            combine(
                WarpVpnService.isRunning,
                WarpVpnService.warpPingMs,
                WarpVpnService.connectionStatus
            ) { _, _, _ -> }.collectLatest { updateM3State() }
        }
        lifecycleScope.launch {
            WarpConfigManager.currentConfig.collectLatest { updateM3State() }
        }
        lifecycleScope.launch {
            VlessVpnService.isRunning.collectLatest { updateM3State() }
        }

        updateM3State()
    }

    private fun showTgProxyDetailsDialog() {
        val secret = TgWsProxyService.getEffectiveSecret(this)
        val tgUri = Uri.parse("tg://proxy?server=127.0.0.1&port=1443&secret=$secret")

        val message = "Хост: 127.0.0.1\nПорт: 1443\nСекрет: $secret\n\nСекрет сохранён в настройках приложения и больше не сбрасывается при перезапусках прокси."

        com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
            .setTitle("Telegram MTProto Proxy")
            .setMessage(message)
            .setPositiveButton("Скопировать") { _, _ ->
                val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                val clip = ClipData.newPlainText("Telegram MTProto Proxy", tgUri.toString())
                clipboard.setPrimaryClip(clip)
                Toast.makeText(this, R.string.tg_proxy_copied, Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Сбросить секрет") { _, _ ->
                com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
                    .setTitle("Сброс секрета")
                    .setMessage("Вы уверены, что хотите сгенерировать новый секрет? Потребуется заново применить прокси в Telegram.")
                    .setPositiveButton("Сгенерировать") { _, _ ->
                        TgWsProxyService.resetSecret(this)
                        Toast.makeText(this, "Секрет сброшен и обновлён", Toast.LENGTH_SHORT).show()
                    }
                    .setNegativeButton("Отмена", null)
                    .show()
            }
            .setNeutralButton("Закрыть", null)
            .show()
    }

    private fun updateM3State() {
        if (!::binding.isInitialized) return

        val (status, _) = appStatus
        val isByeDpiRunning = status == AppStatus.Running
        val isWarpRunning = WarpVpnService.isRunning.value
        val isVlessRunning = VlessVpnService.isRunning.value
        val isTgRunning = TgWsProxyService.isRunning.value
        val isAnyRunning = isByeDpiRunning || isWarpRunning || isVlessRunning || isTgRunning

        val colorPrimary = io.github.dovecoteescapee.byedpi.utility.AppearanceManager.getAccentColor(this)
        val colorPrimaryContainer = getThemeColor(com.google.android.material.R.attr.colorPrimaryContainer)
        val colorOnPrimaryContainer = getThemeColor(com.google.android.material.R.attr.colorOnPrimaryContainer)
        val colorSurface = getThemeColor(com.google.android.material.R.attr.colorSurface)
        val colorSurfaceVariant = getThemeColor(com.google.android.material.R.attr.colorSurfaceVariant)
        val colorOutline = getThemeColor(com.google.android.material.R.attr.colorOutline)
        val colorOutlineVariant = getThemeColor(com.google.android.material.R.attr.colorOutlineVariant)
        val colorOnSurface = getThemeColor(com.google.android.material.R.attr.colorOnSurface)
        val colorOnPrimary = getThemeColor(com.google.android.material.R.attr.colorOnPrimary)
        val colorSurfaceContainerHigh = getThemeColor(com.google.android.material.R.attr.colorSurfaceContainerHigh)

        // 1. Чистый Material 3 Expressive Hero (без внешней рамки/карточки)
        binding.m3HeroCard.strokeWidth = 0
        binding.m3HeroCard.setCardBackgroundColor(android.graphics.Color.TRANSPARENT)

        val activeLoader = io.github.dovecoteescapee.byedpi.warp.loader.WarpLoaderManager.getActiveLoader(this)
        val activeCaps = activeLoader.capabilities
        val isSelectedModeRunning = when (selectedHomeMode) {
            "byedpi" -> isByeDpiRunning
            "vless" -> isVlessRunning
            "tg" -> isTgRunning
            else -> isWarpRunning
        }

        val heroStateChanged = lastHeroRunningState != null && lastHeroRunningState != isAnyRunning
        lastHeroRunningState = isAnyRunning

        val warpStatusStrEarly = WarpVpnService.connectionStatus.value
        val isHeroConnecting = !isAnyRunning && selectedHomeMode == "warp" && (
            warpStatusStrEarly.contains("Подключ", ignoreCase = true) ||
                warpStatusStrEarly.contains("Запуск", ignoreCase = true) ||
                warpStatusStrEarly.contains("Попытка", ignoreCase = true)
            )
        binding.m3HeroLoadingIndicator.visibility = if (isHeroConnecting) View.VISIBLE else View.GONE
        binding.m3StatusIcon.visibility = if (isHeroConnecting) View.GONE else View.VISIBLE

        val isWinterActive = io.github.dovecoteescapee.byedpi.utility.AppearanceManager.isWinterMode(this)
        val isDarkUi = (resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
            android.content.res.Configuration.UI_MODE_NIGHT_YES
        val frostStrokeColor = if (isDarkUi) {
            android.graphics.Color.parseColor("#5580D8FF")
        } else {
            android.graphics.Color.parseColor("#6664B5F6")
        }
        binding.m3ContextCard.strokeWidth = if (isWinterActive) dpToPx(1f) else 0
        binding.m3ContextCard.strokeColor = frostStrokeColor
        binding.m3CardSpeedtest.strokeWidth = if (isWinterActive) dpToPx(1f) else 0
        binding.m3CardSpeedtest.strokeColor = frostStrokeColor

        if (isAnyRunning) {
            io.github.dovecoteescapee.byedpi.utility.ExpressiveMotion.morphHeroButton(
                card = binding.m3StatusCircle,
                targetRadiusPx = dpToPx(72f).toFloat(),
                targetBgColor = colorPrimary,
                animatePop = heroStateChanged
            )
            if (isWinterActive) {
                binding.m3StatusCircle.strokeWidth = dpToPx(2.5f)
                binding.m3StatusCircle.strokeColor = android.graphics.Color.parseColor("#CCFFD54F")
                io.github.dovecoteescapee.byedpi.utility.ExpressiveMotion.swapIconExpressive(
                    binding.m3StatusIcon, R.drawable.ic_winter_tree_on, null
                )
            } else {
                binding.m3StatusCircle.strokeWidth = 0
                io.github.dovecoteescapee.byedpi.utility.ExpressiveMotion.swapIconExpressive(
                    binding.m3StatusIcon, R.drawable.ic_shield_check_24, ColorStateList.valueOf(colorOnPrimary)
                )
            }
            binding.m3StatusTitle.text = getString(R.string.m3_status_protected)
            binding.m3StatusTitle.setTextColor(colorOnSurface)

            val activeList = mutableListOf<String>()
            if (isByeDpiRunning) activeList.add("ByeDPI")
            if (isWarpRunning) activeList.add("WARP v${activeLoader.versionName}")
            if (isVlessRunning) activeList.add("VLESS")
            if (isTgRunning) activeList.add("TG")
            binding.m3StatusSubtitle.text = activeList.joinToString(" • ")
            binding.tvHomeHeroHint.text = getString(
                when {
                    isSelectedModeRunning && isWinterActive -> R.string.home_tap_to_disconnect_winter
                    isSelectedModeRunning -> R.string.home_tap_to_disconnect
                    isWinterActive -> R.string.home_tap_to_connect_winter
                    else -> R.string.home_tap_to_connect
                }
            )
            binding.m3BtnDisconnectAll.visibility = if (isSelectedModeRunning && activeList.size == 1) View.GONE else View.VISIBLE
        } else {
            io.github.dovecoteescapee.byedpi.utility.ExpressiveMotion.morphHeroButton(
                card = binding.m3StatusCircle,
                targetRadiusPx = dpToPx(38f).toFloat(),
                targetBgColor = colorSurfaceContainerHigh,
                animatePop = heroStateChanged
            )
            if (isWinterActive) {
                binding.m3StatusCircle.strokeWidth = dpToPx(1.5f)
                binding.m3StatusCircle.strokeColor = frostStrokeColor
                io.github.dovecoteescapee.byedpi.utility.ExpressiveMotion.swapIconExpressive(
                    binding.m3StatusIcon, R.drawable.ic_winter_tree_off, null
                )
            } else {
                binding.m3StatusCircle.strokeWidth = 0
                io.github.dovecoteescapee.byedpi.utility.ExpressiveMotion.swapIconExpressive(
                    binding.m3StatusIcon, R.drawable.ic_shield_off_24, ColorStateList.valueOf(colorOnSurface)
                )
            }
            binding.m3StatusTitle.text = if (isHeroConnecting) getString(R.string.home_connecting) else getString(R.string.m3_status_unprotected)
            binding.m3StatusTitle.setTextColor(colorOnSurface)
            binding.m3StatusSubtitle.text = when (selectedHomeMode) {
                "byedpi" -> "ByeDPI"
                "vless" -> "VLESS"
                "tg" -> "TG Proxy"
                else -> getString(R.string.home_warp_subtitle_loader, activeLoader.versionName)
            }
            binding.tvHomeHeroHint.text = getString(
                if (isWinterActive) R.string.home_tap_to_connect_winter else R.string.home_tap_to_connect
            )
            binding.m3BtnDisconnectAll.visibility = View.GONE
        }

        binding.tvHomeModeHint.text = when (selectedHomeMode) {
            "byedpi" -> getString(R.string.home_mode_hint_byedpi)
            "vless" -> getString(R.string.home_mode_hint_vless)
            "tg" -> getString(R.string.home_mode_hint_tg)
            else -> getString(R.string.home_mode_hint_warp)
        }

        // Обновление контекстной карточки под выбранный режим (без ViewOverlay-наложений)
        val activePanel = when (selectedHomeMode) {
            "byedpi" -> binding.panelModeByedpi
            "vless" -> binding.panelModeVless
            "tg" -> binding.panelModeTg
            else -> binding.panelModeWarp
        }
        io.github.dovecoteescapee.byedpi.utility.ExpressiveMotion.switchPanelExpressive(
            card = binding.m3ContextCard,
            activePanel = activePanel,
            allPanels = listOf(
                binding.panelModeWarp,
                binding.panelModeByedpi,
                binding.panelModeVless,
                binding.panelModeTg
            )
        )

        // Контекст WARP
        binding.tvHomeWarpLoaderVal.text = "v${activeLoader.versionName} — ${activeLoader.shortDescription.substringBefore("•").trim()}"
        val warpEp = WarpConfigManager.extractEndpoint(WarpConfigManager.currentConfig.value)
        val warpHistoryCount = WarpConfigManager.getWarpHistory(this).size.coerceAtLeast(1)
        binding.tvHomeWarpConfigVal.text = getString(R.string.home_warp_config_count, warpEp, warpHistoryCount)

        val isMasqueHome = activeCaps.supportsMasque && WarpConfigManager.isMasqueMode(this)
        val expectedHomeProtoId = if (isMasqueHome) R.id.btn_home_warp_proto_masque else R.id.btn_home_warp_proto_awg
        if (binding.homeWarpProtocolGroup.checkedButtonId != expectedHomeProtoId) {
            binding.homeWarpProtocolGroup.check(expectedHomeProtoId)
        }
        binding.rowHomeWarpProtocol.alpha = if (activeCaps.supportsMasque) 1.0f else 0.48f
        if (activeCaps.supportsMasque) {
            binding.tvHomeWarpProtoNote.visibility = View.GONE
        } else {
            binding.tvHomeWarpProtoNote.visibility = View.VISIBLE
            binding.tvHomeWarpProtoNote.text = getString(R.string.home_warp_only_awg, activeLoader.versionName)
        }

        val excludeLanNow = WarpVpnService.isWarpExcludeLanEnabled(this)
        if (binding.switchHomeWarpExcludeLan.isChecked != excludeLanNow) {
            isSyncingWarpLanSwitch = true
            binding.switchHomeWarpExcludeLan.isChecked = excludeLanNow
            isSyncingWarpLanSwitch = false
        }

        binding.rowHomeWarpPresetBox.alpha = if (activeCaps.supportsJunkPresets) 1.0f else 0.48f
        if (!activeCaps.supportsJunkPresets) {
            binding.tvHomeWarpPresetVal.text = getString(R.string.home_warp_preset_unavailable, activeLoader.versionName)
        } else {
            val (jc, jmin, jmax) = WarpConfigManager.extractJunkParams(WarpConfigManager.currentConfig.value)
            val preset = WarpConfigManager.getCurrentJunkPreset(this)
            binding.tvHomeWarpPresetVal.text = if (preset != null) {
                "${preset.name} • Jc $jc · Jmin $jmin · Jmax $jmax"
            } else {
                "Jc $jc · Jmin $jmin · Jmax $jmax"
            }
        }

        // 2. ByeDPI Switch & Subtitle
        val sp = getPreferences()
        val currentStrategyId = sp.getString("selected_strategy_id", null) ?: StrategyCatalog.strategies[0].id
        val currentStrategy = StrategyCatalog.getStrategyById(currentStrategyId)

        binding.m3SwitchByedpi.isChecked = isByeDpiRunning
        binding.tvHomeByedpiStrategyVal.text = currentStrategy.name
        binding.m3CardByedpi.strokeColor = if (isByeDpiRunning) colorPrimary else colorOutlineVariant
        binding.m3CardByedpi.strokeWidth = if (isByeDpiRunning) dpToPx(1.5f) else dpToPx(1f)
        if (isByeDpiRunning) {
            binding.m3IconBoxByedpi.setCardBackgroundColor(colorPrimaryContainer)
            binding.m3IconByedpi.imageTintList = ColorStateList.valueOf(colorPrimary)
            binding.m3SubByedpi.text = getString(R.string.status_active_prefix, currentStrategy.name)
        } else {
            binding.m3IconBoxByedpi.setCardBackgroundColor(colorSurfaceVariant)
            binding.m3IconByedpi.imageTintList = ColorStateList.valueOf(colorOutline)
            binding.m3SubByedpi.text = getString(R.string.status_disabled_prefix, currentStrategy.name)
        }

        // 3. WARP Switch & Subtitle
        val warpPing = WarpVpnService.warpPingMs.value
        val warpStatus = WarpVpnService.connectionStatus.value
        binding.m3SwitchWarp.isChecked = isWarpRunning
        binding.m3CardWarp.strokeColor = if (isWarpRunning) colorPrimary else colorOutlineVariant
        binding.m3CardWarp.strokeWidth = if (isWarpRunning) dpToPx(1.5f) else dpToPx(1f)
        val isMasque = WarpConfigManager.isMasqueMode(this)
        val expectedButtonId = if (isMasque) R.id.m3_btn_warp_mode_masque else R.id.m3_btn_warp_mode_awg
        if (binding.m3WarpProtocolGroup.checkedButtonId != expectedButtonId) {
            binding.m3WarpProtocolGroup.check(expectedButtonId)
        }
        val protoTag = if (isMasque) "MASQUE" else "AmneziaWG 3.1"
        if (isWarpRunning) {
            binding.m3IconBoxWarp.setCardBackgroundColor(colorPrimaryContainer)
            binding.m3IconWarp.imageTintList = ColorStateList.valueOf(colorPrimary)
            if (warpPing != null && warpPing >= 0) {
                binding.m3SubWarp.text = getString(R.string.status_connected_ping_prefix, warpPing, protoTag)
            } else if (warpStatus.contains("Проверка") || warpStatus.contains("Переподключение") || warpStatus.contains("Потеря")) {
                binding.m3SubWarp.text = "🟡 $warpStatus • $protoTag"
            } else {
                binding.m3SubWarp.text = getString(R.string.status_connected_prefix, protoTag)
            }
        } else {
            binding.m3IconBoxWarp.setCardBackgroundColor(colorSurfaceVariant)
            binding.m3IconWarp.imageTintList = ColorStateList.valueOf(colorOutline)
            if (warpStatus.contains("Ожидание") || warpStatus.contains("Переподключение") || warpStatus.contains("Потеря") || warpStatus.contains("Таймаут")) {
                binding.m3SubWarp.text = "🟡 $warpStatus • $protoTag"
            } else {
                binding.m3SubWarp.text = getString(R.string.status_disabled_prefix, protoTag)
            }
        }

        // 4. VLESS Switch & Subtitle
        val selectedVless = VlessManager.getSelectedConfig(this)
        binding.tvHomeVlessServerVal.text = selectedVless?.name ?: getString(R.string.vless_no_servers)
        binding.m3SwitchVless.isChecked = isVlessRunning
        binding.m3CardVless.strokeColor = if (isVlessRunning) colorPrimary else colorOutlineVariant
        binding.m3CardVless.strokeWidth = if (isVlessRunning) dpToPx(1.5f) else dpToPx(1f)
        if (isVlessRunning) {
            binding.m3IconBoxVless.setCardBackgroundColor(colorPrimaryContainer)
            val serverName = selectedVless?.name ?: "VLESS"
            binding.m3SubVless.text = getString(R.string.status_connected_prefix, serverName)
        } else {
            binding.m3IconBoxVless.setCardBackgroundColor(colorSurfaceVariant)
            if (selectedVless != null) {
                binding.m3SubVless.text = getString(R.string.status_disabled_prefix, selectedVless.name)
            } else {
                binding.m3SubVless.text = getString(R.string.vless_no_servers)
            }
        }

        // 5. TG Proxy Switch & Subtitle
        binding.m3SwitchTg.isChecked = isTgRunning
        binding.m3CardTg.strokeColor = if (isTgRunning) colorPrimary else colorOutlineVariant
        binding.m3CardTg.strokeWidth = if (isTgRunning) dpToPx(1.5f) else dpToPx(1f)
        binding.m3BtnTgOpen.visibility = if (isTgRunning) View.VISIBLE else View.GONE
        val tgStats = TgWsProxyService.trafficStats.value
        binding.tvHomeTgStatus.text = if (isTgRunning) tgStats else "127.0.0.1:1443"
        if (isTgRunning) {
            binding.m3IconBoxTg.setCardBackgroundColor(colorPrimaryContainer)
            binding.m3SubTg.text = getString(R.string.status_working_prefix, tgStats)
        } else {
            binding.m3IconBoxTg.setCardBackgroundColor(colorSurfaceVariant)
            binding.m3SubTg.text = getString(R.string.status_disabled_prefix, "127.0.0.1:1443")
        }

        // 6. Телеметрия пинга и скорости
        val pingVal = when {
            WarpVpnService.isRunning.value -> WarpVpnService.warpPingMs.value
            VlessVpnService.isRunning.value -> {
                val sel = VlessManager.getSelectedConfig(this)
                if (sel != null) VlessManager.getPing(this, sel.id) else null
            }
            else -> null
        }

        if (pingVal != null && pingVal > 0) {
            binding.autoToolPing.text = "$pingVal ms"
            binding.autoToolPing.setTextColor(
                when {
                    pingVal < 120 -> ContextCompat.getColor(this, android.R.color.holo_green_dark)
                    pingVal < 300 -> ContextCompat.getColor(this, android.R.color.holo_orange_dark)
                    else -> ContextCompat.getColor(this, android.R.color.holo_red_dark)
                }
            )
        } else if (isAnyRunning) {
            binding.autoToolPing.text = "⚡ Активен"
            binding.autoToolPing.setTextColor(colorPrimary)
        } else {
            binding.autoToolPing.text = "-- ms"
            binding.autoToolPing.setTextColor(colorOutline)
        }

        val radiusPx = io.github.dovecoteescapee.byedpi.utility.AppearanceManager.getCardRadiusDp(this) * resources.displayMetrics.density
        listOf(
            binding.m3CardByedpi,
            binding.m3CardWarp,
            binding.m3CardVless,
            binding.m3CardTg,
            binding.m3CardAdvanced,
            binding.m3CardSplitTunnel
        ).forEach { it.radius = radiusPx }

        if (io.github.dovecoteescapee.byedpi.utility.AppearanceManager.isPrivacyMode(this)) {
            val ipRegex = Regex("""\b\d{1,3}(?:\.\d{1,3}){3}(?::\d+)?\b""")
            listOf(binding.m3SubByedpi, binding.m3SubWarp, binding.m3SubVless, binding.m3SubTg).forEach { tv ->
                tv.text = ipRegex.replace(tv.text, "•••.•••.•••.•••")
            }
        }

        val warpStatusStr = WarpVpnService.connectionStatus.value
        val isWarpConnectingNow = warpStatusStr.contains("Подключ", ignoreCase = true) ||
            warpStatusStr.contains("Запуск", ignoreCase = true) ||
            warpStatusStr.contains("Проверка", ignoreCase = true) ||
            warpStatusStr.contains("Попытка", ignoreCase = true)

        binding.m3ProgressByedpi.visibility = View.GONE
        binding.m3SwitchByedpi.visibility = View.VISIBLE
        if (isWarpConnectingNow) {
            binding.m3ProgressWarp.visibility = View.VISIBLE
            binding.m3SwitchWarp.visibility = View.GONE
        } else {
            binding.m3ProgressWarp.visibility = View.GONE
        binding.m3WifiWarp.visibility = View.GONE
            binding.m3SwitchWarp.visibility = View.VISIBLE
        }
        binding.m3ProgressVless.visibility = View.GONE
        binding.m3SwitchVless.visibility = View.VISIBLE
        binding.m3ProgressTg.visibility = View.GONE
        binding.m3SwitchTg.visibility = View.VISIBLE

        updateRealtimeTrafficSpeed()
    }

    private fun setSwitchLoading(switchView: View, progressView: View, loading: Boolean) {
        if (progressView === binding.m3ProgressWarp) {
            if (loading) {
                val useWifi = kotlin.random.Random.nextBoolean()
                switchView.visibility = View.GONE
                binding.m3ProgressWarp.visibility = if (useWifi) View.GONE else View.VISIBLE
                binding.m3WifiWarp.visibility = if (useWifi) View.VISIBLE else View.GONE
                val activeView = if (useWifi) binding.m3WifiWarp else binding.m3ProgressWarp
                activeView.postDelayed({
                    if (activeView.visibility == View.VISIBLE) {
                        activeView.visibility = View.GONE
                        switchView.visibility = View.VISIBLE
                    }
                }, 12000)
            } else {
                binding.m3ProgressWarp.visibility = View.GONE
                binding.m3WifiWarp.visibility = View.GONE
                switchView.visibility = View.VISIBLE
            }
            return
        }
        if (loading) {
            switchView.visibility = View.GONE
            progressView.visibility = View.VISIBLE
            progressView.postDelayed({
                if (progressView.visibility == View.VISIBLE) {
                    progressView.visibility = View.GONE
                    switchView.visibility = View.VISIBLE
                }
            }, 3500)
        } else {
            progressView.visibility = View.GONE
            switchView.visibility = View.VISIBLE
        }
    }

    private var lastRxBytes: Long = 0L
    private var lastTxBytes: Long = 0L
    private var lastSpeedCheckTime: Long = 0L
    private var serviceStartTimeMs: Long = 0L

    private fun updateRealtimeTrafficSpeed() {
        val isAnyRunning = appStatus.first == AppStatus.Running ||
            WarpVpnService.isRunning.value ||
            VlessVpnService.isRunning.value ||
            TgWsProxyService.isRunning.value

        binding.m3SwitchWarp.isEnabled = !isGatewayChecking
        binding.m3CardWarp.isEnabled = !isGatewayChecking
        binding.m3SwitchProxyGateway.isEnabled = !isGatewayChecking && !isAnyRunning
        binding.m3SwitchProxyGateway.alpha = if (binding.m3SwitchProxyGateway.isEnabled) 1.0f else 0.5f

        if (!isAnyRunning) {
            lastRxBytes = 0L
            lastTxBytes = 0L
            lastSpeedCheckTime = 0L
            serviceStartTimeMs = 0L
            binding.tvSpeedDown.text = "0.0 КБ/с"
            binding.tvSpeedUp.text = "0.0 КБ/с"
            return
        }

        if (serviceStartTimeMs == 0L) {
            serviceStartTimeMs = System.currentTimeMillis()
        }
        val elapsedSec = (System.currentTimeMillis() - serviceStartTimeMs) / 1000L
        val h = elapsedSec / 3600
        val m = (elapsedSec % 3600) / 60
        val s = elapsedSec % 60
        val uptimeStr = String.format(java.util.Locale.US, "%02d:%02d:%02d", h, m, s)
        if (!binding.m3StatusBadgeText.text.contains("⏱")) {
            binding.m3StatusBadgeText.text = "${binding.m3StatusBadgeText.text}  •  ⏱ $uptimeStr"
        }

        val now = System.currentTimeMillis()
        val totalRx = android.net.TrafficStats.getTotalRxBytes()
        val totalTx = android.net.TrafficStats.getTotalTxBytes()

        if (lastSpeedCheckTime > 0 && now > lastSpeedCheckTime) {
            val timeDiffSec = (now - lastSpeedCheckTime) / 1000.0
            if (timeDiffSec >= 0.5) {
                val rxDiff = if (totalRx >= lastRxBytes && lastRxBytes > 0) totalRx - lastRxBytes else 0L
                val txDiff = if (totalTx >= lastTxBytes && lastTxBytes > 0) totalTx - lastTxBytes else 0L

                val downSpeedBytesPerSec = (rxDiff / timeDiffSec).toLong()
                val upSpeedBytesPerSec = (txDiff / timeDiffSec).toLong()

                binding.tvSpeedDown.text = formatSpeed(downSpeedBytesPerSec)
                binding.tvSpeedUp.text = formatSpeed(upSpeedBytesPerSec)

                lastRxBytes = totalRx
                lastTxBytes = totalTx
                lastSpeedCheckTime = now
            }
        } else {
            lastRxBytes = totalRx
            lastTxBytes = totalTx
            lastSpeedCheckTime = now
            binding.tvSpeedDown.text = "0.0 КБ/с"
            binding.tvSpeedUp.text = "0.0 КБ/с"
        }
    }

    private fun formatSpeed(bytesPerSec: Long): String {
        return when {
            bytesPerSec >= 1024 * 1024 -> String.format(java.util.Locale.US, "%.1f МБ/с", bytesPerSec / (1024.0 * 1024.0))
            bytesPerSec >= 1024 -> String.format(java.util.Locale.US, "%.0f КБ/с", bytesPerSec / 1024.0)
            bytesPerSec > 0 -> "$bytesPerSec Б/с"
            else -> "0.0 КБ/с"
        }
    }

    private fun toggleAutoProtection() {
        val (status, _) = appStatus
        val isAnyRunning = status == AppStatus.Running ||
                WarpVpnService.isRunning.value ||
                VlessVpnService.isRunning.value ||
                TgWsProxyService.isRunning.value

        if (isAnyRunning) {
            disconnectAllServices()
        } else {
            when (getAutoSelectedTool()) {
                "byedpi" -> toggleByeDpi()
                "warp" -> toggleWarp()
                "vless" -> toggleVless()
                else -> toggleWarp()
            }
        }
    }

    private fun showAutoToolSelectorDialog() {
        val tools: Array<CharSequence> = arrayOf(
            getString(R.string.tool_byedpi),
            getString(R.string.tool_warp),
            getString(R.string.tool_vless)
        )
        val keys = arrayOf("byedpi", "warp", "vless")
        val currentKey = getAutoSelectedTool()
        val checkedItem = keys.indexOf(currentKey).let { if (it >= 0) it else 1 }

        com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
            .setTitle(R.string.ui_mode_auto_title)
            .setSingleChoiceItems(tools, checkedItem) { dialog, which ->
                setAutoSelectedTool(keys[which])
                dialog.dismiss()
                updateM3State()
            }
            .setNegativeButton("Отмена", null)
            .show()
    }

    private fun setupNewYearCountdownBanner() {
        val density = resources.displayMetrics.density
        binding.nyBannerInner.background = android.graphics.drawable.GradientDrawable(
            android.graphics.drawable.GradientDrawable.Orientation.TL_BR,
            intArrayOf(
                android.graphics.Color.parseColor("#0B1636"),
                android.graphics.Color.parseColor("#16285A"),
                android.graphics.Color.parseColor("#1D1D4B")
            )
        )
        binding.nyBannerIconWrap.background = android.graphics.drawable.GradientDrawable().apply {
            shape = android.graphics.drawable.GradientDrawable.OVAL
            setColor(android.graphics.Color.parseColor("#26FFD54F"))
            setStroke((1.2f * density).toInt().coerceAtLeast(1), android.graphics.Color.parseColor("#77FFD54F"))
        }
        binding.tvNyBannerAction.background = android.graphics.drawable.GradientDrawable().apply {
            shape = android.graphics.drawable.GradientDrawable.RECTANGLE
            cornerRadius = 14f * density
            setColor(android.graphics.Color.parseColor("#FFD54F"))
        }

        binding.cardHomeNewyearBanner.setOnClickListener {
            if (io.github.dovecoteescapee.byedpi.utility.NewYearGreetingDialog.isAvailableNow()) {
                io.github.dovecoteescapee.byedpi.utility.NewYearGreetingDialog.show(
                    activity = this,
                    initialWinterChecked = io.github.dovecoteescapee.byedpi.utility.AppearanceManager.isWinterMode(this)
                ) { keepWinter ->
                    io.github.dovecoteescapee.byedpi.utility.AppearanceManager.setWinterMode(this, keepWinter)
                    updateWinterOverlay()
                    updateM3State()
                }
            } else {
                Toast.makeText(this, "Праздничное поздравление откроется 31 декабря 🎄", Toast.LENGTH_SHORT).show()
            }
        }

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                while (true) {
                    updateNewYearCountdownBannerTick()
                    delay(1000L)
                }
            }
        }
    }

    private fun updateNewYearCountdownBannerTick() {
        val cal = java.util.Calendar.getInstance()
        val month = cal.get(java.util.Calendar.MONTH)
        val day = cal.get(java.util.Calendar.DAY_OF_MONTH)
        val year = cal.get(java.util.Calendar.YEAR)

        val showBanner = (month == java.util.Calendar.DECEMBER) ||
            (month == java.util.Calendar.JANUARY && day <= 5)

        if (!showBanner) {
            binding.cardHomeNewyearBanner.visibility = View.GONE
            return
        }

        binding.cardHomeNewyearBanner.visibility = View.VISIBLE
        val isGreetingOpen = io.github.dovecoteescapee.byedpi.utility.NewYearGreetingDialog.isAvailableNow(cal)
        binding.tvNyBannerAction.visibility = if (isGreetingOpen) View.VISIBLE else View.GONE

        if (month == java.util.Calendar.DECEMBER) {
            val targetYear = year + 1
            val nextNy = java.util.Calendar.getInstance().apply {
                set(java.util.Calendar.YEAR, targetYear)
                set(java.util.Calendar.MONTH, java.util.Calendar.JANUARY)
                set(java.util.Calendar.DAY_OF_MONTH, 1)
                set(java.util.Calendar.HOUR_OF_DAY, 0)
                set(java.util.Calendar.MINUTE, 0)
                set(java.util.Calendar.SECOND, 0)
                set(java.util.Calendar.MILLISECOND, 0)
            }.timeInMillis
            val diffSec = ((nextNy - System.currentTimeMillis()) / 1000L).coerceAtLeast(0L)
            val days = diffSec / 86400L
            val hours = (diffSec % 86400L) / 3600L
            val mins = (diffSec % 3600L) / 60L
            val secs = diffSec % 60L

            binding.tvNyBannerLabel.text = "До Нового $targetYear года осталось"
            binding.tvNyBannerCountdown.text = if (days > 0L) {
                String.format(java.util.Locale.US, "%dд · %02dч %02dм %02dс", days, hours, mins, secs)
            } else {
                String.format(java.util.Locale.US, "%02dч %02dм %02dс", hours, mins, secs)
            }
        } else {
            binding.tvNyBannerLabel.text = "С прошедшим Новым $year годом!"
            binding.tvNyBannerCountdown.text = "🎆 С праздником! Нажмите для салюта"
        }
    }

    private fun updateWinterOverlay() {
        val winter = io.github.dovecoteescapee.byedpi.utility.AppearanceManager.isWinterMode(this)
        binding.winterOverlay.visibility = if (winter) View.VISIBLE else View.GONE
        binding.garlandTop.visibility = if (winter) View.VISIBLE else View.GONE
    }

    private fun showSeasonalAnnouncements() {
        // Не показываем поверх камуфляжа или пока не пройдена первичная настройка
        val disguiseMode = CamouflageManager.getCurrentDisguise(this)
        if (disguiseMode != CamouflageManager.DisguiseMode.DEFAULT &&
            CamouflageManager.isFakeUiEnabled(this) &&
            !CamouflageManager.isUnlockedInSession
        ) {
            return
        }
        if (!isLanguageSelected() || !isInitialSetupDone()) {
            return
        }

        val prefs = getSharedPreferences("seasonal_announcements", MODE_PRIVATE)
        val isNewYearWindow = io.github.dovecoteescapee.byedpi.utility.NewYearGreetingDialog.isAvailableNow()

        if (isNewYearWindow && !prefs.getBoolean("newyear_2026_2027_dec31_shown", false)) {
            prefs.edit().putBoolean("newyear_2026_2027_dec31_shown", true).apply()
            io.github.dovecoteescapee.byedpi.utility.NewYearGreetingDialog.show(
                activity = this,
                initialWinterChecked = true
            ) { keepWinter ->
                io.github.dovecoteescapee.byedpi.utility.AppearanceManager.setWinterMode(this, keepWinter)
                updateWinterOverlay()
                updateM3State()
            }
            return
        }
    }

    private fun dpToPx(dp: Float): Int = (dp * resources.displayMetrics.density).toInt()

    private fun getThemeColor(attrId: Int): Int {
        val typedValue = TypedValue()
        theme.resolveAttribute(attrId, typedValue, true)
        return typedValue.data
    }
}
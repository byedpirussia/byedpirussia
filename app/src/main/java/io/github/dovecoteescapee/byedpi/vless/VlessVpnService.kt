package io.github.dovecoteescapee.byedpi.vless

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import android.util.Log
import android.widget.Toast
import androidx.core.app.NotificationCompat
import io.github.dovecoteescapee.byedpi.core.TProxyService
import io.github.dovecoteescapee.byedpi.R
import io.github.dovecoteescapee.byedpi.activities.MainActivity
import io.github.dovecoteescapee.byedpi.experimental.ExperimentalConfigManager
import io.github.dovecoteescapee.byedpi.island.NotificationIslandHelper
import io.github.dovecoteescapee.byedpi.island.ServiceSwitchController
import io.github.dovecoteescapee.byedpi.splittunnel.SplitTunnelManager
import io.github.dovecoteescapee.byedpi.vless.core.VlessCoreImpl
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.net.InetSocketAddress
import java.net.Socket

class VlessVpnService : VpnService() {

    companion object {
        private const val TAG = "VlessVpnService"
        private const val NOTIFICATION_CHANNEL_ID = "vless_vpn_channel"
        private const val FOREGROUND_SERVICE_ID = 3001
        const val SOCKS_PORT = 10855

        const val ACTION_START = "io.github.dovecoteescapee.byedpi.vless.START"
        const val ACTION_STOP = "io.github.dovecoteescapee.byedpi.vless.STOP"
        const val ACTION_PAUSE = "io.github.dovecoteescapee.byedpi.vless.PAUSE"
        const val ACTION_RESUME = "io.github.dovecoteescapee.byedpi.vless.RESUME"
        const val ACTION_STATE_BROADCAST = "io.github.dovecoteescapee.byedpi.vless.STATE_CHANGED"

        private const val EXTRA_CONFIG_JSON = "extra_vless_config_json"
        private const val EXTRA_BLOCK_QUIC = "extra_vless_block_quic"
        private const val EXTRA_MTU_CLAMP = "extra_vless_mtu_clamp"
        private const val EXTRA_RUNNING = "extra_vless_running"
        private const val EXTRA_STATUS = "extra_vless_status"

        private val _isRunning = MutableStateFlow(false)
        val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()

        private val _connectionStatus = MutableStateFlow("Отключен")
        val connectionStatus: StateFlow<String> = _connectionStatus.asStateFlow()

        @Volatile
        private var receiverRegistered = false

        fun ensureStateReceiver(context: Context) {
            if (receiverRegistered) return
            synchronized(this) {
                if (receiverRegistered) return
                val appCtx = context.applicationContext
                val receiver = object : android.content.BroadcastReceiver() {
                    override fun onReceive(ctx: Context?, intent: Intent?) {
                        if (intent?.action != ACTION_STATE_BROADCAST) return
                        val running = intent.getBooleanExtra(EXTRA_RUNNING, false)
                        val status = intent.getStringExtra(EXTRA_STATUS) ?: if (running) "Подключен" else "Отключен"
                        _isRunning.value = running
                        _connectionStatus.value = status
                    }
                }
                val filter = android.content.IntentFilter(ACTION_STATE_BROADCAST)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    appCtx.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
                } else {
                    @Suppress("UnspecifiedRegisterReceiverFlag")
                    appCtx.registerReceiver(receiver, filter)
                }
                receiverRegistered = true
            }
        }

        fun start(context: Context) {
            ensureStateReceiver(context)
            val selected = VlessManager.getSelectedConfig(context)
            val intent = Intent(context, VlessVpnService::class.java).apply {
                action = ACTION_START
                if (selected != null) {
                    putExtra(EXTRA_CONFIG_JSON, VlessManager.configToJson(selected))
                }
                putExtra(EXTRA_BLOCK_QUIC, ExperimentalConfigManager.isBlockQuicEnabled(context))
                putExtra(EXTRA_MTU_CLAMP, ExperimentalConfigManager.isMtuClampEnabled(context))
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stop(context: Context) {
            ensureStateReceiver(context)
            val intent = Intent(context, VlessVpnService::class.java).apply { action = ACTION_STOP }
            context.startService(intent)
        }
    }

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val coreMutex = Mutex()
    private var tunFd: ParcelFileDescriptor? = null
    private var isPaused = false

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        try {
            VlessCoreImpl.init(this)
        } catch (e: Exception) {
            Log.e(TAG, "Core init error", e)
        }
    }

    private fun publishState(running: Boolean, status: String) {
        _isRunning.value = running
        _connectionStatus.value = status
        try {
            sendBroadcast(
                Intent(ACTION_STATE_BROADCAST)
                    .setPackage(packageName)
                    .putExtra(EXTRA_RUNNING, running)
                    .putExtra(EXTRA_STATUS, status)
            )
        } catch (_: Exception) {}
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> startVless(intent)
            ACTION_STOP -> stopVless()
            ACTION_PAUSE -> pauseVless()
            ACTION_RESUME -> resumeVless()
        }
        return START_NOT_STICKY
    }

    private fun startVless(intent: Intent?) {
        val configJson = intent?.getStringExtra(EXTRA_CONFIG_JSON)
        val isBlockQuicExtra = intent?.getBooleanExtra(EXTRA_BLOCK_QUIC, false)
        val isMtuClampExtra = intent?.getBooleanExtra(EXTRA_MTU_CLAMP, false)
        serviceScope.launch {
            coreMutex.withLock {
                if (_isRunning.value) return@withLock
                try {
                    VlessManager.invalidateCache()
                    val activeConfig = (configJson?.let { VlessManager.configFromJson(it) })
                        ?: VlessManager.getSelectedConfig(this@VlessVpnService)
                    if (activeConfig == null) {
                        Log.e(TAG, "No active VLESS profile selected")
                        publishState(false, "Нет выбранного сервера")
                        stopSelf()
                        return@withLock
                    }

                    publishState(false, "Подключение к ${activeConfig.name}...")
                    startForegroundNotification("Подключение к ${activeConfig.name}...")

                    val isBlockQuic = isBlockQuicExtra ?: ExperimentalConfigManager.isBlockQuicEnabled(this@VlessVpnService)
                    Log.i(TAG, "Starting VlessCore: id=${activeConfig.id}, proto=${activeConfig.protocol}, addr=${activeConfig.address}:${activeConfig.port}")
                    VlessCoreImpl.start(activeConfig, SOCKS_PORT, isBlockQuic)

                    // Wait for local SOCKS5 port to bind and fail cleanly if core did not start
                    var socksReady = false
                    for (i in 0 until 30) {
                        try {
                            Socket().use { it.connect(InetSocketAddress("127.0.0.1", SOCKS_PORT), 120) }
                            socksReady = true
                            break
                        } catch (_: Exception) {
                            delay(100)
                        }
                    }
                    if (!socksReady) {
                        throw IllegalStateException("Ядро VLESS не открыло локальный порт $SOCKS_PORT — проверьте параметры сервера")
                    }

                    val mtu = if (isMtuClampExtra ?: ExperimentalConfigManager.isMtuClampEnabled(this@VlessVpnService)) 1280 else 1500
                    val builder = Builder()
                        .setSession("VLESS: ${activeConfig.name}")
                        .addAddress("10.0.0.2", 30)
                        .addDnsServer("1.1.1.1")
                        .addDnsServer("8.8.8.8")
                        .addRoute("0.0.0.0", 0)
                        .setMtu(mtu)
                        .setConfigureIntent(
                            PendingIntent.getActivity(
                                this@VlessVpnService, 0,
                                Intent(this@VlessVpnService, MainActivity::class.java),
                                PendingIntent.FLAG_IMMUTABLE
                            )
                        )

                    SplitTunnelManager.applySplitTunnel(builder, this@VlessVpnService)
                    try { builder.addDisallowedApplication(packageName) } catch (_: Exception) {}
                    try { builder.allowBypass() } catch (_: Exception) {}

                    val pfd = builder.establish() ?: run {
                        Log.e(TAG, "Failed to establish VPN interface")
                        cleanupInternal()
                        stopForeground(STOP_FOREGROUND_REMOVE)
                        stopSelf()
                        return@withLock
                    }
                    tunFd = pfd
                    SplitTunnelManager.setUnderlyingPhysicalNetworks(this@VlessVpnService)

                    val udpMode = if (activeConfig.protocol.equals("socks", ignoreCase = true)) "tcp" else "udp"
                    val tun2socksConfig = """
                        | misc:
                        |   task-stack-size: 81920
                        | socks5:
                        |   mtu: $mtu
                        |   address: 127.0.0.1
                        |   port: $SOCKS_PORT
                        |   udp: $udpMode
                    """.trimMargin("| ")

                    val configFile = File(cacheDir, "vless_tun2socks.tmp").apply { writeText(tun2socksConfig) }
                    TProxyService.TProxyStartService(configFile.absolutePath, pfd.fd)
                    Log.i(TAG, "hev-socks5-tunnel started: mtu=$mtu, udp=$udpMode, port=$SOCKS_PORT")

                    publishState(true, "Подключен (${activeConfig.name})")
                    updateNotification("🟢 Подключен: ${activeConfig.name}")
                } catch (e: Exception) {
                    Log.e(TAG, "Error starting VlessVpnService", e)
                    publishState(false, "Ошибка: ${e.message}")
                    withContext(Dispatchers.Main) {
                        Toast.makeText(applicationContext, "Ошибка VLESS: ${e.message}", Toast.LENGTH_LONG).show()
                    }
                    cleanupInternal()
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                }
            }
        }
    }

    private fun stopVless() {
        serviceScope.launch {
            coreMutex.withLock {
                cleanupInternal()
                publishState(false, "Остановлен")
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
        }
    }

    private fun pauseVless() {
        if (isPaused) return
        isPaused = true
        try { TProxyService.TProxyStopService() } catch (_: Exception) {}
        publishState(true, "Пауза")
        updateNotification("⏸️ VLESS на паузе")
    }

    private fun resumeVless() {
        if (!isPaused) return
        isPaused = false
        val fd = tunFd?.fd ?: return
        val configFile = File(cacheDir, "vless_tun2socks.tmp")
        if (configFile.exists()) {
            try { TProxyService.TProxyStartService(configFile.absolutePath, fd) } catch (_: Exception) {}
        }
        publishState(true, "Подключен")
        updateNotification("🟢 VLESS возобновлён")
    }

    private fun cleanupInternal() {
        try { TProxyService.TProxyStopService() } catch (_: Exception) {}
        try { File(cacheDir, "vless_tun2socks.tmp").delete() } catch (_: Exception) {}
        try { tunFd?.close() } catch (_: Exception) {}
        tunFd = null
        try { VlessCoreImpl.stop() } catch (_: Exception) {}
    }

    override fun onDestroy() {
        super.onDestroy()
        cleanupInternal()
        serviceScope.cancel()
        publishState(false, "Остановлен")
    }

    override fun onRevoke() {
        super.onRevoke()
        stopVless()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                NOTIFICATION_CHANNEL_ID, "VLESS VPN Service", NotificationManager.IMPORTANCE_LOW
            ).apply { setShowBadge(false) }
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    private fun createNotification(content: String): Notification {
        val pendingIntent = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
        )
        val stopIntent = PendingIntent.getService(
            this, 301, Intent(this, VlessVpnService::class.java).apply { action = ACTION_STOP },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val builder = NotificationCompat.Builder(this, NOTIFICATION_CHANNEL_ID)
            .setContentTitle("VLESS / Reality")
            .setContentText(content)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentIntent(pendingIntent)
            .addAction(R.drawable.ic_stop_24, getString(R.string.action_stop), stopIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
        NotificationIslandHelper.applyHyperOsFocus(builder, this, ServiceSwitchController.MODE_VLESS)
        return builder.build()
    }

    private fun startForegroundNotification(text: String) {
        val notification = createNotification(text)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(FOREGROUND_SERVICE_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(FOREGROUND_SERVICE_ID, notification)
        }
    }

    private fun updateNotification(text: String) {
        getSystemService(NotificationManager::class.java).notify(FOREGROUND_SERVICE_ID, createNotification(text))
    }
}

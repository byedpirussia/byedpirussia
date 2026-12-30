package io.github.dovecoteescapee.byedpi.warp

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.IpPrefix
import android.net.Network
import android.net.NetworkCapabilities
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import android.util.Log
import androidx.annotation.RequiresApi
import androidx.core.app.NotificationCompat
import io.github.dovecoteescapee.byedpi.R
import io.github.dovecoteescapee.byedpi.activities.MainActivity
import io.github.dovecoteescapee.byedpi.utility.isWarpAutoReconnectEnabled
import io.github.dovecoteescapee.byedpi.utility.isWarpDnsForceOverride
import io.github.dovecoteescapee.byedpi.utility.isGamingModeEnabled
import io.github.dovecoteescapee.byedpi.warp.loader.WarpLoaderManager
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.amnezia.awg.GoBackend
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket

class WarpVpnService : VpnService() {

    private var tunFd: ParcelFileDescriptor? = null
    private var tunnelHandle: Int = -1
    private val serviceScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private var connectivityManager: ConnectivityManager? = null
    private var defaultNetworkCallback: ConnectivityManager.NetworkCallback? = null
    private var currentPhysicalNetworkHandle: Long? = null
    private var lastPhysicalIsCellular: Boolean? = null
    private var isPhysicalNetworkLost = false
    private var reconnectJob: Job? = null
    private var watchdogJob: Job? = null
    private var isUserExplicitStop = false

    companion object {
        private const val TAG = "WarpVpnService"
        private const val FOREGROUND_SERVICE_ID = 2001
        private const val NOTIFICATION_CHANNEL_ID = "WarpVpnServiceChannel"

        const val ACTION_START = "io.github.dovecoteescapee.byedpi.warp.START"
        const val ACTION_STOP = "io.github.dovecoteescapee.byedpi.warp.STOP"
        const val ACTION_PAUSE = "io.github.dovecoteescapee.byedpi.warp.PAUSE"
        const val ACTION_RESUME = "io.github.dovecoteescapee.byedpi.warp.RESUME"

        private val _isRunning = MutableStateFlow(false)
        val isRunning: StateFlow<Boolean> = _isRunning

        private val _isPaused = MutableStateFlow(false)
        val isPaused: StateFlow<Boolean> = _isPaused

        private val _connectionStatus = MutableStateFlow("Остановлен")
        val connectionStatus: StateFlow<String> = _connectionStatus

        private val _warpPingMs = MutableStateFlow<Long?>(-1L)
        val warpPingMs: StateFlow<Long?> = _warpPingMs

        const val PREF_WARP_IPV6_ENABLED = "pref_warp_ipv6_enabled"
        const val PREF_WARP_TG_FIX_ENABLED = "pref_warp_tg_fix_enabled"
        const val PREF_WARP_EXCLUDE_LAN = "pref_warp_exclude_lan"
        private const val WARP_GLOBAL_PREFS = "warp_config_prefs"

        private val LAN_V4_SUBNETS = listOf(
            "10.0.0.0" to 8,
            "100.64.0.0" to 10,
            "169.254.0.0" to 16,
            "172.16.0.0" to 12,
            "192.168.0.0" to 16,
            "224.0.0.0" to 4,
            "240.0.0.0" to 4
        )

        private val LAN_V6_SUBNETS = listOf(
            "fc00::" to 7,
            "fe80::" to 10,
            "ff00::" to 8
        )

        // Exact complement of 0.0.0.0/0 minus LAN/local/multicast/reserved ranges (for Android 8-12 without excludeRoute)
        private val PUBLIC_NON_LAN_V4_ROUTES = listOf(
            "1.0.0.0" to 8, "2.0.0.0" to 7, "4.0.0.0" to 6, "8.0.0.0" to 7,
            "11.0.0.0" to 8, "12.0.0.0" to 6, "16.0.0.0" to 4, "32.0.0.0" to 3,
            "64.0.0.0" to 3, "96.0.0.0" to 6, "100.0.0.0" to 10,
            "100.128.0.0" to 9, "101.0.0.0" to 8, "102.0.0.0" to 7, "104.0.0.0" to 5,
            "112.0.0.0" to 5, "120.0.0.0" to 6, "124.0.0.0" to 7, "126.0.0.0" to 8,
            "128.0.0.0" to 3, "160.0.0.0" to 5, "168.0.0.0" to 8, "169.0.0.0" to 9,
            "169.128.0.0" to 10, "169.192.0.0" to 11, "169.224.0.0" to 12,
            "169.240.0.0" to 13, "169.248.0.0" to 14, "169.252.0.0" to 15,
            "169.255.0.0" to 16, "170.0.0.0" to 7, "172.0.0.0" to 12,
            "172.32.0.0" to 11, "172.64.0.0" to 10, "172.128.0.0" to 9,
            "173.0.0.0" to 8, "174.0.0.0" to 7, "176.0.0.0" to 4,
            "192.0.0.0" to 9, "192.128.0.0" to 11, "192.160.0.0" to 13,
            "192.169.0.0" to 16, "192.170.0.0" to 15, "192.172.0.0" to 14,
            "192.176.0.0" to 12, "192.192.0.0" to 10, "193.0.0.0" to 8,
            "194.0.0.0" to 7, "196.0.0.0" to 6, "200.0.0.0" to 5, "208.0.0.0" to 4
        )

        fun isWarpExcludeLanEnabled(context: Context): Boolean {
            return context.applicationContext
                .getSharedPreferences(WARP_GLOBAL_PREFS, Context.MODE_PRIVATE)
                .getBoolean(PREF_WARP_EXCLUDE_LAN, false)
        }

        fun setWarpExcludeLanEnabled(context: Context, enabled: Boolean) {
            context.applicationContext
                .getSharedPreferences(WARP_GLOBAL_PREFS, Context.MODE_PRIVATE)
                .edit()
                .putBoolean(PREF_WARP_EXCLUDE_LAN, enabled)
                .apply()
        }

        fun isWarpIpv6Enabled(context: Context): Boolean {
            // По умолчанию выключено: предотвращает зависание Telegram и черный ход IPv6 в РФ
            return WarpLoaderManager.getActivePrefs(context)
                .getBoolean(PREF_WARP_IPV6_ENABLED, false)
        }

        fun setWarpIpv6Enabled(context: Context, enabled: Boolean) {
            WarpLoaderManager.getActivePrefs(context)
                .edit()
                .putBoolean(PREF_WARP_IPV6_ENABLED, enabled)
                .apply()
        }

        fun isWarpTgFixEnabled(context: Context): Boolean {
            // По умолчанию включено: гарантирует маршрутизацию подсетей Telegram DC
            return WarpLoaderManager.getActivePrefs(context)
                .getBoolean(PREF_WARP_TG_FIX_ENABLED, true)
        }

        fun setWarpTgFixEnabled(context: Context, enabled: Boolean) {
            WarpLoaderManager.getActivePrefs(context)
                .edit()
                .putBoolean(PREF_WARP_TG_FIX_ENABLED, enabled)
                .apply()
        }

        suspend fun stopAndAwait(context: Context, timeoutMs: Long = 2500L) {
            if (!_isRunning.value) return
            stop(context)
            val deadline = System.currentTimeMillis() + timeoutMs
            while (_isRunning.value && System.currentTimeMillis() < deadline) {
                delay(50)
            }
        }

        suspend fun restartSafely(context: Context) {
            if (_isRunning.value) {
                stopAndAwait(context)
                delay(120)
                start(context)
            }
        }

        fun start(context: Context) {
            val intent = Intent(context, WarpVpnService::class.java).apply {
                action = ACTION_START
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stop(context: Context) {
            val intent = Intent(context, WarpVpnService::class.java).apply {
                action = ACTION_STOP
            }
            context.startService(intent)
        }

        fun pause(context: Context) {
            val intent = Intent(context, WarpVpnService::class.java).apply {
                action = ACTION_PAUSE
            }
            context.startService(intent)
        }

        fun resume(context: Context) {
            val intent = Intent(context, WarpVpnService::class.java).apply {
                action = ACTION_RESUME
            }
            context.startService(intent)
        }

        /**
         * Pings through the active VPN tunnel using genuine HTTP generate_204.
         */
        suspend fun pingTunnel(timeoutMs: Int = 3000): Long = withContext(Dispatchers.IO) {
            val httpUrls = listOf(
                "http://cp.cloudflare.com/generate_204",
                "http://connectivitycheck.gstatic.com/generate_204"
            )
            for (urlStr in httpUrls) {
                try {
                    val urlStart = System.currentTimeMillis()
                    val url = java.net.URL(urlStr)
                    val conn = (url.openConnection() as java.net.HttpURLConnection).apply {
                        connectTimeout = timeoutMs
                        readTimeout = timeoutMs
                        instanceFollowRedirects = false
                        requestMethod = "GET"
                        useCaches = false
                    }
                    val code = conn.responseCode
                    conn.disconnect()
                    if (code in 200..399) {
                        return@withContext (System.currentTimeMillis() - urlStart)
                    }
                } catch (_: Exception) {}
            }
            -1L
        }

        fun checkPingAsync(scope: CoroutineScope = CoroutineScope(Dispatchers.IO)) {
            scope.launch {
                val ping = pingTunnel(3500)
                _warpPingMs.value = ping
            }
        }
    }

    private var consecutiveFailovers = 0

    override fun onCreate() {
        super.onCreate()
        connectivityManager = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_START && !io.github.dovecoteescapee.byedpi.security.TamperGuard.verifyExecutionPermitted(this)) {
            Log.e(TAG, "WARP VPN start rejected: app integrity compromised")
            stopSelf()
            return START_NOT_STICKY
        }
        when (intent?.action) {
            ACTION_START -> {
                isUserExplicitStop = false
                _isPaused.value = false
                startForegroundNotification("Подключение к Cloudflare WARP...")
                startTunnel()
                registerNetworkCallbackIfNeeded()
                return START_STICKY
            }
            ACTION_STOP -> {
                isUserExplicitStop = true
                _isPaused.value = false
                unregisterNetworkCallback()
                stopTunnel()
                return START_NOT_STICKY
            }
            ACTION_PAUSE -> {
                pauseTunnel()
                return START_STICKY
            }
            ACTION_RESUME -> {
                resumeTunnel()
                return START_STICKY
            }
            else -> {
                Log.w(TAG, "Unknown action: ${intent?.action}")
                return START_NOT_STICKY
            }
        }
    }

    private fun isActivePhysicalNetworkCellular(): Boolean {
        val cm = connectivityManager ?: return false
        return try {
            val networks = cm.allNetworks
            var hasWifi = false
            var hasCellular = false
            for (net in networks) {
                val caps = cm.getNetworkCapabilities(net) ?: continue
                if (caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) continue
                if (!caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) continue
                if (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
                ) {
                    hasWifi = true
                }
                if (caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)) {
                    hasCellular = true
                }
            }
            hasCellular && !hasWifi
        } catch (_: Exception) {
            false
        }
    }

    private fun getAwgStats(): AwgUapiFormatter.TunnelStats? {
        val handle = tunnelHandle
        if (handle < 0) return null
        return try {
            val uapi = GoBackend.awgGetConfig(handle)
            AwgUapiFormatter.parseUapiStats(uapi)
        } catch (_: Exception) {
            null
        }
    }

    private fun isAwgHandshakeHealthy(maxAgeSec: Long = 185L): Boolean {
        val stats = getAwgStats() ?: return false
        if (stats.lastHandshakeSec <= 0L) return false
        val nowSec = System.currentTimeMillis() / 1000L
        val age = nowSec - stats.lastHandshakeSec
        return age <= maxAgeSec && stats.rxBytes > 0L
    }

    private fun registerNetworkCallbackIfNeeded() {
        if (defaultNetworkCallback != null) return

        try {
            val cm = connectivityManager ?: return
            val callback = object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    val caps = cm.getNetworkCapabilities(network) ?: return
                    // Ignore our own or any other VPN interface!
                    if (caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) {
                        Log.d(TAG, "Ignoring VPN transport network")
                        return
                    }

                    val networkHandle = network.networkHandle
                    val prevHandle = currentPhysicalNetworkHandle
                    val isCellular = caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) &&
                        !caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
                    val prevIsCellular = lastPhysicalIsCellular

                    currentPhysicalNetworkHandle = networkHandle
                    lastPhysicalIsCellular = isCellular
                    Log.i(TAG, "Physical network onAvailable: $networkHandle (prev: $prevHandle, cellular=$isCellular, prevCellular=$prevIsCellular, wasLost: $isPhysicalNetworkLost)")

                    // Update underlying network for VPN
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP_MR1) {
                        try {
                            setUnderlyingNetworks(arrayOf(network))
                        } catch (e: Exception) {
                            Log.w(TAG, "Cannot set underlying network: $network", e)
                        }
                    }

                    protectCurrentSockets()

                    // Initial connection on service startup
                    if (prevHandle == null && !isPhysicalNetworkLost) {
                        return
                    }

                    val transportChanged = prevIsCellular != null && prevIsCellular != isCellular
                    // If it is the exact same network and wasn't lost and transport didn't change, do nothing!
                    if (prevHandle == networkHandle && !isPhysicalNetworkLost && !transportChanged) {
                        return
                    }

                    // Truly a new physical network (Wi-Fi <-> Cellular) OR network was restored after being lost
                    if (_isRunning.value && !isUserExplicitStop && this@WarpVpnService.isWarpAutoReconnectEnabled()) {
                        val reason = when {
                            isPhysicalNetworkLost -> "Восстановление сети"
                            transportChanged -> if (isCellular) "Мобильная сеть" else "Wi-Fi"
                            else -> "Смена сети"
                        }
                        isPhysicalNetworkLost = false
                        triggerAutoReconnect(reason)
                    }
                }

                override fun onLost(network: Network) {
                    val caps = cm.getNetworkCapabilities(network)
                    if (caps != null && caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) {
                        return // Ignore VPN interface lost
                    }

                    if (network.networkHandle == currentPhysicalNetworkHandle) {
                        Log.i(TAG, "Physical network lost: ${network.networkHandle}")
                        isPhysicalNetworkLost = true
                        currentPhysicalNetworkHandle = null

                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP_MR1) {
                            try { setUnderlyingNetworks(null) } catch (_: Exception) {}
                        }

                        if (!isUserExplicitStop && this@WarpVpnService.isWarpAutoReconnectEnabled() && _isRunning.value) {
                            _connectionStatus.value = "Ожидание сети..."
                            startForegroundNotification("Ожидание сети...")
                        }
                    }
                }

                override fun onCapabilitiesChanged(
                    network: Network,
                    networkCapabilities: NetworkCapabilities
                ) {
                    // Do NOT trigger reconnects here - onAvailable & onLost handle connection state!
                    if (networkCapabilities.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) return
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP_MR1 && network.networkHandle == currentPhysicalNetworkHandle) {
                        try {
                            setUnderlyingNetworks(arrayOf(network))
                        } catch (_: Exception) {}
                    }
                }
            }

            cm.registerDefaultNetworkCallback(callback)
            defaultNetworkCallback = callback
            Log.i(TAG, "Registered default network callback for Warp auto-reconnect")
        } catch (e: Exception) {
            Log.e(TAG, "Failed to register default network callback", e)
        }
    }

    private fun unregisterNetworkCallback() {
        try {
            defaultNetworkCallback?.let {
                connectivityManager?.unregisterNetworkCallback(it)
                defaultNetworkCallback = null
                currentPhysicalNetworkHandle = null
                isPhysicalNetworkLost = false
                Log.i(TAG, "Unregistered default network callback")
            }
        } catch (e: Exception) {
            Log.w(TAG, "Error unregistering network callback", e)
        }
    }

    private fun protectCurrentSockets() {
        val handle = tunnelHandle
        if (handle >= 0) {
            try {
                val sockV4 = GoBackend.awgGetSocketV4(handle)
                if (sockV4 >= 0) protect(sockV4)
                val sockV6 = GoBackend.awgGetSocketV6(handle)
                if (sockV6 >= 0) protect(sockV6)
            } catch (e: Exception) {
                Log.w(TAG, "Failed to re-protect sockets", e)
            }
        }
    }

    private fun triggerAutoReconnect(reason: String) {
        if (reconnectJob?.isActive == true) {
            Log.d(TAG, "Auto-reconnect already in progress, skipping trigger: $reason")
            return
        }

        watchdogJob?.cancel()
        watchdogJob = null
        _warpPingMs.value = -1L

        reconnectJob = serviceScope.launch {
            try {
                Log.i(TAG, "Triggering auto-reconnect due to: $reason")
                _connectionStatus.value = "Переподключение ($reason)..."
                startForegroundNotification("Переподключение ($reason)...")

                delay(800) // Brief debounce for routes to settle

                if (isUserExplicitStop) return@launch

                // Cleanly teardown previous tunnel handle
                WarpMasqueClient.stop()
            ProxyGatewayManager.stopUdpRelay()
                if (tunnelHandle >= 0) {
                    try {
                        GoBackend.awgTurnOff(tunnelHandle)
                    } catch (_: Exception) {}
                    tunnelHandle = -1
                }
                tunFd?.close()
                tunFd = null
                _isRunning.value = false

                delay(300)
                if (isUserExplicitStop) return@launch

                // Attempt to establish tunnel with retry logic (waiting up to 25s for connection)
                val startTime = System.currentTimeMillis()
                val maxWaitMs = 25_000L
                var connected = false
                var attempt = 1

                while (!connected && (System.currentTimeMillis() - startTime) < maxWaitMs && !isUserExplicitStop) {
                    try {
                        val elapsed = System.currentTimeMillis() - startTime
                        val remainingSec = ((maxWaitMs - elapsed) / 1000L).coerceAtLeast(1)
                        Log.i(TAG, "Auto-reconnect attempt $attempt, waiting connection (${remainingSec}s left)")

                        if (attempt > 1) {
                            _connectionStatus.value = "Переподключение (${remainingSec}с)..."
                            startForegroundNotification("Переподключение (${remainingSec}с)...")
                        }

                        startTunnelInternal()
                        connected = true
                        Log.i(TAG, "Auto-reconnect succeeded on attempt $attempt")
                    } catch (e: Exception) {
                        Log.w(TAG, "Auto-reconnect attempt $attempt failed: ${e.message}")
                        attempt++
                        delay(2000)
                    }
                }

                if (!connected && !isUserExplicitStop) {
                    Log.w(TAG, "Auto-reconnect timed out after 25s, awaiting network event")
                    _connectionStatus.value = "Ожидание сети..."
                    startForegroundNotification("Ожидание сети...")
                }
            } catch (e: Exception) {
                Log.e(TAG, "Error during auto-reconnect", e)
            }
        }
    }

    /**
     * Background ping watchdog that monitors connection health and updates ping in real time.
     */
    private fun startWatchdog() {
        watchdogJob?.cancel()
        watchdogJob = serviceScope.launch {
            try {
                Log.i(TAG, "Starting WARP connection watchdog...")

                val isMasque = WarpConfigManager.isMasqueMode(this@WarpVpnService)
                val modeLabel = if (isMasque) "MASQUE HTTP/3" else "AWG 3.1"

                var initialHealthy = false
                var initialPing = -1L

                if (!isMasque) {
                    // Ждём реальный WireGuard handshake + RX пакеты (до ~4.5с)
                    repeat(9) {
                        if (!_isRunning.value || isUserExplicitStop) return@launch
                        if (isAwgHandshakeHealthy(185L)) {
                            initialHealthy = true
                            return@repeat
                        }
                        delay(500)
                    }
                    if (initialHealthy) {
                        initialPing = pingTunnel(2500)
                    }
                } else {
                    delay(1500)
                    initialPing = pingTunnel(3500)
                    initialHealthy = initialPing >= 0
                }

                if (!initialHealthy) {
                    if (!isMasque && WarpConfigManager.isAutoFailoverEnabled(this@WarpVpnService) && consecutiveFailovers < 3) {
                        consecutiveFailovers++
                        val curConf = WarpConfigManager.currentConfig.value
                        val curEp = WarpConfigManager.extractEndpoint(curConf)
                        val altEp = WarpEndpointOptimizer.getNextCandidateEndpoint(curEp)
                        val newConf = WarpEndpointOptimizer.optimizeConfigString(curConf, altEp)
                        WarpConfigManager.saveConfig(this@WarpVpnService, newConf)
                        Log.w(TAG, "No handshake ($consecutiveFailovers/3), switching endpoint $curEp -> $altEp")
                        _connectionStatus.value = "Смена узла на $altEp..."
                        startForegroundNotification("WARP: Смена узла ($altEp)...")
                        stopTunnelInternal()
                        delay(300)
                        if (_isRunning.value && !isUserExplicitStop) {
                            startTunnelInternal()
                        }
                        return@launch
                    } else {
                        Log.w(TAG, "Initial health check did not complete, continuing watchdog monitoring")
                    }
                } else {
                    consecutiveFailovers = 0
                    _warpPingMs.value = if (initialPing >= 0) initialPing else 0L
                    val pingSuffix = if (initialPing >= 0) "${initialPing}ms" else "Активен"
                    _connectionStatus.value = "Подключен ($modeLabel)"
                    startForegroundNotification("WARP $modeLabel ($pingSuffix)")
                }

                var consecutiveFailures = 0
                var prevRxBytes = getAwgStats()?.rxBytes ?: 0L
                while (_isRunning.value && !isUserExplicitStop) {
                    delay(10000)

                    if (!_isRunning.value || isUserExplicitStop) break

                    val currentIsMasque = WarpConfigManager.isMasqueMode(this@WarpVpnService)
                    val currentModeLabel = if (currentIsMasque) "MASQUE HTTP/3" else "AWG 3.1"

                    val stats = if (!currentIsMasque) getAwgStats() else null
                    val rxGrew = stats != null && stats.rxBytes > prevRxBytes
                    if (stats != null) prevRxBytes = stats.rxBytes
                    val handshakeOk = if (!currentIsMasque) isAwgHandshakeHealthy(185L) else false
                    val ping = if (currentIsMasque || handshakeOk) pingTunnel(3000) else -1L
                    // Считаем AWG туннель живым только если реально проходит ping ИЛИ растут rx_bytes (а не 3 минуты по старому хендшейку)
                    val healthy = if (currentIsMasque) ping >= 0 else (ping >= 0 || (handshakeOk && rxGrew))

                    if (healthy) {
                        consecutiveFailures = 0
                        consecutiveFailovers = 0
                        if (ping >= 0) _warpPingMs.value = ping
                        val pingSuffix = if (ping >= 0) "${ping}ms" else "Активен"
                        _connectionStatus.value = "Подключен ($currentModeLabel)"
                        startForegroundNotification("WARP $currentModeLabel ($pingSuffix)")
                    } else {
                        _warpPingMs.value = -1L
                        consecutiveFailures++
                        Log.w(TAG, "WARP health check failed ($consecutiveFailures/2)")

                        if (consecutiveFailures == 1 && !currentIsMasque) {
                            protectCurrentSockets()
                        }

                        if (consecutiveFailures >= 2 && !isUserExplicitStop && _isRunning.value && WarpConfigManager.isAutoFailoverEnabled(this@WarpVpnService)) {
                            consecutiveFailures = 0
                            if (!currentIsMasque) {
                                consecutiveFailovers++
                                val currentConf = WarpConfigManager.currentConfig.value
                                val currentEp = WarpConfigManager.extractEndpoint(currentConf)
                                val nextEp = WarpEndpointOptimizer.getNextCandidateEndpoint(currentEp)
                                val updatedConf = WarpEndpointOptimizer.optimizeConfigString(currentConf, nextEp)
                                WarpConfigManager.saveConfig(this@WarpVpnService, updatedConf)
                                Log.i(TAG, "Periodic failover: rotating endpoint $currentEp -> $nextEp")
                                _connectionStatus.value = "Смена узла на $nextEp..."
                                startForegroundNotification("WARP: Смена узла ($nextEp)...")
                            } else {
                                Log.i(TAG, "Failover: reconnecting MASQUE HTTP/3 session...")
                                _connectionStatus.value = "Переподключение MASQUE..."
                                startForegroundNotification("WARP: Переподключение MASQUE...")
                            }

                            stopTunnelInternal()
                            delay(400)
                            if (_isRunning.value && !isUserExplicitStop) {
                                startTunnelInternal()
                            }
                            break
                        }
                    }
                }
            } catch (_: CancellationException) {
            } catch (e: Exception) {
                Log.w(TAG, "Watchdog error", e)
            }
        }
    }

    override fun onRevoke() {
        Log.i(TAG, "VPN revoked by OS")
        isUserExplicitStop = true
        watchdogJob?.cancel()
        watchdogJob = null
        unregisterNetworkCallback()
        stopTunnel()
        super.onRevoke()
    }

    override fun onDestroy() {
        isUserExplicitStop = true
        watchdogJob?.cancel()
        watchdogJob = null
        unregisterNetworkCallback()
        stopTunnel()
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun startTunnel() {
        if (_isRunning.value) {
            Log.w(TAG, "WARP tunnel already running")
            return
        }
        consecutiveFailovers = 0

        serviceScope.launch {
            try {
                startTunnelInternal()
            } catch (e: Exception) {
                Log.e(TAG, "Error starting WARP tunnel", e)
                _connectionStatus.value = "Ошибка: ${e.message}"
                if (isWarpAutoReconnectEnabled() && !isUserExplicitStop) {
                    _connectionStatus.value = "Ожидание сети..."
                    startForegroundNotification("Ожидание сети...")
                } else {
                    stopTunnel()
                }
            }
        }
    }

    private suspend fun startTunnelInternal() {
        _connectionStatus.value = "Подключение..."
        val loader = WarpLoaderManager.getActiveLoader(this@WarpVpnService)
        val caps = loader.capabilities
        val isMasqueMode = caps.supportsMasque && WarpConfigManager.isMasqueMode(this@WarpVpnService)

        val rawConfig = WarpConfigManager.currentConfig.value
        val parsed = AwgUapiFormatter.parseConfig(rawConfig)

        // Фикс бага #4: в режиме MASQUE не требуем WireGuard PrivateKey
        if (!isMasqueMode && parsed.privateKeyHex.isEmpty()) {
            throw IllegalStateException("В конфиге WARP отсутствует PrivateKey")
        }

        startForegroundNotification("Подключение к WARP v${loader.versionName}...")

        // Resolve letter-based/domain endpoints before creating TUN (prevents DNS deadlock & Go panic)
        var resolvedEndpoint = resolveEndpointToIp(parsed.peerEndpoint) ?: WarpEndpointOptimizer.pickRandomEndpoint()
        // Фикс бага #5: строгий whitelist портов применяется только для исторических загрузчиков, где он был в коде
        if (caps.enforceStrictPortWhitelist && caps.allowedPorts.isNotEmpty()) {
            val portNum = resolvedEndpoint.substringAfterLast(":", "").toIntOrNull()
            if (portNum == null || portNum !in caps.allowedPorts) {
                val ipPart = resolvedEndpoint.substringBefore(":")
                val fallbackHost = WarpEndpointOptimizer.pickRandomEndpoint().substringBefore(":")
                val effectiveIp = if (ipPart.isBlank() || ipPart.contains("cloudflareclient")) fallbackHost else ipPart
                resolvedEndpoint = "$effectiveIp:500"
            }
        }

        val isCellular = isActivePhysicalNetworkCellular()
        lastPhysicalIsCellular = isCellular
        val baseKeepalive = parsed.peerPersistentKeepalive ?: caps.defaultKeepalive
        val effectiveKeepalive = if (caps.supportsCellularStability && (isCellular || isGamingModeEnabled())) {
            10 // Частый keepalive держит UDP NAT на мобильном CGNAT и убирает «Соединение...» в Telegram
        } else if (caps.supportsCellularStability) {
            minOf(baseKeepalive, 15)
        } else {
            baseKeepalive
        }

        val finalParsed = parsed.copy(
            peerEndpoint = resolvedEndpoint,
            peerPersistentKeepalive = effectiveKeepalive
        )

        val modeTitle = if (isMasqueMode) {
            "Cloudflare WARP v${loader.versionName} (MASQUE)"
        } else {
            "Cloudflare WARP v${loader.versionName} (AWG)"
        }

        // Build TUN interface
        val builder = Builder()
        builder.setSession(modeTitle)
        builder.setConfigureIntent(
            PendingIntent.getActivity(
                this@WarpVpnService,
                0,
                Intent(this@WarpVpnService, MainActivity::class.java),
                PendingIntent.FLAG_IMMUTABLE
            )
        )

        val hasConfigIpv6 = finalParsed.addresses.any { it.contains(":") }
        val ipv6Enabled = isWarpIpv6Enabled(this@WarpVpnService) || hasConfigIpv6
        val tgFixEnabled = isWarpTgFixEnabled(this@WarpVpnService)
        val excludeLanEnabled = isWarpExcludeLanEnabled(this@WarpVpnService)

        // Add Addresses (Фикс бага #6: гарантируем минимум один IPv4 адрес)
        var addedV4Address = false
        for (addr in finalParsed.addresses) {
            try {
                val parts = addr.split("/")
                val ip = parts[0].trim()
                val isV6 = ip.contains(":")
                if (isV6 && !ipv6Enabled) {
                    continue
                }
                val prefix = if (parts.size > 1) parts[1].trim().toInt() else if (isV6) 128 else 32
                builder.addAddress(ip, prefix)
                if (!isV6) addedV4Address = true
            } catch (e: Exception) {
                Log.e(TAG, "Failed to parse address: $addr", e)
            }
        }
        if (!addedV4Address) {
            builder.addAddress("172.16.0.2", 32)
        }

        // Add Routes (default route for VPN, optionally excluding local LAN subnets)
        var hasV4 = false
        var hasV6 = false
        val useNativeExclude = excludeLanEnabled && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
        val useSplitNonLan = excludeLanEnabled && !useNativeExclude

        if (finalParsed.allowedIps.isNotEmpty()) {
            for (aip in finalParsed.allowedIps) {
                try {
                    val parts = aip.split("/")
                    val ip = parts[0].trim()
                    val isV6 = ip.contains(":")
                    if (isV6 && !ipv6Enabled) {
                        continue
                    }
                    val prefix = if (parts.size > 1) parts[1].trim().toInt() else if (isV6) 128 else 32
                    if (useSplitNonLan && !isV6 && ip == "0.0.0.0" && prefix == 0) {
                        addPublicNonLanV4Routes(builder)
                    } else if (useSplitNonLan && isV6 && (ip == "::" || ip == "0:0:0:0:0:0:0:0") && prefix == 0) {
                        builder.addRoute("2000::", 3)
                    } else {
                        builder.addRoute(ip, prefix)
                    }
                    if (isV6) hasV6 = true else hasV4 = true
                } catch (e: Exception) {
                    Log.e(TAG, "Failed to parse allowed ip route: $aip", e)
                }
            }
        }

        if (!hasV4) {
            if (useSplitNonLan) {
                addPublicNonLanV4Routes(builder)
            } else {
                builder.addRoute("0.0.0.0", 0)
            }
        }
        if (ipv6Enabled) {
            if (!hasV6) {
                try {
                    if (useSplitNonLan) {
                        builder.addRoute("2000::", 3)
                    } else {
                        builder.addRoute("::", 0)
                    }
                } catch (e: Exception) {
                    Log.w(TAG, "IPv6 route not supported on interface", e)
                }
            }
        }
        if (useNativeExclude) {
            applyNativeLanExclusions(builder, includeIpv6 = ipv6Enabled)
        }
        // Важно для Telegram: при выключенном IPv6 НЕ добавляем IPv6 sink (fd00::2 + ::/0),
        // иначе IPv6-сокеты Telegram к дата-центрам 2001:b28:... молча глотаются в чёрную дыру
        // без ответа ENETUNREACH и клиент зависает на «Соединение...».

        // Фикс бага #13: без перекрывающихся подсетей (91.108.0.0/16 уже покрывает 91.108.x/22)
        if (tgFixEnabled && !hasV4) {
            val telegramSubnets = listOf(
                "149.154.160.0" to 20,
                "91.108.0.0" to 16,
                "91.105.192.0" to 23,
                "95.161.64.0" to 20,
                "185.76.151.0" to 24
            )
            for ((tip, tprefix) in telegramSubnets) {
                try {
                    builder.addRoute(tip, tprefix)
                } catch (_: Exception) {}
            }
        }

        // Add DNS (Кастомный DNS-центр применяется только если поддерживается выбранным загрузчиком)
        val customDnsServers = if (caps.supportsCustomDns) WarpDnsManager.getDnsServers(this@WarpVpnService) else emptyList()
        val isForceOverride = isWarpDnsForceOverride()
        val dnsList = if (customDnsServers.isNotEmpty() && (!WarpDnsManager.isPrivateDnsActive(this@WarpVpnService) || isForceOverride)) {
            customDnsServers
        } else if (finalParsed.dnsServers.isNotEmpty()) {
            finalParsed.dnsServers
        } else {
            listOf("1.1.1.1", "1.0.0.1")
        }

        for (dns in dnsList) {
            val isV6Dns = dns.contains(":")
            if (isV6Dns && !ipv6Enabled) continue
            try {
                builder.addDnsServer(dns.trim())
            } catch (e: Exception) {
                Log.e(TAG, "Failed to add DNS: $dns", e)
            }
        }
        if (ipv6Enabled && dnsList.none { it.contains(":") }) {
            try {
                builder.addDnsServer("2606:4700:4700::1111")
            } catch (_: Exception) {}
        }

        val maxMtu = caps.defaultMtu.coerceAtLeast(1280)
        val effectiveMtu = minOf(finalParsed.mtu, maxMtu).coerceAtLeast(1280)
        builder.setMtu(effectiveMtu)
        Log.i(TAG, "WARP v${loader.versionName} TUN config: cellular=$isCellular, mtu=$effectiveMtu, keepalive=${effectiveKeepalive}s")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            builder.setMetered(false)
        }
        try {
            builder.allowBypass()
        } catch (_: Exception) {}

        // Всегда исключаем само приложение из TUN, чтобы полностью исключить routing loop
        // сокетов libwg-go.so / MASQUE на Android 14-15 / HyperOS
        try {
            builder.addDisallowedApplication(packageName)
        } catch (_: Exception) {}

        io.github.dovecoteescapee.byedpi.splittunnel.SplitTunnelManager.applySplitTunnel(
            builder = builder,
            context = this@WarpVpnService,
            excludeOwnPackage = true
        )

        // Establish TUN
        val pfd = builder.establish() ?: throw IllegalStateException("Не удалось создать TUN интерфейс")
        io.github.dovecoteescapee.byedpi.splittunnel.SplitTunnelManager.setUnderlyingPhysicalNetworks(this@WarpVpnService)
        tunFd = pfd

        if (isMasqueMode) {
            Log.i(TAG, "Starting Cloudflare WARP v${loader.versionName} via Mihomo MASQUE (HTTP/2 + SNI)...")
            val masqueConfig = WarpConfigManager.getMasqueConfig(this@WarpVpnService)
            WarpMasqueClient.start(this@WarpVpnService, pfd, masqueConfig)
            _isRunning.value = true
            val statusText = "Подключен (WARP v${loader.versionName} MASQUE)"
            _connectionStatus.value = statusText
            startForegroundNotification("🟢 $statusText: ${masqueConfig.endpointHost}:${masqueConfig.endpointPort}")
            Log.i(TAG, "WARP MASQUE tunnel successfully activated on port ${masqueConfig.endpointPort}")
            startWatchdog()
            return
        }

        // Используем высокоскоростное нативное ядро GoBackend с обходом ТСПУ (AWG 3.1) и защитой сокетов
        // Прокси-шлюз скрыт из интерфейса: не используем старый сохранённый флаг, чтобы не тормозить старт WARP
        val effectiveUapi = AwgUapiFormatter.toUapi(finalParsed, includeIpv6 = ipv6Enabled)
        Log.d(TAG, "Starting GoBackend.awgTurnOn (loader v${loader.versionName}) UAPI len=${effectiveUapi.length}, ep=$resolvedEndpoint")

        // Фикс бага #12: обнуляем tunFd после detachFd(), чтобы не закрывать чужой FD в stopTunnelInternal()
        val nativeFd = pfd.detachFd()
        tunFd = null
        val handle = GoBackend.awgTurnOn("awg0", nativeFd, effectiveUapi)
        if (handle < 0) {
            try {
                android.os.ParcelFileDescriptor.adoptFd(nativeFd).close()
            } catch (_: Exception) {}
            throw IllegalStateException("GoBackend.awgTurnOn завершился с ошибкой: $handle")
        }
        tunnelHandle = handle

        // Защита сокетов от зацикливания маршрутизации Android VPN
        val sockV4 = GoBackend.awgGetSocketV4(handle)
        val protV4 = if (sockV4 >= 0) protect(sockV4) else false
        val sockV6 = GoBackend.awgGetSocketV6(handle)
        val protV6 = if (sockV6 >= 0) protect(sockV6) else false
        Log.i(TAG, "Socket protection: v4=$sockV4($protV4), v6=$sockV6($protV6)")

        _isRunning.value = true
        val statusText = "Подключен (WARP v${loader.versionName})"
        _connectionStatus.value = statusText
        startForegroundNotification("🟢 $statusText: $resolvedEndpoint")
        Log.i(TAG, "WARP v${loader.versionName} tunnel activated. Handle: $handle")

        // Аутентичное поведение загрузчика v1.6: автозапуск TgWsProxy при включённом TG Fix
        if (caps.legacyAutoStartTgProxy && tgFixEnabled && !io.github.dovecoteescapee.byedpi.tgproxy.TgWsProxyService.isRunning.value) {
            try {
                io.github.dovecoteescapee.byedpi.tgproxy.TgWsProxyService.start(this@WarpVpnService)
            } catch (e: Exception) {
                Log.w(TAG, "Could not auto-start TgWsProxyService (v1.6 compat)", e)
            }
        }

        // Start ping and health watchdog
        startWatchdog()
    }

    private fun pauseTunnel() {
        if (!_isRunning.value || _isPaused.value) return
        _isPaused.value = true
        watchdogJob?.cancel()
        _connectionStatus.value = "Приостановлен"
        try {
            WarpMasqueClient.stop()
            ProxyGatewayManager.stopUdpRelay()
            if (tunnelHandle >= 0) {
                GoBackend.awgTurnOff(tunnelHandle)
                // Фикс бага #2: сбрасываем handle, чтобы избежать double-free при stop/resume
                tunnelHandle = -1
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error pausing tunnel", e)
        }
        startForegroundNotification("WARP (Приостановлен)")
    }

    private fun resumeTunnel() {
        if (!_isRunning.value || !_isPaused.value) return
        _isPaused.value = false
        serviceScope.launch {
            try {
                stopTunnelInternal()
                delay(200)
                startTunnelInternal()
            } catch (e: Exception) {
                Log.e(TAG, "Error resuming tunnel", e)
            }
        }
    }

    private suspend fun stopTunnelInternal() {
        try {
            WarpMasqueClient.stop()
            ProxyGatewayManager.stopUdpRelay()
            if (tunnelHandle >= 0) {
                GoBackend.awgTurnOff(tunnelHandle)
                tunnelHandle = -1
            }
            tunFd?.close()
            tunFd = null
        } catch (e: Exception) {
            Log.e(TAG, "Error stopping tunnel internally", e)
        }
    }

    private fun stopTunnel() {
        watchdogJob?.cancel()
        watchdogJob = null
        reconnectJob?.cancel()
        _warpPingMs.value = -1L

        serviceScope.launch {
            try {
                stopTunnelInternal()
            } finally {
                _isRunning.value = false
                _isPaused.value = false
                _connectionStatus.value = "Остановлен"
                stopForeground(true)
                stopSelf()
            }
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                NOTIFICATION_CHANNEL_ID,
                "Cloudflare WARP VPN",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Уведомления службы Cloudflare WARP туннеля"
                setShowBadge(false)
            }
            val manager = getSystemService(NotificationManager::class.java)
            manager?.createNotificationChannel(channel)
        }
    }

    private fun startForegroundNotification(text: String) {
        val notificationIntent = Intent(this, MainActivity::class.java)
        val pendingIntent = PendingIntent.getActivity(
            this,
            0,
            notificationIntent,
            PendingIntent.FLAG_IMMUTABLE
        )

        val paused = _isPaused.value
        val pauseAction = if (paused) {
            val resumeIntent = PendingIntent.getService(
                this,
                202,
                Intent(this, WarpVpnService::class.java).apply { action = ACTION_RESUME },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            NotificationCompat.Action.Builder(
                R.drawable.ic_play_arrow_24,
                getString(R.string.action_resume),
                resumeIntent
            ).build()
        } else {
            val pauseIntent = PendingIntent.getService(
                this,
                202,
                Intent(this, WarpVpnService::class.java).apply { action = ACTION_PAUSE },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            NotificationCompat.Action.Builder(
                R.drawable.ic_pause_24,
                getString(R.string.action_pause),
                pauseIntent
            ).build()
        }

        val stopIntent = PendingIntent.getService(
            this,
            201,
            Intent(this, WarpVpnService::class.java).apply { action = ACTION_STOP },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val stopAction = NotificationCompat.Action.Builder(
            R.drawable.ic_stop_24,
            getString(R.string.action_stop),
            stopIntent
        ).build()

        val isMasque = WarpConfigManager.isMasqueMode(this)
        val title = if (isMasque) "Cloudflare WARP (MASQUE HTTP/3)" else "Cloudflare WARP (AmneziaWG 3.1)"
        val builder = NotificationCompat.Builder(this, NOTIFICATION_CHANNEL_ID)
            .setContentTitle(title)
            .setContentText(text)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentIntent(pendingIntent)
            .addAction(pauseAction)
            .addAction(stopAction)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)

        io.github.dovecoteescapee.byedpi.island.NotificationIslandHelper.applyHyperOsFocus(
            builder,
            this,
            io.github.dovecoteescapee.byedpi.island.ServiceSwitchController.MODE_WARP
        )

        val notification: Notification = builder.build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                FOREGROUND_SERVICE_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            )
        } else {
            startForeground(FOREGROUND_SERVICE_ID, notification)
        }
    }

    private fun addPublicNonLanV4Routes(builder: Builder) {
        for ((ip, prefix) in PUBLIC_NON_LAN_V4_ROUTES) {
            try {
                builder.addRoute(ip, prefix)
            } catch (e: Exception) {
                Log.w(TAG, "Failed to add public route $ip/$prefix: ${e.message}")
            }
        }
        Log.i(TAG, "Applied split non-LAN IPv4 routes (${PUBLIC_NON_LAN_V4_ROUTES.size} blocks)")
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private fun applyNativeLanExclusions(builder: Builder, includeIpv6: Boolean) {
        var applied = 0
        for ((ip, prefix) in LAN_V4_SUBNETS) {
            try {
                builder.excludeRoute(IpPrefix(InetAddress.getByName(ip), prefix))
                applied++
            } catch (e: Exception) {
                Log.w(TAG, "Failed to exclude LAN IPv4 route $ip/$prefix: ${e.message}")
            }
        }
        if (includeIpv6) {
            for ((ip, prefix) in LAN_V6_SUBNETS) {
                try {
                    builder.excludeRoute(IpPrefix(InetAddress.getByName(ip), prefix))
                    applied++
                } catch (e: Exception) {
                    Log.w(TAG, "Failed to exclude LAN IPv6 route $ip/$prefix: ${e.message}")
                }
            }
        }
        Log.i(TAG, "Applied native Android 13+ LAN route exclusions: $applied subnets (ipv6=$includeIpv6)")
    }

    private suspend fun resolveEndpointToIp(endpoint: String?): String? {
        if (endpoint.isNullOrBlank()) return endpoint
        return withContext(Dispatchers.IO) {
            try {
                val lastColon = endpoint.lastIndexOf(':')
                if (lastColon <= 0) return@withContext endpoint
                val host = endpoint.substring(0, lastColon).trim().removePrefix("[").removeSuffix("]")
                val port = endpoint.substring(lastColon + 1).trim()

                // If already IPv4 or IPv6
                if (host.matches(Regex("""^\d{1,3}\.\d{1,3}\.\d{1,3}\.\d{1,3}$""")) || host.contains(':')) {
                    return@withContext endpoint
                }

                // Resolve domain name using DNS before creating the VPN interface
                val addresses = InetAddress.getAllByName(host)
                val ip = addresses.firstOrNull { it is java.net.Inet4Address }?.hostAddress
                    ?: addresses.firstOrNull()?.hostAddress
                    ?: host

                if (ip.contains(':')) "[$ip]:$port" else "$ip:$port"
            } catch (e: Exception) {
                Log.e(TAG, "Failed to resolve endpoint domain: $endpoint", e)
                endpoint
            }
        }
    }
}

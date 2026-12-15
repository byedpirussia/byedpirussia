package io.github.dovecoteescapee.byedpi.utility

import android.content.Context
import android.util.Log
import io.github.dovecoteescapee.byedpi.data.AppStatus
import io.github.dovecoteescapee.byedpi.services.appStatus
import io.github.dovecoteescapee.byedpi.vless.VlessVpnService
import io.github.dovecoteescapee.byedpi.warp.WarpConfigManager
import io.github.dovecoteescapee.byedpi.warp.WarpVpnService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.BufferedOutputStream
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.URL
import java.util.Random

/**
 * Built-in speed test (ping, download, upload) for MainActivity.
 * Automatically routes traffic through the active tunnel:
 * - WARP (AWG): goes through system VPN TUN (own package is not excluded, sockets are protected).
 * - VLESS: routes explicitly through local Xray SOCKS5 (127.0.0.1:10808).
 * - ByeDPI: routes explicitly through local ByeDPI SOCKS5.
 * Verifies real exit route via Cloudflare trace (warp=on/off + country code).
 */
object SpeedTestRunner {

    private const val TAG = "SpeedTestRunner"
    private const val USER_AGENT =
        "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"

    enum class Phase {
        PING,
        DOWNLOAD,
        UPLOAD,
        DONE
    }

    data class Progress(
        val phase: Phase,
        val percent: Int,
        val pingMs: Long? = null,
        val downloadMbps: Double? = null,
        val uploadMbps: Double? = null,
        val statusText: String
    )

    data class Result(
        val pingMs: Long?,
        val downloadMbps: Double?,
        val uploadMbps: Double?,
        val serverName: String,
        val routeLabel: String
    )

    private val pingUrls = listOf(
        "https://speed.cloudflare.com/__down?bytes=0" to "Cloudflare",
        "https://www.gstatic.com/generate_204" to "Google",
        "https://ya.ru/generate_204" to "Yandex"
    )

    private val downloadUrls = listOf(
        "https://cachefly.cachefly.net/10mb.test" to "CacheFly",
        "https://mirror.yandex.ru/debian/ls-lR.gz" to "Yandex",
        "https://dl.google.com/dl/android/aosp/android-cts-media-1.5.zip" to "Google"
    )

    private val uploadUrls = listOf(
        "https://speed.cloudflare.com/__up" to "Cloudflare",
        "https://postman-echo.com/post" to "Postman"
    )

    private fun resolveActiveProxy(context: Context): Pair<Proxy, String> {
        return when {
            VlessVpnService.isRunning.value -> {
                Proxy(Proxy.Type.SOCKS, InetSocketAddress("127.0.0.1", VlessVpnService.SOCKS_PORT)) to "VLESS"
            }
            appStatus.first == AppStatus.Running -> {
                val prefs = context.getPreferences()
                val ip = prefs.getString("byedpi_proxy_ip", "127.0.0.1") ?: "127.0.0.1"
                val port = prefs.getString("byedpi_proxy_port", "1080")?.toIntOrNull() ?: 1080
                Proxy(Proxy.Type.SOCKS, InetSocketAddress(ip, port)) to "ByeDPI"
            }
            WarpVpnService.isRunning.value -> {
                val isMasque = WarpConfigManager.isMasqueMode(context)
                Proxy.NO_PROXY to if (isMasque) "WARP MASQUE" else "WARP"
            }
            else -> Proxy.NO_PROXY to "Напрямую"
        }
    }

    private fun openConn(urlStr: String, proxy: Proxy): HttpURLConnection {
        val url = URL(urlStr)
        return (if (proxy == Proxy.NO_PROXY) url.openConnection() else url.openConnection(proxy)) as HttpURLConnection
    }

    private suspend fun detectRoute(proxy: Proxy, expectedMode: String): String {
        var conn: HttpURLConnection? = null
        try {
            currentCoroutineContext().ensureActive()
            conn = openConn("https://www.cloudflare.com/cdn-cgi/trace", proxy).apply {
                requestMethod = "GET"
                connectTimeout = 2000
                readTimeout = 2000
                useCaches = false
                setRequestProperty("User-Agent", USER_AGENT)
            }
            if (conn.responseCode in 200..299) {
                val body = conn.inputStream.bufferedReader().use { it.readText() }
                var warpVal = ""
                var locVal = ""
                for (line in body.lineSequence()) {
                    if (line.startsWith("warp=")) warpVal = line.substringAfter("warp=").trim()
                    if (line.startsWith("loc=")) locVal = line.substringAfter("loc=").trim()
                }
                Log.i(TAG, "Route trace: expected=$expectedMode, warp=$warpVal, loc=$locVal")
                val locSuffix = if (locVal.isNotEmpty()) " ($locVal)" else ""
                return when {
                    warpVal.equals("on", ignoreCase = true) || warpVal.equals("plus", ignoreCase = true) ->
                        "WARP$locSuffix"
                    expectedMode == "VLESS" -> "VLESS$locSuffix"
                    expectedMode == "ByeDPI" -> "ByeDPI$locSuffix"
                    expectedMode.startsWith("WARP") -> "Мимо WARP$locSuffix"
                    else -> "Напрямую$locSuffix"
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Route trace failed: ${e.javaClass.simpleName}: ${e.message}")
        } finally {
            conn?.disconnect()
        }
        return expectedMode
    }

    suspend fun run(
        context: Context,
        onProgress: (Progress) -> Unit
    ): Result = withContext(Dispatchers.IO) {
        val (proxy, expectedMode) = resolveActiveProxy(context)
        var usedServer = "CacheFly"
        Log.i(TAG, "Starting speed test (mode=$expectedMode, proxy=$proxy)")

        // 0. Detect actual exit route
        onProgress(
            Progress(
                phase = Phase.PING,
                percent = 6,
                statusText = "Проверка маршрута ($expectedMode)..."
            )
        )
        val routeLabel = detectRoute(proxy, expectedMode)
        currentCoroutineContext().ensureActive()

        // 1. Ping (median of 3 probes)
        onProgress(
            Progress(
                phase = Phase.PING,
                percent = 12,
                statusText = "Пинг • $routeLabel..."
            )
        )
        val (pingMs, pingServer) = measurePing(proxy)
        if (pingServer != null) usedServer = pingServer
        Log.i(TAG, "Ping result: ${pingMs}ms ($pingServer, route=$routeLabel)")
        currentCoroutineContext().ensureActive()

        onProgress(
            Progress(
                phase = Phase.DOWNLOAD,
                percent = 22,
                pingMs = pingMs,
                statusText = "Скачивание • $routeLabel..."
            )
        )

        // 2. Download (~4.5s max)
        val (downMbps, downServer) = measureDownload(proxy) { liveMbps, frac, label ->
            val pct = (22 + (frac * 44f)).toInt().coerceIn(22, 66)
            onProgress(
                Progress(
                    phase = Phase.DOWNLOAD,
                    percent = pct,
                    pingMs = pingMs,
                    downloadMbps = liveMbps,
                    statusText = "Скачивание • $routeLabel ($label)..."
                )
            )
        }
        if (downServer != null) usedServer = downServer
        Log.i(TAG, "Download result: $downMbps Mbps ($downServer, route=$routeLabel)")
        currentCoroutineContext().ensureActive()

        onProgress(
            Progress(
                phase = Phase.UPLOAD,
                percent = 68,
                pingMs = pingMs,
                downloadMbps = downMbps,
                statusText = "Отдача • $routeLabel..."
            )
        )

        // 3. Upload (~4s max)
        val upMbps = measureUpload(proxy) { liveMbps, frac, label ->
            val pct = (68 + (frac * 30f)).toInt().coerceIn(68, 98)
            onProgress(
                Progress(
                    phase = Phase.UPLOAD,
                    percent = pct,
                    pingMs = pingMs,
                    downloadMbps = downMbps,
                    uploadMbps = liveMbps,
                    statusText = "Отдача • $routeLabel ($label)..."
                )
            )
        }
        Log.i(TAG, "Upload result: $upMbps Mbps (route=$routeLabel)")
        currentCoroutineContext().ensureActive()

        onProgress(
            Progress(
                phase = Phase.DONE,
                percent = 100,
                pingMs = pingMs,
                downloadMbps = downMbps,
                uploadMbps = upMbps,
                statusText = "$routeLabel • $usedServer"
            )
        )

        Result(
            pingMs = pingMs,
            downloadMbps = downMbps,
            uploadMbps = upMbps,
            serverName = usedServer,
            routeLabel = routeLabel
        )
    }

    private suspend fun measurePing(proxy: Proxy): Pair<Long?, String?> {
        for ((urlStr, label) in pingUrls) {
            val samples = mutableListOf<Long>()
            for (i in 0 until 3) {
                currentCoroutineContext().ensureActive()
                var conn: HttpURLConnection? = null
                try {
                    val startNs = System.nanoTime()
                    conn = openConn(urlStr, proxy).apply {
                        requestMethod = "GET"
                        instanceFollowRedirects = true
                        connectTimeout = 2500
                        readTimeout = 2500
                        useCaches = false
                        setRequestProperty("Cache-Control", "no-cache")
                        setRequestProperty("User-Agent", USER_AGENT)
                    }
                    val code = conn.responseCode
                    if (code in 200..399) {
                        val elapsedMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(1L)
                        samples.add(elapsedMs)
                    } else {
                        Log.w(TAG, "Ping $label HTTP $code")
                        break
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, "Ping $label failed: ${e.javaClass.simpleName}: ${e.message}")
                    if (samples.isEmpty()) break
                } finally {
                    conn?.disconnect()
                }
            }
            if (samples.isNotEmpty()) {
                samples.sort()
                val median = samples[samples.size / 2]
                return median to label
            }
        }
        return null to null
    }

    private suspend fun measureDownload(
        proxy: Proxy,
        onTick: (mbps: Double, fraction: Float, serverLabel: String) -> Unit
    ): Pair<Double?, String?> {
        val maxDurationMs = 4500L
        val minValidBytes = 64 * 1024L
        val buffer = ByteArray(32 * 1024)

        for ((urlStr, label) in downloadUrls) {
            currentCoroutineContext().ensureActive()
            var conn: HttpURLConnection? = null
            var totalBytes = 0L
            var startNs = 0L
            try {
                Log.d(TAG, "Download trying $label ($urlStr)")
                conn = openConn(urlStr, proxy).apply {
                    requestMethod = "GET"
                    instanceFollowRedirects = true
                    connectTimeout = 2500
                    readTimeout = 2500
                    useCaches = false
                    setRequestProperty("Cache-Control", "no-cache")
                    setRequestProperty("Accept-Encoding", "identity")
                    setRequestProperty("User-Agent", USER_AGENT)
                }
                val code = conn.responseCode
                if (code !in 200..299) {
                    Log.w(TAG, "Download $label HTTP $code")
                    continue
                }

                startNs = System.nanoTime()
                var lastEmitMs = 0L

                conn.inputStream.use { input ->
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val read = input.read(buffer)
                        if (read <= 0) break
                        totalBytes += read

                        val elapsedMs = (System.nanoTime() - startNs) / 1_000_000L
                        if (elapsedMs - lastEmitMs >= 120L && elapsedMs >= 60L && totalBytes >= 32 * 1024L) {
                            lastEmitMs = elapsedMs
                            val mbps = (totalBytes * 8.0) / (elapsedMs / 1000.0) / 1_000_000.0
                            val frac = (elapsedMs.toFloat() / maxDurationMs.toFloat()).coerceIn(0f, 1f)
                            onTick(mbps, frac, label)
                        }
                        if (elapsedMs >= maxDurationMs) break
                    }
                }

                val totalMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(1L)
                if (totalBytes >= minValidBytes) {
                    val finalMbps = (totalBytes * 8.0) / (totalMs / 1000.0) / 1_000_000.0
                    onTick(finalMbps, 1f, label)
                    Log.d(TAG, "Download $label OK: $totalBytes B in ${totalMs}ms = $finalMbps Mbps")
                    return finalMbps to label
                } else {
                    Log.w(TAG, "Download $label too few bytes ($totalBytes B), trying next mirror")
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Download $label failed after $totalBytes B: ${e.javaClass.simpleName}: ${e.message}")
                if (totalBytes >= 512 * 1024L && startNs > 0L) {
                    val totalMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(1L)
                    val finalMbps = (totalBytes * 8.0) / (totalMs / 1000.0) / 1_000_000.0
                    onTick(finalMbps, 1f, label)
                    return finalMbps to label
                }
            } finally {
                conn?.disconnect()
            }
        }
        return null to null
    }

    private suspend fun measureUpload(
        proxy: Proxy,
        onTick: (mbps: Double, fraction: Float, serverLabel: String) -> Unit
    ): Double? {
        val targetBytes = 2 * 1024 * 1024 // 2 MB fixed length
        val maxDurationMs = 4000L
        val chunk = ByteArray(32 * 1024)
        Random(42L).nextBytes(chunk)

        for ((urlStr, label) in uploadUrls) {
            currentCoroutineContext().ensureActive()
            var conn: HttpURLConnection? = null
            try {
                Log.d(TAG, "Upload trying $label ($urlStr)")
                conn = openConn(urlStr, proxy).apply {
                    requestMethod = "POST"
                    doOutput = true
                    instanceFollowRedirects = true
                    connectTimeout = 2500
                    readTimeout = 3500
                    useCaches = false
                    setFixedLengthStreamingMode(targetBytes)
                    setRequestProperty("Content-Type", "application/octet-stream")
                    setRequestProperty("User-Agent", USER_AGENT)
                }

                val startNs = System.nanoTime()
                var sentBytes = 0L
                var lastEmitMs = 0L

                BufferedOutputStream(conn.outputStream, chunk.size).use { out ->
                    while (sentBytes < targetBytes) {
                        currentCoroutineContext().ensureActive()
                        val toWrite = minOf(chunk.size.toLong(), targetBytes - sentBytes).toInt()
                        out.write(chunk, 0, toWrite)
                        sentBytes += toWrite

                        val elapsedMs = (System.nanoTime() - startNs) / 1_000_000L
                        if (elapsedMs - lastEmitMs >= 120L && elapsedMs >= 60L) {
                            lastEmitMs = elapsedMs
                            val mbps = (sentBytes * 8.0) / (elapsedMs / 1000.0) / 1_000_000.0
                            val frac = maxOf(
                                elapsedMs.toFloat() / maxDurationMs.toFloat(),
                                sentBytes.toFloat() / targetBytes.toFloat()
                            ).coerceIn(0f, 1f)
                            onTick(mbps, frac, label)
                        }
                        if (elapsedMs >= maxDurationMs) break
                    }
                    out.flush()
                }

                val code = try { conn.responseCode } catch (_: Exception) { -1 }
                val totalMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(1L)
                val ok = if (sentBytes == targetBytes.toLong()) {
                    code in 200..499
                } else {
                    sentBytes >= 128 * 1024L && (code == -1 || code in 200..499)
                }

                if (ok && sentBytes >= 64 * 1024L) {
                    val finalMbps = (sentBytes * 8.0) / (totalMs / 1000.0) / 1_000_000.0
                    onTick(finalMbps, 1f, label)
                    Log.d(TAG, "Upload $label OK: $sentBytes B in ${totalMs}ms = $finalMbps Mbps")
                    return finalMbps
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Upload $label failed: ${e.javaClass.simpleName}: ${e.message}")
            } finally {
                conn?.disconnect()
            }
        }
        return null
    }
}

package io.github.dovecoteescapee.byedpi.warp

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URL

object ProxyGatewayManager {
    private const val PREFS_NAME = "proxy_gateway_prefs"
    private const val KEY_ENABLED = "gateway_enabled"
    private const val KEY_ACTIVATED = "gateway_activated"
    private const val KEY_ACTIVATION_CODE = "gateway_activation_code"
    private const val KEY_HOST = "gateway_host"
    private const val KEY_PORT = "gateway_port"
    private const val KEY_PING = "gateway_ping"

    data class ProxyNode(val host: String, val port: Int, val pingMs: Long)

    fun isActivated(context: Context): Boolean =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).getBoolean(KEY_ACTIVATED, false)

    fun setActivated(context: Context, activated: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit().putBoolean(KEY_ACTIVATED, activated).apply()
    }

    fun getOrCreateActivationCode(context: Context): String {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val existing = prefs.getString(KEY_ACTIVATION_CODE, null)
        if (!existing.isNullOrBlank()) return existing
        val chars = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
        val code = "BDR-" + (1..6).map { chars.random() }.joinToString("")
        prefs.edit().putString(KEY_ACTIVATION_CODE, code).apply()
        return code
    }

    fun isEnabled(context: Context): Boolean =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).getBoolean(KEY_ENABLED, false)

    fun setEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit().putBoolean(KEY_ENABLED, enabled).apply()
    }

    fun getSelectedProxy(context: Context): ProxyNode? {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val host = prefs.getString(KEY_HOST, null) ?: return null
        val port = prefs.getInt(KEY_PORT, 0)
        val ping = prefs.getLong(KEY_PING, -1L)
        if (port <= 0) return null
        return ProxyNode(host, port, ping)
    }

    fun saveSelectedProxy(context: Context, node: ProxyNode) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
            .putString(KEY_HOST, node.host)
            .putInt(KEY_PORT, node.port)
            .putLong(KEY_PING, node.pingMs)
            .apply()
    }

    suspend fun findBestProxy(limitToTest: Int = 500): ProxyNode? = withContext(Dispatchers.IO) {
        val rawList = try {
            val conn = URL("https://raw.githubusercontent.com/TheSpeedX/PROXY-List/master/socks5.txt").openConnection()
            conn.connectTimeout = 5000
            conn.readTimeout = 5000
            conn.getInputStream().bufferedReader().readLines()
                .map { it.trim() }
                .filter { it.contains(":") }
                .take(limitToTest)
        } catch (_: Exception) {
            emptyList()
        }

        if (rawList.isEmpty()) return@withContext null

        android.util.Log.i("ProxyGatewayManager", "Downloaded ${rawList.size} proxies, testing...")
        val semaphore = Semaphore(32)
        val results = coroutineScope {
            rawList.map { line ->
                async(Dispatchers.IO) {
                    semaphore.withPermit {
                        val parts = line.split(":")
                        if (parts.size != 2) return@withPermit null
                        val host = parts[0]
                        val port = parts[1].toIntOrNull() ?: return@withPermit null
                        testSocks5Forward(host, port)
                    }
                }
            }.awaitAll().filterNotNull()
        }

        val top30 = results.sortedBy { it.pingMs }.take(30)
        android.util.Log.i("ProxyGatewayManager", "Stage 1 passed: ${results.size}, testing top ${top30.size} on Google HTTPS...")
        if (top30.isEmpty()) return@withContext null

        val verified = coroutineScope {
            top30.map { node ->
                async(Dispatchers.IO) {
                    val ok = testGoogleHttps(node.host, node.port)
                    android.util.Log.d("ProxyGatewayManager", "Google HTTPS ${node.host}:${node.port} -> $ok (${node.pingMs} ms)")
                    if (ok) node else null
                }
            }.awaitAll().filterNotNull()
        }
        val best = verified.minByOrNull { it.pingMs }
        android.util.Log.i("ProxyGatewayManager", "Best verified proxy: $best")
        best
    }

    private fun testGoogleHttps(host: String, port: Int): Boolean {
        return try {
            val proxy = java.net.Proxy(java.net.Proxy.Type.SOCKS, InetSocketAddress(host, port))
            val conn = URL("https://www.google.com/generate_204").openConnection(proxy) as java.net.HttpURLConnection
            conn.connectTimeout = 3000
            conn.readTimeout = 3000
            conn.instanceFollowRedirects = false
            val code = conn.responseCode
            conn.disconnect()
            code in 200..399
        } catch (_: Exception) {
            false
        }
    }

    private var relayTcpSocket: Socket? = null
    private var relayUdpSocket: java.net.DatagramSocket? = null
    @Volatile private var relayRunning = false

    fun stopUdpRelay() {
        relayRunning = false
        try { relayUdpSocket?.close() } catch (_: Exception) {}
        try { relayTcpSocket?.close() } catch (_: Exception) {}
        relayUdpSocket = null
        relayTcpSocket = null
    }

    fun startUdpRelay(
        proxyHost: String,
        proxyPort: Int,
        targetHost: String,
        targetPort: Int,
        vpnService: android.net.VpnService? = null
    ): Int? {
        stopUdpRelay()
        return try {
            val tcp = Socket()
            vpnService?.protect(tcp)
            tcp.connect(InetSocketAddress(proxyHost, proxyPort), 3000)
            tcp.soTimeout = 3000
            val out = tcp.getOutputStream()
            val inp = tcp.getInputStream()

            out.write(byteArrayOf(0x05, 0x01, 0x00))
            out.flush()
            val auth = ByteArray(2)
            if (inp.read(auth) != 2 || auth[1] != 0x00.toByte()) {
                tcp.close()
                return null
            }

            // UDP ASSOCIATE
            out.write(byteArrayOf(0x05, 0x03, 0x00, 0x01, 0, 0, 0, 0, 0, 0))
            out.flush()
            val resp = ByteArray(10)
            java.io.DataInputStream(inp).readFully(resp)
            if (resp[1] != 0x00.toByte()) {
                tcp.close()
                return null
            }

            val bndIp = "${resp[4].toInt() and 0xFF}.${resp[5].toInt() and 0xFF}.${resp[6].toInt() and 0xFF}.${resp[7].toInt() and 0xFF}"
            val bndHost = if (bndIp == "0.0.0.0") proxyHost else bndIp
            val bndPort = ((resp[8].toInt() and 0xFF) shl 8) or (resp[9].toInt() and 0xFF)
            val bndAddr = java.net.InetAddress.getByName(bndHost)

            val localSock = java.net.DatagramSocket(0, java.net.InetAddress.getByName("127.0.0.1"))
            vpnService?.protect(localSock)
            relayTcpSocket = tcp
            relayUdpSocket = localSock
            relayRunning = true

            val targetIpBytes = java.net.InetAddress.getByName(targetHost).address
            val socksHeader = byteArrayOf(
                0x00, 0x00, 0x00, 0x01,
                targetIpBytes[0], targetIpBytes[1], targetIpBytes[2], targetIpBytes[3],
                ((targetPort shr 8) and 0xFF).toByte(), (targetPort and 0xFF).toByte()
            )

            var clientAddr: java.net.InetAddress? = null
            var clientPort = 0

            Thread {
                val buf = ByteArray(4096)
                while (relayRunning) {
                    try {
                        val pkt = java.net.DatagramPacket(buf, buf.size)
                        localSock.receive(pkt)
                        if (pkt.address == bndAddr && pkt.port == bndPort) {
                            // Inbound from SOCKS5 -> strip 10-byte IPv4 header
                            if (pkt.length > 10 && clientAddr != null) {
                                val payload = pkt.data.copyOfRange(10, pkt.length)
                                localSock.send(java.net.DatagramPacket(payload, payload.size, clientAddr, clientPort))
                            }
                        } else {
                            // Outbound from GoBackend -> wrap with SOCKS5 header
                            clientAddr = pkt.address
                            clientPort = pkt.port
                            val wrapped = socksHeader + pkt.data.copyOfRange(0, pkt.length)
                            localSock.send(java.net.DatagramPacket(wrapped, wrapped.size, bndAddr, bndPort))
                        }
                    } catch (_: Exception) {
                        if (!relayRunning) break
                    }
                }
            }.apply { isDaemon = true; start() }

            localSock.localPort
        } catch (e: Exception) {
            android.util.Log.e("ProxyGatewayManager", "startUdpRelay failed for $proxyHost:$proxyPort", e)
            stopUdpRelay()
            null
        }
    }

    private fun testSocks5Forward(host: String, port: Int): ProxyNode? {
        val start = System.currentTimeMillis()
        return try {
            Socket().use { s ->
                s.connect(InetSocketAddress(host, port), 2000)
                s.soTimeout = 2000
                val out = s.getOutputStream()
                val inp = s.getInputStream()

                // SOCKS5 greeting
                out.write(byteArrayOf(0x05, 0x01, 0x00))
                out.flush()
                val authResp = ByteArray(2)
                if (inp.read(authResp) != 2 || authResp[0] != 0x05.toByte() || authResp[1] != 0x00.toByte()) {
                    return null
                }

                // SOCKS5 CONNECT to google.com:443 (real website check)
                val domain = "google.com".toByteArray(Charsets.US_ASCII)
                val req = byteArrayOf(0x05, 0x01, 0x00, 0x03, domain.size.toByte()) +
                    domain + byteArrayOf(0x01, 0xBB.toByte())
                out.write(req)
                out.flush()
                val connResp = ByteArray(10)
                val read = inp.read(connResp)
                if (read >= 2 && connResp[1] == 0x00.toByte()) {
                    val ping = (System.currentTimeMillis() - start).coerceAtLeast(1L)
                    ProxyNode(host, port, ping)
                } else {
                    null
                }
            }
        } catch (_: Exception) {
            null
        }
    }
}

package io.github.dovecoteescapee.byedpi.warp

import android.content.Context
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.BufferedReader
import java.net.HttpURLConnection
import java.net.URL
import kotlin.random.Random

object WarpGenerator {

    private const val TAG = "WarpGenerator"

    /**
     * Собственные зеркала генератора конфигов Cloudflare WARP (AWG 3.1 & MASQUE).
     * Сторонние зеркала полностью удалены.
     */
    val MIRROR_API_ENDPOINTS = listOf(
        "https://warp-three-ebon.vercel.app/api/generate",
        "https://warp1-iota.vercel.app/api/generate",
        "https://warp2-three.vercel.app/api/generate",
        "https://warp3-beta.vercel.app/api/generate"
    )

    data class WarpProfile(
        val privKey: String,
        val peerPub: String,
        val clientIpv4: String,
        val clientIpv6: String,
        val endpoint: String,
        val rawAwgConfig: String = ""
    ) {
        fun toAmneziaWgConfig(version: String = "3.1"): String {
            if (rawAwgConfig.isNotBlank() &&
                (rawAwgConfig.contains("RandomTrailers", ignoreCase = true) ||
                    (rawAwgConfig.contains("H1 =") && rawAwgConfig.contains("I1 =")))
            ) {
                var clean = rawAwgConfig.trim()
                if (clean.contains("engage.cloudflareclient.com")) {
                    clean = clean.replace(
                        Regex("""(?m)^Endpoint\s*=\s*engage\.cloudflareclient\.com:\d+.*$"""),
                        "Endpoint = $endpoint"
                    )
                }
                return clean
            }
            return """[Interface]
PrivateKey = $privKey
Address = $clientIpv4, $clientIpv6
DNS = 1.1.1.1, 1.0.0.1, 2606:4700:4700::1111, 2606:4700:4700::1001
MTU = 1280
S1 = 0
S2 = 0
S3 = 0
S4 = 0
Jc = 16
Jmin = 40
Jmax = 70
H1 = 1
H2 = 2
H3 = 3
H4 = 4
I1 = <b 0xc50000000108><r 8><b 0x00004001><r 4><b 0x0000000000000000><t><r 1170>
RandomTrailers = on
DisableCookies = on

[Peer]
PublicKey = $peerPub
AllowedIPs = 0.0.0.0/0, ::/0
Endpoint = $endpoint
PersistentKeepalive = 15
""".trimIndent()
        }
    }

    data class WarpMasqueProfile(
        val privKey: String,
        val peerPub: String,
        val clientIpv4: String,
        val clientIpv6: String,
        val endpoint: String = "engage.cloudflareclient.com:443",
        val sni: String = "engage.cloudflareclient.com",
        val path: String = "/cdn-cgi/warp/masque",
        val network: String = "h3",
        val rawYaml: String = "",
        val deliveryId: String = "",
        val fileName: String = "warp_masque.yaml",
        val workingAwgConfig: String = ""
    ) {
        fun toMasqueUri(): String {
            return "masque://$privKey@$endpoint/?pub=$peerPub&ip=$clientIpv4&sni=$sni&network=$network#Cloudflare+WARP+MASQUE"
        }

        fun toClashYaml(): String = rawYaml

        fun toMasqueConfig(): WarpMasqueClient.MasqueConfig {
            val parts = endpoint.split(":")
            val host = parts[0].ifBlank { "162.159.198.2" }
            val port = if (parts.size > 1) {
                parts[1].toIntOrNull() ?: 443
            } else 443
            return WarpMasqueClient.MasqueConfig(
                privateKey = privKey,
                peerPublicKey = peerPub,
                clientIpv4 = clientIpv4,
                clientIpv6 = clientIpv6,
                endpointHost = host,
                endpointPort = port,
                sni = sni,
                path = path,
                rawYaml = rawYaml
            )
        }
    }

    private fun generateRandomEndpoint(): String {
        return WarpEndpointOptimizer.pickRandomEndpoint()
    }

    enum class IpRegionMode(val tag: String) {
        RUSSIAN_STANDARD("RU"),
        FOREIGN_BETA("Foreign β")
    }

    data class GenOptions(
        val regionMode: IpRegionMode = IpRegionMode.RUSSIAN_STANDARD,
        val dnsId: String = "cf",
        val fullAwgStack: Boolean = true,
        val ipv6: Boolean = true
    )

    private val FOREIGN_BETA_ENDPOINTS = listOf(
        "188.114.97.66:4500",
        "188.114.96.125:4500"
    )

    private fun buildAwg31RequestBody(
        options: GenOptions = GenOptions(),
        persistentKeepalive: Int? = 15
    ): String {
        val protocols = org.json.JSONArray()
            .put("awg10")
            .put("awg20")
        if (options.fullAwgStack) {
            protocols.put("awg30")
            protocols.put("awg31")
        }

        val awgObj = JSONObject().apply {
            put("protocols", protocols)
            put("mask", "fixed")
            put("junkPreset", "default")
            put("junk", JSONObject().apply {
                put("jc", 16)
                put("jmin", 40)
                put("jmax", 70)
            })
            val rangesObj = JSONObject()
            if (options.fullAwgStack) {
                rangesObj.put("contentPaddingAddition", "27-97")
                rangesObj.put("rekeyAfterTime", "116-131")
                rangesObj.put("rekeyTimeout", "6-9")
                rangesObj.put("rejectAfterTime", "171-196")
                rangesObj.put("keepaliveTimeout", "9-16")
                rangesObj.put("maxHandshakeAttempts", "18-26")
            }
            put("ranges", rangesObj)
            put("randomTrailers", options.fullAwgStack)
            put("disableCookies", options.fullAwgStack)
        }

        val isForeign = options.regionMode == IpRegionMode.FOREIGN_BETA
        val chosenEndpoint = if (isForeign) {
            FOREIGN_BETA_ENDPOINTS.random()
        } else {
            "engage.cloudflareclient.com:4500"
        }

        return JSONObject().apply {
            put("selectedServices", org.json.JSONArray())
            put("siteMode", "all")
            put("deviceType", "awg15")
            put("endpoint", chosenEndpoint)
            put("endpointRandom", !isForeign)
            put("configFormat", "wireguard")
            put("clashProtocol", "awg")
            put("dnsId", options.dnsId)
            put("ipv6", options.ipv6)
            put("excludeLan", false)
            put("persistentKeepalive", persistentKeepalive ?: JSONObject.NULL)
            put("customI1Domain", "")
            put("awg", awgObj)
        }.toString()
    }

    private fun buildMasqueRequestBody(
        dnsId: String = "cf",
        ipv6: Boolean = true
    ): String {
        return JSONObject().apply {
            put("selectedServices", org.json.JSONArray())
            put("siteMode", "all")
            put("deviceType", "awg15")
            put("endpoint", "162.159.195.1:500")
            put("endpointRandom", true)
            put("configFormat", "clash")
            put("clashProtocol", "masque")
            put("dnsId", dnsId)
            put("ipv6", ipv6)
            put("excludeLan", false)
            put("persistentKeepalive", JSONObject.NULL)
            put("customI1Domain", "")
        }.toString()
    }

    suspend fun generateConfig(options: GenOptions = GenOptions()): Result<WarpProfile> = withContext(Dispatchers.IO) {
        val requestBody = buildAwg31RequestBody(options = options)

        for (mirrorUrl in MIRROR_API_ENDPOINTS.shuffled()) {
            var conn: HttpURLConnection? = null
            try {
                Log.d(TAG, "Requesting AWG 3.1 config from mirror: $mirrorUrl")
                val url = URL(mirrorUrl)
                conn = (url.openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    connectTimeout = 8000
                    readTimeout = 10000
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                    setRequestProperty("Accept", "application/json")
                    setRequestProperty("User-Agent", "ByeDPI-Russia-Android/1.7.4")
                }
                conn.outputStream.use { it.write(requestBody.toByteArray(Charsets.UTF_8)) }

                if (conn.responseCode in 200..299) {
                    val body = conn.inputStream.bufferedReader().use(BufferedReader::readText)
                    val json = JSONObject(body)
                    val contentJson = json.optJSONObject("content")
                    val configBase64 = contentJson?.optString("configBase64").orEmpty()
                    if (json.optBoolean("success", false) && configBase64.isNotBlank()) {
                        val decodedConfig = String(
                            android.util.Base64.decode(configBase64, android.util.Base64.DEFAULT),
                            Charsets.UTF_8
                        )
                        val privKey = Regex("""(?m)^\s*PrivateKey\s*=\s*(.+)$""").find(decodedConfig)?.groupValues?.get(1)?.trim().orEmpty()
                        val peerPub = Regex("""(?m)^\s*PublicKey\s*=\s*(.+)$""").find(decodedConfig)?.groupValues?.get(1)?.trim()
                            ?: "bmXOC+F1FxEMF9dyiK2H5/1SUtzH0JuVo51h2wPfgyo="
                        val addrMatch = Regex("""(?m)^\s*Address\s*=\s*(.+)$""").find(decodedConfig)?.groupValues?.get(1)?.trim().orEmpty()
                        val addrs = addrMatch.split(",").map { it.trim() }
                        val ipv4 = addrs.firstOrNull { !it.contains(":") } ?: "172.16.0.2"
                        val ipv6 = addrs.firstOrNull { it.contains(":") } ?: "2606:4700:110:8700:31d8:595c:36c3:8014"

                        if (privKey.isNotBlank()) {
                            val apiEndpoint = Regex("""(?m)^\s*Endpoint\s*=\s*(.+)$""").find(decodedConfig)?.groupValues?.get(1)?.trim()
                            val chosenEp = if (!apiEndpoint.isNullOrBlank() && !apiEndpoint.contains("cloudflareclient")) {
                                apiEndpoint
                            } else {
                                generateRandomEndpoint()
                            }
                            Log.i(TAG, "AWG 3.1 config generated via $mirrorUrl (ep=$chosenEp)")
                            val profile = WarpProfile(
                                privKey = privKey,
                                peerPub = peerPub,
                                clientIpv4 = ipv4,
                                clientIpv6 = ipv6,
                                endpoint = chosenEp,
                                rawAwgConfig = decodedConfig
                            )
                            return@withContext Result.success(profile)
                        }
                    }
                }
            } catch (e: Exception) {
                Log.w(TAG, "Mirror $mirrorUrl failed: ${e.message}")
            } finally {
                try { conn?.disconnect() } catch (_: Exception) {}
            }
        }

        // Локальная регистрация напрямую в Cloudflare API как резерв
        val localRes = generateLocalAwgConfig()
        if (localRes.isSuccess) {
            val localConf = localRes.getOrNull().orEmpty()
            val privKey = Regex("""(?m)^\s*PrivateKey\s*=\s*(.+)$""").find(localConf)?.groupValues?.get(1)?.trim().orEmpty()
            val peerPub = Regex("""(?m)^\s*PublicKey\s*=\s*(.+)$""").find(localConf)?.groupValues?.get(1)?.trim()
                ?: "bmXOC+F1FxEMF9dyiK2H5/1SUtzH0JuVo51h2wPfgyo="
            val addrMatch = Regex("""(?m)^\s*Address\s*=\s*(.+)$""").find(localConf)?.groupValues?.get(1)?.trim().orEmpty()
            val addrs = addrMatch.split(",").map { it.trim() }
            val ipv4 = addrs.firstOrNull { !it.contains(":") } ?: "172.16.0.2"
            val ipv6 = addrs.firstOrNull { it.contains(":") } ?: "2606:4700:110:8700:31d8:595c:36c3:8014"
            val ep = Regex("""(?m)^\s*Endpoint\s*=\s*(.+)$""").find(localConf)?.groupValues?.get(1)?.trim()
                ?: generateRandomEndpoint()
            if (privKey.isNotBlank()) {
                return@withContext Result.success(
                    WarpProfile(
                        privKey = privKey,
                        peerPub = peerPub,
                        clientIpv4 = ipv4,
                        clientIpv6 = ipv6,
                        endpoint = ep,
                        rawAwgConfig = localConf
                    )
                )
            }
        }

        // Крайний резервный зарегистрированный профиль (AWG 3.1)
        Result.success(
            WarpProfile(
                privKey = "KZhXqHc7P3P1ahO+iLjv2ZjEu4eUdRPU942JuaEB4X8=",
                peerPub = "bmXOC+F1FxEMF9dyiK2H5/1SUtzH0JuVo51h2wPfgyo=",
                clientIpv4 = "172.16.0.2",
                clientIpv6 = "2606:4700:110:8655:e6ef:f746:2058:dac0",
                endpoint = generateRandomEndpoint()
            )
        )
    }

    /**
     * Генерирует профиль Cloudflare WARP для протокола MASQUE (HTTP/3 / HTTP/2 CONNECT-UDP)
     * через собственные зеркала.
     */
    suspend fun generateMasqueConfig(): Result<WarpMasqueProfile> = withContext(Dispatchers.IO) {
        val awgConfigText = WarpConfigManager.DEFAULT_CONFIG
        val requestBody = buildMasqueRequestBody()

        for (mirrorUrl in MIRROR_API_ENDPOINTS.shuffled()) {
            var conn: HttpURLConnection? = null
            try {
                val url = URL(mirrorUrl)
                conn = (url.openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    connectTimeout = 8000
                    readTimeout = 10000
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                    setRequestProperty("User-Agent", "ByeDPI-Russia-Android/1.7.4")
                    setRequestProperty("Accept", "application/json")
                }
                conn.outputStream.use { it.write(requestBody.toByteArray(Charsets.UTF_8)) }

                if (conn.responseCode in 200..299) {
                    val body = conn.inputStream.bufferedReader().use(BufferedReader::readText)
                    val rootJson = JSONObject(body)
                    val contentJson = rootJson.optJSONObject("content")
                    val configBase64 = contentJson?.optString("configBase64").orEmpty()
                    if (rootJson.optBoolean("success", false) && configBase64.isNotBlank()) {
                        val yaml = String(
                            android.util.Base64.decode(configBase64, android.util.Base64.DEFAULT),
                            Charsets.UTF_8
                        )
                        val privKey = Regex("""(?m)^\s*private-key:\s*(.+)$""").find(yaml)?.groupValues?.get(1)?.trim().orEmpty()
                        val pubKey = Regex("""(?m)^\s*public-key:\s*(.+)$""").find(yaml)?.groupValues?.get(1)?.trim().orEmpty()
                        val ipv4 = Regex("""(?m)^\s*ip:\s*(.+)$""").find(yaml)?.groupValues?.get(1)?.trim() ?: "172.16.0.2"
                        val ipv6 = Regex("""(?m)^\s*ipv6:\s*(.+)$""").find(yaml)?.groupValues?.get(1)?.trim() ?: "2606:4700:110:8235:bb6c:bdd:e4e3:b8d7"
                        val server = Regex("""(?m)^\s*server:\s*(.+)$""").find(yaml)?.groupValues?.get(1)?.trim() ?: "162.159.198.2"
                        val port = Regex("""(?m)^\s*port:\s*(\d+)$""").find(yaml)?.groupValues?.get(1)?.trim() ?: "443"
                        val sni = Regex("""(?m)^\s*sni:\s*(.+)$""").find(yaml)?.groupValues?.get(1)?.trim() ?: "4pda.to"

                        if (privKey.length > 80 && pubKey.isNotBlank()) {
                            Log.i(TAG, "Успешно получен свежий MASQUE профиль с $mirrorUrl ($server:$port)")
                            return@withContext Result.success(
                                WarpMasqueProfile(
                                    privKey = privKey,
                                    peerPub = pubKey,
                                    clientIpv4 = ipv4,
                                    clientIpv6 = ipv6,
                                    endpoint = "$server:$port",
                                    sni = sni,
                                    network = "h3",
                                    rawYaml = yaml,
                                    workingAwgConfig = awgConfigText
                                )
                            )
                        }
                    }
                }
            } catch (e: Exception) {
                Log.w(TAG, "MASQUE fetch ($mirrorUrl) notice: ${e.message}")
            } finally {
                try { conn?.disconnect() } catch (_: Exception) {}
            }
        }

        // Резервный профиль с рабочим конфигом
        val fallback = WarpMasqueProfile(
            privKey = "MHcCAQEEINapwsyWJkQhfBxP/uy7gdKCuuYov0LnnLD8VT8qrTa4oAoGCCqGSM49AwEHoUQDQgAEL+4x2m4bQU/OXbynrQMkcgZrZotDlWP99EKFtd0itGTcXwO/0DGlNemoE95ngbcFUHf9VqODh83m1urjO90l2Q==",
            peerPub = "MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAEIaU7MToJm9NKp8YfGxR6r+/h4mcG7SxI8tsW8OR1A5tv/zCzVbCRRh2t87/kxnP6lAy0lkr7qYwu+ox+k3dr6w==",
            clientIpv4 = "172.16.0.2",
            clientIpv6 = "2606:4700:110:8531:949:ea2f:a22b:5b02",
            endpoint = "162.159.198.2:443",
            sni = "4pda.to",
            network = "h2",
            workingAwgConfig = awgConfigText
        )
        Result.success(fallback)
    }

    private fun acknowledgeDelivery(ackUrl: String) {
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val conn = (URL(ackUrl).openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 5000
                    readTimeout = 5000
                }
                val code = conn.responseCode
                Log.d(TAG, "MASQUE delivery ACK status: $code")
            } catch (e: Exception) {
                Log.w(TAG, "ACK error: ${e.message}")
            }
        }
    }

    /**
     * Локальный генератор AmneziaWG 3.1 конфига без внешних сторонних API.
     * Генерирует Curve25519 ключи на устройстве и регистрирует их напрямую в Cloudflare API.
     * При неудаче прямого соединения автоматически пробует через локальный SOCKS5-прокси ByeDPI.
     */
    suspend fun generateLocalAwgConfig(socksPort: Int = 1080): Result<String> = withContext(Dispatchers.IO) {
        try {
            val (privKey, pubKey) = generateCurve25519KeyPair()
            val payload = JSONObject().apply {
                put("key", pubKey)
                put("install_id", "")
                put("fcm_token", "")
                put("tos", java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", java.util.Locale.US).apply {
                    timeZone = java.util.TimeZone.getTimeZone("UTC")
                }.format(java.util.Date()))
                put("model", "Android")
                put("serial_number", "")
                put("locale", "en_US")
            }.toString()

            val regUrl = URL("https://api.cloudflareclient.com/v0a2158/reg")

            fun tryRegister(proxy: java.net.Proxy?): String? {
                val conn = (if (proxy != null) regUrl.openConnection(proxy) else regUrl.openConnection()) as HttpURLConnection
                return try {
                    conn.requestMethod = "POST"
                    conn.connectTimeout = 8000
                    conn.readTimeout = 10000
                    conn.doOutput = true
                    conn.setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                    conn.setRequestProperty("User-Agent", "okhttp/3.12.1")
                    conn.setRequestProperty("CF-Client-Version", "a-6.11-2223")
                    conn.outputStream.use { it.write(payload.toByteArray(Charsets.UTF_8)) }
                    if (conn.responseCode in 200..299) {
                        conn.inputStream.bufferedReader().use(BufferedReader::readText)
                    } else {
                        null
                    }
                } finally {
                    try { conn.disconnect() } catch (_: Exception) {}
                }
            }

            var responseBody = try {
                tryRegister(null)
            } catch (e: Exception) {
                Log.w(TAG, "Direct Cloudflare reg failed: ${e.message}, trying via ByeDPI SOCKS5...")
                null
            }

            if (responseBody == null) {
                responseBody = try {
                    val socksProxy = java.net.Proxy(
                        java.net.Proxy.Type.SOCKS,
                        java.net.InetSocketAddress("127.0.0.1", socksPort)
                    )
                    tryRegister(socksProxy)
                } catch (e: Exception) {
                    Log.w(TAG, "ByeDPI SOCKS5 reg failed: ${e.message}")
                    return@withContext Result.failure(
                        Exception("Нет связи с Cloudflare. Включите ByeDPI и попробуйте снова.")
                    )
                }
            }

            if (responseBody.isNullOrBlank()) {
                return@withContext Result.failure(Exception("Не удалось зарегистрировать ключ в Cloudflare (ни напрямую, ни через ByeDPI)"))
            }

            val json = JSONObject(responseBody)
            val configObj = json.getJSONObject("config")
            val ifaceObj = configObj.getJSONObject("interface")
            val addresses = ifaceObj.getJSONObject("addresses")
            val v4 = addresses.optString("v4", "172.16.0.2")
            val v6 = addresses.optString("v6", "2606:4700:110:8000::2")
            val peerObj = configObj.getJSONArray("peers").getJSONObject(0)
            val peerPub = peerObj.optString("public_key", "bmXOC+F1FxEMF9dyiK2H5/1SUtzH0JuVo51h2wPfgyo=")
            val endpoint = WarpEndpointOptimizer.pickRandomEndpoint()

            val awgConfig = """
                [Interface]
                PrivateKey = $privKey
                Address = $v4/32, $v6/128
                DNS = 1.1.1.1, 1.0.0.1, 2606:4700:4700::1111, 2606:4700:4700::1001
                MTU = 1280
                Jc = 16
                Jmin = 40
                Jmax = 70
                S1 = 0
                S2 = 0
                S3 = 0
                S4 = 0
                H1 = 1
                H2 = 2
                H3 = 3
                H4 = 4
                I1 = <b 0xc50000000108><r 8><b 0x00004001><r 4><b 0x0000000000000000><t><r 1170>
                RandomTrailers = on
                DisableCookies = on

                [Peer]
                PublicKey = $peerPub
                AllowedIPs = 0.0.0.0/0, ::/0
                Endpoint = $endpoint
                PersistentKeepalive = 15
            """.trimIndent()

            Result.success(awgConfig)
        } catch (e: Exception) {
            Log.e(TAG, "Local AWG generation failed", e)
            Result.failure(e)
        }
    }

    /**
     * Генерация пары ключей Curve25519 (X25519, RFC 7748) локально на устройстве.
     */
    private fun generateCurve25519KeyPair(): Pair<String, String> {
        val priv = ByteArray(32)
        java.security.SecureRandom().nextBytes(priv)
        priv[0] = (priv[0].toInt() and 248).toByte()
        priv[31] = (priv[31].toInt() and 127).toByte()
        priv[31] = (priv[31].toInt() or 64).toByte()

        val pub = x25519BasePoint(priv)
        val privB64 = android.util.Base64.encodeToString(priv, android.util.Base64.NO_WRAP)
        val pubB64 = android.util.Base64.encodeToString(pub, android.util.Base64.NO_WRAP)
        return privB64 to pubB64
    }

    private fun x25519BasePoint(scalar: ByteArray): ByteArray {
        val p = java.math.BigInteger.ONE.shiftLeft(255).subtract(java.math.BigInteger.valueOf(19))
        val a24 = java.math.BigInteger.valueOf(121665)

        var x1 = java.math.BigInteger.valueOf(9)
        var x2 = java.math.BigInteger.ONE
        var z2 = java.math.BigInteger.ZERO
        var x3 = x1
        var z3 = java.math.BigInteger.ONE
        var swap = 0

        for (t in 254 downTo 0) {
            val kT = ((scalar[t / 8].toInt() shr (t and 7)) and 1)
            swap = swap xor kT
            if (swap != 0) {
                val tx = x2; x2 = x3; x3 = tx
                val tz = z2; z2 = z3; z3 = tz
            }
            swap = kT

            val a = x2.add(z2).mod(p)
            val aa = a.multiply(a).mod(p)
            val b = x2.subtract(z2).mod(p)
            val bb = b.multiply(b).mod(p)
            val e = aa.subtract(bb).mod(p)
            val c = x3.add(z3).mod(p)
            val d = x3.subtract(z3).mod(p)
            val da = d.multiply(a).mod(p)
            val cb = c.multiply(b).mod(p)
            x3 = da.add(cb).modPow(java.math.BigInteger.valueOf(2), p)
            z3 = x1.multiply(da.subtract(cb).modPow(java.math.BigInteger.valueOf(2), p)).mod(p)
            x2 = aa.multiply(bb).mod(p)
            z2 = e.multiply(aa.add(a24.multiply(e))).mod(p)
        }
        if (swap != 0) {
            val tx = x2; x2 = x3; x3 = tx
            val tz = z2; z2 = z3; z3 = tz
        }
        val res = x2.multiply(z2.modInverse(p)).mod(p)
        val out = ByteArray(32)
        val bytes = res.toByteArray()
        for (i in 0 until minOf(32, bytes.size)) {
            out[i] = bytes[bytes.size - 1 - i]
        }
        return out
    }
}

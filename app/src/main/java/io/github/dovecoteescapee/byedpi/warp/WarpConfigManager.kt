package io.github.dovecoteescapee.byedpi.warp

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import androidx.core.content.edit
import io.github.dovecoteescapee.byedpi.warp.loader.WarpLoaderManager
import io.github.dovecoteescapee.byedpi.warp.loader.WarpLoaderVersion
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext

object WarpConfigManager {

    private const val TAG = "WarpConfigManager"
    private const val PREFS_NAME = "warp_config_prefs"
    private const val KEY_CONFIG = "saved_warp_config"
    private const val KEY_WARP_MODE = "pref_warp_mode" // "masque" or "awg"
    private const val KEY_MASQUE_ENDPOINT = "pref_masque_endpoint"
    private const val KEY_JUNK_PRESET_INDEX = "pref_warp_junk_preset_index"
    private const val KEY_JUNK_MIGRATED_16_40_70 = "pref_warp_junk_migrated_16_40_70"

    data class WarpJunkPreset(
        val id: String,
        val name: String,
        val jc: Int,
        val jmin: Int,
        val jmax: Int,
        val description: String
    )

    val JUNK_PRESETS: List<WarpJunkPreset> = listOf(
        WarpJunkPreset("default_16_40_70", "Стандарт", 16, 40, 70, "Рекомендуемый по умолчанию"),
        WarpJunkPreset("light_6_10_50", "Лёгкий", 6, 10, 50, "Первый запасной при проблемах с WARP"),
        WarpJunkPreset("classic_4_40_70", "Классика AWG", 4, 40, 70, "Классические параметры AmneziaWG"),
        WarpJunkPreset("minimal_3_10_50", "Минимальный", 3, 10, 50, "Для строгих мобильных операторов"),
        WarpJunkPreset("balanced_8_50_220", "Средний", 8, 50, 220, "Сбалансированный профиль"),
        WarpJunkPreset("heavy_12_50_1000", "Усиленный", 12, 50, 1000, "Крупные мусорные пакеты"),
        WarpJunkPreset("wide_5_50_500", "Универсальный", 5, 50, 500, "Широкий разброс размеров"),
        WarpJunkPreset("dense_20_40_100", "Плотный", 20, 40, 100, "Повышенное число пакетов"),
        WarpJunkPreset("compact_10_20_80", "Компактный", 10, 20, 80, "Короткие пакеты, среднее число"),
        WarpJunkPreset("quiet_2_15_45", "Тихий", 2, 15, 45, "Минимум мусора (если режут флуд)"),
        WarpJunkPreset("aggressive_30_40_80", "Агрессивный", 30, 40, 80, "Высокая плотность перед хэндшейком"),
        WarpJunkPreset("isp_7_100_300", "Домашний", 7, 100, 300, "Для домашних провайдеров"),
        WarpJunkPreset("strong_15_80_250", "Тяжёлый", 15, 80, 250, "Усиленная маскировка"),
        WarpJunkPreset("ultra_light_1_10_30", "Ультра-лёгкий", 1, 10, 30, "Один короткий пакет"),
        WarpJunkPreset("storm_50_40_70", "Штурм", 50, 40, 70, "Максимум пакетов для жёсткого ТСПУ")
    )

    // Канонический боевой конфиг AmneziaWG 3.1:
    // - Полноценные заголовки AWG 3.1 (H1=1..H4=4, S1=0..S4=0, Jc=16, Jmin=40, Jmax=70)
    // - Инициализационный вектор I1..I5 для обхода сигнатурных фильтров ТСПУ
    // - Незаблокированный порт 500 и стабильный Anycast IP
    const val DEFAULT_CONFIG = """[Interface]
PrivateKey = KZhXqHc7P3P1ahO+iLjv2ZjEu4eUdRPU942JuaEB4X8=
Address = 172.16.0.2, 2606:4700:110:8655:e6ef:f746:2058:dac0
DNS = 1.1.1.1, 1.0.0.1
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
I1 = <b 0xce00000001013d000044a565301964bc4072b08c0db5c8c575ff132906877747a3f1275722b31e82526e5e90a7b10281136ef6bcdcd9e491d7c2ec94068bc792f650fce1de023ba416397464929307332ce0662ab37c5b92e954d8ac0497a6f368a1c7bab5a515d40f13cc6af5b084204e6bc3aa69a76a3bb43cadf16a5cca2c067310e55d17bb76a9ee64a62f5a20c55a8c1714e778ff4917b6d1069526b5037b7b4b05c80e6843da0b23fa7a3611626d4e75aecc75bb87782e19f4019d969546612993da81db7cdc2b359e20887a357da6ebd99a28e7eb5c14b7ea71d93fe06f980e794ac28aaf35a897dfd7851bb9a2b76a1df41f63c7f1b627edd49a77c56cd08bb20be3655a646c9acbe883e9e9e7444f5a4ea7b90a40aaa1120f11d074ddb3c7927c0419b6b225b457a25d44618d388164c24fe1041fd6422cc936fc617d8ae15cb8b7dfe636f3ff2e969b03ca4951309e0dd17d43178dfff5f21f80851b022338e160074edf275aab42eaf2be1fa41c92a894155448b5b7cad2966ecb018104cae7368b6b1a64679a386026f14156a6b6e5cf2f5a235116f15d27a26d67e08077d95682e25a99fa59965cf86bc405f59ac6e12df700ee340fafa3dedc9caf8af984ebc7b93caf145b6461169b9024891346f2f53ddf19656f9dbd266acbac29adf84283643a5efc98bebe61acc38f0b18a01c0c60a4271900020fe7ba06577e4a5ba5ef155f10cc70f7f45b7fe2292a0159629b0a7f7c48150308833dc221a3c674026e77e9df8716aa283f02be18e7e17c11a911267172084895ab3973129f73bbee19437f46aec74f2380fae85cd7ec5f58bf523e95a06c587a30cc25e6d2c39e3ed7a4704fbed5938e4a5e062de159d95349493c61c7b7a6554d53c04e1d5d9b12a9ad6e6c92c5184b0c8d2c74f4800c37f3ffa2c2e610e2e738c452a4bbf7027eef9b9ebb3c8de9d6555fc37f5c5ee89df2c6ad0b6ec9e7baa0e6ac9044d508d2bd818900c77cf92ed564efb641f7c6bd93f5326e2ae92906931c997cc0483cf48fb3815b3c1de74b515f5bbeea9bfb4bcf10c57e03c62e9e7d56e8a26ba068f51c8ac685355d881573085acdb20866ee2d2abade43dd98a889b2e911ea9bc19a170bba318d22f3e76df07a5875b1b8de2b207982eca46f2dcdac326862be583db523fd774bf989d59ff31fd76061e51f67e3a20bdf9098158de879c30ba339d4ee2983e5a8d4904b4568cd9a818d50f809134a65ba4bab2f25a04e18f56d35181073d7d5f2a86ffff08cc1c2953ee8fe47e17deb534e9433a5e6ed9c4b37b3d950c1bcb6ad5d3a9ba13f58cd123292c2c2a32d9373a4be8f834b5b5a9483bd048f29e8cc8270bfc733a52d87c394be2da098c76ff6e4c9f78d00111887917d2138e59bedbfafe46c0ce38b728f8cec15cba48518a9fb625810dd72d8515b670fb4cd6206730666a907c6e79a1f33d9ba907589e06fd19ee672e848aab7ed7ef641ed64764dbef61efcceda2f75329a2395f0ed155587c2332c7932d1ae17abc592cc6df01ff7e52bc2d9557efe0f05a8da3fe75432345747953cd540f533f48648980d01e4d3aea63a2da38186b344659ba21149e2d63f3a3a75455acc2789fd53aa273645612717012f445fb845cdf5799932b1ea48776ca4b5907c61dbca9fb2b4e297ba358a3766e3>
I2 = <b 0x82269606be662e4097dbd06112b920a3fed95c86de4ea9c3a7>
I3 = <r 18>
I4 = <b 0xe74f2cf83b7cfd54abf2ee3c8ecc>
I5 = <r 9>

[Peer]
PublicKey = bmXOC+F1FxEMF9dyiK2H5/1SUtzH0JuVo51h2wPfgyo=
AllowedIPs = 0.0.0.0/0, ::/0
Endpoint = 162.159.192.1:500
PersistentKeepalive = 25"""

    const val DEFAULT_MASQUE_ENDPOINT = "162.159.198.2:443"

    private const val KEY_MASQUE_PRIVKEY = "pref_masque_privkey"
    private const val KEY_MASQUE_PUBKEY = "pref_masque_pubkey"
    private const val KEY_MASQUE_IPV4 = "pref_masque_ipv4"
    private const val KEY_MASQUE_IPV6 = "pref_masque_ipv6"
    private const val KEY_MASQUE_SNI = "pref_masque_sni"
    private const val KEY_MASQUE_RAW_YAML = "pref_masque_raw_yaml"

    // Резервные ECDSA P-256 ключи для нативного Cloudflare MASQUE (RFC 9484)
    private const val FALLBACK_MASQUE_PRIVKEY = "MHcCAQEEINapwsyWJkQhfBxP/uy7gdKCuuYov0LnnLD8VT8qrTa4oAoGCCqGSM49AwEHoUQDQgAEL+4x2m4bQU/OXbynrQMkcgZrZotDlWP99EKFtd0itGTcXwO/0DGlNemoE95ngbcFUHf9VqODh83m1urjO90l2Q=="
    private const val FALLBACK_MASQUE_PUBKEY = "MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAEIaU7MToJm9NKp8YfGxR6r+/h4mcG7SxI8tsW8OR1A5tv/zCzVbCRRh2t87/kxnP6lAy0lkr7qYwu+ox+k3dr6w=="
    private const val FALLBACK_MASQUE_IPV4 = "172.16.0.2"
    private const val FALLBACK_MASQUE_IPV6 = "2606:4700:110:8531:949:ea2f:a22b:5b02"
    private const val FALLBACK_MASQUE_SNI = "4pda.to"

    private val _currentConfig = MutableStateFlow(DEFAULT_CONFIG)
    val currentConfig: StateFlow<String> = _currentConfig

    private val _isMasqueMode = MutableStateFlow(false)
    val isMasqueModeFlow: StateFlow<Boolean> = _isMasqueMode

    private fun activePrefs(context: Context): SharedPreferences =
        WarpLoaderManager.getActivePrefs(context)

    fun getActiveLoader(context: Context): WarpLoaderVersion =
        WarpLoaderManager.getActiveLoader(context)

    fun switchLoader(context: Context, version: WarpLoaderVersion) {
        WarpLoaderManager.setActiveLoader(context, version)
        reloadForActiveLoader(context)
    }

    fun init(context: Context) {
        WarpLoaderManager.init(context)
        reloadForActiveLoader(context)
    }

    fun reloadForActiveLoader(context: Context) {
        val loader = WarpLoaderManager.getActiveLoader(context)
        val prefs = activePrefs(context)
        val defaultForLoader = loader.defaultConfig
        val saved = prefs.getString(KEY_CONFIG, null)

        // Фикс бага #1: не сбрасываем валидный пользовательский/локально сгенерированный конфиг без I1/H1
        val hasValidPrivateKey = !saved.isNullOrBlank() && extractPrivateKey(saved).length >= 32
        val hasDeadLegacyKey = saved != null && (
            saved.contains("Wli/uh1ka24") ||
            saved.contains("8HRm8YSHu+jcewZJA6+SN4o5mF+yRteV7NDQTfEiUiw=")
        )
        if (!hasValidPrivateKey || hasDeadLegacyKey) {
            _currentConfig.value = defaultForLoader
            prefs.edit { putString(KEY_CONFIG, defaultForLoader) }
            Log.i(TAG, "Установлен профиль по умолчанию для загрузчика WARP v${loader.versionName}")
        } else {
            val nonNullSaved = saved!!
            if (loader == WarpLoaderVersion.V1_7_3 && nonNullSaved.contains("engage.cloudflareclient.com")) {
                val upgraded = WarpEndpointOptimizer.optimizeConfigString(
                    nonNullSaved,
                    WarpEndpointOptimizer.pickRandomEndpoint()
                )
                _currentConfig.value = upgraded
                prefs.edit { putString(KEY_CONFIG, upgraded) }
                Log.i(TAG, "Автоматически обновлен доменный сервер WARP на IP Anycast")
            } else {
                _currentConfig.value = nonNullSaved
            }
        }

        // Одноразовая миграция Jc=16/40-70 только для загрузчика 1.7.3 (у старых загрузчиков свои параметры!)
        if (loader.capabilities.supportsJunkPresets && !prefs.getBoolean(KEY_JUNK_MIGRATED_16_40_70, false)) {
            val migrated = applyJunkParamsToConfig(_currentConfig.value, 16, 40, 70)
            _currentConfig.value = migrated
            prefs.edit {
                putString(KEY_CONFIG, migrated)
                putInt(KEY_JUNK_PRESET_INDEX, 0)
                putBoolean(KEY_JUNK_MIGRATED_16_40_70, true)
            }
            Log.i(TAG, "Миграция WARP v${loader.versionName}: Jc=16, Jmin=40, Jmax=70")
        }

        ensureCurrentInHistory(context)

        val isMasque = if (loader.capabilities.supportsMasque) {
            prefs.getBoolean(KEY_WARP_MODE, false)
        } else {
            false
        }
        _isMasqueMode.value = isMasque
    }

    fun isMasqueMode(context: Context): Boolean {
        val loader = WarpLoaderManager.getActiveLoader(context)
        if (!loader.capabilities.supportsMasque) return false
        return activePrefs(context).getBoolean(KEY_WARP_MODE, false)
    }

    fun isAutoFailoverEnabled(context: Context): Boolean {
        val loader = WarpLoaderManager.getActiveLoader(context)
        if (!loader.capabilities.supportsAutoFailoverToggle) {
            return loader.capabilities.hardcodedFailover
        }
        return activePrefs(context).getBoolean("pref_auto_failover", false)
    }

    fun setAutoFailoverEnabled(context: Context, enabled: Boolean) {
        activePrefs(context).edit {
            putBoolean("pref_auto_failover", enabled)
        }
    }

    fun isAutoGen24hEnabled(context: Context): Boolean {
        val loader = WarpLoaderManager.getActiveLoader(context)
        if (!loader.capabilities.supportsAutoGen24h) return false
        return activePrefs(context).getBoolean("pref_auto_gen_24h", false)
    }

    fun setAutoGen24hEnabled(context: Context, enabled: Boolean) {
        activePrefs(context).edit {
            putBoolean("pref_auto_gen_24h", enabled)
        }
    }

    fun getLastAutoGenTime(context: Context): Long {
        return activePrefs(context).getLong("pref_last_auto_gen_ms", 0L)
    }

    fun setLastAutoGenTime(context: Context, timeMs: Long) {
        activePrefs(context).edit {
            putLong("pref_last_auto_gen_ms", timeMs)
        }
    }

    data class SavedWarpEntry(
        val config: String,
        val timestampMs: Long,
        val source: String
    )

    fun addWarpToHistory(context: Context, config: String, source: String) {
        val prefs = activePrefs(context)
        val trimmed = config.trim()
        val privKey = extractPrivateKey(trimmed)
        val arr = try {
            org.json.JSONArray(prefs.getString("pref_warp_history", "[]") ?: "[]")
        } catch (_: Exception) {
            org.json.JSONArray()
        }
        val obj = org.json.JSONObject().apply {
            put("config", trimmed)
            put("ts", System.currentTimeMillis())
            put("source", source)
        }
        val newArr = org.json.JSONArray()
        newArr.put(obj)
        var addedCount = 0
        for (i in 0 until arr.length()) {
            if (addedCount >= 29) break
            val existing = arr.optJSONObject(i) ?: continue
            val existingConf = existing.optString("config", "")
            val existingKey = extractPrivateKey(existingConf)
            val isDup = (privKey.isNotBlank() && existingKey == privKey) || existingConf.trim() == trimmed
            if (!isDup) {
                newArr.put(existing)
                addedCount++
            }
        }
        prefs.edit { putString("pref_warp_history", newArr.toString()) }
    }

    fun ensureCurrentInHistory(context: Context) {
        val current = _currentConfig.value.trim()
        if (current.isBlank()) return
        val history = getWarpHistory(context)
        val curKey = extractPrivateKey(current)
        val alreadyExists = history.any { entry ->
            val entryKey = extractPrivateKey(entry.config)
            (curKey.isNotBlank() && entryKey == curKey) || entry.config.trim() == current
        }
        if (!alreadyExists) {
            addWarpToHistory(context, current, "По умолчанию")
        }
    }

    fun updateHistoryEntry(context: Context, index: Int, newConfig: String) {
        val prefs = activePrefs(context)
        val arr = try {
            org.json.JSONArray(prefs.getString("pref_warp_history", "[]") ?: "[]")
        } catch (_: Exception) {
            return
        }
        if (index < 0 || index >= arr.length()) return
        val oldObj = arr.optJSONObject(index) ?: return
        val oldConf = oldObj.optString("config", "")
        val oldKey = extractPrivateKey(oldConf)
        val curConf = _currentConfig.value
        val curKey = extractPrivateKey(curConf)
        val wasActive = (oldKey.isNotBlank() && oldKey == curKey) || oldConf.trim() == curConf.trim()

        val trimmed = newConfig.trim()
        val updatedObj = org.json.JSONObject().apply {
            put("config", trimmed)
            put("ts", System.currentTimeMillis())
            put("source", oldObj.optString("source", "Вручную"))
        }
        arr.put(index, updatedObj)
        prefs.edit { putString("pref_warp_history", arr.toString()) }
        if (wasActive) {
            saveConfig(context, trimmed)
        }
    }

    private fun updateHistoryConfigByPrivateKey(context: Context, privKey: String, newConfig: String) {
        if (privKey.isBlank()) return
        val prefs = activePrefs(context)
        val arr = try {
            org.json.JSONArray(prefs.getString("pref_warp_history", "[]") ?: "[]")
        } catch (_: Exception) {
            return
        }
        var changed = false
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            if (extractPrivateKey(o.optString("config", "")) == privKey) {
                o.put("config", newConfig.trim())
                changed = true
            }
        }
        if (changed) {
            prefs.edit { putString("pref_warp_history", arr.toString()) }
        }
    }

    fun getWarpHistory(context: Context): List<SavedWarpEntry> {
        val prefs = activePrefs(context)
        val arr = try {
            org.json.JSONArray(prefs.getString("pref_warp_history", "[]") ?: "[]")
        } catch (_: Exception) {
            return emptyList()
        }
        val list = mutableListOf<SavedWarpEntry>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            list.add(
                SavedWarpEntry(
                    config = o.optString("config", ""),
                    timestampMs = o.optLong("ts", 0L),
                    source = o.optString("source", "Вручную")
                )
            )
        }
        return list
    }

    fun renameWarpInHistory(context: Context, index: Int, newName: String) {
        val cleanName = newName.trim()
        if (cleanName.isBlank()) return
        val prefs = activePrefs(context)
        val arr = try {
            org.json.JSONArray(prefs.getString("pref_warp_history", "[]") ?: "[]")
        } catch (_: Exception) {
            return
        }
        if (index < 0 || index >= arr.length()) return
        val obj = arr.optJSONObject(index) ?: return
        obj.put("source", cleanName)
        arr.put(index, obj)
        prefs.edit { putString("pref_warp_history", arr.toString()) }
    }

    fun deleteWarpFromHistory(context: Context, index: Int) {
        val prefs = activePrefs(context)
        val arr = try {
            org.json.JSONArray(prefs.getString("pref_warp_history", "[]") ?: "[]")
        } catch (_: Exception) {
            return
        }
        if (index < 0 || index >= arr.length()) return
        val deletedObj = arr.optJSONObject(index)
        val deletedConf = deletedObj?.optString("config", "").orEmpty()
        val deletedKey = extractPrivateKey(deletedConf)
        val curConf = _currentConfig.value
        val curKey = extractPrivateKey(curConf)
        val wasActive = (deletedKey.isNotBlank() && deletedKey == curKey) || deletedConf.trim() == curConf.trim()

        val newArr = org.json.JSONArray()
        for (i in 0 until arr.length()) {
            if (i != index) newArr.put(arr.get(i))
        }
        prefs.edit().putString("pref_warp_history", newArr.toString()).apply()

        // Фикс бага #7: если удалили активный туннель, переключаемся на следующий доступный
        if (wasActive) {
            val nextConf = if (newArr.length() > 0) {
                newArr.optJSONObject(0)?.optString("config", "")?.takeIf { it.isNotBlank() }
            } else {
                null
            } ?: WarpLoaderManager.getActiveLoader(context).defaultConfig
            saveConfig(context, nextConf)
        }
    }

    fun setMasqueMode(context: Context, enabled: Boolean) {
        val loader = WarpLoaderManager.getActiveLoader(context)
        val effective = if (loader.capabilities.supportsMasque) enabled else false
        _isMasqueMode.value = effective
        activePrefs(context).edit { putBoolean(KEY_WARP_MODE, effective) }
    }

    fun getMasqueEndpoint(context: Context): String {
        return activePrefs(context)
            .getString(KEY_MASQUE_ENDPOINT, DEFAULT_MASQUE_ENDPOINT) ?: DEFAULT_MASQUE_ENDPOINT
    }

    fun setMasqueEndpoint(context: Context, endpoint: String) {
        activePrefs(context).edit { putString(KEY_MASQUE_ENDPOINT, endpoint.trim()) }
    }

    fun saveMasqueProfile(context: Context, profile: WarpGenerator.WarpMasqueProfile) {
        activePrefs(context).edit {
            putString(KEY_MASQUE_PRIVKEY, profile.privKey)
            putString(KEY_MASQUE_PUBKEY, profile.peerPub)
            putString(KEY_MASQUE_IPV4, profile.clientIpv4)
            putString(KEY_MASQUE_IPV6, profile.clientIpv6)
            putString(KEY_MASQUE_SNI, profile.sni)
            putString(KEY_MASQUE_ENDPOINT, profile.endpoint)
            if (profile.rawYaml.isNotBlank()) {
                putString(KEY_MASQUE_RAW_YAML, profile.rawYaml)
            }
        }
    }

    fun getMasqueConfig(context: Context): WarpMasqueClient.MasqueConfig {
        val prefs = activePrefs(context)
        val savedPriv = prefs.getString(KEY_MASQUE_PRIVKEY, null)?.trim().orEmpty()
        val privKey = if (savedPriv.length > 80) savedPriv else ""
        val savedPub = prefs.getString(KEY_MASQUE_PUBKEY, null)?.trim().orEmpty()
        val pubKey = if (savedPub.length > 80) savedPub else ""
        val ipv4 = prefs.getString(KEY_MASQUE_IPV4, null)?.ifBlank { null }
            ?: FALLBACK_MASQUE_IPV4
        val ipv6 = prefs.getString(KEY_MASQUE_IPV6, null)?.ifBlank { null }
            ?: FALLBACK_MASQUE_IPV6
        val sni = prefs.getString(KEY_MASQUE_SNI, null)?.ifBlank { null }
            ?: FALLBACK_MASQUE_SNI
        val rawYaml = prefs.getString(KEY_MASQUE_RAW_YAML, "").orEmpty()

        val endpoint = getMasqueEndpoint(context)
        val parts = endpoint.split(":")
        val host = parts[0].ifBlank { "162.159.198.2" }
        val parsedPort = if (parts.size > 1) parts[1].toIntOrNull() ?: 443 else 443
        val port = if (parsedPort in 1..65535) parsedPort else 443

        return WarpMasqueClient.MasqueConfig(
            privateKey = privKey,
            peerPublicKey = pubKey,
            clientIpv4 = ipv4,
            clientIpv6 = ipv6,
            endpointHost = host,
            endpointPort = port,
            sni = sni,
            rawYaml = rawYaml
        )
    }

    fun saveConfig(context: Context, newConfig: String) {
        val trimmed = newConfig.trim()
        _currentConfig.value = trimmed
        activePrefs(context).edit { putString(KEY_CONFIG, trimmed) }
    }

    fun extractEndpoint(config: String): String {
        val match = Regex("""(?m)^\s*Endpoint\s*=\s*(.+)$""").find(config)
        return match?.groupValues?.get(1)?.trim() ?: WarpEndpointOptimizer.BEST_DEFAULT_ENDPOINT
    }

    fun extractPrivateKey(config: String): String {
        val match = Regex("""(?m)^\s*PrivateKey\s*=\s*(.+)$""").find(config)
        return match?.groupValues?.get(1)?.trim().orEmpty()
    }

    fun extractJunkParams(config: String): Triple<Int, Int, Int> {
        val jc = Regex("""(?m)^\s*Jc\s*=\s*(\d+)""").find(config)?.groupValues?.get(1)?.toIntOrNull() ?: 16
        val jmin = Regex("""(?m)^\s*Jmin\s*=\s*(\d+)""").find(config)?.groupValues?.get(1)?.toIntOrNull() ?: 40
        val jmax = Regex("""(?m)^\s*Jmax\s*=\s*(\d+)""").find(config)?.groupValues?.get(1)?.toIntOrNull() ?: 70
        return Triple(jc, jmin, jmax)
    }

    fun applyJunkParamsToConfig(config: String, jc: Int, jmin: Int, jmax: Int): String {
        var result = config
        val jcRegex = Regex("""(?m)^\s*Jc\s*=.*$""")
        val jminRegex = Regex("""(?m)^\s*Jmin\s*=.*$""")
        val jmaxRegex = Regex("""(?m)^\s*Jmax\s*=.*$""")

        val missingLines = mutableListOf<String>()
        if (jcRegex.containsMatchIn(result)) {
            result = jcRegex.replace(result, "Jc = $jc")
        } else {
            missingLines.add("Jc = $jc")
        }
        if (jminRegex.containsMatchIn(result)) {
            result = jminRegex.replace(result, "Jmin = $jmin")
        } else {
            missingLines.add("Jmin = $jmin")
        }
        if (jmaxRegex.containsMatchIn(result)) {
            result = jmaxRegex.replace(result, "Jmax = $jmax")
        } else {
            missingLines.add("Jmax = $jmax")
        }

        if (missingLines.isNotEmpty()) {
            val insertBlock = missingLines.joinToString("\n")
            val mtuRegex = Regex("""(?m)^(\s*MTU\s*=.*)$""")
            result = if (mtuRegex.containsMatchIn(result)) {
                mtuRegex.replaceFirst(result, "$1\n$insertBlock")
            } else {
                Regex("""(?m)^(\s*\[Interface\]\s*)$""").replaceFirst(result, "$1\n$insertBlock")
            }
        }
        return result.trim()
    }

    fun getCurrentJunkPresetIndex(context: Context): Int {
        val (jc, jmin, jmax) = extractJunkParams(_currentConfig.value)
        val matched = JUNK_PRESETS.indexOfFirst { it.jc == jc && it.jmin == jmin && it.jmax == jmax }
        if (matched >= 0) return matched
        return activePrefs(context)
            .getInt(KEY_JUNK_PRESET_INDEX, 0)
            .coerceIn(0, JUNK_PRESETS.lastIndex)
    }

    fun getCurrentJunkPreset(context: Context): WarpJunkPreset? {
        val (jc, jmin, jmax) = extractJunkParams(_currentConfig.value)
        return JUNK_PRESETS.firstOrNull { it.jc == jc && it.jmin == jmin && it.jmax == jmax }
    }

    fun applyJunkPreset(context: Context, index: Int): WarpJunkPreset {
        val safeIdx = ((index % JUNK_PRESETS.size) + JUNK_PRESETS.size) % JUNK_PRESETS.size
        val preset = JUNK_PRESETS[safeIdx]
        val current = _currentConfig.value
        val updated = applyJunkParamsToConfig(current, preset.jc, preset.jmin, preset.jmax)
        saveConfig(context, updated)
        activePrefs(context).edit { putInt(KEY_JUNK_PRESET_INDEX, safeIdx) }
        updateHistoryConfigByPrivateKey(context, extractPrivateKey(updated), updated)
        Log.i(TAG, "Применён пресет WARP #$safeIdx '${preset.name}': Jc=${preset.jc}, Jmin=${preset.jmin}, Jmax=${preset.jmax}")
        return preset
    }

    fun cycleNextJunkPreset(context: Context): Pair<Int, WarpJunkPreset> {
        val nextIdx = (getCurrentJunkPresetIndex(context) + 1) % JUNK_PRESETS.size
        val preset = applyJunkPreset(context, nextIdx)
        return nextIdx to preset
    }

    /**
     * Сканирует эндпоинты Cloudflare и мгновенно применяет сервер с минимальным пингом
     */
    suspend fun optimizeEndpoint(context: Context): Pair<String, Long> = withContext(Dispatchers.IO) {
        val (bestEndpoint, ping) = WarpEndpointOptimizer.findBestEndpoint()
        val current = _currentConfig.value
        val optimized = WarpEndpointOptimizer.optimizeConfigString(current, bestEndpoint)
        saveConfig(context, optimized)
        updateHistoryConfigByPrivateKey(context, extractPrivateKey(optimized), optimized)
        Log.i(TAG, "WARP endpoint optimized to $bestEndpoint (ping: ${ping}ms)")
        bestEndpoint to ping
    }
}

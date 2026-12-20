package io.github.dovecoteescapee.byedpi.warp.loader

import android.content.Context
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class WarpPingMode {
    HYBRID_REAL,
    HTTP_204,
    TCP_AND_HTTP
}

data class WarpLoaderCapabilities(
    val supportsJunkPresets: Boolean,
    val supportsCellularStability: Boolean,
    val supportsLocalAwgGen: Boolean,
    val supportsAutoGen24h: Boolean,
    val supportsAutoFailoverToggle: Boolean,
    val supportsMasque: Boolean,
    val supportsCustomDns: Boolean,
    val supportsEndpointOptimizer: Boolean = true,
    val supportsIpv6Toggle: Boolean = true,
    val supportsTgFix: Boolean = true,
    val hardcodedFailover: Boolean = false,
    val immediateLaunchFailover: Boolean = false,
    val legacyAutoStartTgProxy: Boolean = false,
    val enforceStrictPortWhitelist: Boolean = false,
    val allowedPorts: Set<Int> = emptySet(),
    val defaultMtu: Int = 1280,
    val defaultKeepalive: Int = 25,
    val pingMode: WarpPingMode = WarpPingMode.HYBRID_REAL
)

/**
 * Исторические и текущий загрузчики WARP, извлечённые из git-истории проекта.
 * У каждого загрузчика собственное хранилище настроек и список конфигов (prefsName),
 * а также точная матрица поддерживаемых функций (capabilities).
 */
enum class WarpLoaderVersion(
    val id: String,
    val versionName: String,
    val shortDescription: String,
    val gitCommit: String,
    val prefsName: String,
    val capabilities: WarpLoaderCapabilities,
    val defaultConfig: String
) {
    V1_7_3(
        id = "1.7.3",
        versionName = "1.7.4",
        shortDescription = "Текущий • пресеты Jc, мобильная стабильность, все функции",
        gitCommit = "HEAD",
        prefsName = "warp_config_prefs",
        capabilities = WarpLoaderCapabilities(
            supportsJunkPresets = true,
            supportsCellularStability = true,
            supportsLocalAwgGen = true,
            supportsAutoGen24h = true,
            supportsAutoFailoverToggle = true,
            supportsMasque = true,
            supportsCustomDns = true,
            hardcodedFailover = false,
            immediateLaunchFailover = false,
            legacyAutoStartTgProxy = false,
            enforceStrictPortWhitelist = false,
            defaultMtu = 1280,
            defaultKeepalive = 15,
            pingMode = WarpPingMode.HYBRID_REAL
        ),
        defaultConfig = """[Interface]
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
I1 = <b 0xc50000000108><r 8><b 0x00004001><r 4><b 0x0000000000000000><t><r 1170>
I2 = <b 0x00000000><r 16>
I3 = <b 0x00000000><r 16>
I4 = <b 0x00000000><r 16>
I5 = <b 0x00000000><r 16>

[Peer]
PublicKey = bmXOC+F1FxEMF9dyiK2H5/1SUtzH0JuVo51h2wPfgyo=
AllowedIPs = 0.0.0.0/0, ::/0
Endpoint = 162.159.192.1:500
PersistentKeepalive = 15"""
    ),

    V1_7_0(
        id = "1.7",
        versionName = "1.7",
        shortDescription = "Локальный генератор, автообновление 24ч, AWG 3.1",
        gitCommit = "f49cb0015",
        prefsName = "warp_loader_v170_prefs",
        capabilities = WarpLoaderCapabilities(
            supportsJunkPresets = false,
            supportsCellularStability = false,
            supportsLocalAwgGen = true,
            supportsAutoGen24h = true,
            supportsAutoFailoverToggle = true,
            supportsMasque = true,
            supportsCustomDns = true,
            hardcodedFailover = false,
            immediateLaunchFailover = false,
            legacyAutoStartTgProxy = false,
            enforceStrictPortWhitelist = true,
            allowedPorts = setOf(500, 4500, 1701, 2408, 854, 878, 894, 908, 939, 987, 1074, 2371, 4198, 7156, 8854),
            defaultMtu = 1280,
            defaultKeepalive = 25,
            pingMode = WarpPingMode.HTTP_204
        ),
        defaultConfig = """[Interface]
PrivateKey = KZhXqHc7P3P1ahO+iLjv2ZjEu4eUdRPU942JuaEB4X8=
Address = 172.16.0.2, 2606:4700:110:8655:e6ef:f746:2058:dac0
DNS = 1.1.1.1, 1.0.0.1
MTU = 1280
S1 = 0
S2 = 0
S3 = 0
S4 = 0
Jc = 8
Jmin = 50
Jmax = 220
H1 = 1
H2 = 2
H3 = 3
H4 = 4
I1 = <b 0xc50000000108><r 8><b 0x00004001><r 4><b 0x0000000000000000><t><r 1170>
I2 = <b 0x00000000><r 16>
I3 = <b 0x00000000><r 16>
I4 = <b 0x00000000><r 16>
I5 = <b 0x00000000><r 16>

[Peer]
PublicKey = bmXOC+F1FxEMF9dyiK2H5/1SUtzH0JuVo51h2wPfgyo=
AllowedIPs = 0.0.0.0/0, ::/0
Endpoint = 162.159.192.1:500
PersistentKeepalive = 25"""
    ),

    V1_6_9_9(
        id = "1.6.9.9",
        versionName = "1.6.9.9",
        shortDescription = "Mihomo MASQUE (Beta), AWG 3.1, DNS-центр",
        gitCommit = "49640ae63",
        prefsName = "warp_loader_v1699_prefs",
        capabilities = WarpLoaderCapabilities(
            supportsJunkPresets = false,
            supportsCellularStability = false,
            supportsLocalAwgGen = false,
            supportsAutoGen24h = false,
            supportsAutoFailoverToggle = false,
            supportsMasque = true,
            supportsCustomDns = true,
            hardcodedFailover = true,
            immediateLaunchFailover = true,
            legacyAutoStartTgProxy = false,
            enforceStrictPortWhitelist = true,
            allowedPorts = setOf(500, 4500, 1701),
            defaultMtu = 1280,
            defaultKeepalive = 25,
            pingMode = WarpPingMode.HYBRID_REAL
        ),
        defaultConfig = """[Interface]
PrivateKey = KZhXqHc7P3P1ahO+iLjv2ZjEu4eUdRPU942JuaEB4X8=
Address = 172.16.0.2, 2606:4700:110:8655:e6ef:f746:2058:dac0
DNS = 1.1.1.1, 1.0.0.1
MTU = 1280
S1 = 0
S2 = 0
S3 = 0
S4 = 0
Jc = 8
Jmin = 50
Jmax = 220
H1 = 1
H2 = 2
H3 = 3
H4 = 4
I1 = <b 0xc50000000108><r 8><b 0x00004001><r 4><b 0x0000000000000000><t><r 1170>
I2 = <b 0x00000000><r 16>
I3 = <b 0x00000000><r 16>
I4 = <b 0x00000000><r 16>
I5 = <b 0x00000000><r 16>

[Peer]
PublicKey = bmXOC+F1FxEMF9dyiK2H5/1SUtzH0JuVo51h2wPfgyo=
AllowedIPs = 0.0.0.0/0, ::/0
Endpoint = 162.159.192.1:500
PersistentKeepalive = 25"""
    ),

    V1_6_5(
        id = "1.6.5",
        versionName = "1.6.5",
        shortDescription = "Классический AWG 3.1, реальный пинг",
        gitCommit = "a263a4266",
        prefsName = "warp_loader_v165_prefs",
        capabilities = WarpLoaderCapabilities(
            supportsJunkPresets = false,
            supportsCellularStability = false,
            supportsLocalAwgGen = false,
            supportsAutoGen24h = false,
            supportsAutoFailoverToggle = false,
            supportsMasque = false,
            supportsCustomDns = false,
            hardcodedFailover = true,
            immediateLaunchFailover = true,
            legacyAutoStartTgProxy = false,
            enforceStrictPortWhitelist = true,
            allowedPorts = setOf(500, 4500, 1701),
            defaultMtu = 1280,
            defaultKeepalive = 25,
            pingMode = WarpPingMode.HYBRID_REAL
        ),
        defaultConfig = """[Interface]
PrivateKey = KZhXqHc7P3P1ahO+iLjv2ZjEu4eUdRPU942JuaEB4X8=
Address = 172.16.0.2, 2606:4700:110:8655:e6ef:f746:2058:dac0
DNS = 1.1.1.1, 1.0.0.1
MTU = 1280
S1 = 0
S2 = 0
S3 = 0
S4 = 0
Jc = 8
Jmin = 50
Jmax = 220
H1 = 1
H2 = 2
H3 = 3
H4 = 4
I1 = <b 0xc50000000108><r 8><b 0x00004001><r 4><b 0x0000000000000000><t><r 1170>
I2 = <b 0x00000000><r 16>
I3 = <b 0x00000000><r 16>
I4 = <b 0x00000000><r 16>
I5 = <b 0x00000000><r 16>

[Peer]
PublicKey = bmXOC+F1FxEMF9dyiK2H5/1SUtzH0JuVo51h2wPfgyo=
AllowedIPs = 0.0.0.0/0, ::/0
Endpoint = 162.159.192.1:500
PersistentKeepalive = 25"""
    ),

    V1_6_4(
        id = "1.6.4",
        versionName = "1.6.4",
        shortDescription = "Ранний переход на AWG 3.1, порты 500/4500/1701",
        gitCommit = "243fe36e4",
        prefsName = "warp_loader_v164_prefs",
        capabilities = WarpLoaderCapabilities(
            supportsJunkPresets = false,
            supportsCellularStability = false,
            supportsLocalAwgGen = false,
            supportsAutoGen24h = false,
            supportsAutoFailoverToggle = false,
            supportsMasque = false,
            supportsCustomDns = false,
            hardcodedFailover = true,
            immediateLaunchFailover = true,
            legacyAutoStartTgProxy = false,
            enforceStrictPortWhitelist = true,
            allowedPorts = setOf(500, 4500, 1701),
            defaultMtu = 1280,
            defaultKeepalive = 25,
            pingMode = WarpPingMode.TCP_AND_HTTP
        ),
        defaultConfig = """[Interface]
PrivateKey = KZhXqHc7P3P1ahO+iLjv2ZjEu4eUdRPU942JuaEB4X8=
Address = 172.16.0.2, 2606:4700:110:8655:e6ef:f746:2058:dac0
DNS = 1.1.1.1, 1.0.0.1
MTU = 1280
S1 = 0
S2 = 0
S3 = 0
S4 = 0
Jc = 8
Jmin = 50
Jmax = 220
H1 = 1
H2 = 2
H3 = 3
H4 = 4
I1 = <b 0xc50000000108><r 8><b 0x00004001><r 4><b 0x0000000000000000><t><r 1170>
I2 = <b 0x00000000><r 16>
I3 = <b 0x00000000><r 16>
I4 = <b 0x00000000><r 16>
I5 = <b 0x00000000><r 16>

[Peer]
PublicKey = bmXOC+F1FxEMF9dyiK2H5/1SUtzH0JuVo51h2wPfgyo=
AllowedIPs = 0.0.0.0/0, ::/0
Endpoint = 162.159.192.1:500
PersistentKeepalive = 25"""
    ),

    V1_6_0(
        id = "1.6",
        versionName = "1.6",
        shortDescription = "Классический загрузчик v1.6 (Jc=7/47-213, порты 500/4500)",
        gitCommit = "d4a7c553d",
        prefsName = "warp_loader_v160_prefs",
        capabilities = WarpLoaderCapabilities(
            supportsJunkPresets = false,
            supportsCellularStability = false,
            supportsLocalAwgGen = false,
            supportsAutoGen24h = false,
            supportsAutoFailoverToggle = false,
            supportsMasque = false,
            supportsCustomDns = false,
            hardcodedFailover = true,
            immediateLaunchFailover = false,
            legacyAutoStartTgProxy = true,
            enforceStrictPortWhitelist = true,
            allowedPorts = setOf(500, 4500),
            defaultMtu = 1280,
            defaultKeepalive = 25,
            pingMode = WarpPingMode.TCP_AND_HTTP
        ),
        defaultConfig = """[Interface]
PrivateKey = KZhXqHc7P3P1ahO+iLjv2ZjEu4eUdRPU942JuaEB4X8=
Address = 172.16.0.2, 2606:4700:110:8655:e6ef:f746:2058:dac0
DNS = 1.1.1.1, 1.0.0.1
MTU = 1280
S1 = 0
S2 = 0
S3 = 0
S4 = 0
Jc = 7
Jmin = 47
Jmax = 213
H1 = 1
H2 = 2
H3 = 3
H4 = 4
I1 = <b 0xc50000000108><r 8><b 0x00004001><r 4><b 0x0000000000000000><t><r 1170>
I2 = <b 0x00000000><r 16>
I3 = <b 0x00000000><r 16>
I4 = <b 0x00000000><r 16>
I5 = <b 0x00000000><r 16>

[Peer]
PublicKey = bmXOC+F1FxEMF9dyiK2H5/1SUtzH0JuVo51h2wPfgyo=
AllowedIPs = 0.0.0.0/0, ::/0
Endpoint = 162.159.192.1:500
PersistentKeepalive = 25"""
    );

    companion object {
        fun fromId(id: String?): WarpLoaderVersion {
            return entries.firstOrNull { it.id == id } ?: V1_7_3
        }
    }
}

object WarpLoaderManager {
    private const val META_PREFS = "warp_loader_meta_prefs"
    private const val KEY_ACTIVE_LOADER = "active_warp_loader_id"

    private val _activeLoader = MutableStateFlow(WarpLoaderVersion.V1_7_3)
    val activeLoader: StateFlow<WarpLoaderVersion> = _activeLoader.asStateFlow()

    fun init(context: Context): WarpLoaderVersion {
        val prefs = context.applicationContext.getSharedPreferences(META_PREFS, Context.MODE_PRIVATE)
        val savedId = prefs.getString(KEY_ACTIVE_LOADER, WarpLoaderVersion.V1_7_3.id)
        val loader = WarpLoaderVersion.fromId(savedId)
        _activeLoader.value = loader
        return loader
    }

    fun getActiveLoader(context: Context): WarpLoaderVersion {
        val prefs = context.applicationContext.getSharedPreferences(META_PREFS, Context.MODE_PRIVATE)
        val savedId = prefs.getString(KEY_ACTIVE_LOADER, WarpLoaderVersion.V1_7_3.id)
        val loader = WarpLoaderVersion.fromId(savedId)
        if (_activeLoader.value != loader) {
            _activeLoader.value = loader
        }
        return loader
    }

    fun setActiveLoader(context: Context, version: WarpLoaderVersion) {
        context.applicationContext.getSharedPreferences(META_PREFS, Context.MODE_PRIVATE).edit {
            putString(KEY_ACTIVE_LOADER, version.id)
        }
        _activeLoader.value = version
    }

    fun getActivePrefs(context: Context) =
        context.applicationContext.getSharedPreferences(getActiveLoader(context).prefsName, Context.MODE_PRIVATE)
}

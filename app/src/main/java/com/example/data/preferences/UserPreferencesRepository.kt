package com.example.data.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.adShieldDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "adshield_preferences"
)

enum class DnsProtocolType(val labelAr: String) {
    DOH("DNS مشفر عبر HTTPS (DoH)"),
    DOT("DNS مشفر عبر TLS (DoT)"),
    UDP("DNS قياسي سريع (UDP)")
}

enum class UpstreamDnsServer(
    val id: String,
    val titleAr: String,
    val subtitleAr: String,
    val protocolType: DnsProtocolType,
    val ipAddress: String,
    val dohUrl: String? = null,
    val dotHost: String? = null
) {
    CLOUDFLARE_DOH(
        id = "cloudflare_doh",
        titleAr = "Cloudflare المشفر (DoH)",
        subtitleAr = "فائق السرعة ويدعم الخصوصية الكاملة (1.1.1.1)",
        protocolType = DnsProtocolType.DOH,
        ipAddress = "1.1.1.1",
        dohUrl = "https://1.1.1.1/dns-query"
    ),
    GOOGLE_DOH(
        id = "google_doh",
        titleAr = "Google Public DNS (DoH)",
        subtitleAr = "مستقر وموثوق عالمياً عبر HTTPS (8.8.8.8)",
        protocolType = DnsProtocolType.DOH,
        ipAddress = "8.8.8.8",
        dohUrl = "https://8.8.8.8/dns-query"
    ),
    QUAD9_DOH(
        id = "quad9_doh",
        titleAr = "Quad9 Security (DoH)",
        subtitleAr = "حماية إضافية من المواقع الضارة عبر HTTPS (9.9.9.9)",
        protocolType = DnsProtocolType.DOH,
        ipAddress = "9.9.9.9",
        dohUrl = "https://9.9.9.9/dns-query"
    ),
    CLOUDFLARE_DOT(
        id = "cloudflare_dot",
        titleAr = "Cloudflare المشفر (DoT)",
        subtitleAr = "اتصال مشفر عبر TLS المنفذ 853 (1.1.1.1)",
        protocolType = DnsProtocolType.DOT,
        ipAddress = "1.1.1.1",
        dotHost = "cloudflare-dns.com"
    ),
    QUAD9_DOT(
        id = "quad9_dot",
        titleAr = "Quad9 المشفر (DoT)",
        subtitleAr = "تصفية أمنية مشفرة عبر TLS المنفذ 853 (9.9.9.9)",
        protocolType = DnsProtocolType.DOT,
        ipAddress = "9.9.9.9",
        dotHost = "dns.quad9.net"
    ),
    CLOUDFLARE_UDP(
        id = "cloudflare_udp",
        titleAr = "Cloudflare السريع (UDP)",
        subtitleAr = "أقل زمن استجابة للألعاب والتصفح (1.1.1.1)",
        protocolType = DnsProtocolType.UDP,
        ipAddress = "1.1.1.1"
    ),
    GOOGLE_UDP(
        id = "google_udp",
        titleAr = "Google DNS (UDP)",
        subtitleAr = "خادم DNS قياسي سريع وموثوق (8.8.8.8)",
        protocolType = DnsProtocolType.UDP,
        ipAddress = "8.8.8.8"
    );

    companion object {
        fun fromId(id: String?): UpstreamDnsServer {
            return entries.firstOrNull { it.id == id } ?: CLOUDFLARE_DOH
        }
    }
}

enum class AppThemeMode(val titleAr: String) {
    SYSTEM("تلقائي (النظام)"),
    DARK("الوضع الليلي"),
    LIGHT("الوضع النهاري");

    companion object {
        fun fromName(name: String?): AppThemeMode {
            return entries.firstOrNull { it.name == name } ?: SYSTEM
        }
    }
}

data class UserPreferences(
    val upstreamDnsServer: UpstreamDnsServer = UpstreamDnsServer.CLOUDFLARE_DOH,
    val autoStartOnBoot: Boolean = false,
    val themeMode: AppThemeMode = AppThemeMode.SYSTEM
)

class UserPreferencesRepository(private val context: Context) {

    private object Keys {
        val UPSTREAM_DNS_ID = stringPreferencesKey("upstream_dns_id")
        val AUTO_START_ON_BOOT = booleanPreferencesKey("auto_start_on_boot")
        val THEME_MODE = stringPreferencesKey("theme_mode")
    }

    val preferencesFlow: Flow<UserPreferences> = context.adShieldDataStore.data.map { prefs ->
        UserPreferences(
            upstreamDnsServer = UpstreamDnsServer.fromId(prefs[Keys.UPSTREAM_DNS_ID]),
            autoStartOnBoot = prefs[Keys.AUTO_START_ON_BOOT] ?: false,
            themeMode = AppThemeMode.fromName(prefs[Keys.THEME_MODE])
        )
    }

    suspend fun getPreferencesOnce(): UserPreferences = preferencesFlow.first()

    suspend fun setUpstreamDnsServer(server: UpstreamDnsServer) {
        context.adShieldDataStore.edit { prefs ->
            prefs[Keys.UPSTREAM_DNS_ID] = server.id
        }
    }

    suspend fun setAutoStartOnBoot(enabled: Boolean) {
        context.adShieldDataStore.edit { prefs ->
            prefs[Keys.AUTO_START_ON_BOOT] = enabled
        }
    }

    suspend fun setThemeMode(mode: AppThemeMode) {
        context.adShieldDataStore.edit { prefs ->
            prefs[Keys.THEME_MODE] = mode.name
        }
    }
}

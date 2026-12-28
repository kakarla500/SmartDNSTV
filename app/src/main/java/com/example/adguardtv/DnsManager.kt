package com.example.adguardtv

import android.content.Context
import android.content.SharedPreferences
import android.content.res.Configuration
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.provider.Settings
import android.text.TextUtils
import android.view.KeyEvent
import android.view.View
import android.view.Window
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat

object DnsManager {
    private const val PREFS_NAME = "dns_prefs"
    const val KEY_CONNECTED = "is_connected"
    const val KEY_CUSTOM_DNS = "custom_dns"
    const val KEY_SELECTED_PRESET = "selected_preset"
    const val KEY_AUTO_RECONNECT = "auto_reconnect"
    const val KEY_START_ON_BOOT = "start_on_boot"
    const val KEY_THEME_MODE = "theme_mode"
    const val KEY_REMAPPED_KEY_CODE = "remapped_key_code"
    const val KEY_REMAPPED_KEY_LABEL = "remapped_key_label"
    const val KEY_OTT_ADBLOCK_ENABLED = "ott_adblock_enabled"
    const val KEY_PRIME_VIDEO_SHIELD = "prime_video_shield"
    const val KEY_TOTAL_QUERIES = "total_queries"
    const val KEY_BLOCKED_COUNT = "blocked_count"
    const val KEY_PRIME_BLOCKED_COUNT = "prime_blocked_count"

    const val THEME_SYSTEM = "SYSTEM"
    const val THEME_LIGHT = "LIGHT"
    const val THEME_DARK = "DARK"

    const val KEY_NOT_SET = -1

    const val PRESET_ADGUARD = "ADGUARD"
    const val PRESET_ADGUARD_FAMILY = "ADGUARD_FAMILY"
    const val PRESET_CONTROLD = "CONTROLD"
    const val PRESET_CLOUDFLARE = "CLOUDFLARE"
    const val PRESET_GOOGLE = "GOOGLE"
    const val PRESET_QUAD9 = "QUAD9"
    const val PRESET_CUSTOM = "CUSTOM"

    enum class NetworkType {
        ETHERNET,
        WIFI,
        NONE
    }

    data class DnsPreset(
        val id: String,
        val displayName: String,
        val shortTag: String,
        val description: String,
        val servers: List<String>
    )

    val PRESETS: Map<String, DnsPreset> = linkedMapOf(
        PRESET_ADGUARD to DnsPreset(
            id = PRESET_ADGUARD,
            displayName = "AdGuard DNS",
            shortTag = "Default • Recommended",
            description = "Blocks ads, trackers & malicious domains system-wide",
            servers = listOf("94.140.14.14", "94.140.15.15")
        ),
        PRESET_CONTROLD to DnsPreset(
            id = PRESET_CONTROLD,
            displayName = "Control D Ads",
            shortTag = "Streaming & Ad Filter",
            description = "Focused ad & tracker blocking for Smart TV apps",
            servers = listOf("76.76.2.2", "76.76.10.2")
        ),
        PRESET_ADGUARD_FAMILY to DnsPreset(
            id = PRESET_ADGUARD_FAMILY,
            displayName = "AdGuard Family",
            shortTag = "Ads + Safe Search",
            description = "Ad blocking plus adult content protection",
            servers = listOf("94.140.14.15", "94.140.15.16")
        ),
        PRESET_CLOUDFLARE to DnsPreset(
            id = PRESET_CLOUDFLARE,
            displayName = "Cloudflare",
            shortTag = "Ultra-Fast",
            description = "Low-latency privacy-first resolver (1.1.1.1)",
            servers = listOf("1.1.1.1", "1.0.0.1")
        ),
        PRESET_QUAD9 to DnsPreset(
            id = PRESET_QUAD9,
            displayName = "Quad9",
            shortTag = "Security",
            description = "Malware & phishing protection (9.9.9.9)",
            servers = listOf("9.9.9.9", "149.112.112.112")
        ),
        PRESET_GOOGLE to DnsPreset(
            id = PRESET_GOOGLE,
            displayName = "Google Public",
            shortTag = "Global Stability",
            description = "High-availability global DNS (8.8.8.8)",
            servers = listOf("8.8.8.8", "8.8.4.4")
        ),
        PRESET_CUSTOM to DnsPreset(
            id = PRESET_CUSTOM,
            displayName = "Custom DNS",
            shortTag = "Advanced",
            description = "Use your own Pi-hole, NextDNS, or AdGuard Home IP",
            servers = emptyList()
        )
    )

    /**
     * Navigation and critical system keys that must NEVER be hijacked by remote remapping,
     * so the user cannot accidentally break their TV remote navigation.
     */
    private val RESERVED_SYSTEM_KEYS = setOf(
        KeyEvent.KEYCODE_DPAD_UP,
        KeyEvent.KEYCODE_DPAD_DOWN,
        KeyEvent.KEYCODE_DPAD_LEFT,
        KeyEvent.KEYCODE_DPAD_RIGHT,
        KeyEvent.KEYCODE_DPAD_CENTER,
        KeyEvent.KEYCODE_ENTER,
        KeyEvent.KEYCODE_NUMPAD_ENTER,
        KeyEvent.KEYCODE_BACK,
        KeyEvent.KEYCODE_HOME,
        KeyEvent.KEYCODE_POWER,
        KeyEvent.KEYCODE_SLEEP,
        KeyEvent.KEYCODE_WAKEUP,
        KeyEvent.KEYCODE_VOLUME_UP,
        KeyEvent.KEYCODE_VOLUME_DOWN,
        KeyEvent.KEYCODE_VOLUME_MUTE,
        KeyEvent.KEYCODE_UNKNOWN
    )

    /**
     * Popular safe TV remote shortcut buttons users can pick without capturing.
     */
    val SUGGESTED_REMOTE_KEYS: List<Pair<Int, String>> = listOf(
        KeyEvent.KEYCODE_PROG_RED to "Red Button",
        KeyEvent.KEYCODE_PROG_GREEN to "Green Button",
        KeyEvent.KEYCODE_PROG_YELLOW to "Yellow Button",
        KeyEvent.KEYCODE_PROG_BLUE to "Blue Button",
        KeyEvent.KEYCODE_INFO to "Info",
        KeyEvent.KEYCODE_MENU to "Menu",
        KeyEvent.KEYCODE_GUIDE to "Guide",
        KeyEvent.KEYCODE_CAPTIONS to "Subtitles / CC",
        KeyEvent.KEYCODE_BOOKMARK to "Bookmark",
        KeyEvent.KEYCODE_MEDIA_RECORD to "Record"
    )

    fun getSelectedPreset(context: Context): String {
        val raw = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_SELECTED_PRESET, PRESET_ADGUARD) ?: PRESET_ADGUARD
        return if (PRESETS.containsKey(raw)) raw else PRESET_ADGUARD
    }

    fun setSelectedPreset(context: Context, presetId: String) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_SELECTED_PRESET, presetId)
            .apply()
    }

    fun getPresetInfo(presetId: String): DnsPreset {
        return PRESETS[presetId] ?: PRESETS[PRESET_ADGUARD]!!
    }

    fun getServersForCurrentSelection(context: Context): List<String> {
        val preset = getSelectedPreset(context)
        if (preset == PRESET_CUSTOM) {
            val custom = getCustomDns(context)
            if (!custom.isNullOrBlank() && isValidDnsIp(custom)) {
                return listOf(custom.trim())
            }
            return PRESETS[PRESET_ADGUARD]!!.servers
        }
        return PRESETS[preset]?.servers ?: PRESETS[PRESET_ADGUARD]!!.servers
    }

    /**
     * Verifies if the VPN tunnel is genuinely running on the system by checking
     * both the service process flag and the active Android network capabilities.
     */
    fun isActuallyConnected(context: Context): Boolean {
        val prefsConnected = isConnected(context)
        val vpnActive = isVpnNetworkActive(context) || AdGuardVpnService.isServiceRunning

        if (prefsConnected && !vpnActive) {
            setConnected(context, false)
            return false
        }
        return vpnActive && prefsConnected
    }

    fun isVpnNetworkActive(context: Context): Boolean {
        return try {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                ?: return false
            cm.allNetworks.any { network ->
                val caps = cm.getNetworkCapabilities(network)
                caps != null && caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
            }
        } catch (_: Exception) {
            false
        }
    }

    fun getActiveNetworkType(context: Context): NetworkType {
        return try {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                ?: return NetworkType.NONE
            val activeNetwork = cm.activeNetwork ?: return NetworkType.NONE
            val caps = cm.getNetworkCapabilities(activeNetwork) ?: return NetworkType.NONE

            when {
                caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> NetworkType.ETHERNET
                caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> NetworkType.WIFI
                else -> NetworkType.NONE
            }
        } catch (_: Exception) {
            NetworkType.NONE
        }
    }

    fun isStartOnBootEnabled(context: Context): Boolean {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_START_ON_BOOT, true)
    }

    fun setStartOnBoot(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_START_ON_BOOT, enabled)
            .apply()
    }

    fun isAutoReconnectEnabled(context: Context): Boolean {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_AUTO_RECONNECT, true)
    }

    fun setAutoReconnect(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_AUTO_RECONNECT, enabled)
            .apply()
    }

    fun isConnected(context: Context): Boolean {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_CONNECTED, false)
    }

    fun setConnected(context: Context, connected: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_CONNECTED, connected)
            .apply()
    }

    fun getCustomDns(context: Context): String? {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_CUSTOM_DNS, null)
    }

    fun setCustomDns(context: Context, dns: String?) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_CUSTOM_DNS, dns?.trim())
            .apply()
    }

    // --- Theme (Follow System by default; Light / Dark override optional) ---

    fun getThemeMode(context: Context): String {
        val raw = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_THEME_MODE, THEME_SYSTEM) ?: THEME_SYSTEM
        return when (raw) {
            THEME_LIGHT, THEME_DARK, THEME_SYSTEM -> raw
            else -> THEME_SYSTEM
        }
    }

    fun isDarkMode(context: Context): Boolean {
        return when (getThemeMode(context)) {
            THEME_DARK -> true
            THEME_LIGHT -> false
            else -> {
                val mask = context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
                mask == Configuration.UI_MODE_NIGHT_YES
            }
        }
    }

    fun setThemeMode(context: Context, mode: String) {
        val valid = when (mode) {
            THEME_LIGHT, THEME_DARK, THEME_SYSTEM -> mode
            else -> THEME_SYSTEM
        }
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_THEME_MODE, valid)
            .apply()
        applyTheme(valid)
    }

    fun applyTheme(context: Context) {
        applyTheme(getThemeMode(context))
    }

    fun applyTheme(mode: String) {
        val target = when (mode) {
            THEME_DARK -> AppCompatDelegate.MODE_NIGHT_YES
            THEME_LIGHT -> AppCompatDelegate.MODE_NIGHT_NO
            else -> AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
        }
        AppCompatDelegate.setDefaultNightMode(target)
    }

    /**
     * Applies status bar, navigation bar, and display cutout insets as padding on [contentView]
     * while preserving its original XML padding, so UI never overlaps system bars on Android 15/16.
     */
    fun applySystemBarInsets(rootView: View, contentView: View) {
        val baseLeft = contentView.paddingLeft
        val baseTop = contentView.paddingTop
        val baseRight = contentView.paddingRight
        val baseBottom = contentView.paddingBottom

        ViewCompat.setOnApplyWindowInsetsListener(rootView) { _, windowInsets ->
            val bars = windowInsets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            contentView.setPadding(
                baseLeft + bars.left,
                baseTop + bars.top,
                baseRight + bars.right,
                baseBottom + bars.bottom
            )
            windowInsets
        }
        ViewCompat.requestApplyInsets(rootView)
    }

    /**
     * Ensures status bar & navigation bar icons have crisp contrast against Light or Dark backgrounds.
     */
    fun updateSystemBarAppearance(window: Window, context: Context) {
        val isDark = isDarkMode(context)
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.isAppearanceLightStatusBars = !isDark
        controller.isAppearanceLightNavigationBars = !isDark
    }

    // --- OTT & Prime Video Ad-Blocking ---

    fun isOttAdBlockEnabled(context: Context): Boolean {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_OTT_ADBLOCK_ENABLED, true)
    }

    fun setOttAdBlockEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_OTT_ADBLOCK_ENABLED, enabled)
            .apply()
    }

    fun isPrimeVideoShieldEnabled(context: Context): Boolean {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_PRIME_VIDEO_SHIELD, true)
    }

    fun setPrimeVideoShieldEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_PRIME_VIDEO_SHIELD, enabled)
            .apply()
    }

    fun getTotalQueries(context: Context): Long {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getLong(KEY_TOTAL_QUERIES, 0L)
    }

    fun getBlockedCount(context: Context): Long {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getLong(KEY_BLOCKED_COUNT, 0L)
    }

    fun getPrimeBlockedCount(context: Context): Long {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getLong(KEY_PRIME_BLOCKED_COUNT, 0L)
    }

    fun saveStats(context: Context, total: Long, blocked: Long, primeBlocked: Long) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putLong(KEY_TOTAL_QUERIES, total)
            .putLong(KEY_BLOCKED_COUNT, blocked)
            .putLong(KEY_PRIME_BLOCKED_COUNT, primeBlocked)
            .apply()
    }

    fun resetStats(context: Context) {
        saveStats(context, 0L, 0L, 0L)
    }

    // --- Remote Key Remapping ---

    fun getRemappedKeyCode(context: Context): Int {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getInt(KEY_REMAPPED_KEY_CODE, KEY_NOT_SET)
    }

    fun getRemappedKeyLabel(context: Context): String {
        val code = getRemappedKeyCode(context)
        if (code == KEY_NOT_SET) return "Not Set"
        val saved = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_REMAPPED_KEY_LABEL, null)
        return if (!saved.isNullOrBlank()) saved else getKeyDisplayName(code)
    }

    fun setRemappedKey(context: Context, keyCode: Int, label: String = getKeyDisplayName(keyCode)) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putInt(KEY_REMAPPED_KEY_CODE, keyCode)
            .putString(KEY_REMAPPED_KEY_LABEL, label)
            .apply()
    }

    fun clearRemappedKey(context: Context) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putInt(KEY_REMAPPED_KEY_CODE, KEY_NOT_SET)
            .remove(KEY_REMAPPED_KEY_LABEL)
            .apply()
    }

    fun isValidRemapKey(keyCode: Int): Boolean {
        return keyCode > 0 && !RESERVED_SYSTEM_KEYS.contains(keyCode)
    }

    fun getKeyDisplayName(keyCode: Int): String {
        SUGGESTED_REMOTE_KEYS.firstOrNull { it.first == keyCode }?.let { return it.second }
        val raw = KeyEvent.keyCodeToString(keyCode)
        return raw.removePrefix("KEYCODE_")
            .split("_")
            .joinToString(" ") { part ->
                part.lowercase().replaceFirstChar { it.uppercase() }
            }
    }

    fun isAccessibilityServiceEnabled(context: Context): Boolean {
        return try {
            val expectedComponent = "${context.packageName}/${RemoteKeyAccessibilityService::class.java.name}"
            val enabledServices = Settings.Secure.getString(
                context.contentResolver,
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
            ) ?: return false

            val splitter = TextUtils.SimpleStringSplitter(':')
            splitter.setString(enabledServices)
            while (splitter.hasNext()) {
                val component = splitter.next()
                if (component.equals(expectedComponent, ignoreCase = true) ||
                    component.endsWith("/.RemoteKeyAccessibilityService", ignoreCase = true) ||
                    component.endsWith("/${RemoteKeyAccessibilityService::class.java.name}", ignoreCase = true)
                ) {
                    return true
                }
            }
            false
        } catch (_: Exception) {
            false
        }
    }

    // --- Listeners & Validation ---

    fun registerPreferenceListener(context: Context, listener: SharedPreferences.OnSharedPreferenceChangeListener) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .registerOnSharedPreferenceChangeListener(listener)
    }

    fun unregisterPreferenceListener(context: Context, listener: SharedPreferences.OnSharedPreferenceChangeListener) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .unregisterOnSharedPreferenceChangeListener(listener)
    }

    /**
     * Validates whether a given DNS IP is a valid numeric IPv4 or IPv6 address.
     * Null or blank strings are considered valid (default DNS will be used).
     */
    fun isValidDnsIp(ip: String?): Boolean {
        if (ip.isNullOrBlank()) return true
        val trimmed = ip.trim()
        val parts = trimmed.split(".")
        if (parts.size == 4) {
            return parts.all { part ->
                part.toIntOrNull()?.let { it in 0..255 && (part == "0" || !part.startsWith("0")) } ?: false
            }
        }
        if (trimmed.contains(":") && trimmed.all { it.isDigit() || it in 'a'..'f' || it in 'A'..'F' || it == ':' }) {
            val colons = trimmed.count { it == ':' }
            if (colons in 2..7) return true
        }
        return false
    }
}
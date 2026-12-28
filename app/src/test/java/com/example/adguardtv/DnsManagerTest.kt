package com.example.adguardtv

import android.content.Context
import android.content.SharedPreferences
import android.net.ConnectivityManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.ArgumentMatchers.anyString
import org.mockito.Mock
import org.mockito.Mockito.`when`
import org.mockito.MockitoAnnotations
import org.mockito.kotlin.any
import org.mockito.kotlin.verify

class DnsManagerTest {

    @Mock
    private lateinit var mockContext: Context

    @Mock
    private lateinit var mockPrefs: SharedPreferences

    @Mock
    private lateinit var mockEditor: SharedPreferences.Editor

    @Mock
    private lateinit var mockListener: SharedPreferences.OnSharedPreferenceChangeListener

    @Mock
    private lateinit var mockCm: ConnectivityManager

    @Before
    fun setup() {
        MockitoAnnotations.openMocks(this)
        `when`(mockContext.getSharedPreferences(anyString(), anyInt())).thenReturn(mockPrefs)
        `when`(mockContext.getSystemService(Context.CONNECTIVITY_SERVICE)).thenReturn(mockCm)
        `when`(mockPrefs.edit()).thenReturn(mockEditor)
        `when`(mockEditor.putBoolean(anyString(), any())).thenReturn(mockEditor)
        `when`(mockEditor.putString(anyString(), any())).thenReturn(mockEditor)
    }

    @Test
    fun testSetConnected() {
        DnsManager.setConnected(mockContext, true)
        verify(mockEditor).putBoolean("is_connected", true)
        verify(mockEditor).apply()
    }

    @Test
    fun testIsConnected() {
        `when`(mockPrefs.getBoolean("is_connected", false)).thenReturn(true)
        val result = DnsManager.isConnected(mockContext)
        assertEquals(true, result)
    }

    @Test
    fun testCustomDns() {
        DnsManager.setCustomDns(mockContext, "1.1.1.1")
        verify(mockEditor).putString("custom_dns", "1.1.1.1")
        verify(mockEditor).apply()

        `when`(mockPrefs.getString("custom_dns", null)).thenReturn("1.1.1.1")
        val result = DnsManager.getCustomDns(mockContext)
        assertEquals("1.1.1.1", result)
    }

    @Test
    fun testPresetSelection() {
        DnsManager.setSelectedPreset(mockContext, DnsManager.PRESET_CLOUDFLARE)
        verify(mockEditor).putString("selected_preset", DnsManager.PRESET_CLOUDFLARE)
        verify(mockEditor).apply()

        `when`(mockPrefs.getString("selected_preset", DnsManager.PRESET_ADGUARD)).thenReturn(DnsManager.PRESET_CLOUDFLARE)
        val selected = DnsManager.getSelectedPreset(mockContext)
        assertEquals(DnsManager.PRESET_CLOUDFLARE, selected)

        val servers = DnsManager.getServersForCurrentSelection(mockContext)
        assertEquals(listOf("1.1.1.1", "1.0.0.1"), servers)
    }

    @Test
    fun testAutoReconnectPreference() {
        DnsManager.setAutoReconnect(mockContext, true)
        verify(mockEditor).putBoolean("auto_reconnect", true)
        verify(mockEditor).apply()

        `when`(mockPrefs.getBoolean("auto_reconnect", true)).thenReturn(true)
        assertTrue(DnsManager.isAutoReconnectEnabled(mockContext))
    }

    @Test
    fun testRegisterAndUnregisterListener() {
        DnsManager.registerPreferenceListener(mockContext, mockListener)
        verify(mockPrefs).registerOnSharedPreferenceChangeListener(mockListener)

        DnsManager.unregisterPreferenceListener(mockContext, mockListener)
        verify(mockPrefs).unregisterOnSharedPreferenceChangeListener(mockListener)
    }

    @Test
    fun testIsValidDnsIp() {
        // Valid IPv4
        assertTrue(DnsManager.isValidDnsIp("94.140.14.14"))
        assertTrue(DnsManager.isValidDnsIp("1.1.1.1"))
        assertTrue(DnsManager.isValidDnsIp("8.8.8.8"))
        assertTrue(DnsManager.isValidDnsIp(" 94.140.14.14 "))

        // Valid IPv6
        assertTrue(DnsManager.isValidDnsIp("2a10:50c0::ad1:ff"))
        assertTrue(DnsManager.isValidDnsIp("2001:4860:4860::8888"))

        // Blank or null (considered valid as default DNS will be used)
        assertTrue(DnsManager.isValidDnsIp(""))
        assertTrue(DnsManager.isValidDnsIp("   "))
        assertTrue(DnsManager.isValidDnsIp(null))

        // Invalid IP addresses
        assertFalse(DnsManager.isValidDnsIp("999.999.999.999"))
        assertFalse(DnsManager.isValidDnsIp("256.1.1.1"))
        assertFalse(DnsManager.isValidDnsIp("1.1.1.1.1"))
        assertFalse(DnsManager.isValidDnsIp("invalid-dns.com"))
        assertFalse(DnsManager.isValidDnsIp("https://dns.adguard.com"))
    }

    @Test
    fun testStartOnBootPreference() {
        DnsManager.setStartOnBoot(mockContext, true)
        verify(mockEditor).putBoolean("start_on_boot", true)
        verify(mockEditor).apply()

        `when`(mockPrefs.getBoolean("start_on_boot", true)).thenReturn(true)
        assertTrue(DnsManager.isStartOnBootEnabled(mockContext))
    }

    @Test
    fun testRemappedKeyPreferences() {
        `when`(mockEditor.putInt(anyString(), anyInt())).thenReturn(mockEditor)
        `when`(mockEditor.remove(anyString())).thenReturn(mockEditor)

        DnsManager.setRemappedKey(mockContext, android.view.KeyEvent.KEYCODE_PROG_RED, "Red Button")
        verify(mockEditor).putInt("remapped_key_code", android.view.KeyEvent.KEYCODE_PROG_RED)
        verify(mockEditor).putString("remapped_key_label", "Red Button")

        DnsManager.clearRemappedKey(mockContext)
        verify(mockEditor).putInt("remapped_key_code", DnsManager.KEY_NOT_SET)
        verify(mockEditor).remove("remapped_key_label")
    }

    @Test
    fun testIsValidRemapKeyProtectsNavigation() {
        assertFalse(DnsManager.isValidRemapKey(android.view.KeyEvent.KEYCODE_DPAD_UP))
        assertFalse(DnsManager.isValidRemapKey(android.view.KeyEvent.KEYCODE_DPAD_DOWN))
        assertFalse(DnsManager.isValidRemapKey(android.view.KeyEvent.KEYCODE_DPAD_LEFT))
        assertFalse(DnsManager.isValidRemapKey(android.view.KeyEvent.KEYCODE_DPAD_RIGHT))
        assertFalse(DnsManager.isValidRemapKey(android.view.KeyEvent.KEYCODE_DPAD_CENTER))
        assertFalse(DnsManager.isValidRemapKey(android.view.KeyEvent.KEYCODE_BACK))
        assertFalse(DnsManager.isValidRemapKey(android.view.KeyEvent.KEYCODE_HOME))
        assertFalse(DnsManager.isValidRemapKey(android.view.KeyEvent.KEYCODE_POWER))
        assertFalse(DnsManager.isValidRemapKey(android.view.KeyEvent.KEYCODE_VOLUME_UP))

        assertTrue(DnsManager.isValidRemapKey(android.view.KeyEvent.KEYCODE_PROG_RED))
        assertTrue(DnsManager.isValidRemapKey(android.view.KeyEvent.KEYCODE_INFO))
        assertTrue(DnsManager.isValidRemapKey(android.view.KeyEvent.KEYCODE_GUIDE))
        assertTrue(DnsManager.isValidRemapKey(android.view.KeyEvent.KEYCODE_CAPTIONS))
    }

    @Test
    fun testDefaultPresetIsAdGuard() {
        `when`(mockPrefs.getString("selected_preset", DnsManager.PRESET_ADGUARD))
            .thenReturn(DnsManager.PRESET_ADGUARD)
        assertEquals(DnsManager.PRESET_ADGUARD, DnsManager.getSelectedPreset(mockContext))
        assertEquals(
            listOf("94.140.14.14", "94.140.15.15"),
            DnsManager.getServersForCurrentSelection(mockContext)
        )
    }

    @Test
    fun testThemeModeDefaultsToSystem() {
        `when`(mockPrefs.getString(DnsManager.KEY_THEME_MODE, DnsManager.THEME_SYSTEM))
            .thenReturn(DnsManager.THEME_SYSTEM)
        assertEquals(DnsManager.THEME_SYSTEM, DnsManager.getThemeMode(mockContext))

        `when`(mockPrefs.getString(DnsManager.KEY_THEME_MODE, DnsManager.THEME_SYSTEM))
            .thenReturn("INVALID")
        assertEquals(DnsManager.THEME_SYSTEM, DnsManager.getThemeMode(mockContext))
    }
}
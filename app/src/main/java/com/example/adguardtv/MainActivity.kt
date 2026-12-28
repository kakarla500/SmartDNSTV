package com.example.adguardtv

import android.animation.ObjectAnimator
import android.animation.PropertyValuesHolder
import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.net.ConnectivityManager
import android.net.Network
import android.net.VpnService
import android.os.Bundle
import android.provider.Settings
import android.view.KeyEvent
import android.view.View
import android.view.animation.OvershootInterpolator
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SwitchCompat
import androidx.core.content.ContextCompat

class MainActivity : AppCompatActivity() {

    private lateinit var networkStatusBadge: TextView
    private lateinit var btnThemeToggle: Button
    private lateinit var btnMoreOptions: Button

    private lateinit var shieldRingContainer: FrameLayout
    private lateinit var statusShieldIcon: ImageView
    private lateinit var statusTitleText: TextView
    private lateinit var activePresetBadge: TextView
    private lateinit var statusSubtitleText: TextView
    private lateinit var activeServerInfoText: TextView
    private lateinit var shieldStatsPill: TextView
    private lateinit var actionConnectButton: Button

    private lateinit var startOnBootCard: LinearLayout
    private lateinit var startOnBootSwitch: SwitchCompat
    private lateinit var bootStatusText: TextView

    private lateinit var mappedKeyBadge: TextView
    private lateinit var btnRemapKey: Button
    private lateinit var btnQuickPickKey: Button
    private lateinit var btnClearKey: Button
    private lateinit var btnAccessibilitySettings: Button
    private lateinit var accessibilityStatusText: TextView

    private var pulseAnimator: ObjectAnimator? = null
    private var networkCallback: ConnectivityManager.NetworkCallback? = null
    private var keyCaptureDialog: AlertDialog? = null
    private var isCapturingRemoteKey = false

    private val prefChangeListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == DnsManager.KEY_CONNECTED ||
            key == DnsManager.KEY_SELECTED_PRESET ||
            key == DnsManager.KEY_CUSTOM_DNS ||
            key == DnsManager.KEY_START_ON_BOOT ||
            key == DnsManager.KEY_REMAPPED_KEY_CODE ||
            key == DnsManager.KEY_BLOCKED_COUNT ||
            key == DnsManager.KEY_PRIME_BLOCKED_COUNT ||
            key == DnsManager.KEY_OTT_ADBLOCK_ENABLED ||
            key == DnsManager.KEY_PRIME_VIDEO_SHIELD
        ) {
            runOnUiThread {
                updateUIState()
            }
        }
    }

    private val vpnPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            AdGuardVpnService.start(this)
        } else {
            Toast.makeText(this, "VPN permission is required to protect DNS", Toast.LENGTH_SHORT).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        // Apply saved System (default), Light, or Dark theme before inflating views
        DnsManager.applyTheme(this)
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        DnsManager.applySystemBarInsets(
            findViewById(R.id.rootScrollView),
            findViewById(R.id.rootContent)
        )
        DnsManager.updateSystemBarAppearance(window, this)

        bindViews()
        setupFocusEffects()
        setupClickListeners()
        loadPersistedState()
        registerNetworkWatcher()

        handleWakeAutoRecovery()
        if (intent?.getBooleanExtra(EXTRA_AUTO_CONNECT, false) == true) {
            handleConnectAction()
        }
        updateUIState()

        // Default TV remote focus straight onto Quick Connect button
        actionConnectButton.post { actionConnectButton.requestFocus() }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.getBooleanExtra(EXTRA_AUTO_CONNECT, false)) {
            handleConnectAction()
        }
    }

    private fun bindViews() {
        networkStatusBadge = findViewById(R.id.networkStatusBadge)
        btnThemeToggle = findViewById(R.id.btnThemeToggle)
        btnMoreOptions = findViewById(R.id.btnMoreOptions)

        shieldRingContainer = findViewById(R.id.shieldRingContainer)
        statusShieldIcon = findViewById(R.id.statusShieldIcon)
        statusTitleText = findViewById(R.id.statusTitleText)
        activePresetBadge = findViewById(R.id.activePresetBadge)
        statusSubtitleText = findViewById(R.id.statusSubtitleText)
        activeServerInfoText = findViewById(R.id.activeServerInfoText)
        shieldStatsPill = findViewById(R.id.shieldStatsPill)
        actionConnectButton = findViewById(R.id.actionConnectButton)

        startOnBootCard = findViewById(R.id.startOnBootCard)
        startOnBootSwitch = findViewById(R.id.startOnBootSwitch)
        bootStatusText = findViewById(R.id.bootStatusText)

        mappedKeyBadge = findViewById(R.id.mappedKeyBadge)
        btnRemapKey = findViewById(R.id.btnRemapKey)
        btnQuickPickKey = findViewById(R.id.btnQuickPickKey)
        btnClearKey = findViewById(R.id.btnClearKey)
        btnAccessibilitySettings = findViewById(R.id.btnAccessibilitySettings)
        accessibilityStatusText = findViewById(R.id.accessibilityStatusText)
    }

    private fun setupFocusEffects() {
        val focusableViews = listOf(
            actionConnectButton,
            btnThemeToggle,
            btnMoreOptions,
            startOnBootCard,
            btnRemapKey,
            btnQuickPickKey,
            btnClearKey,
            btnAccessibilitySettings
        )

        for (view in focusableViews) {
            view.setOnFocusChangeListener { v, hasFocus ->
                val scale = if (hasFocus) 1.04f else 1.0f
                v.animate()
                    .scaleX(scale)
                    .scaleY(scale)
                    .setDuration(140)
                    .setInterpolator(OvershootInterpolator(1.2f))
                    .start()
            }
        }
    }

    private fun setupClickListeners() {
        actionConnectButton.setOnClickListener {
            if (DnsManager.isActuallyConnected(this)) {
                AdGuardVpnService.stop(this)
                updateUIState()
            } else {
                handleConnectAction()
            }
        }

        btnThemeToggle.setOnClickListener {
            val nextMode = when (DnsManager.getThemeMode(this)) {
                DnsManager.THEME_SYSTEM -> DnsManager.THEME_DARK
                DnsManager.THEME_DARK -> DnsManager.THEME_LIGHT
                else -> DnsManager.THEME_SYSTEM
            }
            DnsManager.setThemeMode(this, nextMode)
            updateThemeButtonLabel()
            DnsManager.updateSystemBarAppearance(window, this)
        }

        btnMoreOptions.setOnClickListener {
            startActivity(Intent(this, MoreOptionsActivity::class.java))
        }

        startOnBootCard.setOnClickListener {
            val newState = !startOnBootSwitch.isChecked
            startOnBootSwitch.isChecked = newState
            DnsManager.setStartOnBoot(this, newState)
            updateBootStatusUI(newState)
        }

        startOnBootSwitch.setOnCheckedChangeListener { _, isChecked ->
            DnsManager.setStartOnBoot(this, isChecked)
            updateBootStatusUI(isChecked)
        }

        btnRemapKey.setOnClickListener {
            startKeyCaptureDialog()
        }

        btnQuickPickKey.setOnClickListener {
            showQuickPickKeyDialog()
        }

        btnClearKey.setOnClickListener {
            DnsManager.clearRemappedKey(this)
            Toast.makeText(this, "Remote shortcut cleared", Toast.LENGTH_SHORT).show()
            updateRemoteKeyUI()
        }

        btnAccessibilitySettings.setOnClickListener {
            openAccessibilitySettings()
        }
    }

    private fun loadPersistedState() {
        val bootEnabled = DnsManager.isStartOnBootEnabled(this)
        startOnBootSwitch.isChecked = bootEnabled
        updateBootStatusUI(bootEnabled)
        updateThemeButtonLabel()
        updateNetworkBadge()
        updateRemoteKeyUI()
    }

    private fun handleConnectAction() {
        val prepareIntent = VpnService.prepare(this)
        if (prepareIntent != null) {
            vpnPermissionLauncher.launch(prepareIntent)
        } else {
            AdGuardVpnService.start(this)
        }
    }

    private fun handleWakeAutoRecovery() {
        val wasConnected = DnsManager.isConnected(this)
        val actuallyRunning = DnsManager.isActuallyConnected(this)

        if (wasConnected && !actuallyRunning && DnsManager.isAutoReconnectEnabled(this)) {
            if (VpnService.prepare(this) == null) {
                AdGuardVpnService.start(this)
            }
        }
    }

    private fun updateUIState() {
        val isConnected = DnsManager.isActuallyConnected(this)
        val selectedPresetId = DnsManager.getSelectedPreset(this)
        val preset = DnsManager.getPresetInfo(selectedPresetId)

        activePresetBadge.text = preset.displayName
        val serverSummary = if (selectedPresetId == DnsManager.PRESET_CUSTOM) {
            DnsManager.getCustomDns(this)?.takeIf { it.isNotBlank() } ?: "94.140.14.14"
        } else {
            preset.servers.joinToString(" • ")
        }
        activeServerInfoText.text = serverSummary

        val blocked = DnsManager.getBlockedCount(this)
        val primeBlocked = DnsManager.getPrimeBlockedCount(this)
        val ottOn = DnsManager.isOttAdBlockEnabled(this)
        val primeOn = DnsManager.isPrimeVideoShieldEnabled(this)

        if (isConnected) {
            statusTitleText.text = getString(R.string.status_protected)
            statusTitleText.setTextColor(ContextCompat.getColor(this, R.color.status_connected))
            statusSubtitleText.text = "Protected via ${preset.displayName} • Zero streaming slowdown"

            shieldRingContainer.setBackgroundResource(R.drawable.shield_ring_active)
            statusShieldIcon.setImageResource(R.drawable.ic_shield_connected)

            actionConnectButton.text = getString(R.string.btn_disconnect)
            actionConnectButton.setBackgroundResource(R.drawable.btn_disconnect_selector)

            shieldStatsPill.text = when {
                blocked > 0 && primeBlocked > 0 -> "$blocked ads blocked • $primeBlocked Prime beacons"
                blocked > 0 -> "$blocked OTT ads & trackers blocked"
                ottOn || primeOn -> "OTT & Prime Shield Active"
                else -> "DNS Filter Only"
            }
            shieldStatsPill.setBackgroundResource(R.drawable.badge_status_connected)
            shieldStatsPill.setTextColor(ContextCompat.getColor(this, R.color.status_connected))

            startPulseAnimation()
        } else {
            statusTitleText.text = getString(R.string.status_unprotected)
            statusTitleText.setTextColor(ContextCompat.getColor(this, R.color.status_disconnected))
            statusSubtitleText.text = "Press Quick Connect to shield your TV with ${preset.displayName}"

            shieldRingContainer.setBackgroundResource(R.drawable.shield_ring_idle)
            statusShieldIcon.setImageResource(R.drawable.ic_shield_idle)

            actionConnectButton.text = getString(R.string.btn_connect)
            actionConnectButton.setBackgroundResource(R.drawable.btn_connect_selector)

            shieldStatsPill.text = if (ottOn || primeOn) {
                "OTT & Prime Shield Ready"
            } else {
                "Standard DNS Mode"
            }
            shieldStatsPill.setBackgroundResource(R.drawable.badge_status_idle)
            shieldStatsPill.setTextColor(ContextCompat.getColor(this, R.color.text_secondary))

            stopPulseAnimation()
        }

        updateBootStatusUI(DnsManager.isStartOnBootEnabled(this))
        updateThemeButtonLabel()
        updateNetworkBadge()
        updateRemoteKeyUI()
    }

    private fun updateBootStatusUI(enabled: Boolean) {
        if (enabled) {
            bootStatusText.text = "Enabled • Auto-starts on TV boot"
            bootStatusText.setBackgroundResource(R.drawable.badge_status_connected)
            bootStatusText.setTextColor(ContextCompat.getColor(this, R.color.status_connected))
        } else {
            bootStatusText.text = "Disabled • Manual start only"
            bootStatusText.setBackgroundResource(R.drawable.badge_status_idle)
            bootStatusText.setTextColor(ContextCompat.getColor(this, R.color.text_secondary))
        }
    }

    private fun updateThemeButtonLabel() {
        btnThemeToggle.text = when (DnsManager.getThemeMode(this)) {
            DnsManager.THEME_SYSTEM -> getString(R.string.btn_theme_system)
            DnsManager.THEME_DARK -> getString(R.string.btn_theme_dark)
            else -> getString(R.string.btn_theme_light)
        }
    }

    private fun updateRemoteKeyUI() {
        val code = DnsManager.getRemappedKeyCode(this)
        val hasKey = code != DnsManager.KEY_NOT_SET
        mappedKeyBadge.text = if (hasKey) DnsManager.getRemappedKeyLabel(this) else "Not Set"
        btnClearKey.visibility = if (hasKey) View.VISIBLE else View.GONE

        val serviceEnabled = DnsManager.isAccessibilityServiceEnabled(this)
        if (serviceEnabled) {
            accessibilityStatusText.text = getString(R.string.remote_key_service_on)
            accessibilityStatusText.setTextColor(ContextCompat.getColor(this, R.color.status_connected))
            btnAccessibilitySettings.text = "Shortcut Settings"
        } else {
            accessibilityStatusText.text = getString(R.string.remote_key_service_off)
            accessibilityStatusText.setTextColor(ContextCompat.getColor(this, R.color.text_muted))
            btnAccessibilitySettings.text = getString(R.string.remote_key_enable_service)
        }
    }

    private fun startKeyCaptureDialog() {
        isCapturingRemoteKey = true
        val dialog = AlertDialog.Builder(this)
            .setTitle("Press a TV Remote Button")
            .setMessage(
                "Press the button on your remote you want to use as your VPN ON/OFF toggle.\n\n" +
                    "Tip: Use a color button (Red/Green/Yellow/Blue), Info, Guide, or Subtitles.\n" +
                    "Press Back to cancel."
            )
            .setNegativeButton("Cancel") { d, _ ->
                isCapturingRemoteKey = false
                d.dismiss()
            }
            .setOnDismissListener {
                isCapturingRemoteKey = false
                keyCaptureDialog = null
            }
            .create()

        dialog.setOnKeyListener { d, keyCode, event ->
            if (event.action == KeyEvent.ACTION_DOWN) {
                if (keyCode == KeyEvent.KEYCODE_BACK) {
                    isCapturingRemoteKey = false
                    d.dismiss()
                    return@setOnKeyListener true
                }
                if (!DnsManager.isValidRemapKey(keyCode)) {
                    Toast.makeText(
                        this,
                        "That key is reserved for TV navigation. Choose another button.",
                        Toast.LENGTH_SHORT
                    ).show()
                    return@setOnKeyListener true
                }
                val label = DnsManager.getKeyDisplayName(keyCode)
                DnsManager.setRemappedKey(this, keyCode, label)
                isCapturingRemoteKey = false
                d.dismiss()
                updateRemoteKeyUI()
                Toast.makeText(
                    this,
                    "Mapped \"$label\" to toggle Smart DNS TV!",
                    Toast.LENGTH_LONG
                ).show()
                return@setOnKeyListener true
            }
            false
        }

        keyCaptureDialog = dialog
        dialog.show()
    }

    private fun showQuickPickKeyDialog() {
        val options = DnsManager.SUGGESTED_REMOTE_KEYS
        val labels = options.map { it.second }.toTypedArray()

        AlertDialog.Builder(this)
            .setTitle("Choose Remote Shortcut")
            .setItems(labels) { _, which ->
                val (keyCode, label) = options[which]
                DnsManager.setRemappedKey(this, keyCode, label)
                updateRemoteKeyUI()
                Toast.makeText(
                    this,
                    "Mapped \"$label\" to toggle Smart DNS TV!",
                    Toast.LENGTH_SHORT
                ).show()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun openAccessibilitySettings() {
        try {
            val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
            startActivity(intent)
            Toast.makeText(
                this,
                "Enable \"Smart DNS TV Remote Shortcut\" for global remote toggling",
                Toast.LENGTH_LONG
            ).show()
        } catch (_: Exception) {
            Toast.makeText(this, "Could not open Accessibility Settings on this TV", Toast.LENGTH_SHORT).show()
        }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        // If not capturing, allow the remapped key to work immediately inside the app
        if (!isCapturingRemoteKey && event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
            val mappedKey = DnsManager.getRemappedKeyCode(this)
            if (mappedKey != DnsManager.KEY_NOT_SET && event.keyCode == mappedKey) {
                AdGuardVpnService.toggle(this, showToast = true)
                updateUIState()
                return true
            }
        }
        return super.dispatchKeyEvent(event)
    }

    private fun startPulseAnimation() {
        if (pulseAnimator?.isRunning == true) return
        stopPulseAnimation()

        pulseAnimator = ObjectAnimator.ofPropertyValuesHolder(
            shieldRingContainer,
            PropertyValuesHolder.ofFloat("scaleX", 1.0f, 1.07f),
            PropertyValuesHolder.ofFloat("scaleY", 1.0f, 1.07f)
        ).apply {
            duration = 1400
            repeatCount = ObjectAnimator.INFINITE
            repeatMode = ObjectAnimator.REVERSE
            start()
        }
    }

    private fun stopPulseAnimation() {
        pulseAnimator?.cancel()
        pulseAnimator = null
        shieldRingContainer.scaleX = 1.0f
        shieldRingContainer.scaleY = 1.0f
    }

    private fun updateNetworkBadge() {
        val type = DnsManager.getActiveNetworkType(this)
        val badgeText = when (type) {
            DnsManager.NetworkType.ETHERNET -> "● Ethernet"
            DnsManager.NetworkType.WIFI -> "● Wi-Fi"
            DnsManager.NetworkType.NONE -> "● Offline"
        }
        networkStatusBadge.text = badgeText
    }

    private fun registerNetworkWatcher() {
        try {
            val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
            val callback = object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    runOnUiThread {
                        updateNetworkBadge()
                        handleWakeAutoRecovery()
                    }
                }

                override fun onLost(network: Network) {
                    runOnUiThread {
                        updateNetworkBadge()
                        updateUIState()
                    }
                }
            }
            cm.registerDefaultNetworkCallback(callback)
            networkCallback = callback
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    private fun unregisterNetworkWatcher() {
        networkCallback?.let {
            try {
                val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                cm?.unregisterNetworkCallback(it)
            } catch (e: Exception) {
                e.printStackTrace()
            }
            networkCallback = null
        }
    }

    override fun onResume() {
        super.onResume()
        handleWakeAutoRecovery()
        updateUIState()
    }

    override fun onStart() {
        super.onStart()
        DnsManager.registerPreferenceListener(this, prefChangeListener)
        updateUIState()
    }

    override fun onStop() {
        super.onStop()
        DnsManager.unregisterPreferenceListener(this, prefChangeListener)
        stopPulseAnimation()
    }

    override fun onDestroy() {
        keyCaptureDialog?.dismiss()
        unregisterNetworkWatcher()
        stopPulseAnimation()
        super.onDestroy()
    }

    companion object {
        const val EXTRA_AUTO_CONNECT = "extra_auto_connect"
    }
}
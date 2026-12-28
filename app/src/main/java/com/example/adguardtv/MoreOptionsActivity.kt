package com.example.adguardtv

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.animation.OvershootInterpolator
import android.widget.Button
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SwitchCompat
import androidx.core.content.ContextCompat

class MoreOptionsActivity : AppCompatActivity() {

    private lateinit var btnBackHome: Button
    private lateinit var dnsListContainer: LinearLayout
    private lateinit var customDnsContainer: LinearLayout
    private lateinit var customDnsInput: EditText
    private lateinit var btnSaveCustomDns: Button

    private lateinit var ottFilterCard: LinearLayout
    private lateinit var ottFilterSwitch: SwitchCompat
    private lateinit var primeShieldCard: LinearLayout
    private lateinit var primeShieldSwitch: SwitchCompat

    private lateinit var statsSummaryText: TextView
    private lateinit var ruleCountText: TextView
    private lateinit var btnResetStats: Button

    private lateinit var autoReconnectCard: LinearLayout
    private lateinit var autoReconnectSwitch: SwitchCompat

    private lateinit var btnThemeSystem: Button
    private lateinit var btnThemeLight: Button
    private lateinit var btnThemeDark: Button

    private val presetCards = mutableMapOf<String, View>()

    override fun onCreate(savedInstanceState: Bundle?) {
        DnsManager.applyTheme(this)
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_more_options)

        DnsManager.applySystemBarInsets(
            findViewById(R.id.rootScrollView),
            findViewById(R.id.rootContent)
        )
        DnsManager.updateSystemBarAppearance(window, this)

        bindViews()
        populateDnsProviders()
        setupListeners()
        loadState()
    }

    private fun bindViews() {
        btnBackHome = findViewById(R.id.btnBackHome)
        dnsListContainer = findViewById(R.id.dnsListContainer)
        customDnsContainer = findViewById(R.id.customDnsContainer)
        customDnsInput = findViewById(R.id.customDnsInput)
        btnSaveCustomDns = findViewById(R.id.btnSaveCustomDns)

        ottFilterCard = findViewById(R.id.ottFilterCard)
        ottFilterSwitch = findViewById(R.id.ottFilterSwitch)
        primeShieldCard = findViewById(R.id.primeShieldCard)
        primeShieldSwitch = findViewById(R.id.primeShieldSwitch)

        statsSummaryText = findViewById(R.id.statsSummaryText)
        ruleCountText = findViewById(R.id.ruleCountText)
        btnResetStats = findViewById(R.id.btnResetStats)

        autoReconnectCard = findViewById(R.id.autoReconnectCard)
        autoReconnectSwitch = findViewById(R.id.autoReconnectSwitch)

        btnThemeSystem = findViewById(R.id.btnThemeSystem)
        btnThemeLight = findViewById(R.id.btnThemeLight)
        btnThemeDark = findViewById(R.id.btnThemeDark)
    }

    private fun applyFocusAnimation(view: View) {
        view.setOnFocusChangeListener { v, hasFocus ->
            val scale = if (hasFocus) 1.02f else 1.0f
            v.animate()
                .scaleX(scale)
                .scaleY(scale)
                .setDuration(120)
                .setInterpolator(OvershootInterpolator(1.1f))
                .start()
        }
    }

    private fun populateDnsProviders() {
        val inflater = LayoutInflater.from(this)
        dnsListContainer.removeAllViews()
        presetCards.clear()

        for ((id, preset) in DnsManager.PRESETS) {
            val row = inflater.inflate(R.layout.item_dns_provider, dnsListContainer, false)
            val title = row.findViewById<TextView>(R.id.dnsTitle)
            val tag = row.findViewById<TextView>(R.id.dnsTag)
            val desc = row.findViewById<TextView>(R.id.dnsDesc)
            val servers = row.findViewById<TextView>(R.id.dnsServers)

            title.text = preset.displayName
            tag.text = preset.shortTag
            desc.text = preset.description
            servers.text = if (id == DnsManager.PRESET_CUSTOM) {
                DnsManager.getCustomDns(this)?.takeIf { it.isNotBlank() } ?: "Tap to enter custom IP"
            } else {
                preset.servers.joinToString(" • ")
            }

            row.setOnClickListener {
                selectPreset(id)
            }
            applyFocusAnimation(row)
            dnsListContainer.addView(row)
            presetCards[id] = row
        }
    }

    private fun setupListeners() {
        applyFocusAnimation(btnBackHome)
        applyFocusAnimation(btnSaveCustomDns)
        applyFocusAnimation(ottFilterCard)
        applyFocusAnimation(primeShieldCard)
        applyFocusAnimation(btnResetStats)
        applyFocusAnimation(autoReconnectCard)
        applyFocusAnimation(btnThemeSystem)
        applyFocusAnimation(btnThemeLight)
        applyFocusAnimation(btnThemeDark)

        btnBackHome.setOnClickListener { finish() }

        btnSaveCustomDns.setOnClickListener {
            val ip = customDnsInput.text.toString().trim()
            if (ip.isEmpty() || !DnsManager.isValidDnsIp(ip)) {
                Toast.makeText(this, "Enter a valid IPv4 or IPv6 DNS address", Toast.LENGTH_LONG).show()
                customDnsInput.requestFocus()
                return@setOnClickListener
            }
            DnsManager.setCustomDns(this, ip)
            DnsManager.setSelectedPreset(this, DnsManager.PRESET_CUSTOM)
            populateDnsProviders()
            updateSelectionUI(DnsManager.PRESET_CUSTOM)
            reloadVpnIfConnected()
            Toast.makeText(this, "Custom DNS set to $ip", Toast.LENGTH_SHORT).show()
        }

        ottFilterCard.setOnClickListener {
            ottFilterSwitch.isChecked = !ottFilterSwitch.isChecked
        }
        ottFilterSwitch.setOnCheckedChangeListener { _, isChecked ->
            DnsManager.setOttAdBlockEnabled(this, isChecked)
            reloadVpnIfConnected()
        }

        primeShieldCard.setOnClickListener {
            primeShieldSwitch.isChecked = !primeShieldSwitch.isChecked
        }
        primeShieldSwitch.setOnCheckedChangeListener { _, isChecked ->
            DnsManager.setPrimeVideoShieldEnabled(this, isChecked)
            reloadVpnIfConnected()
        }

        btnResetStats.setOnClickListener {
            DnsManager.resetStats(this)
            updateStatsUI()
            Toast.makeText(this, "Ad-block stats reset", Toast.LENGTH_SHORT).show()
        }

        autoReconnectCard.setOnClickListener {
            autoReconnectSwitch.isChecked = !autoReconnectSwitch.isChecked
        }
        autoReconnectSwitch.setOnCheckedChangeListener { _, isChecked ->
            DnsManager.setAutoReconnect(this, isChecked)
        }

        btnThemeSystem.setOnClickListener { selectThemeMode(DnsManager.THEME_SYSTEM) }
        btnThemeLight.setOnClickListener { selectThemeMode(DnsManager.THEME_LIGHT) }
        btnThemeDark.setOnClickListener { selectThemeMode(DnsManager.THEME_DARK) }
    }

    private fun loadState() {
        val selected = DnsManager.getSelectedPreset(this)
        updateSelectionUI(selected)

        customDnsInput.setText(DnsManager.getCustomDns(this).orEmpty())
        ottFilterSwitch.isChecked = DnsManager.isOttAdBlockEnabled(this)
        primeShieldSwitch.isChecked = DnsManager.isPrimeVideoShieldEnabled(this)
        autoReconnectSwitch.isChecked = DnsManager.isAutoReconnectEnabled(this)
        updateThemeButtonsUI()
        updateStatsUI()
    }

    private fun selectThemeMode(mode: String) {
        if (DnsManager.getThemeMode(this) != mode) {
            DnsManager.setThemeMode(this, mode)
        }
        updateThemeButtonsUI()
        DnsManager.updateSystemBarAppearance(window, this)
    }

    private fun updateThemeButtonsUI() {
        val current = DnsManager.getThemeMode(this)
        styleThemeButton(btnThemeSystem, current == DnsManager.THEME_SYSTEM)
        styleThemeButton(btnThemeLight, current == DnsManager.THEME_LIGHT)
        styleThemeButton(btnThemeDark, current == DnsManager.THEME_DARK)
    }

    private fun styleThemeButton(button: Button, selected: Boolean) {
        if (selected) {
            button.setBackgroundResource(R.drawable.btn_connect_selector)
            button.setTextColor(ContextCompat.getColor(this, R.color.white))
        } else {
            button.setBackgroundResource(R.drawable.btn_secondary_selector)
            button.setTextColor(ContextCompat.getColor(this, R.color.btn_secondary_text))
        }
    }

    private fun selectPreset(presetId: String) {
        DnsManager.setSelectedPreset(this, presetId)
        updateSelectionUI(presetId)

        if (presetId == DnsManager.PRESET_CUSTOM) {
            customDnsInput.requestFocus()
        } else {
            reloadVpnIfConnected()
            val name = DnsManager.getPresetInfo(presetId).displayName
            Toast.makeText(this, "Active DNS switched to $name", Toast.LENGTH_SHORT).show()
        }
    }

    private fun updateSelectionUI(selectedId: String) {
        for ((id, card) in presetCards) {
            val isSelected = (id == selectedId)
            card.isSelected = isSelected
            val check = card.findViewById<ImageView>(R.id.dnsSelectedCheck)
            check.visibility = if (isSelected) View.VISIBLE else View.GONE
        }
        customDnsContainer.visibility = if (selectedId == DnsManager.PRESET_CUSTOM) View.VISIBLE else View.GONE
    }

    private fun updateStatsUI() {
        val total = DnsManager.getTotalQueries(this)
        val blocked = DnsManager.getBlockedCount(this)
        val primeBlocked = DnsManager.getPrimeBlockedCount(this)
        statsSummaryText.text = "$blocked ads blocked • $primeBlocked Prime beacons • $total DNS queries"
        ruleCountText.text = "${AdBlockEngine.getTotalRuleCount()} curated OTT & Prime rules • Playback-safe allowlist active"
    }

    private fun reloadVpnIfConnected() {
        if (DnsManager.isActuallyConnected(this)) {
            AdGuardVpnService.start(this)
        }
    }

    override fun onResume() {
        super.onResume()
        updateStatsUI()
        DnsManager.updateSystemBarAppearance(window, this)
    }
}

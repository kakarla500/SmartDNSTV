package com.example.adguardtv

import android.accessibilityservice.AccessibilityService
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent

/**
 * System-wide hardware remote button listener for Android TV.
 *
 * When enabled in TV Accessibility Settings, pressing the user's remapped
 * remote button toggles Smart DNS TV protection ON/OFF from any app
 * (Home screen, Prime Video, YouTube, Netflix, etc.).
 */
class RemoteKeyAccessibilityService : AccessibilityService() {

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Not needed — we only listen for hardware remote key events.
    }

    override fun onInterrupt() {
        // No continuous feedback to interrupt.
    }

    override fun onKeyEvent(event: KeyEvent): Boolean {
        val mappedKey = DnsManager.getRemappedKeyCode(this)
        if (mappedKey == DnsManager.KEY_NOT_SET || !DnsManager.isValidRemapKey(mappedKey)) {
            return super.onKeyEvent(event)
        }

        if (event.keyCode == mappedKey) {
            if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                AdGuardVpnService.toggle(this, showToast = true)
            }
            // Consume both DOWN and UP for the mapped shortcut key
            return true
        }

        return super.onKeyEvent(event)
    }
}

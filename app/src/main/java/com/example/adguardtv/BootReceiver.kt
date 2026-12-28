package com.example.adguardtv

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.VpnService

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        val isBootEvent = action == Intent.ACTION_BOOT_COMPLETED ||
            action == Intent.ACTION_MY_PACKAGE_REPLACED ||
            action == "android.intent.action.QUICKBOOT_POWERON" ||
            action == "com.htc.intent.action.QUICKBOOT_POWERON"

        if (!isBootEvent) return

        val startOnBoot = DnsManager.isStartOnBootEnabled(context)
        val wasConnected = DnsManager.isConnected(context)
        val autoReconnect = DnsManager.isAutoReconnectEnabled(context)

        val shouldStart = startOnBoot || (wasConnected && autoReconnect)
        if (!shouldStart) return

        // If VpnService.prepare returns null, VPN permission is already granted
        if (VpnService.prepare(context) == null) {
            try {
                AdGuardVpnService.start(context)
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
    }
}

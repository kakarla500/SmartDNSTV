package com.example.adguardtv

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.Network
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import java.util.concurrent.atomic.AtomicLong

class AdGuardVpnService : VpnService() {
    private var vpnInterface: ParcelFileDescriptor? = null
    private var localDnsProxy: LocalDnsProxy? = null
    private var networkCallback: ConnectivityManager.NetworkCallback? = null
    private var activeServers: ArrayList<String> = arrayListOf()

    private val totalQueries = AtomicLong(0L)
    private val blockedQueries = AtomicLong(0L)
    private val primeBlockedQueries = AtomicLong(0L)
    private var lastPersistTimeMs = 0L

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        totalQueries.set(DnsManager.getTotalQueries(this))
        blockedQueries.set(DnsManager.getBlockedCount(this))
        primeBlockedQueries.set(DnsManager.getPrimeBlockedCount(this))
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_DISCONNECT -> {
                stopVpn()
                return START_NOT_STICKY
            }
            ACTION_TOGGLE -> {
                if (isServiceRunning) {
                    stopVpn()
                    return START_NOT_STICKY
                }
            }
        }

        val servers = intent?.getStringArrayListExtra(EXTRA_DNS_SERVERS)
        val customDns = intent?.getStringExtra(EXTRA_CUSTOM_DNS)?.trim()

        val dnsList = when {
            !servers.isNullOrEmpty() -> servers
            !customDns.isNullOrBlank() -> arrayListOf(customDns)
            else -> ArrayList(DnsManager.getServersForCurrentSelection(this))
        }

        activeServers = dnsList
        startVpn(dnsList)
        return START_STICKY
    }

    private fun startVpn(dnsServers: List<String>) {
        try {
            val preset = DnsManager.getPresetInfo(DnsManager.getSelectedPreset(this))
            val ottEnabled = DnsManager.isOttAdBlockEnabled(this)
            val primeEnabled = DnsManager.isPrimeVideoShieldEnabled(this)
            val useLocalProxy = ottEnabled || primeEnabled

            startForeground(NOTIFICATION_ID, buildForegroundNotification(preset.displayName, useLocalProxy))

            stopProxyAndTunnel()

            val builder = Builder()
                .setSession("Smart DNS TV")
                .setMtu(1500)
                .setBlocking(true)

            if (useLocalProxy) {
                // Route ONLY DNS queries destined for our virtual sinkhole IP (10.255.255.1)
                // into tun0 so 4K/8K streaming traffic goes directly over the ISP with zero lag.
                builder.addAddress(LocalDnsProxy.VIRTUAL_CLIENT_IP, 32)
                builder.addDnsServer(LocalDnsProxy.VIRTUAL_DNS_IP)
                builder.addRoute(LocalDnsProxy.VIRTUAL_DNS_IP, 32)
            } else {
                builder.addAddress("10.0.0.2", 32)
                for (server in dnsServers) {
                    if (DnsManager.isValidDnsIp(server)) {
                        builder.addDnsServer(server)
                    }
                }
            }

            // Exclude our own package to prevent any chance of loopback
            try {
                builder.addDisallowedApplication(packageName)
            } catch (_: Exception) {
            }

            val pfd = builder.establish()
            if (pfd != null) {
                vpnInterface = pfd
                if (useLocalProxy) {
                    val proxy = LocalDnsProxy(
                        vpnService = this,
                        tunInterface = pfd,
                        upstreamServers = dnsServers.filter { DnsManager.isValidDnsIp(it) },
                        ottAdBlockEnabled = ottEnabled,
                        primeVideoShieldEnabled = primeEnabled,
                        onQueryProcessed = { _, blocked, isPrimeVideo ->
                            val total = totalQueries.incrementAndGet()
                            val blockedTotal = if (blocked) blockedQueries.incrementAndGet() else blockedQueries.get()
                            val primeTotal = if (blocked && isPrimeVideo) primeBlockedQueries.incrementAndGet() else primeBlockedQueries.get()

                            val now = System.currentTimeMillis()
                            if (now - lastPersistTimeMs > STATS_FLUSH_INTERVAL_MS || blocked) {
                                lastPersistTimeMs = now
                                DnsManager.saveStats(this, total, blockedTotal, primeTotal)
                            }
                        }
                    )
                    proxy.start()
                    localDnsProxy = proxy
                }

                isServiceRunning = true
                DnsManager.setConnected(this, true)
                registerNetworkListener()
            } else {
                isServiceRunning = false
                DnsManager.setConnected(this, false)
                stopSelf()
            }
        } catch (e: Exception) {
            e.printStackTrace()
            isServiceRunning = false
            DnsManager.setConnected(this, false)
            stopSelf()
        }
    }

    private fun stopProxyAndTunnel() {
        try {
            localDnsProxy?.stop()
        } catch (_: Exception) {
        }
        localDnsProxy = null

        try {
            vpnInterface?.close()
        } catch (_: Exception) {
        }
        vpnInterface = null
    }

    private fun registerNetworkListener() {
        if (networkCallback != null) return
        try {
            val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
            val callback = object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    if (isServiceRunning && vpnInterface == null && activeServers.isNotEmpty()) {
                        startVpn(activeServers)
                    }
                }

                override fun onLost(network: Network) {
                    // Transient network loss during TV standby/sleep
                }
            }
            cm.registerDefaultNetworkCallback(callback)
            networkCallback = callback
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    private fun unregisterNetworkListener() {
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

    private fun stopVpn() {
        isServiceRunning = false
        unregisterNetworkListener()
        DnsManager.saveStats(this, totalQueries.get(), blockedQueries.get(), primeBlockedQueries.get())
        stopProxyAndTunnel()
        DnsManager.setConnected(this, false)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            stopForeground(STOP_FOREGROUND_REMOVE)
        } else {
            @Suppress("DEPRECATION")
            stopForeground(true)
        }
        stopSelf()
    }

    override fun onRevoke() {
        stopVpn()
        super.onRevoke()
    }

    override fun onDestroy() {
        stopVpn()
        super.onDestroy()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.notification_channel_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = getString(R.string.notification_channel_desc)
                setShowBadge(false)
            }
            val manager = getSystemService(NotificationManager::class.java)
            manager?.createNotificationChannel(channel)
        }
    }

    private fun buildForegroundNotification(serverName: String, filterActive: Boolean): Notification {
        val launchIntent = Intent(this, MainActivity::class.java)
        val pendingIntent = PendingIntent.getActivity(
            this,
            0,
            launchIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val disconnectIntent = Intent(this, AdGuardVpnService::class.java).apply {
            action = ACTION_DISCONNECT
        }
        val disconnectPendingIntent = PendingIntent.getService(
            this,
            1,
            disconnectIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val statusText = if (filterActive) {
            "$serverName • OTT & Prime Shield Active"
        } else {
            "$serverName • DNS Tunnel Active"
        }

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_shield_status)
            .setContentTitle(getString(R.string.notification_title))
            .setContentText(statusText)
            .setContentIntent(pendingIntent)
            .addAction(0, getString(R.string.btn_disconnect), disconnectPendingIntent)
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
    }

    companion object {
        const val ACTION_CONNECT = "com.example.adguardtv.START"
        const val ACTION_DISCONNECT = "com.example.adguardtv.STOP"
        const val ACTION_TOGGLE = "com.example.adguardtv.TOGGLE"
        const val EXTRA_CUSTOM_DNS = "extra_custom_dns"
        const val EXTRA_DNS_SERVERS = "extra_dns_servers"
        private const val CHANNEL_ID = "smart_dns_tv_service"
        private const val NOTIFICATION_ID = 1001
        private const val STATS_FLUSH_INTERVAL_MS = 3000L

        @Volatile
        var isServiceRunning: Boolean = false

        fun start(context: Context) {
            val servers = ArrayList(DnsManager.getServersForCurrentSelection(context))
            val intent = Intent(context, AdGuardVpnService::class.java).apply {
                action = ACTION_CONNECT
                putStringArrayListExtra(EXTRA_DNS_SERVERS, servers)
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            val intent = Intent(context, AdGuardVpnService::class.java).apply {
                action = ACTION_DISCONNECT
            }
            context.startService(intent)
            DnsManager.setConnected(context, false)
        }

        /**
         * Safely toggles the VPN from anywhere (including the Accessibility remote key shortcut).
         * Returns true if now connecting, false if disconnecting or needing permission.
         */
        fun toggle(context: Context, showToast: Boolean = true): Boolean {
            if (DnsManager.isActuallyConnected(context) || isServiceRunning) {
                stop(context)
                if (showToast) {
                    Toast.makeText(context, "Smart DNS TV: Protection OFF", Toast.LENGTH_SHORT).show()
                }
                return false
            }

            if (prepare(context) != null) {
                val launch = Intent(context, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
                    putExtra(MainActivity.EXTRA_AUTO_CONNECT, true)
                }
                context.startActivity(launch)
                if (showToast) {
                    Toast.makeText(context, "Approve VPN permission to connect", Toast.LENGTH_SHORT).show()
                }
                return false
            }

            start(context)
            if (showToast) {
                val name = DnsManager.getPresetInfo(DnsManager.getSelectedPreset(context)).displayName
                Toast.makeText(context, "Smart DNS TV: $name ON", Toast.LENGTH_SHORT).show()
            }
            return true
        }
    }
}
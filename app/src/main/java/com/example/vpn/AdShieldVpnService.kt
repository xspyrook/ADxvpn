package com.example.vpn

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import android.system.OsConstants
import android.util.Log
import android.util.LruCache
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.AdShieldApplication
import com.example.MainActivity
import com.example.R
import com.example.data.local.entity.DnsLogEntity
import com.example.data.preferences.UpstreamDnsServer
import com.example.vpn.dns.DnsPacketCodec
import com.example.vpn.dns.ParsedDnsPacket
import com.example.vpn.dns.UpstreamDnsResolver
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.InetSocketAddress
import java.util.concurrent.atomic.AtomicReference

class AdShieldVpnService : VpnService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var tunnelJob: Job? = null
    private var logFlusherJob: Job? = null
    private var observersStarted = false

    @Volatile
    private var vpnInterface: ParcelFileDescriptor? = null

    private val writeLock = Any()
    private val activeDnsRef = AtomicReference(UpstreamDnsServer.CLOUDFLARE_DOH)
    private var lastAppliedExcludedPackages: Set<String> = emptySet()

    private val logChannel = Channel<DnsLogEntity>(
        capacity = 256,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )

    private val uidAppCache = LruCache<Int, Pair<String, String>>(128)
    private lateinit var connectivityManager: ConnectivityManager
    private lateinit var notificationManager: NotificationManager
    private lateinit var upstreamResolver: UpstreamDnsResolver

    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            updateCurrentNetworkState()
            upstreamResolver.onNetworkChanged()
        }

        override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
            updateCurrentNetworkState(caps)
        }

        override fun onLost(network: Network) {
            updateCurrentNetworkState()
            upstreamResolver.onNetworkChanged()
        }
    }

    override fun onCreate() {
        super.onCreate()
        connectivityManager = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        notificationManager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        upstreamResolver = UpstreamDnsResolver(
            protectSocket = { protect(it) },
            protectDatagram = { protect(it) }
        )

        createNotificationChannel()
        registerNetworkMonitor()
        startLogFlusher()
        startObservers()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopVpnTunnel()
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_RELOAD_EXCLUSIONS -> {
                if (vpnInterface != null) {
                    serviceScope.launch {
                        restartTunnelWithCurrentSettings()
                    }
                }
                return START_STICKY
            }
            else -> {
                startForeground(NOTIFICATION_ID, buildNotification(blockedCount = 0, bytesSaved = 0L))
                VpnStateHolder.setConnectionState(VpnConnectionState.CONNECTING)
                serviceScope.launch {
                    val app = application as AdShieldApplication
                    app.repository.ensureInitialized()
                    val prefs = app.preferencesRepository.getPreferencesOnce()
                    activeDnsRef.set(prefs.upstreamDnsServer)
                    VpnStateHolder.setActiveDnsServer(prefs.upstreamDnsServer)
                    startVpnTunnel()
                }
                return START_STICKY
            }
        }
    }

    override fun onRevoke() {
        stopVpnTunnel()
        stopSelf()
        super.onRevoke()
    }

    override fun onDestroy() {
        stopVpnTunnel()
        runCatching { connectivityManager.unregisterNetworkCallback(networkCallback) }
        logChannel.close()
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun startObservers() {
        if (observersStarted) return
        observersStarted = true

        val app = application as AdShieldApplication

        serviceScope.launch {
            app.preferencesRepository.preferencesFlow
                .map { it.upstreamDnsServer }
                .distinctUntilChanged()
                .collectLatest { server ->
                    activeDnsRef.set(server)
                    VpnStateHolder.setActiveDnsServer(server)
                }
        }

        serviceScope.launch {
            app.repository.excludedPackagesFlow
                .map { it.toSet() }
                .distinctUntilChanged()
                .collectLatest { excludedSet ->
                    if (vpnInterface != null && excludedSet != lastAppliedExcludedPackages) {
                        restartTunnelWithCurrentSettings()
                    }
                }
        }

        serviceScope.launch {
            app.repository.blockedCountFlow.collectLatest { blocked ->
                if (VpnStateHolder.status.value.connectionState == VpnConnectionState.CONNECTED) {
                    val bytes = app.repository.totalBytesSavedFlow.first()
                    notificationManager.notify(
                        NOTIFICATION_ID,
                        buildNotification(blockedCount = blocked, bytesSaved = bytes)
                    )
                }
            }
        }
    }

    private suspend fun restartTunnelWithCurrentSettings() {
        stopVpnTunnel(keepConnectingState = true)
        delay(150)
        startVpnTunnel()
    }

    private suspend fun startVpnTunnel() {
        if (tunnelJob?.isActive == true && vpnInterface != null) return

        val app = application as AdShieldApplication
        val excludedPackages = app.repository.getExcludedPackagesOnce().toSet()
        lastAppliedExcludedPackages = excludedPackages

        val builder = Builder()
            .setSession(getString(R.string.app_name))
            .setMtu(1500)
            .addAddress(TUN_CLIENT_IP, 32)
            .addDnsServer(TUN_DNS_IP)
            .addRoute(TUN_DNS_IP, 32)

        // Never route AdShield's own upstream DoH/DoT/UDP sockets back into the TUN
        runCatching { builder.addDisallowedApplication(packageName) }

        for (pkg in excludedPackages) {
            runCatching { builder.addDisallowedApplication(pkg) }
        }

        val established = try {
            builder.establish()
        } catch (e: Exception) {
            Log.e(TAG, "Failed to establish VPN interface", e)
            VpnStateHolder.setConnectionState(
                VpnConnectionState.DISCONNECTED,
                getString(R.string.error_vpn_permission_denied)
            )
            stopSelf()
            return
        }

        if (established == null) {
            VpnStateHolder.setConnectionState(
                VpnConnectionState.DISCONNECTED,
                getString(R.string.error_vpn_permission_denied)
            )
            stopSelf()
            return
        }

        vpnInterface = established
        updateCurrentNetworkState()
        VpnStateHolder.setConnectionState(VpnConnectionState.CONNECTED)

        tunnelJob = serviceScope.launch {
            runPacketLoop(established)
        }
    }

    private fun stopVpnTunnel(keepConnectingState: Boolean = false) {
        tunnelJob?.cancel()
        tunnelJob = null

        val pfd = vpnInterface
        vpnInterface = null
        runCatching { pfd?.close() }

        if (keepConnectingState) {
            VpnStateHolder.setConnectionState(VpnConnectionState.CONNECTING)
        } else {
            VpnStateHolder.setConnectionState(VpnConnectionState.DISCONNECTED)
        }
    }

    private suspend fun runPacketLoop(pfd: ParcelFileDescriptor) = withContext(Dispatchers.IO) {
        val inputStream = FileInputStream(pfd.fileDescriptor)
        val outputStream = FileOutputStream(pfd.fileDescriptor)
        val buffer = ByteArray(4096)

        while (isActive && vpnInterface != null) {
            val readBytes = try {
                inputStream.read(buffer)
            } catch (e: Exception) {
                if (isActive && vpnInterface != null) {
                    Log.w(TAG, "TUN read interrupted: ${e.message}")
                }
                break
            }

            if (readBytes <= 0) {
                delay(10)
                continue
            }

            val parsed = DnsPacketCodec.parseIpv4UdpDns(buffer, readBytes) ?: continue
            // Handle DNS resolution concurrently so slow upstream queries never stall other apps
            serviceScope.launch {
                handleDnsPacket(parsed, outputStream)
            }
        }
    }

    private fun handleDnsPacket(parsed: ParsedDnsPacket, outputStream: FileOutputStream) {
        val app = application as AdShieldApplication
        val matchResult = app.domainMatcher.match(parsed.domainName)
        val (pkgName, appLabel) = resolveAppAttribution(parsed)

        if (matchResult.isBlocked) {
            val blockedDns = DnsPacketCodec.buildBlockedDnsPayload(parsed)
            val responsePacket = DnsPacketCodec.wrapIpv4UdpPacket(
                srcIp = parsed.destIp,
                dstIp = parsed.sourceIp,
                srcPort = parsed.destPort,
                dstPort = parsed.sourcePort,
                udpPayload = blockedDns
            )
            writePacket(outputStream, responsePacket)

            val estimatedBytesSaved = estimateBytesSaved(matchResult.reason)
            VpnStateHolder.recordSessionPacket(blocked = true)
            logChannel.trySend(
                DnsLogEntity(
                    domain = parsed.domainName,
                    appName = appLabel,
                    packageName = pkgName,
                    isBlocked = true,
                    matchReason = matchResult.reason,
                    queryType = parsed.qtypeLabel,
                    timestampMillis = System.currentTimeMillis(),
                    bytesSaved = estimatedBytesSaved
                )
            )
        } else {
            val upstreamServer = activeDnsRef.get()
            val upstreamResponse = upstreamResolver.resolve(parsed.dnsPayload, upstreamServer)
            if (upstreamResponse != null) {
                val responsePacket = DnsPacketCodec.wrapIpv4UdpPacket(
                    srcIp = parsed.destIp,
                    dstIp = parsed.sourceIp,
                    srcPort = parsed.destPort,
                    dstPort = parsed.sourcePort,
                    udpPayload = upstreamResponse
                )
                writePacket(outputStream, responsePacket)
            }

            VpnStateHolder.recordSessionPacket(blocked = false)
            logChannel.trySend(
                DnsLogEntity(
                    domain = parsed.domainName,
                    appName = appLabel,
                    packageName = pkgName,
                    isBlocked = false,
                    matchReason = matchResult.reason,
                    queryType = parsed.qtypeLabel,
                    timestampMillis = System.currentTimeMillis(),
                    bytesSaved = 0L
                )
            )
        }
    }

    private fun writePacket(outputStream: FileOutputStream, packet: ByteArray) {
        synchronized(writeLock) {
            if (vpnInterface == null) return
            runCatching {
                outputStream.write(packet)
            }.onFailure {
                Log.d(TAG, "TUN write skipped: ${it.message}")
            }
        }
    }

    private fun resolveAppAttribution(parsed: ParsedDnsPacket): Pair<String, String> {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            return UNKNOWN_PKG to UNKNOWN_APP_LABEL
        }
        val uid = runCatching {
            connectivityManager.getConnectionOwnerUid(
                OsConstants.IPPROTO_UDP,
                InetSocketAddress(parsed.sourceInetAddress(), parsed.sourcePort),
                InetSocketAddress(parsed.destInetAddress(), parsed.destPort)
            )
        }.getOrNull() ?: return UNKNOWN_PKG to UNKNOWN_APP_LABEL

        if (uid <= 0) return UNKNOWN_PKG to UNKNOWN_APP_LABEL
        uidAppCache.get(uid)?.let { return it }

        val resolved = runCatching {
            val packages = packageManager.getPackagesForUid(uid)
            val pkg = packages?.firstOrNull() ?: return@runCatching UNKNOWN_PKG to UNKNOWN_APP_LABEL
            val appInfo = packageManager.getApplicationInfo(pkg, PackageManager.MATCH_ALL)
            val label = packageManager.getApplicationLabel(appInfo).toString().ifBlank { pkg }
            pkg to label
        }.getOrElse { UNKNOWN_PKG to UNKNOWN_APP_LABEL }

        uidAppCache.put(uid, resolved)
        return resolved
    }

    private fun estimateBytesSaved(reason: String): Long {
        return when (reason) {
            "ads" -> 42_000L
            "trackers" -> 12_500L
            "malware" -> 28_000L
            else -> 24_000L
        }
    }

    private fun startLogFlusher() {
        logFlusherJob?.cancel()
        logFlusherJob = serviceScope.launch {
            val app = application as AdShieldApplication
            val batch = ArrayList<DnsLogEntity>(32)
            while (isActive) {
                val firstItem = logChannel.receiveCatching().getOrNull() ?: break
                batch.add(firstItem)
                while (batch.size < 32) {
                    val next = logChannel.tryReceive().getOrNull() ?: break
                    batch.add(next)
                }
                runCatching {
                    app.repository.recordDnsLogs(batch.toList())
                }.onFailure {
                    Log.w(TAG, "Failed inserting DNS logs: ${it.message}")
                }
                batch.clear()
                delay(350)
            }
        }
    }

    private fun registerNetworkMonitor() {
        runCatching {
            connectivityManager.registerDefaultNetworkCallback(networkCallback)
            updateCurrentNetworkState()
        }
    }

    private fun updateCurrentNetworkState(providedCaps: NetworkCapabilities? = null) {
        val caps = providedCaps ?: connectivityManager.activeNetwork?.let {
            connectivityManager.getNetworkCapabilities(it)
        }
        val state = when {
            caps == null -> NetworkTransportType.OFFLINE
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> NetworkTransportType.WIFI
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> NetworkTransportType.CELLULAR
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) -> NetworkTransportType.OTHER
            else -> NetworkTransportType.OFFLINE
        }
        VpnStateHolder.setNetworkType(state)
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                NOTIFICATION_CHANNEL_ID,
                getString(R.string.vpn_notification_channel_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = getString(R.string.vpn_notification_channel_desc)
                setShowBadge(false)
            }
            notificationManager.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(blockedCount: Int, bytesSaved: Long): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val stopIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, AdShieldVpnService::class.java).apply { action = ACTION_STOP },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val formattedData = formatBytesCompact(bytesSaved)
        return NotificationCompat.Builder(this, NOTIFICATION_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_shield_notification)
            .setContentTitle(getString(R.string.vpn_notification_title_active))
            .setContentText(getString(R.string.vpn_notification_text_active, blockedCount, formattedData))
            .setOngoing(true)
            .setSilent(true)
            .setContentIntent(openIntent)
            .addAction(
                0,
                getString(R.string.vpn_notification_action_stop),
                stopIntent
            )
            .build()
    }

    private fun formatBytesCompact(bytes: Long): String {
        return when {
            bytes >= 1_048_576L -> String.format("%.1f م.ب", bytes / 1_048_576.0)
            bytes >= 1_024L -> String.format("%.0f ك.ب", bytes / 1_024.0)
            else -> "$bytes بايت"
        }
    }

    companion object {
        private const val TAG = "AdShieldVpnService"
        private const val TUN_CLIENT_IP = "10.111.222.1"
        private const val TUN_DNS_IP = "10.111.222.2"
        private const val NOTIFICATION_CHANNEL_ID = "adshield_vpn_channel"
        private const val NOTIFICATION_ID = 1001
        private const val UNKNOWN_PKG = "system"
        private const val UNKNOWN_APP_LABEL = "النظام / غير معروف"

        const val ACTION_START = "com.example.vpn.ACTION_START"
        const val ACTION_STOP = "com.example.vpn.ACTION_STOP"
        const val ACTION_RELOAD_EXCLUSIONS = "com.example.vpn.ACTION_RELOAD_EXCLUSIONS"

        fun start(context: Context) {
            val intent = Intent(context, AdShieldVpnService::class.java).apply {
                action = ACTION_START
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            val intent = Intent(context, AdShieldVpnService::class.java).apply {
                action = ACTION_STOP
            }
            context.startService(intent)
        }

        fun reloadExclusionsIfActive(context: Context) {
            if (VpnStateHolder.status.value.connectionState != VpnConnectionState.CONNECTED) return
            val intent = Intent(context, AdShieldVpnService::class.java).apply {
                action = ACTION_RELOAD_EXCLUSIONS
            }
            context.startService(intent)
        }
    }
}

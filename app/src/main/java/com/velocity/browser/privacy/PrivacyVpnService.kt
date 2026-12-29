package com.velocity.browser.privacy

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.velocity.browser.MainActivity
import com.velocity.browser.R
import com.velocity.browser.VelocityApplication
import com.velocity.browser.adblock.AdBlocker
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.Dns
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.InetAddress
import java.net.Socket
import java.util.concurrent.TimeUnit
import javax.net.SocketFactory

/**
 * Lightweight, zero-speed-loss Android VpnService that routes ONLY DNS (10.8.0.2/32 UDP:53)
 * through an encrypted DNS-over-HTTPS (RFC 8484) forwarder with instant AdBlocker NXDOMAIN
 * filtering. All HTTP/HTTPS/multi-stream download traffic bypasses the TUN entirely on the
 * native kernel TCP/IP stack so download speed remains 100% unthrottled.
 */
class PrivacyVpnService : VpnService() {

    private val handler = CoroutineExceptionHandler { _, err ->
        _telemetry.update { it.copy(state = VpnConnectionState.ERROR, errorMessage = err.message) }
    }
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO + handler)
    private var vpnJob: Job? = null
    private var tunInterface: ParcelFileDescriptor? = null

    @Volatile
    private var activeProfile: PrivacyServerProfile = PrivacyServerProfile.CLOUDFLARE

    @Volatile
    private var dohForwardClient: OkHttpClient? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopVpnTunnel()
                return START_NOT_STICKY
            }
            ACTION_UPDATE_PROFILE -> {
                val profileId = intent.getStringExtra(EXTRA_PROFILE_ID)
                activeProfile = PrivacyServerProfile.fromId(profileId)
                dohForwardClient = buildProtectedDohClient(activeProfile)
                _telemetry.update { it.copy(activeProfile = activeProfile) }
                updateNotification()
                probeLatencyAsync()
                return START_STICKY
            }
        }

        val profileId = intent?.getStringExtra(EXTRA_PROFILE_ID)
        activeProfile = PrivacyServerProfile.fromId(profileId)
        startForegroundSafely(buildNotification())
        startVpnTunnel(activeProfile)
        return START_STICKY
    }

    override fun onRevoke() {
        stopVpnTunnel()
        super.onRevoke()
    }

    override fun onDestroy() {
        stopVpnTunnel(stopServiceSelf = false)
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun startVpnTunnel(profile: PrivacyServerProfile) {
        stopTunOnly()
        _telemetry.update {
            it.copy(
                state = VpnConnectionState.CONNECTING,
                mode = PrivacyMode.DOH_VPN,
                activeProfile = profile,
                errorMessage = null
            )
        }

        val descriptor = runCatching {
            Builder()
                .setSession("Velocity Privacy DNS (${profile.shortName})")
                .setMtu(1500)
                .addAddress(TUN_CLIENT_IP, 32)
                .addDnsServer(TUN_DNS_IP)
                // Route ONLY the virtual DNS endpoint into TUN -> zero TCP/download overhead
                .addRoute(TUN_DNS_IP, 32)
                .apply { runCatching { addAllowedApplication(packageName) } }
                .establish()
        }.getOrElse { err ->
            _telemetry.update {
                it.copy(state = VpnConnectionState.ERROR, errorMessage = err.message ?: "VPN establish failed")
            }
            stopSelf()
            return
        }

        if (descriptor == null) {
            _telemetry.update {
                it.copy(state = VpnConnectionState.DISCONNECTED, mode = PrivacyMode.OFF, errorMessage = "VPN permission required")
            }
            stopSelf()
            return
        }

        tunInterface = descriptor
        dohForwardClient = buildProtectedDohClient(profile)
        _telemetry.update {
            it.copy(state = VpnConnectionState.CONNECTED, mode = PrivacyMode.DOH_VPN, activeProfile = profile, errorMessage = null)
        }
        updateNotification()
        probeLatencyAsync()

        val adBlocker = (application as? VelocityApplication)?.adBlocker ?: AdBlocker()

        vpnJob = serviceScope.launch {
            val input = FileInputStream(descriptor.fileDescriptor)
            val output = FileOutputStream(descriptor.fileDescriptor)
            val buffer = ByteArray(4096)
            val writeLock = Any()

            while (isActive) {
                val len = runCatching { input.read(buffer) }.getOrDefault(-1)
                if (len <= 0) break

                val parsed = DnsPacketCodec.parseIpv4UdpDns(buffer, len) ?: continue
                _telemetry.update { it.copy(dnsQueriesHandled = it.dnsQueriesHandled + 1) }

                val domain = parsed.queryDomain
                if (domain != null && adBlocker.shouldBlockDnsHost(domain)) {
                    val nx = DnsPacketCodec.buildNxDomainDnsResponse(parsed.dnsQuery)
                    val packetOut = DnsPacketCodec.buildIpv4UdpResponse(parsed, nx)
                    _telemetry.update { it.copy(dnsAdsBlocked = it.dnsAdsBlocked + 1) }
                    synchronized(writeLock) {
                        runCatching { output.write(packetOut) }
                    }
                    continue
                }

                // Forward encrypted RFC 8484 DNS-over-HTTPS query asynchronously
                val snapshotProfile = activeProfile
                val client = dohForwardClient ?: continue
                launch {
                    val wireResponse = forwardDnsOverHttps(client, snapshotProfile, parsed.dnsQuery)
                    if (wireResponse != null) {
                        val packetOut = DnsPacketCodec.buildIpv4UdpResponse(parsed, wireResponse)
                        synchronized(writeLock) {
                            runCatching { output.write(packetOut) }
                        }
                    }
                }
            }
        }
    }

    private fun forwardDnsOverHttps(
        client: OkHttpClient,
        profile: PrivacyServerProfile,
        dnsQuery: ByteArray
    ): ByteArray? {
        return runCatching {
            val body = dnsQuery.toRequestBody(DNS_MEDIA_TYPE)
            val request = Request.Builder()
                .url(profile.dohUrl)
                .header("Accept", "application/dns-message")
                .post(body)
                .build()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return null
                response.body?.bytes()
            }
        }.getOrNull()
    }

    private fun probeLatencyAsync() {
        val profile = activeProfile
        val client = dohForwardClient ?: return
        serviceScope.launch {
            val ms = PrivacyProxyManager.measureDohLatencyMs(client, profile)
            if (ms >= 0) {
                _telemetry.update { it.copy(latencyMs = ms) }
                updateNotification()
            }
        }
    }

    private fun buildProtectedDohClient(profile: PrivacyServerProfile): OkHttpClient {
        val protectedFactory = object : SocketFactory() {
            private val delegate = getDefault()
            private fun protectSocket(s: Socket): Socket {
                runCatching { protect(s) }
                return s
            }
            override fun createSocket(): Socket = protectSocket(delegate.createSocket())
            override fun createSocket(host: String?, port: Int): Socket = protectSocket(delegate.createSocket(host, port))
            override fun createSocket(host: String?, port: Int, localHost: InetAddress?, localPort: Int): Socket =
                protectSocket(delegate.createSocket(host, port, localHost, localPort))
            override fun createSocket(host: InetAddress?, port: Int): Socket = protectSocket(delegate.createSocket(host, port))
            override fun createSocket(address: InetAddress?, port: Int, localAddress: InetAddress?, localPort: Int): Socket =
                protectSocket(delegate.createSocket(address, port, localAddress, localPort))
        }

        val bootstrapDns = object : Dns {
            override fun lookup(hostname: String): List<InetAddress> {
                val ips = profile.bootstrapIps.mapNotNull { runCatching { InetAddress.getByName(it) }.getOrNull() }
                return ips.ifEmpty { Dns.SYSTEM.lookup(hostname) }
            }
        }

        return OkHttpClient.Builder()
            .socketFactory(protectedFactory)
            .dns(bootstrapDns)
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(8, TimeUnit.SECONDS)
            .build()
    }

    private fun stopTunOnly() {
        vpnJob?.cancel()
        vpnJob = null
        runCatching { tunInterface?.close() }
        tunInterface = null
    }

    private fun stopVpnTunnel(stopServiceSelf: Boolean = true) {
        stopTunOnly()
        _telemetry.update {
            it.copy(
                state = VpnConnectionState.DISCONNECTED,
                mode = PrivacyMode.OFF,
                latencyMs = -1L,
                errorMessage = null
            )
        }
        runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
        if (stopServiceSelf) stopSelf()
    }

    private fun startForegroundSafely(notification: Notification) {
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
        }
    }

    private fun updateNotification() {
        runCatching {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            nm?.notify(NOTIFICATION_ID, buildNotification())
        }
    }

    private fun buildNotification(): Notification {
        ensureChannel(this)
        val openPi = PendingIntent.getActivity(
            this,
            501,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val stopPi = PendingIntent.getService(
            this,
            502,
            Intent(this, PrivacyVpnService::class.java).apply { action = ACTION_STOP },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val t = _telemetry.value
        val subtitle = buildString {
            append(t.activeProfile.displayName)
            if (t.latencyMs >= 0) append(" • ${t.latencyMs}ms")
            if (t.dnsAdsBlocked > 0) append(" • ${t.dnsAdsBlocked} blocked")
        }
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_download_notification)
            .setContentTitle("Velocity Privacy Shield Active")
            .setContentText(subtitle)
            .setColor(0xFF00E676.toInt())
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openPi)
            .addAction(0, "Disconnect", stopPi)
            .build()
    }

    companion object {
        private const val TUN_CLIENT_IP = "10.8.0.1"
        private const val TUN_DNS_IP = "10.8.0.2"
        private const val CHANNEL_ID = "velocity_privacy_vpn"
        private const val NOTIFICATION_ID = 7088
        private val DNS_MEDIA_TYPE = "application/dns-message".toMediaType()

        const val ACTION_START = "com.velocity.browser.privacy.START"
        const val ACTION_STOP = "com.velocity.browser.privacy.STOP"
        const val ACTION_UPDATE_PROFILE = "com.velocity.browser.privacy.UPDATE_PROFILE"
        const val EXTRA_PROFILE_ID = "extra_profile_id"

        private val _telemetry = MutableStateFlow(PrivacyTelemetry())
        val telemetry: StateFlow<PrivacyTelemetry> = _telemetry.asStateFlow()

        private fun ensureChannel(context: Context) {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            val ch = NotificationChannel(
                CHANNEL_ID,
                "Privacy DNS Shield",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                setShowBadge(false)
            }
            nm.createNotificationChannel(ch)
        }

        fun start(context: Context, profile: PrivacyServerProfile) {
            ensureChannel(context)
            val intent = Intent(context, PrivacyVpnService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_PROFILE_ID, profile.id)
            }
            runCatching { ContextCompat.startForegroundService(context, intent) }
        }

        fun updateProfile(context: Context, profile: PrivacyServerProfile) {
            if (_telemetry.value.state != VpnConnectionState.CONNECTED) return
            val intent = Intent(context, PrivacyVpnService::class.java).apply {
                action = ACTION_UPDATE_PROFILE
                putExtra(EXTRA_PROFILE_ID, profile.id)
            }
            runCatching { context.startService(intent) }
        }

        fun stop(context: Context) {
            val intent = Intent(context, PrivacyVpnService::class.java).apply { action = ACTION_STOP }
            runCatching { context.startService(intent) }
        }
    }
}

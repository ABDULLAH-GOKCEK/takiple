package com.yazili.cocuktakip.service

import android.content.Context
import android.content.Intent
import android.net.VpnService
import android.os.ParcelFileDescriptor
import androidx.core.content.ContextCompat
import com.yazili.cocuktakip.data.GuardianRepository
import com.yazili.cocuktakip.data.RiskAnalyzer
import com.yazili.cocuktakip.model.ActivityType
import com.yazili.cocuktakip.util.NotificationHelper
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.util.concurrent.Executors

/**
 * Cihaz genelinde zararlı alan adlarını (yetişkin, bahis, şiddet, veli kara listesi)
 * DNS seviyesinde engelleyen yerel VPN servisi.
 * Yalnızca sanal DNS adresi (10.0.0.1/32) tünelden geçirildiği için internet hızını düşürmez.
 */
class GuardianVpnService : VpnService() {

    private var vpnInterface: ParcelFileDescriptor? = null
    @Volatile
    private var running = false
    private val workerPool = Executors.newCachedThreadPool()

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopVpn()
            return START_NOT_STICKY
        }

        // v3.2.1: startForeground hatası VPN tünelini/açılışı düşürmemeli.
        runCatching {
            startForeground(
                NOTIFICATION_ID,
                NotificationHelper.buildMonitorNotification(this, "Güvenli İnternet Web Filtresi Açık")
            )
        }.onFailure {
            android.util.Log.e("VpnService", "startForeground basarisiz, tunel korumasiz devam ediyor", it)
        }

        if (!running) {
            startTunnel()
        }
        return START_STICKY
    }

    private fun startTunnel() {
        val builder = Builder()
            .setSession("EvlatGüvende Güvenli İnternet")
            .addAddress("10.0.0.2", 32)
            .addDnsServer("10.0.0.1")
            .addRoute("10.0.0.1", 32)
            // v3.2.2: IPv6 DNS de tünele alınır; eskiden IPv6 sorguları düşüyordu.
            .addAddress("fd00:1::2", 128)
            .addDnsServer("fd00:1::1")
            .addRoute("fd00:1::1", 128)
            .setMtu(1500)

        try {
            builder.addDisallowedApplication(packageName)
        } catch (_: Exception) {
        }

        val tun = builder.establish()
        if (tun == null) {
            // v3.2.2: Tünel kurulamazsa stale VPN bırakma; servis kendini kapatır.
            android.util.Log.e("VpnService", "establish() null — VPN durduruluyor")
            runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
            runCatching { stopSelf() }
            return
        }
        vpnInterface = tun
        running = true
        isRunning = true

        workerPool.execute {
            val fd = vpnInterface?.fileDescriptor ?: return@execute
            val input = FileInputStream(fd)
            val output = FileOutputStream(fd)
            val buffer = ByteArray(32767)

            while (running) {
                val len = try {
                    input.read(buffer)
                } catch (_: Exception) {
                    -1
                }
                if (len < 0) break
                if (len == 0) continue

                val packetCopy = buffer.copyOf(len)
                val parsed = DnsPacketHelper.parseAnyUdpDns(packetCopy, len) ?: continue

                workerPool.execute {
                    handleDnsRequest(parsed, output)
                }
            }
        }
    }

    private fun handleDnsRequest(req: ParsedDnsPacket, tunOut: FileOutputStream) {
        val repo = GuardianRepository.get(this)
        val st = repo.state.value
        val filterConfig = st.webFilter
        val (blocked, reason) = if (st.isProtectionActive && !st.isManualUnlocked && filterConfig.vpnFilterEnabled) {
            val activeAct = repo.resolveCurrentScheduleActivity(st)
            if (activeAct != com.yazili.cocuktakip.model.ScheduleActivityType.FREE_TIME) {
                val allowed = com.yazili.cocuktakip.data.PolicyEvaluator.isDomainAllowedForActivity(
                    grid = st.weeklyGrid,
                    activity = activeAct,
                    domain = req.domainName,
                    fallbackStudyWhitelistAllowed = false
                )
                if (!allowed) {
                    true to "${activeAct.label}: Yalnızca velinin izin verdiği web siteleri açık"
                } else {
                    false to null
                }
            } else {
                RiskAnalyzer.isDomainBlocked(req.domainName, filterConfig.copy(studyModeWhitelistOnly = false))
            }
        } else {
            false to null
        }

        if (blocked) {
            val userInForeground = repo.isScreenActivelyInUse() &&
                (!repo.isStudyOrSchoolModeActive(st) || repo.isBrowserPackage(repo.currentForegroundPackageHint))
            if (userInForeground) {
                repo.recordBlockedDomain(req.domainName, reason ?: "Web Filtresi", fromForegroundUser = true)
            }
            val blockedDns = DnsPacketHelper.buildBlockedDnsPayload(req.dnsPayload)
            val respPacket = DnsPacketHelper.buildUdpResponse(req, blockedDns)
            writeToTunnel(tunOut, respPacket)
            return
        }

        // Güvenli siteler için log (ekran kapalı veya arka plan sürecindeyken gereksiz trafik kaydetme)
        if (repo.isScreenActivelyInUse() && !req.domainName.endsWith(".arpa") && !req.domainName.contains("connectivitycheck")) {
            repo.recordObservedContent(
                ActivityType.WEBSITE,
                "Site Ziyareti: ${req.domainName}",
                req.domainName,
                "vpn.dns",
                fromForegroundUser = repo.isBrowserPackage(repo.currentForegroundPackageHint)
            )
        }

        // v3.2.2: Upstream zinciri — tek sunucu düşerse tüm DNS kilitlenmesin.
        val dnsAnswer = queryUpstreamWithFallback(req.dnsPayload)
        val finalDns = dnsAnswer ?: DnsPacketHelper.buildServFailDnsPayload(req.dnsPayload)
        val ipUdpResp = DnsPacketHelper.buildUdpResponse(req, finalDns)
        writeToTunnel(tunOut, ipUdpResp)
    }

    private fun writeToTunnel(out: FileOutputStream, packet: ByteArray) {
        synchronized(out) {
            try { out.write(packet) } catch (_: Exception) { }
        }
    }

    private fun queryUpstreamWithFallback(payload: ByteArray): ByteArray? {
        for (ip in UPSTREAMS) {
            var socket: DatagramSocket? = null
            try {
                socket = DatagramSocket()
                protect(socket)
                socket.soTimeout = 2500
                val upstream = InetAddress.getByName(ip)
                socket.send(DatagramPacket(payload, payload.size, upstream, 53))
                val respBuf = ByteArray(4096)
                val respPacket = DatagramPacket(respBuf, respBuf.size)
                socket.receive(respPacket)
                if (respPacket.length >= 2) return respBuf.copyOf(respPacket.length)
            } catch (_: Exception) {
                // sonrakini dene
            } finally {
                runCatching { socket?.close() }
            }
        }
        return null
    }

    private fun stopVpn() {
        running = false
        isRunning = false
        try {
            vpnInterface?.close()
        } catch (_: Exception) {
        }
        vpnInterface = null
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        running = false
        isRunning = false
        try {
            vpnInterface?.close()
        } catch (_: Exception) {
        }
        workerPool.shutdownNow()
        super.onDestroy()
    }

    override fun onRevoke() {
        isRunning = false
        super.onRevoke()
        stopVpn()
    }

    companion object {
        @Volatile
        var isRunning: Boolean = false
        private const val NOTIFICATION_ID = 2002
        private val UPSTREAMS = listOf("1.1.1.3", "1.1.1.1", "9.9.9.9", "8.8.8.8")
        const val ACTION_STOP = "com.yazili.cocuktakip.STOP_VPN"

        fun start(context: Context) {
            val intent = Intent(context, GuardianVpnService::class.java)
            // v3.2.1: Arka plan FGS kısıtları fırlatabilir; açılışı düşürme.
            runCatching { ContextCompat.startForegroundService(context, intent) }
        }

        fun stop(context: Context) {
            val intent = Intent(context, GuardianVpnService::class.java).apply {
                action = ACTION_STOP
            }
            runCatching { context.startService(intent) }
        }
    }
}

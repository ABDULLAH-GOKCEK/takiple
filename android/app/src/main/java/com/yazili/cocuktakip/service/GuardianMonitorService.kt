package com.yazili.cocuktakip.service

import android.Manifest
import android.app.Service
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import androidx.core.content.ContextCompat
import com.yazili.cocuktakip.util.GeofenceMath
import com.yazili.cocuktakip.data.GuardianRepository
import com.yazili.cocuktakip.model.DeviceRole
import com.yazili.cocuktakip.model.MonotonicClock
import com.yazili.cocuktakip.util.NotificationHelper
import com.yazili.cocuktakip.util.PermissionHelper

/**
 * Çocuk cihazında arka planda çalışan ön plan koruma servisi:
 * - Ekran süresini, haftalık planları ve ödül kapsamındaki uygulamaları takip eder.
 * - Veli tarafından başlatılan geri sayım sayacında son 1 dakika kala yüzen köşe göstergesi çizer.
 * - Gece yarısı (00:00) günlük sıfırlama kontrollerini yürütür.
 */
class GuardianMonitorService : Service() {

    private val handler = Handler(Looper.getMainLooper())
    private var tickCounter = 0
    private var lastForegroundPkg: String? = null
    private var lastTamperWatchdogMs: Long = 0L
    private var lastWarnedPkg: String? = null
    private var lastWarnedMs: Long = 0L
    private var activeUsageSecondsForPill: Int = 0
    private var periodicPillShowTicks: Int = 0
    private var locationListener: LocationListener? = null
    private var lastMovedElapsedMs: Long = MonotonicClock.elapsedRealtimeMs()
    private var lastFixLat: Double = Double.NaN
    private var lastFixLon: Double = Double.NaN
    private var lowPowerGpsActive: Boolean = false
    private var lockStateReceiverRegistered: Boolean = false

    private val lockReassertReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val repo = runCatching { GuardianRepository.get(context) }.getOrNull() ?: return
            val st = repo.state.value
            if (st.role != DeviceRole.CHILD || !st.childActivated) return
            if (!st.isDeviceLocked || st.isManualUnlocked || repo.isCountdownOverrideActive(st)) return

            when (intent.action) {
                Intent.ACTION_SCREEN_ON, Intent.ACTION_USER_PRESENT -> {
                    OverlayLockManager.reassertLockAfterPowerMenu(context, repo)
                }
                @Suppress("DEPRECATION")
                Intent.ACTION_CLOSE_SYSTEM_DIALOGS -> {
                    val reason = intent.getStringExtra("reason").orEmpty()
                    if (!reason.equals("globalactions", ignoreCase = true) ||
                        OverlayLockManager.canReassertAfterPowerMenu()
                    ) {
                        handler.postDelayed({
                            val latest = repo.state.value
                            if (latest.role == DeviceRole.CHILD &&
                                latest.isDeviceLocked &&
                                !latest.isManualUnlocked &&
                                !repo.isCountdownOverrideActive(latest)
                            ) {
                                OverlayLockManager.reassertLockAfterPowerMenu(context, repo)
                            }
                        }, 450L)
                    }
                }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        if (!lockStateReceiverRegistered) {
            val filter = IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_ON)
                addAction(Intent.ACTION_USER_PRESENT)
                @Suppress("DEPRECATION")
                addAction(Intent.ACTION_CLOSE_SYSTEM_DIALOGS)
            }
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    registerReceiver(lockReassertReceiver, filter, Context.RECEIVER_EXPORTED)
                } else {
                    @Suppress("DEPRECATION")
                    registerReceiver(lockReassertReceiver, filter)
                }
                lockStateReceiverRegistered = true
            }
        }
    }

    // Madde 6: Watchdog alarmı — servis arka planda durursa AlarmManager
    // ile yeniden başlatılır. Ayrıca her dakikada UsageStats üzerinden
    // foreground paketi yeniden sorgulanır; servis öldüyse bile alarm
    // yeni bir GuardianMonitorService başlatır.
    private var watchdogAlarmPending: Boolean = false

    private fun scheduleWatchdogAlarm() {
        if (watchdogAlarmPending) return
        try {
            val am = getSystemService(Context.ALARM_SERVICE) as android.app.AlarmManager
            val intent = Intent(this, GuardianMonitorService::class.java).apply {
                action = "com.yazili.cocuktakip.WATCHDOG"
            }
            val pi = android.app.PendingIntent.getService(
                this, 5050, intent,
                android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_IMMUTABLE
            )
            val trigger = System.currentTimeMillis() + 60_000L
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && am.canScheduleExactAlarms()) {
                am.setExactAndAllowWhileIdle(android.app.AlarmManager.RTC_WAKEUP, trigger, pi)
            } else {
                am.setAndAllowWhileIdle(android.app.AlarmManager.RTC_WAKEUP, trigger, pi)
            }
            watchdogAlarmPending = true
        } catch (_: Exception) {
        }
    }

    private val loopRunnable = object : Runnable {
        override fun run() {
            val repo = GuardianRepository.get(this@GuardianMonitorService)
            val cur = repo.state.value
            if (cur.role != DeviceRole.CHILD) {
                OverlayLockManager.hide(this@GuardianMonitorService)
                OverlayLockManager.hideCountdownPill(this@GuardianMonitorService)
                OverlayLockManager.hideSmartAppWarning(this@GuardianMonitorService)
                stopSelf()
                return
            }

            // 1. Gün değiştiyse 00:00 sıfırlamasını tetikle ve günün içeriğini yenile
            repo.performDailyResetIfNeeded(forceMidnight = false)
            repo.ensureDailyContent()

            val curAfterReset = repo.state.value
            val countdownActive = curAfterReset.countdownEndMs > 0L

            // 2. Uzaktan başlatılan Geri Sayım Sayacı Serbest Modda bile geriye akar ve 00:00'da kilitler
            if (countdownActive) {
                handleCountdownTick(repo, tickCounter)
            }

            // 3. Veli PIN veya uzaktan serbest zaman açıksa uygulama engellemelerini durdur
            if (!curAfterReset.isProtectionActive || curAfterReset.isManualUnlocked) {
                if (!curAfterReset.isDeviceLocked) {
                    OverlayLockManager.hide(this@GuardianMonitorService)
                }
                OverlayLockManager.hideSmartAppWarning(this@GuardianMonitorService)
                if (!countdownActive) {
                    OverlayLockManager.hideCountdownPill(this@GuardianMonitorService)
                }
            } else {
                val screenInUse = repo.isScreenActivelyInUse()
                if (screenInUse &&
                    curAfterReset.isDeviceLocked &&
                    !repo.isCountdownOverrideActive(curAfterReset) &&
                    !OverlayLockManager.isPowerMenuSuppressed() &&
                    !OverlayLockManager.isShowing() &&
                    !repo.isAppInForeground
                ) {
                    OverlayLockManager.presentUnifiedLock(this@GuardianMonitorService, curAfterReset.lockReason, repo)
                }
                // 4. Günlük süre takibi, periyodik yüzen sayaç (10 dk'da bir 5 sn) ve son 60 sn sürekli sayaç
                if (!screenInUse) {
                    if (!countdownActive) {
                        OverlayLockManager.hideCountdownPill(this@GuardianMonitorService)
                    }
                } else {
                    if (!countdownActive) {
                        val dailyRemSec = repo.noteUsageSecondTick(tickCounter)
                        val latestSt = repo.state.value
                        if (latestSt.isProtectionActive && !latestSt.isManualUnlocked && !latestSt.isDeviceLocked) {
                            updateFloatingTimerPill(dailyRemSec)
                        } else {
                            OverlayLockManager.hideCountdownPill(this@GuardianMonitorService)
                        }
                    }

                    // 5. Aktif uygulama kara liste ve tam ekran kilit kontrolü (yalnızca ekran aktifken)
                    checkForegroundApp(repo)

                    // 6. Ödül kapsamındaki uygulama saniyesi + Akıllı Eğitim Yönlendirme (30 dk) takibi
                    lastForegroundPkg?.let { activePkg ->
                        repo.recordRewardAppSeconds(activePkg, 1)
                        if (curAfterReset.eduRedirectGateActive &&
                            !repo.activeInAppEduPortal &&
                            !repo.isEssentialSystemPackage(activePkg) &&
                            repo.isEducationWhitelistedPackage(activePkg)
                        ) {
                            repo.recordEduRedirectSecondTick(1, activePkg)
                        }
                    }
                }
            }

            tickCounter++
            // Madde 6+8: Her 10 tick'te (10 sn) watchdog alarmını tazele & harici VPN bağlantısını denetle
            if (tickCounter % 10 == 0) {
                scheduleWatchdogAlarm()
                checkExternalVpnConnection(repo)
            }
            if (tickCounter % 30 == 0) {
                checkTamperWatchdog(repo)
                syncRealAppUsageStats(repo)
                AudioDangerMonitorService.syncState(this@GuardianMonitorService, repo.state.value)
            }

            if (tickCounter % 1800 == 0 && tickCounter > 0) {
                repo.checkForAppUpdateIfStale(25 * 60_000L)
            }

            if (tickCounter % 60 == 0) {
                // Her 60 saniyede bir (1s * 60) rutin değerlendir + yalnızca ekran aktifken kullanım dakikasını artır
                repo.evaluateDailyRoutines()
                adjustGpsPowerModeIfStationary()
                val stNow = repo.state.value
                if (stNow.isProtectionActive && !stNow.isManualUnlocked && repo.isScreenActivelyInUse()) {
                    repo.incrementUsageMinute(lastForegroundPkg)
                    val curState = repo.state.value
                    if (curState.isDeviceLocked && !curState.autoLockSuppressed && !curState.isManualUnlocked && !OverlayLockManager.isPowerMenuSuppressed()) {
                        OverlayLockManager.presentUnifiedLock(this@GuardianMonitorService, curState.lockReason, repo)
                    }
                }
            }
            handler.postDelayed(this, 1000L)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // v3.2.1: startForeground tipi/izin uyumsuzluğu (Android 14+ sıkı denetimi)
        // servisi düşürmemeli; process açılışı etkilenmemeli.
        runCatching {
            val notification = NotificationHelper.buildMonitorNotification(
                this,
                "Süre, konum ve uygulama koruması etkin"
            )

            val hasLocationPerm = ContextCompat.checkSelfPermission(
                this, Manifest.permission.ACCESS_FINE_LOCATION
            ) == PackageManager.PERMISSION_GRANTED || ContextCompat.checkSelfPermission(
                this, Manifest.permission.ACCESS_COARSE_LOCATION
            ) == PackageManager.PERMISSION_GRANTED

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val fgsType = if (hasLocationPerm) {
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION or ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
                } else {
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
                }
                startForeground(NOTIFICATION_ID, notification, fgsType)
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
        }.onFailure {
            android.util.Log.e("MonitorService", "startForeground basarisiz, servis korumasiz devam ediyor", it)
        }

        MidnightResetScheduler.schedule(this)
        scheduleWatchdogAlarm()
        handler.removeCallbacks(loopRunnable)
        handler.post(loopRunnable)
        startLocationUpdates()
        return START_STICKY
    }

    private fun updateFloatingTimerPill(remainingSeconds: Int) {
        if (remainingSeconds <= 0) {
            periodicPillShowTicks = 0
            OverlayLockManager.hideCountdownPill(this)
            return
        }
        if (remainingSeconds <= 60) {
            periodicPillShowTicks = 0
            OverlayLockManager.showOrUpdateCountdownPill(this, remainingSeconds, isUrgent = true)
            return
        }
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        if (pm.isInteractive) {
            activeUsageSecondsForPill++
            if (activeUsageSecondsForPill > 0 && activeUsageSecondsForPill % 600 == 0) {
                periodicPillShowTicks = 5
            }
        }
        if (periodicPillShowTicks > 0) {
            OverlayLockManager.showOrUpdateCountdownPill(this, remainingSeconds, isUrgent = false)
            periodicPillShowTicks--
        } else {
            OverlayLockManager.hideCountdownPill(this)
        }
    }

    private fun checkExternalVpnConnection(repo: GuardianRepository) {
        if (GuardianVpnService.isRunning) return
        runCatching {
            val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            val hasTransportVpn = cm.allNetworks.any { net ->
                cm.getNetworkCapabilities(net)?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true
            } || (cm.activeNetwork?.let { net ->
                cm.getNetworkCapabilities(net)?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true
            } ?: false)
            if (hasTransportVpn) {
                repo.reportExternalVpnDetected()
            }
        }
    }

    private fun handleCountdownTick(repo: GuardianRepository, tick: Int) {
        val st = repo.state.value
        val hasCountdown = st.countdownEndMs > 0L || st.countdownElapsedDeadlineMs > 0L
        if (!hasCountdown) {
            OverlayLockManager.hideCountdownPill(this)
            return
        }
        val remSec = repo.computeRemainingCountdownSeconds(st)
        if (remSec <= 0) {
            OverlayLockManager.hideCountdownPill(this)
            repo.onCountdownExpired()
        } else {
            repo.updateCountdownRemaining(remSec, syncToParent = (tick % 10 == 0))
            updateFloatingTimerPill(remSec)
        }
    }

    private fun checkForegroundApp(repo: GuardianRepository) {
        if (!repo.isScreenActivelyInUse()) return
        if (!PermissionHelper.hasUsageStatsPermission(this)) return
        val usm = getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
        val now = System.currentTimeMillis()
        val events = usm.queryEvents(now - 4500L, now)
        val event = UsageEvents.Event()
        var currentPkg: String? = null

        while (events.hasNextEvent()) {
            events.getNextEvent(event)
            when (event.eventType) {
                UsageEvents.Event.ACTIVITY_RESUMED -> currentPkg = event.packageName
                UsageEvents.Event.ACTIVITY_PAUSED, UsageEvents.Event.ACTIVITY_STOPPED -> {
                    if (event.packageName == currentPkg) currentPkg = null
                }
            }
        }

        if (currentPkg != null) {
            if (!repo.isScreenActivelyInUse() || repo.isEssentialSystemPackage(currentPkg) || OverlayLockManager.isPowerMenuSuppressed()) {
                return
            }
            lastForegroundPkg = currentPkg
            repo.updateForegroundAppHint(currentPkg)
            val curState = repo.state.value
            val (blocked, reason) = repo.isAppCurrentlyBlocked(currentPkg)
            if (blocked) {
                if (curState.isDeviceLocked) {
                    val lockMsg = reason ?: curState.lockReason.ifBlank { "Cihaz veli tarafından kilitlendi" }
                    OverlayLockManager.presentUnifiedLock(this, lockMsg, repo)
                } else if (currentPkg != lastWarnedPkg || now - lastWarnedMs > 4000L) {
                    lastWarnedPkg = currentPkg
                    lastWarnedMs = now
                    if (curState.eduRedirectGateActive) {
                        val redirectIntent = Intent(this, com.yazili.cocuktakip.MainActivity::class.java).apply {
                            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
                        }
                        startActivity(redirectIntent)
                    } else {
                        val isSchoolBlock = repo.isStudyOrSchoolModeActive(curState) || (reason?.startsWith("Okul") == true)
                        if (!isSchoolBlock) {
                            repo.reportBlockedAppAttempt(currentPkg, reason ?: "Yasaklı uygulama")
                        }
                        val home = Intent(Intent.ACTION_MAIN).apply {
                            addCategory(Intent.CATEGORY_HOME)
                            flags = Intent.FLAG_ACTIVITY_NEW_TASK
                        }
                        startActivity(home)
                        OverlayLockManager.showSmartAppWarning(
                            this,
                            if (isSchoolBlock) "🏫 Okul / Ders Modu Aktif" else "Uygulama Kısıtlaması",
                            reason ?: "Bu uygulama erişimi veliniz tarafından yasaklanmıştır."
                        )
                    }
                }
            }
        }
    }

    private fun syncRealAppUsageStats(repo: GuardianRepository) {
        if (!PermissionHelper.hasUsageStatsPermission(this)) return
        runCatching {
            val usm = getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
            val cal = java.util.Calendar.getInstance().apply {
                set(java.util.Calendar.HOUR_OF_DAY, 0)
                set(java.util.Calendar.MINUTE, 0)
                set(java.util.Calendar.SECOND, 0)
                set(java.util.Calendar.MILLISECOND, 0)
            }
            val now = System.currentTimeMillis()
            val stats = usm.queryAndAggregateUsageStats(cal.timeInMillis, now)
            if (stats.isNotEmpty()) {
                val map = HashMap<String, Int>(stats.size)
                stats.forEach { (pkg, stat) ->
                    val mins = (stat.totalTimeInForeground / 60_000L).toInt()
                    if (mins > 0) map[pkg] = mins
                }
                if (map.isNotEmpty()) repo.syncDeviceAppUsageStats(map)
            }
        }
    }

    private fun checkTamperWatchdog(repo: GuardianRepository) {
        if (!repo.isTamperProtectedNow()) return
        val now = System.currentTimeMillis()
        if (now - lastTamperWatchdogMs < 120_000L) return

        val perms = PermissionHelper.collectSummary(this)
        if (!perms.deviceAdminEnabled || !perms.accessibilityEnabled) {
            lastTamperWatchdogMs = now
            // Gereksiz veli bildirimi yerine çocuk cihazında anında Veli PIN ekranı ister.
            OverlayLockManager.showTamperPinLock(
                this,
                "EvlatGüvende koruma izinleri (Cihaz Yöneticisi / Erişilebilirlik) yeniden açılmalıdır. Devam etmek için Veli PIN'ini girin."
            )
        }
    }

    private fun startLocationUpdates() {
        val hasFine = ContextCompat.checkSelfPermission(
            this, Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        val hasCoarse = ContextCompat.checkSelfPermission(
            this, Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasFine && !hasCoarse) return

        val lm = getSystemService(Context.LOCATION_SERVICE) as LocationManager
        val listener = object : LocationListener {
            override fun onLocationChanged(location: Location) {
                val movedMeters = if (!lastFixLat.isNaN() && !lastFixLon.isNaN()) {
                    GeofenceMath.distanceMeters(lastFixLat, lastFixLon, location.latitude, location.longitude)
                } else 999f
                if (movedMeters >= 25f) {
                    lastMovedElapsedMs = MonotonicClock.elapsedRealtimeMs()
                    lastFixLat = location.latitude
                    lastFixLon = location.longitude
                    if (lowPowerGpsActive) {
                        lowPowerGpsActive = false
                        reregisterLocationUpdates(lm, this, intervalMs = 60_000L, minDistMeters = 35f)
                    }
                }
                val repo = GuardianRepository.get(this@GuardianMonitorService)
                repo.updateLocation(
                    location.latitude,
                    location.longitude,
                    location.accuracy,
                    "Canlı GPS Konumu"
                )
            }

            @Deprecated("Deprecated in Java")
            override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
        }
        locationListener = listener

        try {
            // İlk bilinen son konumu hemen kullan (pil dostu başlangıç)
            val lastGps = if (hasFine && lm.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
                lm.getLastKnownLocation(LocationManager.GPS_PROVIDER)
            } else null
            val lastNet = if (lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) {
                lm.getLastKnownLocation(LocationManager.NETWORK_PROVIDER)
            } else null
            (lastGps ?: lastNet)?.let { loc ->
                lastFixLat = loc.latitude
                lastFixLon = loc.longitude
                GuardianRepository.get(this).updateLocation(
                    loc.latitude,
                    loc.longitude,
                    loc.accuracy,
                    "Son Bilinen Konum"
                )
            }
            // Aktif mod: 60 sn & 35 m yer değiştirme eşiği (hareketsizlikte 300 sn düşük güç moduna geçer)
            lowPowerGpsActive = false
            reregisterLocationUpdates(lm, listener, intervalMs = 60_000L, minDistMeters = 35f)
        } catch (_: SecurityException) {
        }
    }

    private fun reregisterLocationUpdates(
        lm: LocationManager,
        listener: LocationListener,
        intervalMs: Long,
        minDistMeters: Float
    ) {
        runCatching { lm.removeUpdates(listener) }
        runCatching {
            if (lm.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
                lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, intervalMs, minDistMeters, listener, Looper.getMainLooper())
            }
            if (lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) {
                lm.requestLocationUpdates(LocationManager.NETWORK_PROVIDER, intervalMs, minDistMeters, listener, Looper.getMainLooper())
            }
        }
    }

    private fun adjustGpsPowerModeIfStationary() {
        val listener = locationListener ?: return
        val idleMs = MonotonicClock.elapsedRealtimeMs() - lastMovedElapsedMs
        if (idleMs >= 180_000L && !lowPowerGpsActive) {
            lowPowerGpsActive = true
            runCatching {
                val lm = getSystemService(Context.LOCATION_SERVICE) as LocationManager
                reregisterLocationUpdates(lm, listener, intervalMs = 300_000L, minDistMeters = 50f)
            }
        }
    }

    override fun onDestroy() {
        handler.removeCallbacks(loopRunnable)
        OverlayLockManager.hideCountdownPill(this)
        if (lockStateReceiverRegistered) {
            runCatching { unregisterReceiver(lockReassertReceiver) }
            lockStateReceiverRegistered = false
        }
        locationListener?.let { listener ->
            val lm = getSystemService(Context.LOCATION_SERVICE) as LocationManager
            try {
                lm.removeUpdates(listener)
            } catch (_: Exception) {
            }
        }
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        private const val NOTIFICATION_ID = 2001

        fun start(context: Context) {
            val intent = Intent(context, GuardianMonitorService::class.java)
            // v3.2.1: Android 12+ arka plan FGS kısıtları açılışta fırlatabilir.
            runCatching { ContextCompat.startForegroundService(context, intent) }
        }

        fun stop(context: Context) {
            runCatching { context.stopService(Intent(context, GuardianMonitorService::class.java)) }
        }
    }
}

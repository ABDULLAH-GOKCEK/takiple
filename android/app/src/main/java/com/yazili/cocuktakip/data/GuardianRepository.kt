package com.yazili.cocuktakip.data

import android.Manifest
import android.app.KeyguardManager
import android.app.NotificationManager
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.util.Base64
import java.io.ByteArrayOutputStream
import java.io.File
import androidx.core.content.ContextCompat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.ConcurrentHashMap
import com.yazili.cocuktakip.model.*
import com.yazili.cocuktakip.network.RelayClient
import com.yazili.cocuktakip.service.AudioDangerAnalyzer
import com.yazili.cocuktakip.service.AudioDangerMonitorService
import com.yazili.cocuktakip.service.GuardianDeviceAdminReceiver
import com.yazili.cocuktakip.service.GuardianMonitorService
import com.yazili.cocuktakip.service.GuardianVoiceService
import com.yazili.cocuktakip.service.GuardianVpnService
import com.yazili.cocuktakip.service.MidnightResetScheduler
import com.yazili.cocuktakip.service.OverlayLockManager
import com.yazili.cocuktakip.service.SpeechBehaviorCoach
import com.yazili.cocuktakip.util.GeofenceMath
import com.yazili.cocuktakip.util.LicenseGenerator
import com.yazili.cocuktakip.util.LicenseManager
import com.yazili.cocuktakip.util.LicenseRenewalWarning
import com.yazili.cocuktakip.util.LicenseStatus
import com.yazili.cocuktakip.util.NotificationHelper
import com.yazili.cocuktakip.util.OtaUpdateManager
import com.yazili.cocuktakip.util.PermissionHelper
import com.yazili.cocuktakip.util.QrHelper
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Uygulamanın merkezi durum yöneticisi.
 * - Veli ve Çocuk cihazı verilerini kalıcı olarak saklar.
 * - RelayClient üzerinden gerçek zamanlı WebSocket senkronizasyonunu yürütür.
 * - Çevrimdışı / Demo modda tüm özelliklerin tek cihazda test edilebilmesini sağlar.
 */
private data class RemoteDevEntry(
    val childId: String,
    val deviceId: String,
    val childName: String,
    val deviceName: String,
    val gradeLevel: Int,
    val online: Boolean,
    val lastSeen: Long
)

class GuardianRepository private constructor(private val appContext: Context) {

    private val prefs = appContext.getSharedPreferences("kalkan_rehber_prefs", Context.MODE_PRIVATE)
    private val identityPrefs = appContext.getSharedPreferences("kalkan_persistent_identity", Context.MODE_PRIVATE)
    private val lowBatteryAlertedMap = ConcurrentHashMap<String, Boolean>()
    private val blockedAppAlertThrottle = ConcurrentHashMap<String, Long>()
    private val lwwTimestamps = ConcurrentHashMap<String, Long>()
    private val appIconCache = ConcurrentHashMap<String, String>()
    private val voiceExecutor = Executors.newSingleThreadExecutor()
    private var sosMediaPlayer: MediaPlayer? = null
    private val _playingSosAlertId = MutableStateFlow<String?>(null)
    val playingSosAlertId: StateFlow<String?> = _playingSosAlertId.asStateFlow()
    @Volatile
    private var lastExternalVpnAlertMs: Long = 0L
    @Volatile
    private var lastRiskyZoneAlertMs: Long = 0L
    @Volatile
    private var lastSnapshotDigest: String = ""
    @Volatile
    private var lastSnapshotSentMs: Long = 0L
    @Volatile
    private var lastLocationSentMs: Long = 0L
    @Volatile
    private var lastLocationSentLat: Double = Double.NaN
    @Volatile
    private var lastLocationSentLon: Double = Double.NaN
    @Volatile
    private var lastUsageElapsedStampMs: Long = 0L
    @Volatile
    var activeInAppEduPortal: Boolean = false
        private set

    fun setActiveInAppEduPortal(active: Boolean) {
        activeInAppEduPortal = active
    }

    private fun readSealedDeviceRole(): DeviceRole {
        val raw = runCatching { identityPrefs.getString("persistent_device_role", null) }.getOrNull().orEmpty()
        return runCatching { DeviceRole.valueOf(raw) }.getOrDefault(DeviceRole.UNSET)
    }

    private fun sealDeviceRole(role: DeviceRole) {
        runCatching {
            val editor = identityPrefs.edit()
            if (role == DeviceRole.UNSET) editor.remove("persistent_device_role")
            else editor.putString("persistent_device_role", role.name)
            editor.commit()
        }
    }

    /** Çift kilit doğrulaması: Veli cihazında çocuk politikası/rutin kilidi ASLA çalışmaz. */
    private fun isStrictChildExecutionTarget(targetChildId: String = "", targetDeviceId: String = ""): Boolean {
        val st = _state.value
        val sealed = readSealedDeviceRole()
        if (sealed == DeviceRole.PARENT) return false
        if (st.role != DeviceRole.CHILD || !st.childActivated) return false
        if (targetChildId.isNotBlank() && targetChildId != st.childId) return false
        if (targetDeviceId.isNotBlank() && targetDeviceId != "ALL" && targetDeviceId != st.thisDeviceId) return false
        return true
    }

    private fun shouldAcceptLww(key: String, incomingUpdatedAt: Long): Boolean {
        val currentTs = lwwTimestamps[key] ?: 0L
        val accept = LwwConflictResolver.shouldAccept(currentTs, incomingUpdatedAt)
        if (accept && incomingUpdatedAt > 0L) {
            lwwTimestamps[key] = incomingUpdatedAt
        }
        return accept
    }

    /** İnternet kopsa bile elapsedRealtime() bazlı canlı geri sayım saniyesi döndürür. */
    fun computeRemainingCountdownSeconds(s: GuardianUiState = _state.value): Int {
        if (s.countdownElapsedDeadlineMs > 0L) {
            return MonotonicClock.remainingSecondsFromElapsed(s.countdownElapsedDeadlineMs)
        }
        if (s.countdownEndMs > 0L) {
            return ((s.countdownEndMs - System.currentTimeMillis()) / 1000L).toInt().coerceAtLeast(0)
        }
        return 0
    }

    private val _state = MutableStateFlow(loadInitialState())
    val state: StateFlow<GuardianUiState> = _state.asStateFlow()

    // v1.1.1: Cihaz bazlı çevrimdışı lisans durumu (HMAC-SHA256, sunucu ile aynı gizli anahtar).
    private val licenseManager = LicenseManager.get(appContext)
    val licenseStatusState: StateFlow<LicenseStatus> = licenseManager.statusFlow.asStateFlow()

    /** Şu anki lisans durumu. */
    fun licenseStatus(nowMs: Long = System.currentTimeMillis()): LicenseStatus =
        licenseManager.status(nowMs)

    /** Uygulamada lisanslı (geçerli anahtar veya aktif deneme) mı? */
    fun isLicensed(nowMs: Long = System.currentTimeMillis()): Boolean =
        licenseManager.isLicensed(nowMs)

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()
    private val netExecutor = Executors.newSingleThreadExecutor()
    private val mainHandler = android.os.Handler(android.os.Looper.getMainLooper())

    /** Kullanıcı tarafından girilen lisans anahtarını doğrular, kaydeder ve aile cihazlarına yayar. */
    fun enterLicenseKey(key: String): Boolean {
        val ok = licenseManager.saveKey(key)
        if (ok) {
            broadcastFamilyLicenseSync(
                key.trim().uppercase().replace(Regex("[\\s._]"), ""),
                licenseManager.currentExpiresAtMs()
            )
        }
        return ok
    }

    fun getLicenseRenewalWarning(): LicenseRenewalWarning? = licenseManager.getRenewalWarning()

    fun checkDailyLicenseRenewalNotification() {
        val st = _state.value
        if (st.role != DeviceRole.PARENT) return
        val warning = licenseManager.consumeDailyRenewalNotificationIfDue(todayDateKey()) ?: return
        NotificationHelper.showLicenseRenewalNotification(
            appContext,
            st.familyCode,
            st.serverUrl,
            warning
        )
    }

    fun broadcastFamilyLicenseSync(licenseKey: String, expiresAtMs: Long = 0L) {
        if (licenseKey.isBlank()) return
        relayClient.sendJson(JSONObject().apply {
            put("type", "FAMILY_LICENSE_SYNC")
            put("licenseKey", licenseKey)
            if (expiresAtMs > 0L) put("expiresAtMs", expiresAtMs)
            put("updatedAt", System.currentTimeMillis())
        })
    }

    /** Tüm bağlı veli ve çocuk cihazları için sunucudan güncel liste/profil talep eder. */
    fun requestServerSync() {
        val s = _state.value
        if (s.role == DeviceRole.CHILD && s.childActivated) {
            sendChildSnapshot(force = true)
        } else if (s.role == DeviceRole.PARENT) {
            relayClient.sendJson(JSONObject().apply { put("type", "REQUEST_SYNC") })
            syncLocalChildrenProfilesToServer()
        }
        _state.update { it.copy(statusBanner = "Sunucu ile senkronizasyon istendi") }
    }

    private fun syncLocalChildrenProfilesToServer() {
        val s = _state.value
        if (s.role != DeviceRole.PARENT || s.children.isEmpty()) return
        s.children.forEach { cp ->
            relayClient.sendJson(JSONObject().apply {
                put("type", "CHILD_PROFILE_SYNC")
                put("childId", cp.childId)
                put("childName", cp.name)
                put("gradeLevel", cp.gradeLevel)
                put("securityLevel", cp.securityLevel.name)
                put("avatarEmoji", cp.avatarEmoji)
                put("avatarImageUri", cp.avatarImageUri)
            })
        }
    }

    fun fetchPaymentInfoFromServer(
        onResult: (iban: String, recipient: String, shopierM: String, shopierY: String, iyzicoUrl: String, paytrUrl: String) -> Unit
    ) {
        fetchFullPaymentInfoFromServer { iban, recipient, shopierM, shopierY, iyzicoUrl, paytrUrl, _ ->
            onResult(iban, recipient, shopierM, shopierY, iyzicoUrl, paytrUrl)
        }
    }

    fun fetchFullPaymentInfoFromServer(
        onResult: (iban: String, recipient: String, shopierM: String, shopierY: String, iyzicoUrl: String, paytrUrl: String, whatsappPhone: String) -> Unit
    ) {
        val baseUrl = OtaUpdateManager.wsToHttpBase(_state.value.serverUrl.ifBlank { QrHelper.DEFAULT_WS_URL })
        netExecutor.execute {
            try {
                val req = Request.Builder().url("$baseUrl/api/payment-info").build()
                httpClient.newCall(req).execute().use { resp ->
                    val body = resp.body?.string().orEmpty()
                    val j = JSONObject(body)
                    val cp = j.optJSONObject("cardProviders") ?: JSONObject()
                    mainHandler.post {
                        onResult(
                            j.optString("iban", ""),
                            j.optString("recipient", "EvlatGüvende"),
                            cp.optString("shopierMonthlyUrl", ""),
                            cp.optString("shopierYearlyUrl", ""),
                            cp.optString("iyzicoCheckoutUrl", ""),
                            cp.optString("paytrCheckoutUrl", ""),
                            j.optString("whatsappPhone", "")
                        )
                    }
                }
            } catch (_: Exception) {
                mainHandler.post { onResult("", "EvlatGüvende", "", "", "", "", "") }
            }
        }
    }

    fun claimShopierOrderOnServer(
        query: String,
        onResult: (ok: Boolean, orderId: String, planLabel: String, code: String, error: String) -> Unit
    ) {
        val clean = query.trim()
        if (clean.isBlank()) {
            onResult(false, "", "", "", "Lütfen e-posta adresinizi veya Shopier sipariş numaranızı girin.")
            return
        }
        val baseUrl = OtaUpdateManager.wsToHttpBase(_state.value.serverUrl.ifBlank { QrHelper.DEFAULT_WS_URL })
        netExecutor.execute {
            try {
                val payload = JSONObject().apply {
                    put("query", clean)
                }.toString()
                val req = Request.Builder()
                    .url("$baseUrl/api/claim-order")
                    .post(payload.toRequestBody("application/json; charset=utf-8".toMediaType()))
                    .build()
                httpClient.newCall(req).execute().use { resp ->
                    val j = runCatching { JSONObject(resp.body?.string().orEmpty()) }.getOrNull() ?: JSONObject()
                    val ok = resp.isSuccessful && j.optBoolean("ok", false)
                    mainHandler.post {
                        if (ok) {
                            onResult(
                                true,
                                j.optString("order_id", ""),
                                j.optString("planLabel", "Pro"),
                                j.optString("code", ""),
                                ""
                            )
                        } else {
                            onResult(false, "", "", "", j.optString("error", "Sipariş bulunamadı."))
                        }
                    }
                }
            } catch (e: Exception) {
                mainHandler.post { onResult(false, "", "", "", e.localizedMessage ?: "Sunucu bağlantı hatası") }
            }
        }
    }

    fun createIbanOrderOnServer(
        plan: String,
        senderName: String,
        onResult: (ok: Boolean, orderId: String, amountTry: Int, iban: String, recipient: String, error: String) -> Unit
    ) {
        val s = _state.value
        val baseUrl = OtaUpdateManager.wsToHttpBase(s.serverUrl.ifBlank { QrHelper.DEFAULT_WS_URL })
        netExecutor.execute {
            try {
                val payload = JSONObject().apply {
                    put("familyCode", s.familyCode)
                    put("plan", plan)
                    put("senderName", senderName.trim())
                }.toString()
                val req = Request.Builder()
                    .url("$baseUrl/api/orders/create")
                    .post(payload.toRequestBody("application/json; charset=utf-8".toMediaType()))
                    .build()
                httpClient.newCall(req).execute().use { resp ->
                    val j = JSONObject(resp.body?.string().orEmpty())
                    val ok = j.optBoolean("ok", false)
                    val ord = j.optJSONObject("order") ?: JSONObject()
                    mainHandler.post {
                        onResult(
                            ok,
                            ord.optString("orderId", ""),
                            ord.optInt("amountTry", 0),
                            j.optString("iban", ""),
                            j.optString("recipient", "EvlatGüvende"),
                            j.optString("error", "")
                        )
                    }
                }
            } catch (e: Exception) {
                mainHandler.post { onResult(false, "", 0, "", "", e.localizedMessage ?: "Sunucu bağlantı hatası") }
            }
        }
    }

    fun redeemCodeOnServer(
        rawCode: String,
        onResult: (Boolean, String) -> Unit
    ) {
        val clean = rawCode.trim()
        if (clean.isBlank()) {
            onResult(false, "Lütfen bir kod girin.")
            return
        }
        val s = _state.value
        val baseUrl = OtaUpdateManager.wsToHttpBase(s.serverUrl.ifBlank { QrHelper.DEFAULT_WS_URL })
        netExecutor.execute {
            try {
                val payload = JSONObject().apply {
                    put("familyCode", s.familyCode)
                    put("code", clean)
                }.toString()
                val req = Request.Builder()
                    .url("$baseUrl/api/license/redeem")
                    .post(payload.toRequestBody("application/json; charset=utf-8".toMediaType()))
                    .build()
                httpClient.newCall(req).execute().use { resp ->
                    val body = resp.body?.string().orEmpty()
                    val j = runCatching { JSONObject(body) }.getOrNull() ?: JSONObject()
                    if (resp.isSuccessful && j.optBoolean("ok", false)) {
                        val key = j.optString("licenseKey", clean)
                        val planLabel = j.optString("planLabel", "Pro")
                        val expiresAtMs = j.optLong("expiresAtMs", 0L)
                        val saved = licenseManager.saveVerifiedActivation(key, clean, expiresAtMs)
                        mainHandler.post {
                            if (saved) {
                                broadcastFamilyLicenseSync(key, licenseManager.currentExpiresAtMs())
                                onResult(true, "Lisans aktifleştirildi: $planLabel")
                            } else {
                                onResult(false, "Sunucudan gelen anahtar doğrulanamadı.")
                            }
                        }
                        return@execute
                    }
                    val serverErr = j.optString("error", "")
                    val localRes = LicenseGenerator.verifyLicenseKey(clean)
                    mainHandler.post {
                        if (localRes.valid) {
                            enterLicenseKey(clean)
                            onResult(true, "Lisans etkinleştirildi: ${localRes.planLabel}")
                        } else {
                            onResult(false, serverErr.ifBlank { localRes.reason })
                        }
                    }
                }
            } catch (_: Exception) {
                val localRes = LicenseGenerator.verifyLicenseKey(clean)
                mainHandler.post {
                    if (localRes.valid) {
                        enterLicenseKey(clean)
                        onResult(true, "Lisans çevrimdışı etkinleştirildi: ${localRes.planLabel}")
                    } else {
                        onResult(false, localRes.reason.ifBlank { "Sunucuya erişilemedi." })
                    }
                }
            }
        }
    }

    /** Kaydedilmiş lisans anahtarını temizler (denemeye döner). */
    fun clearLicenseKey() {
        licenseManager.clearKey()
    }

    /** Ücretsiz deneme başlangıç zamanını kaydeder (kurulum sırasında çağrılır). */
    fun startTrial() {
        licenseManager.ensureTrialStarted(System.currentTimeMillis())
    }

    var audioFrameSink: ((ByteArray) -> Unit)? = null

    private val speechCoach = SpeechBehaviorCoach(
        context = appContext,
        onPhraseRecognized = { text -> processSpokenBehavior(text) },
        onStateChanged = { listening, errorHint ->
            _state.update {
                it.copy(
                    speechCoachListening = listening,
                    statusBanner = errorHint ?: it.statusBanner
                )
            }
        }
    )

    private val relayClient = RelayClient(
        onConnectionChanged = { connected, peerOnline ->
            _state.update {
                it.copy(serverConnected = connected, peerOnline = peerOnline)
            }
            if (connected && _state.value.role == DeviceRole.CHILD) {
                sendChildSnapshot()
            }
        },
        onJsonReceived = { json -> handleIncomingMessage(json) },
        onBinaryAudioReceived = { pcm -> audioFrameSink?.invoke(pcm) }
    )

    init {
        // v3.2.1 Sertleştirme: Açılış zincirindeki hiçbir adım uygulamayı düşürmemeli.
        // Her adım bağımsız try-catch ile korunur; biri başarısız olsa bile uygulama
        // güvenli başlangıç ekranına (UNSET/Parent/Child dashboard) düşmelidir.
        runCatching { ensureDailyContent() }
        runCatching { refreshPermissions() }
        runCatching { performDailyResetIfNeeded() }
        runCatching { ensureDailyContent() }
        // v1.1.1: Ücretsiz deneme başlangıç zamanını kaydet (cihaz başına bir kez).
        runCatching { startTrial() }
        val s = _state.value
        if (s.role != DeviceRole.UNSET) {
            runCatching { connectRelay() }
            runCatching { checkForAppUpdate(notifyIfAvailable = true, forceManual = false) }
            runCatching { checkDailyLicenseRenewalNotification() }
            if (s.role == DeviceRole.CHILD && s.childActivated) {
                runCatching { MidnightResetScheduler.schedule(appContext) }
                runCatching { armDailyMaarifGateIfNeeded() }
                runCatching { GuardianMonitorService.start(appContext) }
                runCatching { AudioDangerMonitorService.syncState(appContext, s) }
            }
            // v3.2.2: Veli/UNSET'te stale VPN'i kapat, çocukta gerekirse başlat.
            runCatching { syncVpnLifecycle() }
        }
        val installedCode = OtaUpdateManager.currentVersionCode(appContext)
        if (installedCode >= prefs.getLong("ota_last_notified_code", 0L) && prefs.getLong("ota_last_notified_code", 0L) > 0L) {
            runCatching { NotificationHelper.cancelUpdateNotification(appContext) }
        }
    }

    @Volatile
    var isAppInForeground: Boolean = false

    @Volatile
    private var otaInstallBypassUntilMs: Long = 0L

    @Volatile
    private var lastOtaCheckAtMs: Long = 0L

    fun allowTemporaryOtaBypass(durationMs: Long = 300_000L) {
        val until = System.currentTimeMillis() + durationMs
        otaInstallBypassUntilMs = maxOf(otaInstallBypassUntilMs, until)
        _state.update {
            it.copy(tamperBypassUntilMs = maxOf(it.tamperBypassUntilMs, until))
        }
        runCatching { OverlayLockManager.hideIfNotTamper(appContext) }
        runCatching { OverlayLockManager.hideSmartAppWarning(appContext) }
    }

    fun isOtaInstallBypassActive(): Boolean =
        System.currentTimeMillis() < maxOf(otaInstallBypassUntilMs, _state.value.tamperBypassUntilMs)

    private fun handleDiscoveredUpdate(
        info: OtaUpdateInfo?,
        notifyIfAvailable: Boolean,
        forceManual: Boolean = false,
        networkError: Boolean = false
    ) {
        if (info == null) {
            if (!networkError) {
                NotificationHelper.cancelUpdateNotification(appContext)
            }
            val currentName = OtaUpdateManager.currentVersionName(appContext).ifBlank { "1.0.0" }
            val currentCode = OtaUpdateManager.currentVersionCode(appContext)
            _state.update {
                it.copy(
                    availableUpdate = null,
                    showOtaDialog = false,
                    otaCheckStatus = if (networkError) OtaCheckStatus.ERROR else OtaCheckStatus.UP_TO_DATE,
                    otaCheckMessage = if (networkError) {
                        "Güncelleme sunucusuna ulaşılamadı; internet bağlantınızı kontrol edin."
                    } else {
                        "Uygulamanız güncel (v$currentName • Yapı $currentCode)"
                    },
                    statusBanner = if (forceManual) {
                        if (networkError) "Güncelleme kontrol edilemedi" else "Uygulama güncel (v$currentName)"
                    } else {
                        it.statusBanner
                    }
                )
            }
            return
        }
        val dismissedCode = prefs.getLong("ota_dismissed_code", 0L)
        val dismissedAtMs = prefs.getLong("ota_dismissed_at_ms", 0L)
        val suppressedAuto = !forceManual && OtaUpdateManager.shouldSuppressAutoOffer(
            dismissedCode = dismissedCode,
            dismissedAtMs = dismissedAtMs,
            remoteCode = info.versionCode
        )
        if (forceManual) {
            prefs.edit()
                .remove("ota_dismissed_code")
                .remove("ota_dismissed_at_ms")
                .remove("ota_last_notified_code")
                .apply()
        }
        // availableUpdate her zaman korunur; böylece kullanıcı çıkıp geri dönse dahi güncelleme rozeti ve Kontrol sayfası aktif kalır.
        _state.update {
            it.copy(
                availableUpdate = info,
                showOtaDialog = forceManual || !suppressedAuto,
                otaCheckStatus = OtaCheckStatus.UPDATE_AVAILABLE,
                otaCheckMessage = "Yeni sürüm hazır: v${info.versionName} (Yapı ${info.versionCode})",
                statusBanner = "Yeni sürüm hazır: v${info.versionName}"
            )
        }
        val lastNotified = prefs.getLong("ota_last_notified_code", 0L)
        val shouldNotify = notifyIfAvailable && (forceManual || (!suppressedAuto && lastNotified != info.versionCode))
        if (shouldNotify) {
            prefs.edit().putLong("ota_last_notified_code", info.versionCode).apply()
            NotificationHelper.showUpdateNotification(
                appContext,
                info.versionName,
                info.downloadUrl,
                info.releaseNotes,
                info.versionCode
            )
        }
    }

    fun checkForAppUpdate(notifyIfAvailable: Boolean = true, forceManual: Boolean = false) {
        val url = _state.value.serverUrl.ifBlank { QrHelper.DEFAULT_WS_URL }
        lastOtaCheckAtMs = System.currentTimeMillis()
        if (forceManual) {
            _state.update {
                it.copy(
                    otaCheckStatus = OtaCheckStatus.CHECKING,
                    otaCheckMessage = "Sunucudan son sürüm kontrol ediliyor..."
                )
            }
        }
        OtaUpdateManager.checkForUpdateDetailed(appContext, url) { info, networkError ->
            handleDiscoveredUpdate(info, notifyIfAvailable, forceManual, networkError)
        }
    }

    fun checkForAppUpdateIfStale(minIntervalMs: Long = 60_000L) {
        if (_state.value.role == DeviceRole.UNSET) return
        val now = System.currentTimeMillis()
        if (now - lastOtaCheckAtMs < minIntervalMs) return
        checkForAppUpdate(notifyIfAvailable = true, forceManual = false)
    }

    fun openAvailableUpdateDialog() {
        val existing = _state.value.availableUpdate
        if (existing != null) {
            _state.update { it.copy(showOtaDialog = true) }
        } else {
            checkForAppUpdate(notifyIfAvailable = true, forceManual = true)
        }
    }

    fun broadcastUpdateToDevices() {
        relayClient.sendJson(JSONObject().apply {
            put("type", "BROADCAST_UPDATE")
        })
        checkForAppUpdate(notifyIfAvailable = true, forceManual = true)
        _state.update { it.copy(statusBanner = "Tüm bağlı cihazlara güncelleme bildirimi gönderildi") }
    }

    fun refreshPermissions() {
        val summary = PermissionHelper.collectSummary(appContext)
        _state.update { s ->
            val coreDone = s.initialSetupPermissionsCompleted ||
                (summary.deviceAdminEnabled && summary.accessibilityEnabled)
            s.copy(
                permissions = summary,
                initialSetupPermissionsCompleted = coreDone,
                pendingPermissionWizard = if (s.pendingPermissionWizard && PermissionHelper.allCoreChildPermissionsGranted(summary)) false else s.pendingPermissionWizard
            )
        }
    }

    /** İlk kurulum sihirbazından izin ekranına geçerken veliye yanlış ihlal bildirimi gitmesini engeller. */
    fun grantSetupPermissionGraceWindow(durationMs: Long = 3 * 60_000L) {
        _state.update {
            it.copy(tamperBypassUntilMs = maxOf(it.tamperBypassUntilMs, System.currentTimeMillis() + durationMs))
        }
    }

    /** v3.2.2: VPN yalnızca çocuk + aktif koruma + filtre açıkken çalışmalı. */
    fun syncVpnLifecycle() {
        val s = _state.value
        val needed = s.role == DeviceRole.CHILD && s.childActivated &&
            s.isProtectionActive && !s.isManualUnlocked && s.webFilter.vpnFilterEnabled
        if (needed) {
            runCatching {
                if (android.net.VpnService.prepare(appContext) == null) {
                    GuardianVpnService.start(appContext)
                }
            }
        } else {
            runCatching { GuardianVpnService.stop(appContext) }
            runCatching { appContext.stopService(Intent(appContext, GuardianVpnService::class.java)) }
        }
    }

    fun completeSetup(
        role: DeviceRole,
        childName: String,
        ageGroup: AgeGroup,
        securityLevel: SecurityLevel,
        familyCode: String,
        parentPin: String,
        serverUrl: String,
        deviceName: String = "",
        parentTitle: String = "Anne",
        parentContact: String = "",
        gradeLevel: Int = 5,
        preferredChildId: String = ""
    ) {
        val normalizedCode = familyCode.trim().uppercase()
            .filter { it.isLetterOrDigit() || it == '-' }
            .ifBlank { "FAM-${UUID.randomUUID().toString().take(8).uppercase()}" }
        val cleanPin = parentPin.filter { it.isDigit() }.take(6).ifBlank { "1234" }
        val cleanServer = QrHelper.normalizeWsUrl(serverUrl)
        val cleanTitle = parentTitle.trim().ifBlank { "Veli" }
        val cleanContact = parentContact.trim()

        // Madde 2: "Anne" varsayılanını kaldırmak için çocuk kurulumdaki parentTitle adına
        // saygı duyulur ancak veli kurulumunda kullanıcı seçimini göstermeyen fallback
        // kabul edilmez; boş seçim zorunlu "Veli" olarak işaretlenir ve ayarlardan
        // değiştirilebilir. Setup ekranı seçimi varsayılan "Anne" ile değil seçimle gönderir.

        if (role == DeviceRole.PARENT) {
            sealDeviceRole(DeviceRole.PARENT)
            val resolvedParentName = deviceName.trim().ifBlank { "$cleanTitle (${Build.MODEL})" }
            _state.update { current ->
                current.copy(
                    role = DeviceRole.PARENT,
                    thisDeviceName = resolvedParentName,
                    parentTitle = cleanTitle,
                    parentContact = cleanContact,
                    childActivated = false,
                    pendingPermissionWizard = false,
                    isDeviceLocked = false,
                    activeBedtimeRoutine = false,
                    activeSchoolRoutine = false,
                    lockReason = "",
                    familyCode = normalizedCode,
                    parentPin = cleanPin,
                    serverUrl = cleanServer,
                    lastResetDateKey = todayDateKey(),
                    statusBanner = if (current.children.isEmpty()) {
                        "Veli paneli hazır ($cleanTitle). Karekod veya Aile Kodu ile çocuk cihazını bağlayın."
                    } else {
                        "Veli kontrol paneli hazır ($cleanTitle)"
                    }
                )
            }
            OverlayLockManager.hide(appContext)
            OverlayLockManager.hideSmartAppWarning(appContext)
            OverlayLockManager.hideCountdownPill(appContext)
            syncVpnLifecycle()
            persistConfig(immediate = true)
            connectRelay()
            checkForAppUpdate(notifyIfAvailable = true)
            checkDailyLicenseRenewalNotification()
            return
        }
        sealDeviceRole(DeviceRole.CHILD)

        val resolvedGrade = gradeLevel.coerceIn(1, 12)
        val resolvedAgeGroup = MaarifCurriculumEngine.ageGroupFromGrade(resolvedGrade)
        val cleanChildName = childName.trim().ifBlank { "Öğrenci" }
        val slug = cleanChildName.lowercase(Locale("tr", "TR")).filter { it.isLetterOrDigit() }.take(12).ifBlank { "cocuk" }
        val cleanPreferredChildId = preferredChildId.trim().takeIf { it.isNotBlank() && it != "child-1" }
        val generatedChildId = cleanPreferredChildId ?: "c-$slug"
        val resolvedDeviceName = deviceName.trim().ifBlank { "$cleanChildName - ${Build.MODEL}" }
        val perms = PermissionHelper.collectSummary(appContext)
        val needsWizard = !PermissionHelper.allCoreChildPermissionsGranted(perms)
        val today = todayDateKey()

        _state.update { current ->
            val newDev = ChildDeviceInfo(
                deviceId = current.thisDeviceId,
                childId = generatedChildId,
                deviceName = resolvedDeviceName,
                online = true,
                isLocked = current.isDeviceLocked,
                isProtectionActive = true,
                usedMinutesToday = current.usedMinutesToday,
                batteryPercent = readBatteryPercent()
            )
            val updatedDevices = upsertDevice(current.childDevices.filter { it.childId == generatedChildId }, newDev)
            val updatedWebFilter = current.webFilter.copy(
                blockAdult = securityLevel.blockAdult,
                blockGambling = securityLevel.blockGambling,
                blockViolence = securityLevel.blockViolence,
                blockSocialDistractions = securityLevel.blockSocial
            )
            val needMaarif = false
            val corePermsReady = perms.deviceAdminEnabled && perms.accessibilityEnabled

            syncActiveIntoChildren(
                current.copy(
                    role = DeviceRole.CHILD,
                    childId = generatedChildId,
                    childName = cleanChildName,
                    childAgeGroup = resolvedAgeGroup,
                    gradeLevel = resolvedGrade,
                    securityLevel = securityLevel,
                    dailyLimitMinutes = securityLevel.defaultDailyLimit,
                    webFilter = updatedWebFilter,
                    thisDeviceName = resolvedDeviceName,
                    childActivated = true,
                    isProtectionActive = true,
                    isManualUnlocked = false,
                    maarifGateRequired = needMaarif,
                    lastResetDateKey = today,
                    pendingPermissionWizard = needsWizard,
                    initialSetupPermissionsCompleted = corePermsReady,
                    appSetupTimestamp = current.appSetupTimestamp.takeIf { it > 0L } ?: System.currentTimeMillis(),
                    tamperBypassUntilMs = if (needsWizard || !corePermsReady) {
                        System.currentTimeMillis() + 5 * 60_000L
                    } else current.tamperBypassUntilMs,
                    familyCode = normalizedCode,
                    parentPin = cleanPin,
                    serverUrl = cleanServer,
                    childDevices = updatedDevices,
                    statusBanner = "Veli kodu ($normalizedCode) ile koruma ve ${resolvedGrade}. sınıf Maarif görevleri aktif"
                )
            )
        }
        persistConfig(immediate = true)
        lastSnapshotDigest = ""
        lastSnapshotSentMs = 0L
        scanInstalledApps()
        MidnightResetScheduler.schedule(appContext)
        GuardianMonitorService.start(appContext)
        AudioDangerMonitorService.syncState(appContext, _state.value)
        if (_state.value.webFilter.vpnFilterEnabled && perms.vpnPrepared) {
            GuardianVpnService.start(appContext)
        }
        connectRelay()
        sendChildSnapshot(force = true)
    }

    fun dismissPermissionWizard() {
        val summary = PermissionHelper.collectSummary(appContext)
        _state.update { s ->
            s.copy(
                permissions = summary,
                pendingPermissionWizard = false,
                initialSetupPermissionsCompleted = s.initialSetupPermissionsCompleted ||
                    (summary.deviceAdminEnabled && summary.accessibilityEnabled)
            )
        }
        persistConfig()
    }

    fun selectChildDevice(deviceId: String) {
        _state.update { st ->
            val next = st.copy(selectedDeviceId = deviceId)
            // v3.3.0: Odak cihaz değişince top-level alanlar o cihazın değerleriyle hizalanır.
            syncFocusedChildDevices(next)
        }
        persistConfig()
    }

    fun dismissAvailableUpdate(installLaunched: Boolean = false) {
        val currentCode = _state.value.availableUpdate?.versionCode ?: 0L
        if (currentCode > 0L) {
            prefs.edit()
                .putLong("ota_dismissed_code", currentCode)
                .putLong("ota_dismissed_at_ms", System.currentTimeMillis())
                .apply()
        }
        if (installLaunched) {
            NotificationHelper.cancelUpdateNotification(appContext)
        }
        // showOtaDialog kapatılır ancak availableUpdate korunur; böylece rozet & Güncelleme Kontrol sayfası erişilebilir kalır.
        _state.update { it.copy(showOtaDialog = false) }
    }

    fun removeChildDevice(deviceId: String) {
        val current = _state.value
        if (current.role == DeviceRole.PARENT) {
            relayClient.sendJson(JSONObject().apply {
                put("type", "COMMAND")
                put("command", "UNPAIR_DEVICE")
                put("targetChildId", current.childId)
                put("targetDeviceId", deviceId)
            })
        }
        _state.update { state ->
            // v3.3.0: Kaldırma bileşik anahtarla — aynı deviceId başka çocuğun altında silinmez.
            val ownerId = state.children.firstOrNull { cp -> cp.devices.any { it.deviceId == deviceId } }?.childId
                ?: state.childId
            val updatedDevices = state.childDevices.filterNot { it.deviceId == deviceId && it.childId == ownerId }
            val updatedChildren = state.children.map { cp ->
                if (cp.childId != ownerId) cp
                else cp.copy(devices = cp.devices.filterNot { it.deviceId == deviceId && it.childId == ownerId })
            }
            val nextSelectedDev = if (state.selectedDeviceId == deviceId) {
                updatedDevices.firstOrNull { it.childId == ownerId }?.deviceId ?: "ALL"
            } else state.selectedDeviceId
            syncActiveIntoChildren(
                state.copy(
                    childDevices = updatedDevices,
                    children = updatedChildren,
                    selectedDeviceId = nextSelectedDev,
                    statusBanner = "Cihaz veli panelinden kaldırıldı"
                )
            )
        }
        persistConfig()
    }

    fun removeChildProfile(targetChildId: String) {
        val current = _state.value
        val targetChild = current.children.find { it.childId == targetChildId } ?: return
        if (current.role == DeviceRole.PARENT) {
            relayClient.sendJson(JSONObject().apply {
                put("type", "CHILD_REMOVED")
                put("childId", targetChildId)
                put("senderParentId", current.thisDeviceId)
            })
            targetChild.devices.forEach { dev ->
                relayClient.sendJson(JSONObject().apply {
                    put("type", "COMMAND")
                    put("command", "UNPAIR_DEVICE")
                    put("targetChildId", targetChildId)
                    put("targetDeviceId", dev.deviceId)
                })
            }
        }
        _state.update { state ->
            val remaining = state.children.filterNot { it.childId == targetChildId }
            if (remaining.isEmpty()) {
                state.copy(
                    children = emptyList(),
                    childId = "",
                    childName = "",
                    childDevices = emptyList(),
                    selectedDeviceId = "ALL",
                    activityLogs = emptyList(),
                    riskAlerts = emptyList(),
                    homeworkScans = emptyList(),
                    speechEvents = emptyList(),
                    habitEvents = emptyList(),
                    statusBanner = "${targetChild.name} veli panelinden silindi"
                )
            } else {
                val next = if (state.childId == targetChildId) remaining.first() else {
                    remaining.find { it.childId == state.childId } ?: remaining.first()
                }
                applyProfileToState(state.copy(children = remaining), next).copy(
                    selectedDeviceId = "ALL",
                    statusBanner = "${targetChild.name} veli panelinden silindi"
                )
            }
        }
        persistConfig()
    }

    fun setChildSecurityLevel(level: SecurityLevel) {
        _state.update { state ->
            syncActiveIntoChildren(
                state.copy(
                    securityLevel = level,
                    dailyLimitMinutes = level.defaultDailyLimit,
                    webFilter = state.webFilter.copy(
                        blockAdult = level.blockAdult,
                        blockGambling = level.blockGambling,
                        blockViolence = level.blockViolence,
                        blockSocialDistractions = level.blockSocial
                    ),
                    statusBanner = "${state.childName} için güvenlik düzeyi: ${level.label}"
                )
            )
        }
        persistConfig()
        pushPolicyToChild()
    }

    fun selectChildProfile(targetChildId: String) {
        _state.update { current ->
            val saved = syncActiveIntoChildren(current)
            val target = saved.children.find { it.childId == targetChildId } ?: return@update saved
            if (current.childId == targetChildId &&
                current.selectedDeviceId.isNotBlank() &&
                current.selectedDeviceId != "ALL" &&
                target.devices.any { it.deviceId == current.selectedDeviceId }
            ) {
                return@update current
            }
            val preferredDevId = target.devices.firstOrNull { it.online }?.deviceId
                ?: target.devices.firstOrNull()?.deviceId
                ?: "ALL"
            syncFocusedChildDevices(
                applyProfileToState(saved, target).copy(
                    selectedDeviceId = preferredDevId,
                    selectedChildId = targetChildId,
                    statusBanner = "${target.name} profili seçildi"
                )
            )
        }
        persistConfig()
    }

    /** Madde 8: Veli panelinden manuel çocuk profili oluşturur (görsel seçim ekranı ile). */
    fun createChildProfileManually(
        name: String,
        gradeLevel: Int = 5,
        securityLevel: SecurityLevel = SecurityLevel.BALANCED,
        avatarEmoji: String = "🧒",
        avatarImageUri: String = "",
        deviceFormFactor: DeviceFormFactor = DeviceFormFactor.PHONE,
        targetDeviceId: String = "ALL"
    ): ChildProfile? {
        val cleanName = name.trim().ifBlank { return null }
        val grade = gradeLevel.coerceIn(1, 12)
        val slug = cleanName.lowercase(Locale("tr", "TR")).filter { it.isLetterOrDigit() }.take(12).ifBlank { "cocuk" }
        val existingId = _state.value.children.firstOrNull { it.name.equals(cleanName, ignoreCase = true) }?.childId
        val childId = existingId ?: "c-$slug-${UUID.randomUUID().toString().take(4)}"
        val profile = ChildProfile(
            childId = childId,
            name = cleanName,
            avatarImageUri = avatarImageUri,
            avatarEmoji = avatarEmoji,
            ageGroup = MaarifCurriculumEngine.ageGroupFromGrade(grade),
            gradeLevel = grade,
            securityLevel = securityLevel,
            dailyLimitMinutes = securityLevel.defaultDailyLimit,
            webFilter = WebFilterConfig(
                blockAdult = securityLevel.blockAdult,
                blockGambling = securityLevel.blockGambling,
                blockViolence = securityLevel.blockViolence,
                blockSocialDistractions = securityLevel.blockSocial
            ),
            rewardedDomains = EducationalCatalog.allSites.map { it.domain }
        )
        _state.update { st ->
            val updated = if (st.children.any { it.childId == childId }) {
                st.children.map { if (it.childId == childId) profile else it }
            } else {
                st.children + profile
            }
            // Madde 9: Cihaza özel panel seçimini de işaretle (eğer cihaz biliniyorsa)
            val withPanel = if (targetDeviceId.isNotBlank() && targetDeviceId != "ALL") {
                st.copy(children = updated, selectedDevicePanelId = targetDeviceId, selectedChildId = childId)
            } else {
                st.copy(children = updated, selectedChildId = childId)
            }
            // Yeni profil aktif olarak seçilir; mevcut çocuğun state'i üzerine yazılmaz
            withPanel
        }
        // Diğer veliye CHILD_PROFILE_SYNC gönder (senkron)
        val syncJson = JSONObject().apply {
            put("type", "CHILD_PROFILE_SYNC")
            put("childId", childId)
            put("childName", cleanName)
            put("gradeLevel", grade)
            put("securityLevel", securityLevel.name)
            put("avatarEmoji", avatarEmoji)
            put("avatarImageUri", avatarImageUri)
            put("formFactor", deviceFormFactor.name)
            put("targetDeviceId", targetDeviceId)
        }
        relayClient.sendJson(syncJson)
        persistConfig()
        selectChildProfile(childId)
        return profile
    }

    /** Madde 9: Cihaza özel panel aç/kapat. */
    fun openDevicePanel(deviceId: String) {
        _state.update { it.copy(selectedDevicePanelId = deviceId, selectedDeviceId = deviceId) }
        persistConfig()
    }

    fun closeDevicePanel() {
        _state.update { it.copy(selectedDevicePanelId = "") }
        persistConfig()
    }

    /** Madde 8: Çocuk seçim ekranından profil seçimi (seçim ekranı kapanır). */
    fun confirmChildSelection(childId: String) {
        selectChildProfile(childId)
        _state.update { it.copy(selectedChildId = childId) }
        persistConfig()
    }

    fun performDailyResetIfNeeded(forceMidnight: Boolean = false) {
        val today = todayDateKey()
        val s = _state.value
        if (!forceMidnight && s.lastResetDateKey == today) return
        val resetTs = System.currentTimeMillis()
        _state.update { state ->
            val resetApps = state.appRules.map { it.copy(usedMinutesToday = 0) }
            val resetRewardApps = state.rewardApps.map { it.copy(accumulatedSecondsToday = 0) }
            val resetDevices = state.childDevices.map { it.copy(usedMinutesToday = 0, isLocked = false) }
            val resetChildren = state.children.map { cp ->
                cp.copy(
                    dailyLimitMinutes = DEFAULT_DAILY_LIMIT_MINUTES,
                    dailyLimitUpdatedAt = resetTs,
                    usedMinutesToday = 0,
                    bonusMinutesToday = 0,
                    eduStudySecondsToday = 0,
                    autoRewardsEarnedToday = 0,
                    isDeviceLocked = false,
                    lockReason = "",
                    autoLockSuppressed = false,
                    dailyCategoryUsage = emptyMap(),
                    waterGlassesToday = 0,
                    readingMinutesToday = 0,
                    entertainmentMinutesToday = 0,
                    eduRedirectGateActive = false,
                    eduRedirectProgressSeconds = 0,
                    physicalTaskCompletedRequested = false,
                    appRules = cp.appRules.map { it.copy(usedMinutesToday = 0) },
                    rewardApps = cp.rewardApps.map { it.copy(accumulatedSecondsToday = 0) },
                    devices = cp.devices.map { it.copy(usedMinutesToday = 0, isLocked = false) }
                )
            }
            val needMaarif = false
            syncActiveIntoChildren(
                state.copy(
                    lastResetDateKey = today,
                    dailyLimitMinutes = DEFAULT_DAILY_LIMIT_MINUTES,
                    dailyLimitUpdatedAt = resetTs,
                    usedMinutesToday = 0,
                    bonusMinutesToday = 0,
                    localUsedSecondsToday = 0,
                    otherDevicesUsedSecondsToday = 0,
                    localEarnedBonusMinutesToday = 0,
                    parentBonusMinutesToday = 0,
                    otherDevicesBonusMinutesToday = 0,
                    ayahRewardDateKey = "",
                    rewardedQuestionIdsToday = emptyList(),
                    eduStudySecondsToday = 0,
                    autoRewardsEarnedToday = 0,
                    isDeviceLocked = false,
                    lockReason = "",
                    autoLockSuppressed = state.isManualUnlocked,
                    dailyCategoryUsage = emptyMap(),
                    waterGlassesToday = 0,
                    readingMinutesToday = 0,
                    entertainmentMinutesToday = 0,
                    eduRedirectGateActive = false,
                    eduRedirectProgressSeconds = 0,
                    physicalTaskCompletedRequested = false,
                    maarifGateRequired = needMaarif,
                    appRules = resetApps,
                    rewardApps = resetRewardApps,
                    childDevices = resetDevices,
                    children = resetChildren,
                    statusBanner = "00:00 Günlük ekran süresi $DEFAULT_DAILY_LIMIT_MINUTES dk olarak yenilendi"
                )
            )
        }
        lastUsageSecondStampMs = 0L
        OverlayLockManager.hide(appContext)
        persistConfig(immediate = true)
        if (_state.value.role == DeviceRole.CHILD) sendChildSnapshot(force = true)
    }

    fun armDailyMaarifGateIfNeeded() {
        // v3.6.0: Çocuk cihazı açılışında zorunlu sınav kilidi kaldırıldı; cihaz normal/serbest kullanımla açılır.
        _state.update { s ->
            if (s.maarifGateRequired) s.copy(maarifGateRequired = false) else s
        }
    }

    fun setChildGradeLevel(grade: Int) {
        val g = grade.coerceIn(1, 12)
        val age = MaarifCurriculumEngine.ageGroupFromGrade(g)
        _state.update { s ->
            syncActiveIntoChildren(
                s.copy(
                    gradeLevel = g,
                    childAgeGroup = age,
                    statusBanner = "${s.childName.ifBlank { "Öğrenci" }} sınıf düzeyi $g. Sınıf olarak ayarlandı (sorular güncellendi)"
                )
            )
        }
        persistConfig()
        pushPolicyToChild()
    }

    fun setMaarifRewardMinutes(minutes: Int) {
        val m = minutes.coerceIn(5, 60)
        _state.update { s ->
            syncActiveIntoChildren(
                s.copy(
                    maarifRewardMinutes = m,
                    statusBanner = "Maarif günlük görev ödülü +$m dk olarak güncellendi"
                )
            )
        }
        persistConfig()
        pushPolicyToChild()
    }

    fun setManualUnlock(unlocked: Boolean, targetDeviceId: String = _state.value.selectedDeviceId) {
        val current = _state.value
        val today = todayDateKey()
        val nowTs = System.currentTimeMillis()
        // v3.3.0: Bileşik hedef — "ALL" yayını yok; seçili/odak cihaz tek tek gönderilir.
        val targets = if (current.role == DeviceRole.CHILD) {
            listOf(current.thisDeviceId)
        } else {
            resolveTargetDevices(current, current.childId, targetDeviceId).map { it.deviceId }
        }
        if (current.role == DeviceRole.PARENT) {
            targets.forEach { devId ->
                lwwTimestamps["${current.childId}|$devId|LOCK_STATE"] = nowTs
                relayClient.sendJson(JSONObject().apply {
                    put("type", "COMMAND")
                    put("command", "SET_MANUAL_UNLOCK")
                    put("targetChildId", current.childId)
                    put("targetDeviceId", devId)
                    put("childName", current.childName)
                    put("actorTitle", current.parentTitle)
                    put("updatedAt", nowTs)
                    put("unlocked", unlocked)
                })
            }
        }
        _state.update { st ->
            val isChildRole = st.role == DeviceRole.CHILD
            var next = st
            targets.forEach { devId ->
                next = updateDeviceInChildren(next, next.childId, devId) { d ->
                    d.copy(
                        isManualUnlocked = unlocked,
                        isProtectionActive = !unlocked,
                        isLocked = if (unlocked) false else d.isLocked,
                        countdownEndMs = if (unlocked) 0L else d.countdownEndMs,
                        countdownElapsedDeadlineMs = if (unlocked) 0L else d.countdownElapsedDeadlineMs
                    )
                }
            }
            val affectsLocal = isChildRole || targets.any { devId ->
                resolveActiveDevice(st, devId)?.deviceId == devId
            }
            val newProt = if (affectsLocal) !unlocked else st.isProtectionActive
            val newManual = if (affectsLocal) unlocked else st.isManualUnlocked
            val needGate = false
            val banner = if (unlocked) {
                "Veli serbest zamanı açıldı: Veli tekrar kapatana kadar kısıtlamalar devre dışı"
            } else {
                "Koruma ve günlük görev kontrolü yeniden aktifleştirildi"
            }
            val focusedNext = if (isChildRole || affectsLocal) {
                next.copy(
                    isManualUnlocked = newManual,
                    isProtectionActive = newProt,
                    routineOverrideDateKey = if (unlocked && affectsLocal) today else if (!unlocked) "" else st.routineOverrideDateKey,
                    activeBedtimeRoutine = if (unlocked && affectsLocal) false else next.activeBedtimeRoutine,
                    activeSchoolRoutine = if (unlocked && affectsLocal) false else next.activeSchoolRoutine,
                    isDeviceLocked = if (unlocked && affectsLocal) false else st.isDeviceLocked,
                    lockReason = if (unlocked && affectsLocal) "" else st.lockReason,
                    autoLockSuppressed = if (affectsLocal) unlocked else st.autoLockSuppressed,
                    eduRedirectGateActive = if (unlocked && affectsLocal) false else st.eduRedirectGateActive,
                    returnHomeNonce = if (unlocked && isChildRole) System.nanoTime() else st.returnHomeNonce,
                    countdownEndMs = if (unlocked && affectsLocal) 0L else st.countdownEndMs,
                    countdownElapsedDeadlineMs = if (unlocked && affectsLocal) 0L else st.countdownElapsedDeadlineMs,
                    countdownRemainingSeconds = if (unlocked && affectsLocal) 0 else st.countdownRemainingSeconds,
                    maarifGateRequired = needGate,
                    statusBanner = banner
                )
            } else {
                next.copy(statusBanner = banner)
            }
            syncActiveIntoChildren(syncFocusedChildDevices(focusedNext))
        }
        if (unlocked) {
            OverlayLockManager.hide(appContext)
            OverlayLockManager.hideSmartAppWarning(appContext)
            OverlayLockManager.hideCountdownPill(appContext)
        }
        persistConfig()
        syncVpnLifecycle()
        if (_state.value.role == DeviceRole.CHILD) sendChildSnapshot()
    }

    fun setChildProtectionActive(active: Boolean) {
        setManualUnlock(unlocked = !active, targetDeviceId = _state.value.selectedDeviceId)
    }

    fun setCountdownEndMessage(message: String, targetDeviceId: String? = null) {
        val clean = message.trim().ifBlank { "Ekran molası zamanı" }
        _state.update { st ->
            syncActiveIntoChildren(
                st.copy(
                    countdownEndMessage = clean,
                    statusBanner = "Süre sonu mesajı ayarlandı: “$clean”"
                )
            )
        }
        persistConfig()
        pushPolicyToChild(targetDeviceId)
    }

    fun startRemoteCountdown(minutes: Int, targetDeviceId: String? = null, endMessage: String? = null) {
        val m = minutes.coerceIn(1, 180)
        val nowWall = System.currentTimeMillis()
        val endMs = nowWall + m * 60_000L
        val elapsedDeadline = MonotonicClock.elapsedRealtimeMs() + m * 60_000L
        val current = _state.value
        val resolvedEndMsg = (endMessage ?: current.countdownEndMessage).trim().ifBlank { "Ekran molası zamanı" }
        // v3.3.0: Bileşik hedef — odak cihaz çözülür; "ALL" yayını ve global sayaç ezmesi yok.
        val targets = if (current.role == DeviceRole.CHILD) {
            listOf(current.thisDeviceId)
        } else {
            resolveTargetDevices(current, current.childId, targetDeviceId ?: current.selectedDeviceId).map { it.deviceId }
        }
        if (current.role == DeviceRole.PARENT) {
            targets.forEach { devId ->
                lwwTimestamps["${current.childId}|$devId|START_COUNTDOWN"] = nowWall
                relayClient.sendJson(JSONObject().apply {
                    put("type", "COMMAND")
                    put("command", "START_COUNTDOWN")
                    put("targetChildId", current.childId)
                    put("targetDeviceId", devId)
                    put("childName", current.childName)
                    put("actorTitle", current.parentTitle)
                    put("updatedAt", nowWall)
                    put("countdownEndMs", endMs)
                    put("timerEndTime", endMs)
                    put("minutes", m)
                    put("endMessage", resolvedEndMsg)
                })
            }
        }
        _state.update { st ->
            val actor = if (st.role == DeviceRole.PARENT) st.parentTitle.ifBlank { "Veli" } else st.activeActionBy
            var next = st
            targets.forEach { devId ->
                next = updateDeviceInChildren(next, next.childId, devId) { d ->
                    d.copy(
                        countdownEndMs = endMs,
                        countdownElapsedDeadlineMs = elapsedDeadline,
                        countdownEndMessage = resolvedEndMsg,
                        isLocked = false,
                        remainingSecondsToday = m * 60,
                        lastActionBy = actor
                    )
                }
            }
            val affectsLocal = current.role == DeviceRole.CHILD || targets.any { devId ->
                resolveActiveDevice(st, devId)?.deviceId == devId
            }
            val banner = "Geri sayım başlatıldı: $m dk (“$resolvedEndMsg”)"
            val focusedNext = if (affectsLocal) {
                next.copy(
                    countdownEndMs = endMs,
                    countdownElapsedDeadlineMs = elapsedDeadline,
                    countdownRemainingSeconds = m * 60,
                    countdownEndMessage = resolvedEndMsg,
                    remainingSecondsToday = m * 60,
                    isDeviceLocked = false,
                    lockReason = "",
                    autoLockSuppressed = false,
                    activeActionBy = actor,
                    statusBanner = banner
                )
            } else {
                next.copy(countdownEndMessage = resolvedEndMsg, statusBanner = banner)
            }
            syncActiveIntoChildren(syncFocusedChildDevices(focusedNext).copy(
                countdownEndMs = if (affectsLocal) endMs else focusedNext.countdownEndMs,
                countdownElapsedDeadlineMs = if (affectsLocal) elapsedDeadline else focusedNext.countdownElapsedDeadlineMs,
                countdownRemainingSeconds = if (affectsLocal) m * 60 else focusedNext.countdownRemainingSeconds
            ))
        }
        persistConfig()
        if (current.role == DeviceRole.CHILD) {
            GuardianMonitorService.start(appContext)
        }
    }

    fun updateCountdownRemaining(sec: Int, syncToParent: Boolean = false) {
        val clean = sec.coerceAtLeast(0)
        _state.update { st ->
            val devId = st.thisDeviceId.takeIf { it.isNotBlank() } ?: resolveActiveDevice(st)?.deviceId
            val updatedDevs = if (!devId.isNullOrBlank()) {
                st.childDevices.map { d ->
                    if (d.deviceId == devId) d.copy(remainingSecondsToday = clean, lastSeenOnlineMs = System.currentTimeMillis()) else d
                }
            } else st.childDevices
            val withChildDev = if (!devId.isNullOrBlank() && st.childId.isNotBlank()) {
                updateChildProfileDevice(st, st.childId, devId) { d -> d.copy(remainingSecondsToday = clean) }
            } else st
            withChildDev.copy(
                countdownRemainingSeconds = clean,
                remainingSecondsToday = clean,
                childDevices = updatedDevs
            )
        }
        if (syncToParent) {
            sendChildSnapshot()
        }
    }

    @Synchronized
    fun onCountdownExpired() {
        val current = _state.value
        if (current.countdownEndMs <= 0L && current.countdownElapsedDeadlineMs <= 0L) return
        if (computeRemainingCountdownSeconds(current) > 0) return
        val reason = current.countdownEndMessage.ifBlank { "Ekran molası zamanı" }
        // Özgür kullanım (Kiosk Kilidi Yok): süre bitiminde cihaz kiosk kilidine girmez,
        // ana ekrana yönlendirilir ve normal program dilimi kuralları devreye girer.
        _state.update { st ->
            val devId = st.thisDeviceId.takeIf { it.isNotBlank() } ?: resolveActiveDevice(st)?.deviceId
            val withDevice = if (!devId.isNullOrBlank() && st.childId.isNotBlank()) {
                updateChildProfileDevice(st, st.childId, devId) { d ->
                    d.copy(
                        countdownEndMs = 0L,
                        countdownElapsedDeadlineMs = 0L,
                        isLocked = false,
                        isManualUnlocked = false,
                        isProtectionActive = true
                    )
                }
            } else st
            syncActiveIntoChildren(
                syncFocusedChildDevices(
                    withDevice.copy(
                        countdownEndMs = 0L,
                        countdownElapsedDeadlineMs = 0L,
                        countdownRemainingSeconds = 0,
                        isDeviceLocked = false,
                        isProtectionActive = true,
                        isManualUnlocked = false,
                        lockReason = "",
                        autoLockSuppressed = false,
                        returnHomeNonce = System.nanoTime(),
                        statusBanner = "⏰ $reason"
                    )
                )
            )
        }
        OverlayLockManager.hideCountdownPill(appContext)
        OverlayLockManager.hide(appContext)
        OverlayLockManager.showSmartAppWarning(appContext, "⏰ Süre Doldu", reason)
        NotificationHelper.showParentAlert(appContext, 9102, "⏰ Süre Doldu!", reason)
        GuardianVoiceService.speakAnnouncement(appContext, reason)
        evaluateDailyRoutines()
        persistConfig(immediate = true)
        syncVpnLifecycle()
        sendChildSnapshot(force = true)
    }

    fun sendParentChat(text: String) {
        val clean = text.trim()
        val s = _state.value
        if (clean.isBlank() || s.role != DeviceRole.PARENT) return
        val msg = ParentChatMessage(
            id = UUID.randomUUID().toString().take(8),
            senderId = s.thisDeviceId,
            senderTitle = s.parentTitle.ifBlank { "Veli" },
            text = clean,
            timestamp = System.currentTimeMillis(),
            isVoice = false
        )
        _state.update { it.copy(parentChatMessages = (it.parentChatMessages + msg).takeLast(60)) }
        relayClient.sendJson(JSONObject().apply {
            put("type", "PARENT_CHAT")
            put("id", msg.id)
            put("senderId", msg.senderId)
            put("senderTitle", msg.senderTitle)
            put("text", msg.text)
            put("timestamp", msg.timestamp)
            put("isVoice", false)
        })
        persistConfig()
    }

    fun shareMyParentLocation(lat: Double = _state.value.currentLocation.latitude, lon: Double = _state.value.currentLocation.longitude, label: String = "Ebeveyn Konumu") {
        val s = _state.value
        if (s.role != DeviceRole.PARENT) return
        val info = ParentLocationInfo(
            deviceId = s.thisDeviceId,
            parentTitle = s.parentTitle.ifBlank { "Veli" },
            latitude = lat,
            longitude = lon,
            addressLabel = label,
            timestamp = System.currentTimeMillis()
        )
        _state.update { st ->
            val rest = st.parentLocations.filterNot { it.deviceId == info.deviceId }
            st.copy(parentLocations = listOf(info) + rest, statusBanner = "Konumunuz diğer ebeveyn ile paylaşıldı")
        }
        relayClient.sendJson(JSONObject().apply {
            put("type", "PARENT_LOCATION")
            put("deviceId", info.deviceId)
            put("parentTitle", info.parentTitle)
            put("lat", info.latitude)
            put("lon", info.longitude)
            put("label", info.addressLabel)
            put("timestamp", info.timestamp)
        })
    }

    fun requestLocationFromChild() {
        val cur = _state.value
        if (cur.role == DeviceRole.PARENT) {
            relayClient.sendJson(JSONObject().apply {
                put("type", "REQUEST_SYNC")
                put("targetChildId", cur.childId)
                put("targetDeviceId", cur.selectedDeviceId)
            })
            _state.update { it.copy(statusBanner = "📍 Çocuk cihazından güncel konum talep edildi") }
        } else {
            sendChildSnapshot(force = true)
        }
    }

    fun startParentToParentVoiceCall() {
        val s = _state.value
        if (s.role != DeviceRole.PARENT) return
        relayClient.sendJson(JSONObject().apply {
            put("type", "PARENT_VOICE")
            put("action", "START")
            put("senderId", s.thisDeviceId)
            put("senderTitle", s.parentTitle)
        })
        _state.update {
            it.copy(
                voiceState = it.voiceState.copy(active = true, parentTalking = true),
                statusBanner = "Ebeveynler arası canlı sesli bağlantı açık"
            )
        }
        GuardianVoiceService.start(appContext, isParentTalking = true)
    }

    fun stopParentToParentVoiceCall() {
        val s = _state.value
        if (s.role != DeviceRole.PARENT) return
        relayClient.sendJson(JSONObject().apply {
            put("type", "PARENT_VOICE")
            put("action", "STOP")
            put("senderId", s.thisDeviceId)
        })
        _state.update {
            it.copy(
                voiceState = it.voiceState.copy(active = false, parentTalking = false, childTalking = false),
                statusBanner = "Ebeveyn sesli görüşmesi sonlandırıldı"
            )
        }
        GuardianVoiceService.stop(appContext)
    }

    fun updateWeeklySchedule(dayOfWeek: Int, schedule: WeeklyDaySchedule) {
        _state.update { s ->
            val existing = s.weeklySchedules.ifEmpty {
                (1..7).map { WeeklyDaySchedule(dayOfWeek = it, enabled = false) }
            }
            val updated = existing.map { if (it.dayOfWeek == dayOfWeek) schedule.copy(dayOfWeek = dayOfWeek) else it }
            syncActiveIntoChildren(s.copy(weeklySchedules = updated, statusBanner = "Haftalık zaman planı güncellendi"))
        }
        persistConfig()
        pushPolicyToChild()
    }

    fun updateDailyRoutineConfig(config: DailyRoutineConfig) {
        val now = System.currentTimeMillis()
        val normalized = config.copy(updatedAt = now)
        _state.update { s ->
            syncActiveIntoChildren(
                s.copy(
                    dailyRoutine = normalized,
                    statusBanner = "Otomatik uyku ve okul rutini güncellendi"
                )
            )
        }
        persistConfig(immediate = true)
        if (_state.value.role == DeviceRole.CHILD) sendChildSnapshot(force = true) else pushPolicyToChild()
    }

    fun saveSleepAndSchoolRoutines(
        routine: DailyRoutineConfig,
        weekly: List<WeeklyDaySchedule>,
        timetable: List<SchoolClassEntry>
    ): Pair<Boolean, String> {
        val now = System.currentTimeMillis()
        val normalized = routine.copy(updatedAt = now)
        _state.update { s ->
            syncActiveIntoChildren(
                s.copy(
                    dailyRoutine = normalized,
                    weeklySchedules = weekly,
                    schoolTimetable = timetable,
                    statusBanner = "✅ Uyku ve okul rutini kaydedildi"
                )
            )
        }
        evaluateDailyRoutines()
        persistConfig(immediate = true)
        pushPolicyToChild()
        return true to if (_state.value.peerOnline || _state.value.serverConnected) {
            "Uyku ve okul rutini kaydedildi ve çocuk cihazıyla eşitlendi"
        } else {
            "Rutin cihaza kaydedildi; bağlantı kurulduğunda çocuk cihazına aktarılacak"
        }
    }

    fun isTimeWithinRoutineRange(
        nowHour: Int,
        nowMinute: Int,
        startHour: Int,
        startMinute: Int,
        endHour: Int,
        endMinute: Int
    ): Boolean {
        return RoutineTimeCalculator.isWithinRange(
            nowHour, nowMinute, startHour, startMinute, endHour, endMinute
        )
    }

    fun isCountdownOverrideActive(state: GuardianUiState = _state.value): Boolean {
        return isCountdownOverridingRoutines(state.countdownEndMs, System.currentTimeMillis())
    }

    fun resolveCurrentScheduleActivity(
        state: GuardianUiState = _state.value,
        cal: Calendar = Calendar.getInstance()
    ): ScheduleActivityType {
        if (isCountdownOverrideActive(state)) return ScheduleActivityType.FREE_TIME
        if (state.routineOverrideDateKey == todayDateKey()) return ScheduleActivityType.FREE_TIME
        val isoDow = when (cal.get(Calendar.DAY_OF_WEEK)) {
            Calendar.MONDAY -> 1
            Calendar.TUESDAY -> 2
            Calendar.WEDNESDAY -> 3
            Calendar.THURSDAY -> 4
            Calendar.FRIDAY -> 5
            Calendar.SATURDAY -> 6
            else -> 7
        }
        return PolicyEvaluator.resolveScheduleActivity(
            grid = state.weeklyGrid,
            dayOfWeek = isoDow,
            hourOfDay = cal.get(Calendar.HOUR_OF_DAY),
            minute = cal.get(Calendar.MINUTE)
        )
    }

    fun setWeeklyRoomEntry(
        dayOfWeek: Int,
        roomIndex: Int,
        activity: ScheduleActivityType,
        startHour: Int,
        startMinute: Int,
        endHour: Int,
        endMinute: Int
    ) {
        val dow = dayOfWeek.coerceIn(1, 7)
        val idx = roomIndex.coerceIn(0, MAX_WEEKLY_ROOMS_PER_DAY - 1)
        val entry = ScheduleRoomEntry(
            dayOfWeek = dow,
            roomIndex = idx,
            activity = activity,
            startHour = startHour.coerceIn(0, 23),
            startMinute = startMinute.coerceIn(0, 59),
            endHour = endHour.coerceIn(0, 23),
            endMinute = endMinute.coerceIn(0, 59)
        )
        val now = System.currentTimeMillis()
        _state.update { st ->
            val currentRooms = st.weeklyGrid.rooms
            val replaced = (currentRooms.filterNot { it.dayOfWeek == dow && it.roomIndex == idx } + entry)
                .sortedWith(compareBy({ it.dayOfWeek }, { it.roomIndex }))
            val nextGrid = st.weeklyGrid.copy(rooms = replaced, updatedAt = now)
            syncActiveIntoChildren(
                st.copy(
                    weeklyGrid = nextGrid,
                    statusBanner = "✅ Oda kaydedildi: ${entry.timeRangeLabel} ${activity.label}"
                )
            )
        }
        if (_state.value.role == DeviceRole.CHILD) {
            evaluateDailyRoutines()
            sendChildSnapshot(force = true)
        } else {
            pushPolicyToChild()
        }
        persistConfig(immediate = true)
    }

    fun clearWeeklyRoomEntry(dayOfWeek: Int, roomIndex: Int) {
        val dow = dayOfWeek.coerceIn(1, 7)
        val idx = roomIndex.coerceIn(0, MAX_WEEKLY_ROOMS_PER_DAY - 1)
        val now = System.currentTimeMillis()
        _state.update { st ->
            val filtered = st.weeklyGrid.rooms.filterNot { it.dayOfWeek == dow && it.roomIndex == idx }
            val nextGrid = st.weeklyGrid.copy(rooms = filtered, updatedAt = now)
            syncActiveIntoChildren(
                st.copy(
                    weeklyGrid = nextGrid,
                    statusBanner = "🗑️ Oda temizlendi"
                )
            )
        }
        if (_state.value.role == DeviceRole.CHILD) {
            evaluateDailyRoutines()
            sendChildSnapshot(force = true)
        } else {
            pushPolicyToChild()
        }
        persistConfig(immediate = true)
    }

    fun copyDayRoomsToTargets(sourceDayOfWeek: Int, targetDays: Set<Int>): Pair<Boolean, String> {
        val srcDay = sourceDayOfWeek.coerceIn(1, 7)
        val cleanTargets = targetDays.map { it.coerceIn(1, 7) }.filter { it != srcDay }.toSet()
        if (cleanTargets.isEmpty()) return false to "Kopyalanacak hedef gün bulunamadı."
        val now = System.currentTimeMillis()
        _state.update { st ->
            val sourceRooms = st.weeklyGrid.rooms.filter { it.dayOfWeek == srcDay && it.isFilled }
            val keptOtherDays = st.weeklyGrid.rooms.filterNot { it.dayOfWeek in cleanTargets }
            val cloned = cleanTargets.flatMap { d ->
                sourceRooms.map { r -> r.copy(dayOfWeek = d) }
            }
            val nextRooms = (keptOtherDays + cloned).sortedWith(compareBy({ it.dayOfWeek }, { it.roomIndex }))
            val nextGrid = st.weeklyGrid.copy(rooms = nextRooms, updatedAt = now)
            syncActiveIntoChildren(
                st.copy(
                    weeklyGrid = nextGrid,
                    statusBanner = "✅ Gün programı ${cleanTargets.size} güne kopyalandı"
                )
            )
        }
        if (_state.value.role == DeviceRole.CHILD) {
            evaluateDailyRoutines()
            sendChildSnapshot(force = true)
        } else {
            pushPolicyToChild()
        }
        persistConfig(immediate = true)
        return true to "Gün satırı ${cleanTargets.size} güne kopyalandı."
    }

    fun copyWeeklyPlanToChildren(sourceChildId: String, targetChildIds: Set<String>): Pair<Boolean, String> {
        val stNow = _state.value
        val srcChild = stNow.children.find { it.childId == sourceChildId }
        val cleanTargets = targetChildIds.filter { it.isNotBlank() && it != sourceChildId }.toSet()
        if (cleanTargets.isEmpty()) return false to "Aktarılacak hedef çocuk seçilmedi."
        val now = System.currentTimeMillis()
        val sourceGrid = (srcChild?.weeklyGrid ?: stNow.weeklyGrid).copy(updatedAt = now)
        val sourceLimit = srcChild?.dailyLimitMinutes ?: stNow.dailyLimitMinutes
        _state.update { st ->
            val updatedChildren = st.children.map { cp ->
                if (cp.childId !in cleanTargets) cp
                else cp.copy(
                    weeklyGrid = sourceGrid,
                    dailyLimitMinutes = sourceLimit,
                    dailyLimitUpdatedAt = now,
                    updatedAt = now
                )
            }
            st.copy(
                children = updatedChildren,
                statusBanner = "✅ Haftalık çalışma programı ${cleanTargets.size} çocuğa aktarıldı"
            )
        }
        persistConfig(immediate = true)
        if (_state.value.role == DeviceRole.PARENT) {
            val latest = _state.value
            cleanTargets.forEach { tgtCid ->
                val tgtProfile = latest.children.find { it.childId == tgtCid } ?: return@forEach
                val devs = tgtProfile.devices.map { it.deviceId }.ifEmpty { listOf("") }
                devs.forEach { targetDevId ->
                    val lwwDevKey = targetDevId.ifBlank { "ALL" }
                    lwwTimestamps["$tgtCid|$lwwDevKey|POLICY_UPDATE"] = now
                    relayClient.sendJson(JSONObject().apply {
                        put("type", "POLICY_UPDATE")
                        put("senderParentId", latest.thisDeviceId)
                        put("actorTitle", latest.parentTitle)
                        put("childName", tgtProfile.name)
                        put("updatedAt", now)
                        put("targetChildId", tgtCid)
                        put("targetDeviceId", targetDevId)
                        put("dailyLimitMinutes", sourceLimit)
                        put("dailyLimitUpdatedAt", now)
                        put("weeklyGrid", weeklyGridToJson(sourceGrid))
                        put("activeScheduleActivity", tgtProfile.activeScheduleActivity.name)
                        put("parentPin", latest.parentPin)
                        put("cmdSeq", nextCommandSequence())
                    })
                }
            }
        }
        return true to "Program ${cleanTargets.size} çocuğa başarıyla aktarıldı."
    }

    fun applyPresetRoomsForBlock(days: Set<Int>, roomsForDay: List<ScheduleRoomEntry>): Pair<Boolean, String> {
        val targetDays = days.map { it.coerceIn(1, 7) }.toSet()
        if (targetDays.isEmpty()) return false to "Uygulanacak gün seçilmedi."
        val now = System.currentTimeMillis()
        _state.update { st ->
            val keptOtherDays = st.weeklyGrid.rooms.filterNot { it.dayOfWeek in targetDays }
            val generated = targetDays.flatMap { d ->
                roomsForDay.take(MAX_WEEKLY_ROOMS_PER_DAY).mapIndexed { idx, r ->
                    r.copy(dayOfWeek = d, roomIndex = idx)
                }
            }
            val nextRooms = (keptOtherDays + generated).sortedWith(compareBy({ it.dayOfWeek }, { it.roomIndex }))
            val nextGrid = st.weeklyGrid.copy(rooms = nextRooms, updatedAt = now)
            syncActiveIntoChildren(
                st.copy(
                    weeklyGrid = nextGrid,
                    statusBanner = "✅ ${targetDays.size} günlük program bloğu uygulandı"
                )
            )
        }
        if (_state.value.role == DeviceRole.CHILD) {
            evaluateDailyRoutines()
            sendChildSnapshot(force = true)
        } else {
            pushPolicyToChild()
        }
        persistConfig(immediate = true)
        return true to "${targetDays.size} gün için çalışma bloğu kaydedildi."
    }

    fun setWeeklyGridCell(dayOfWeek: Int, slotId: String, activity: ScheduleActivityType) {
        val dow = dayOfWeek.coerceIn(1, 7)
        val now = System.currentTimeMillis()
        _state.update { st ->
            val currentCells = st.weeklyGrid.cells
            val replaced = if (currentCells.any { it.dayOfWeek == dow && it.slotId == slotId }) {
                currentCells.map { c ->
                    if (c.dayOfWeek == dow && c.slotId == slotId) c.copy(activity = activity) else c
                }
            } else {
                currentCells + WeeklyTimeSlotCell(dow, slotId, activity)
            }
            val nextGrid = st.weeklyGrid.copy(cells = replaced, updatedAt = now)
            syncActiveIntoChildren(
                st.copy(
                    weeklyGrid = nextGrid,
                    statusBanner = "✅ Haftalık program güncellendi (${activity.label})"
                )
            )
        }
        if (_state.value.role == DeviceRole.CHILD) {
            evaluateDailyRoutines()
            sendChildSnapshot(force = true)
        } else {
            persistConfig(immediate = true)
            pushPolicyToChild()
        }
        persistConfig(immediate = true)
    }

    fun applyWeeklyGridBlock(
        days: Set<Int>,
        slotActivities: Map<String, ScheduleActivityType>
    ): Pair<Boolean, String> {
        val targetDays = days.map { it.coerceIn(1, 7) }.toSet()
        if (targetDays.isEmpty() || slotActivities.isEmpty()) {
            return false to "Uygulanacak gün veya saat dilimi bulunamadı."
        }
        val slots = _state.value.weeklyGrid.timeSlots.ifEmpty { DEFAULT_WEEKLY_TIME_SLOTS }
        val templateRooms = slotActivities.entries.mapIndexedNotNull { idx, (sid, act) ->
            val sl = slots.firstOrNull { it.slotId == sid } ?: return@mapIndexedNotNull null
            ScheduleRoomEntry(
                dayOfWeek = 1,
                roomIndex = idx,
                activity = act,
                startHour = sl.startHour,
                startMinute = sl.startMinute,
                endHour = sl.endHour,
                endMinute = sl.endMinute
            )
        }
        return applyPresetRoomsForBlock(targetDays, templateRooms)
    }

    fun applyActivityToDayBlock(days: Set<Int>, activity: ScheduleActivityType, slotIds: Set<String>): Pair<Boolean, String> {
        val targetSlots = slotIds.ifEmpty { _state.value.weeklyGrid.timeSlots.map { it.slotId }.toSet() }
        val mapping = targetSlots.associateWith { activity }
        return applyWeeklyGridBlock(days, mapping)
    }

    fun updateActivityPermission(
        activity: ScheduleActivityType,
        allowedPackages: List<String>,
        allowedDomains: List<String>
    ) {
        val now = System.currentTimeMillis()
        val cleanPkgs = allowedPackages.map { it.trim() }.filter { it.isNotBlank() }.distinct()
        val cleanDomains = allowedDomains.map { RiskAnalyzer.normalizeDomain(it) }.filter { it.isNotBlank() }.distinct()
        _state.update { st ->
            val existing = st.weeklyGrid.activityPermissions
            val nextPerms = if (existing.any { it.activity == activity }) {
                existing.map { p ->
                    if (p.activity == activity) p.copy(allowedPackages = cleanPkgs, allowedDomains = cleanDomains) else p
                }
            } else {
                existing + ActivityPermissionConfig(activity, cleanPkgs, cleanDomains)
            }
            val nextGrid = st.weeklyGrid.copy(activityPermissions = nextPerms, updatedAt = now)
            syncActiveIntoChildren(
                st.copy(
                    weeklyGrid = nextGrid,
                    statusBanner = "✅ ${activity.label} izinleri kaydedildi (${cleanPkgs.size} uygulama, ${cleanDomains.size} site)"
                )
            )
        }
        persistConfig(immediate = true)
        if (_state.value.role == DeviceRole.CHILD) {
            sendChildSnapshot(force = true)
        } else {
            pushPolicyToChild()
        }
    }

    fun updateScheduleTimeSlot(slotId: String, startHour: Int, startMinute: Int, endHour: Int, endMinute: Int) {
        val now = System.currentTimeMillis()
        val sH = startHour.coerceIn(0, 23)
        val sM = startMinute.coerceIn(0, 59)
        val eH = endHour.coerceIn(0, 23)
        val eM = endMinute.coerceIn(0, 59)
        val newLabel = if (sM == 0 && eM == 0) {
            "%02d-%02d".format(sH, eH)
        } else {
            "%02d:%02d-%02d:%02d".format(sH, sM, eH, eM)
        }
        _state.update { st ->
            val updatedSlots = st.weeklyGrid.timeSlots.map { sl ->
                if (sl.slotId == slotId) sl.copy(label = newLabel, startHour = sH, startMinute = sM, endHour = eH, endMinute = eM) else sl
            }
            val nextGrid = st.weeklyGrid.copy(timeSlots = updatedSlots, updatedAt = now)
            syncActiveIntoChildren(
                st.copy(
                    weeklyGrid = nextGrid,
                    statusBanner = "✅ Saat dilimi güncellendi: $newLabel"
                )
            )
        }
        persistConfig(immediate = true)
        if (_state.value.role == DeviceRole.CHILD) {
            evaluateDailyRoutines()
            sendChildSnapshot(force = true)
        } else {
            pushPolicyToChild()
        }
    }

    fun adjustDailyLimitMinutes(deltaMinutes: Int) {
        val currentLimit = _state.value.dailyLimitMinutes
        setDailyScreenLimit((currentLimit + deltaMinutes).coerceIn(15, 600))
    }

    fun evaluateDailyRoutines() {
        val s = _state.value
        if (!isStrictChildExecutionTarget()) {
            if (s.role == DeviceRole.PARENT && (s.activeBedtimeRoutine || s.activeSchoolRoutine || s.isDeviceLocked)) {
                _state.update {
                    it.copy(
                        activeBedtimeRoutine = false,
                        activeSchoolRoutine = false,
                        activeScheduleActivity = ScheduleActivityType.FREE_TIME,
                        isDeviceLocked = false,
                        lockReason = ""
                    )
                }
            }
            return
        }
        val cal = Calendar.getInstance()
        val resolvedActivity = resolveCurrentScheduleActivity(s, cal)
        val prevActivity = s.activeScheduleActivity
        // Özgür telefon kullanımı: hiçbir program dilimi (uyku/okul/ders dahil) telefonu kiosk kilidine hapsetmez;
        // sadece izinli olmayan uygulamalar engellenip ana ekrana yönlendirilir.
        _state.update { st ->
            val clearLegacySleepLock = st.lockReason == "Uyku Vakti — İyi Geceler"
            val next = st.copy(
                activeScheduleActivity = resolvedActivity,
                activeBedtimeRoutine = resolvedActivity == ScheduleActivityType.SLEEP_TIME,
                activeSchoolRoutine = resolvedActivity != ScheduleActivityType.FREE_TIME && resolvedActivity != ScheduleActivityType.SLEEP_TIME,
                isDeviceLocked = if (clearLegacySleepLock) false else st.isDeviceLocked,
                lockReason = if (clearLegacySleepLock) "" else st.lockReason
            )
            syncActiveIntoChildren(next)
        }
        if (s.lockReason == "Uyku Vakti — İyi Geceler") {
            OverlayLockManager.hide(appContext)
        }
        if (prevActivity != resolvedActivity) {
            if (resolvedActivity != ScheduleActivityType.FREE_TIME) {
                GuardianVoiceService.speakAnnouncement(
                    appContext,
                    "${resolvedActivity.label} başladı. Yalnızca izin verilen uygulamalar kullanılabilir."
                )
            }
            persistConfig(immediate = true)
            sendChildSnapshot(force = true)
        }
    }

    fun addSchoolClass(dayOfWeek: Int, timeRange: String, subject: String, notes: String = "") {
        saveSchoolClassesForDays(setOf(dayOfWeek.coerceIn(1, 7)), null, timeRange, subject, notes)
    }

    fun updateSchoolClass(entryId: String, dayOfWeek: Int, timeRange: String, subject: String, notes: String = "") {
        saveSchoolClassesForDays(setOf(dayOfWeek.coerceIn(1, 7)), entryId, timeRange, subject, notes)
    }

    fun saveSchoolClassesForDays(
        days: Set<Int>,
        editingEntryId: String?,
        timeRange: String,
        subject: String,
        notes: String = ""
    ) {
        val cleanSubj = subject.trim()
        val cleanTime = timeRange.trim()
        val targetDays = days.map { it.coerceIn(1, 7) }.toSet().ifEmpty { setOf(1) }
        if (cleanSubj.isBlank() || cleanTime.isBlank()) return
        val now = System.currentTimeMillis()
        _state.update { s ->
            val currentList = s.schoolTimetable
            val nextList = if (!editingEntryId.isNullOrBlank()) {
                val primaryDay = targetDays.first()
                val updated = currentList.map { e ->
                    if (e.id == editingEntryId) {
                        e.copy(dayOfWeek = primaryDay, timeRange = cleanTime, subject = cleanSubj, notes = notes.trim(), updatedAt = now)
                    } else e
                }
                val extras = targetDays.drop(1).map { d ->
                    SchoolClassEntry(
                        id = UUID.randomUUID().toString().take(8),
                        dayOfWeek = d,
                        timeRange = cleanTime,
                        subject = cleanSubj,
                        notes = notes.trim(),
                        updatedAt = now
                    )
                }
                updated + extras
            } else {
                val added = targetDays.sorted().map { d ->
                    SchoolClassEntry(
                        id = UUID.randomUUID().toString().take(8),
                        dayOfWeek = d,
                        timeRange = cleanTime,
                        subject = cleanSubj,
                        notes = notes.trim(),
                        updatedAt = now
                    )
                }
                currentList + added
            }
            syncActiveIntoChildren(
                s.copy(
                    schoolTimetable = nextList,
                    statusBanner = if (!editingEntryId.isNullOrBlank()) "Ders/rutin güncellendi: $cleanSubj" else "Ders programına eklendi: $cleanSubj (${targetDays.size} gün)"
                )
            )
        }
        persistConfig(immediate = true)
        if (_state.value.role == DeviceRole.CHILD) sendChildSnapshot(force = true) else pushPolicyToChild()
    }

    fun updateWeeklyScheduleForDays(
        days: Set<Int>,
        mode: ScheduleMode,
        enabled: Boolean,
        startHour: Int,
        startMinute: Int,
        endHour: Int,
        endMinute: Int
    ) {
        val targetDays = days.map { it.coerceIn(1, 7) }.toSet().ifEmpty { return }
        val now = System.currentTimeMillis()
        _state.update { s ->
            val existing = s.weeklySchedules.ifEmpty { (1..7).map { WeeklyDaySchedule(dayOfWeek = it, enabled = false) } }
            val updated = existing.map { w ->
                if (w.dayOfWeek in targetDays) {
                    w.copy(
                        enabled = enabled,
                        mode = mode,
                        startHour = startHour.coerceIn(0, 23),
                        startMinute = startMinute.coerceIn(0, 59),
                        endHour = endHour.coerceIn(0, 23),
                        endMinute = endMinute.coerceIn(0, 59),
                        updatedAt = now
                    )
                } else w
            }
            syncActiveIntoChildren(
                s.copy(
                    weeklySchedules = updated,
                    statusBanner = "Haftalık plan güncellendi (${targetDays.size} gün)"
                )
            )
        }
        persistConfig(immediate = true)
        if (_state.value.role == DeviceRole.CHILD) sendChildSnapshot(force = true) else pushPolicyToChild()
    }

    fun removeSchoolClass(entryId: String) {
        _state.update { s ->
            syncActiveIntoChildren(s.copy(schoolTimetable = s.schoolTimetable.filterNot { it.id == entryId }))
        }
        persistConfig()
        pushPolicyToChild()
    }

    fun toggleRewardApp(packageName: String, appName: String, requiredMinutes: Int = 30, bonusMinutes: Int = 10) {
        val exists = _state.value.rewardApps.any { it.packageName == packageName }
        _state.update { s ->
            val next = if (exists) {
                s.rewardApps.filterNot { it.packageName == packageName }
            } else {
                s.rewardApps + RewardAppRule(packageName, appName, requiredMinutes.coerceIn(5, 180), bonusMinutes.coerceIn(5, 90))
            }
            syncActiveIntoChildren(
                s.copy(
                    rewardApps = next,
                    statusBanner = if (exists) "$appName ödül kapsamından çıkarıldı" else "$appName ödül uygulamalarına eklendi (${requiredMinutes}dk -> +${bonusMinutes}dk)"
                )
            )
        }
        persistConfig()
        pushPolicyToChild()
    }

    fun recordRewardAppSeconds(packageName: String, seconds: Int) {
        if (seconds <= 0) return
        val current = _state.value
        val rule = current.rewardApps.find { it.packageName == packageName } ?: return
        var grantedBonus = 0
        _state.update { s ->
            val updatedRules = s.rewardApps.map { r ->
                if (r.packageName != packageName) r else {
                    val totalSec = r.accumulatedSecondsToday + seconds
                    val threshold = r.requiredMinutes * 60
                    if (totalSec >= threshold) {
                        grantedBonus = r.bonusMinutes
                        r.copy(accumulatedSecondsToday = totalSec - threshold)
                    } else {
                        r.copy(accumulatedSecondsToday = totalSec)
                    }
                }
            }
            if (grantedBonus > 0) {
                val log = AutoRewardLog(
                    id = UUID.randomUUID().toString().take(8),
                    timestamp = System.currentTimeMillis(),
                    sourceTitle = rule.appName,
                    studyMinutesCompleted = rule.requiredMinutes,
                    bonusMinutesGranted = grantedBonus,
                    starsGranted = 5
                )
                syncActiveIntoChildren(
                    s.copy(
                        rewardApps = updatedRules,
                        bonusMinutesToday = s.bonusMinutesToday + grantedBonus,
                        totalStars = s.totalStars + 5,
                        autoRewardLogs = (listOf(log) + s.autoRewardLogs).take(30),
                        latestCoachMessage = "${rule.appName} kullanımı ile +$grantedBonus dk ödül kazandın!",
                        statusBanner = "${rule.appName} -> +$grantedBonus dk otomatik ödül!"
                    )
                )
            } else {
                syncActiveIntoChildren(s.copy(rewardApps = updatedRules))
            }
        }
        if (grantedBonus > 0) {
            NotificationHelper.showParentAlert(appContext, packageName.hashCode(), "🎁 Ödül Uygulaması Kazanımı", "${rule.appName} ile +$grantedBonus dk eklendi!")
            persistConfig()
            sendChildSnapshot()
        }
    }

    fun logBehaviorScore(title: String, deltaMinutes: Int, deltaStars: Int, category: String = "Davranış") {
        val current = _state.value
        val ev = HabitEvent(
            id = UUID.randomUUID().toString().take(8),
            timestamp = System.currentTimeMillis(),
            category = category,
            title = title,
            coachFeedback = if (deltaMinutes >= 0) "Tebrikler! $title (+$deltaMinutes dk, +$deltaStars ⭐)" else "Uyarı: $title ($deltaMinutes dk)",
            minutesDelta = deltaMinutes,
            isPositive = deltaMinutes >= 0 && deltaStars >= 0
        )
        if (current.role == DeviceRole.PARENT) {
            // v3.3.0: Bileşik hedef — odak cihaz tek tek gönderilir (yayın yok).
            val targets = resolveTargetDevices(current, current.childId, current.selectedDeviceId).map { it.deviceId }
            targets.forEach { devId ->
                relayClient.sendJson(JSONObject().apply {
                    put("type", "COMMAND")
                    put("command", "BEHAVIOR_FEEDBACK")
                    put("targetChildId", current.childId)
                    put("targetDeviceId", devId)
                    put("title", title)
                    put("deltaMinutes", deltaMinutes)
                    put("deltaStars", deltaStars)
                    put("category", category)
                })
            }
        }
        _state.update { s ->
            syncActiveIntoChildren(
                s.copy(
                    bonusMinutesToday = (s.bonusMinutesToday + deltaMinutes).coerceAtLeast(-s.dailyLimitMinutes),
                    totalStars = (s.totalStars + deltaStars).coerceAtLeast(0),
                    habitEvents = (listOf(ev) + s.habitEvents).take(40),
                    latestCoachMessage = ev.coachFeedback,
                    statusBanner = ev.coachFeedback
                )
            )
        }
        if (current.role == DeviceRole.CHILD) {
            NotificationHelper.showParentAlert(appContext, ev.id.hashCode(), if (deltaMinutes >= 0) "🌟 Davranış Ödülü" else "⚠️ Davranış Kesintisi", ev.coachFeedback)
        }
        persistConfig()
    }

    fun addChildGoal(category: String, title: String, targetMinutes: Int, requestedRewardMinutes: Int = 10) {
        val clean = title.trim()
        if (clean.isBlank()) return
        val goal = ChildGoal(
            id = UUID.randomUUID().toString().take(8),
            category = category,
            title = clean,
            targetMinutes = targetMinutes.coerceIn(5, 240),
            requestedRewardMinutes = requestedRewardMinutes.coerceIn(5, 60),
            status = RewardStatus.PENDING
        )
        _state.update { s ->
            syncActiveIntoChildren(s.copy(childGoals = listOf(goal) + s.childGoals, statusBanner = "Yeni kişisel hedef eklendi: $clean"))
        }
        persistConfig()
        sendChildSnapshot()
    }

    fun completeChildGoal(goalId: String) {
        val current = _state.value
        val goal = current.childGoals.find { it.id == goalId } ?: return
        _state.update { s ->
            syncActiveIntoChildren(
                s.copy(
                    childGoals = s.childGoals.map { if (it.id == goalId) it.copy(completedAt = System.currentTimeMillis()) else it },
                    statusBanner = "Hedef tamamlandı! Velinin ödül onayı bekleniyor: ${goal.title}"
                )
            )
        }
        if (current.role == DeviceRole.CHILD) {
            relayClient.sendJson(JSONObject().apply {
                put("type", "GOAL_COMPLETED")
                put("id", goal.id)
                put("childId", current.childId)
                put("childName", current.childName)
                put("category", goal.category)
                put("title", goal.title)
                put("requestedRewardMinutes", goal.requestedRewardMinutes)
            })
        }
        persistConfig()
        sendChildSnapshot()
    }

    fun resolveChildGoal(goalId: String, approve: Boolean) {
        val current = _state.value
        val goal = current.childGoals.find { it.id == goalId } ?: return
        if (current.role == DeviceRole.PARENT) {
            // v3.3.0: Bileşik hedef — odak cihaz tek tek; local uygulama yalnızca odak cihazıysa.
            val targets = resolveTargetDevices(current, current.childId, current.selectedDeviceId).map { it.deviceId }
            targets.forEach { devId ->
                relayClient.sendJson(JSONObject().apply {
                    put("type", "COMMAND")
                    put("command", "RESOLVE_GOAL")
                    put("targetChildId", current.childId)
                    put("targetDeviceId", devId)
                    put("goalId", goalId)
                    put("approve", approve)
                })
            }
        }
        val nextStatus = if (approve) RewardStatus.APPROVED else RewardStatus.REJECTED
        val deltaMin = if (approve) goal.requestedRewardMinutes else 0
        val deltaStars = if (approve) 10 else 0
        _state.update { s ->
            syncActiveIntoChildren(
                s.copy(
                    childGoals = s.childGoals.map { if (it.id == goalId) it.copy(status = nextStatus) else it },
                    bonusMinutesToday = s.bonusMinutesToday + deltaMin,
                    totalStars = s.totalStars + deltaStars,
                    statusBanner = if (approve) "Hedef ödülü onaylandı (+$deltaMin dk)" else "Hedef talebi reddedildi"
                )
            )
        }
        if (current.role == DeviceRole.CHILD && approve) {
            NotificationHelper.showParentAlert(appContext, goalId.hashCode(), "🎉 Hedef Ödülü Onaylandı!", "${goal.title} için +$deltaMin dk kazandın!")
        }
        persistConfig()
    }

    /**
     * v3.6.0: Çocuk isteğe bağlı soru çözdüğünde her doğru cevap için otomatik +5 dakika (300 sn) ekler.
     * Aynı soru ID'si gün içinde tekrar ödüllendirilmez.
     */
    fun rewardCorrectQuestionAnswer(questionId: String, sourceTitle: String): Boolean {
        val current = _state.value
        if (questionId.isBlank() || questionId in current.rewardedQuestionIdsToday) return false
        val bonusMin = 5
        val bonusSec = bonusMin * 60
        _state.update { s ->
            val curLiveSec = rememberLiveRemainingSeconds(s)
            val newCdEnd = if (s.countdownEndMs > 0L) s.countdownEndMs + bonusSec * 1000L else 0L
            val newCdElapsed = if (s.countdownElapsedDeadlineMs > 0L) s.countdownElapsedDeadlineMs + bonusSec * 1000L else if (newCdEnd > 0L) MonotonicClock.elapsedRealtimeMs() + ((newCdEnd - System.currentTimeMillis()).coerceAtLeast(0L)) else 0L
            val newCdRem = if (newCdEnd > 0L) ((newCdEnd - System.currentTimeMillis()) / 1000L).toInt().coerceAtLeast(0) else s.countdownRemainingSeconds
            val newLiveSec = if (newCdEnd > 0L) newCdRem else curLiveSec + bonusSec
            syncActiveIntoChildren(
                s.copy(
                    rewardedQuestionIdsToday = s.rewardedQuestionIdsToday + questionId,
                    localEarnedBonusMinutesToday = s.localEarnedBonusMinutesToday + bonusMin,
                    bonusMinutesToday = s.bonusMinutesToday + bonusMin,
                    remainingSecondsToday = newLiveSec,
                    countdownEndMs = newCdEnd,
                    countdownElapsedDeadlineMs = newCdElapsed,
                    countdownRemainingSeconds = newCdRem,
                    totalStars = s.totalStars + 5,
                    latestCoachMessage = "Tebrikler! $sourceTitle sorusunu doğru bildin ve +5 dk (+5 ⭐) kazandın!",
                    statusBanner = "🎉 Doğru cevap: +5 dk ekran süresi eklendi!"
                )
            )
        }
        appendActivityLog(ActivityType.SYSTEM, "Soru Ödülü (+5 dk)", "$sourceTitle doğru yanıtlandı (+5 dk, +5 ⭐)", RiskLevel.SAFE)
        persistConfig()
        if (_state.value.role == DeviceRole.CHILD) sendChildSnapshot()
        return true
    }

    /**
     * v3.6.0: Günün Ayetini dinleyip tamamladığında günde bir kez otomatik +5 dakika (300 sn) ekler.
     */
    fun rewardDailyAyahCompleted(): Boolean {
        val current = _state.value
        val today = todayDateKey()
        if (current.role != DeviceRole.CHILD || current.ayahRewardDateKey == today) return false
        val bonusMin = 5
        val bonusSec = bonusMin * 60
        _state.update { s ->
            val curLiveSec = rememberLiveRemainingSeconds(s)
            val newCdEnd = if (s.countdownEndMs > 0L) s.countdownEndMs + bonusSec * 1000L else 0L
            val newCdElapsed = if (s.countdownElapsedDeadlineMs > 0L) s.countdownElapsedDeadlineMs + bonusSec * 1000L else if (newCdEnd > 0L) MonotonicClock.elapsedRealtimeMs() + ((newCdEnd - System.currentTimeMillis()).coerceAtLeast(0L)) else 0L
            val newCdRem = if (newCdEnd > 0L) ((newCdEnd - System.currentTimeMillis()) / 1000L).toInt().coerceAtLeast(0) else s.countdownRemainingSeconds
            val newLiveSec = if (newCdEnd > 0L) newCdRem else curLiveSec + bonusSec
            syncActiveIntoChildren(
                s.copy(
                    ayahRewardDateKey = today,
                    localEarnedBonusMinutesToday = s.localEarnedBonusMinutesToday + bonusMin,
                    bonusMinutesToday = s.bonusMinutesToday + bonusMin,
                    remainingSecondsToday = newLiveSec,
                    countdownEndMs = newCdEnd,
                    countdownElapsedDeadlineMs = newCdElapsed,
                    countdownRemainingSeconds = newCdRem,
                    totalStars = s.totalStars + 5,
                    latestCoachMessage = "Günün Ayetini dinleyip tamamladığın için +5 dk ekran süresi ve +5 ⭐ kazandın!",
                    statusBanner = "📖 Günün Ayeti tamamlandı: +5 dk eklendi!"
                )
            )
        }
        appendActivityLog(ActivityType.SYSTEM, "Günün Ayeti Ödülü (+5 dk)", "${current.dailyAyahRef} dinlendi (+5 dk, +5 ⭐)", RiskLevel.SAFE)
        persistConfig()
        sendChildSnapshot()
        return true
    }

    fun completeDailyMaarifTasks(bonusMinutes: Int = 0) {
        val today = todayDateKey()
        _state.update { s ->
            val readingDoneToday = s.readingCompletedDateKey == today
            syncActiveIntoChildren(
                s.copy(
                    maarifCompletedDateKey = today,
                    maarifGateRequired = false,
                    localEarnedBonusMinutesToday = s.localEarnedBonusMinutesToday + bonusMinutes,
                    bonusMinutesToday = s.bonusMinutesToday + bonusMinutes,
                    totalStars = s.totalStars + 15,
                    latestCoachMessage = if (readingDoneToday) {
                        "Harika! Bugünün Maarif + Okuma görevlerini bitirdin! Her doğru soru sana +5 dk kazandırdı."
                    } else {
                        "1. Bölüm (6 Ders) tamamlandı! İstersen Okuduğunu Anlama sorularıyla +5 dk kazanmaya devam edebilirsin."
                    },
                    statusBanner = "6 Ders Maarif bölümü tamamlandı!"
                )
            )
        }
        appendActivityLog(ActivityType.SYSTEM, "Maarif Modeli Görevi Tamamlandı", "6 ders başarıyla yanıtlandı", RiskLevel.SAFE)
        persistConfig()
        sendChildSnapshot()
    }

    fun completeDailyReadingTask(bonusMinutes: Int = 0) {
        val today = todayDateKey()
        _state.update { s ->
            val updated = s.copy(
                readingCompletedDateKey = today,
                maarifGateRequired = false,
                localEarnedBonusMinutesToday = s.localEarnedBonusMinutesToday + bonusMinutes,
                bonusMinutesToday = s.bonusMinutesToday + bonusMinutes,
                readingMinutesToday = s.readingMinutesToday + 15,
                totalStars = s.totalStars + 10,
                latestCoachMessage = "Tebrikler! Okuduğunu Anlama bölümünü tamamladın!",
                statusBanner = "Okuduğunu Anlama etkinliği tamamlandı!"
            )
            syncActiveIntoChildren(refreshHabitBadges(updated))
        }
        appendActivityLog(ActivityType.SYSTEM, "Okuduğunu Anlama Tamamlandı", "3/3 soru başarıyla tamamlandı", RiskLevel.SAFE)
        persistConfig()
        sendChildSnapshot()
    }

    fun dismissEyeRestReminder() {
        _state.update { it.copy(eyeRestReminderVisible = false) }
    }

    fun toggleRewardedDomain(domain: String) {
        val clean = RiskAnalyzer.normalizeDomain(domain)
        if (clean.isBlank()) return
        _state.update { state ->
            val next = if (clean in state.rewardedDomains) {
                state.rewardedDomains - clean
            } else {
                state.rewardedDomains + clean
            }
            syncActiveIntoChildren(state.copy(rewardedDomains = next))
        }
        persistConfig()
    }

    fun isRewardedSite(domain: String): Boolean {
        val clean = RiskAnalyzer.normalizeDomain(domain)
        return _state.value.rewardedDomains.any { r ->
            val cr = RiskAnalyzer.normalizeDomain(r)
            clean == cr || clean.endsWith(".$cr")
        }
    }

    /**
     * Ödüllü eğitim sitelerinde/uygulamalarında geçirilen her 30 dakika (1800 sn) için
     * otomatik +10 dk ekstra ekran süresi ve +15 yıldız kazandırır.
     */
    fun recordEducationalStudySeconds(seconds: Int, sourceTitle: String) {
        if (seconds <= 0) return
        var newlyEarnedHalfHours = 0
        var totalStudyMinutesNow = 0

        _state.update { state ->
            val newSec = state.eduStudySecondsToday + seconds
            val earnedCount = newSec / 1800
            val deltaCount = (earnedCount - state.autoRewardsEarnedToday).coerceAtLeast(0)
            newlyEarnedHalfHours = deltaCount
            totalStudyMinutesNow = newSec / 60

            val bonusAdd = deltaCount * 10
            val starsAdd = deltaCount * 15
            val newLogs = if (deltaCount > 0) {
                val log = AutoRewardLog(
                    id = UUID.randomUUID().toString().take(8),
                    timestamp = System.currentTimeMillis(),
                    sourceTitle = sourceTitle,
                    studyMinutesCompleted = earnedCount * 30,
                    bonusMinutesGranted = bonusAdd,
                    starsGranted = starsAdd
                )
                listOf(log) + state.autoRewardLogs
            } else state.autoRewardLogs

            val updated = state.copy(
                eduStudySecondsToday = newSec,
                autoRewardsEarnedToday = state.autoRewardsEarnedToday + deltaCount,
                bonusMinutesToday = state.bonusMinutesToday + bonusAdd,
                totalStars = state.totalStars + starsAdd,
                autoRewardLogs = newLogs.take(30),
                statusBanner = if (deltaCount > 0) {
                    "🎉 Tebrikler! 30 dk ödüllü çalışma ($sourceTitle) ile +$bonusAdd dk ekstra süre kazanıldı!"
                } else state.statusBanner
            )
            syncActiveIntoChildren(updated)
        }

        if (newlyEarnedHalfHours > 0) {
            val bonusAdd = newlyEarnedHalfHours * 10
            appendActivityLog(
                type = ActivityType.SYSTEM,
                title = "Otomatik Eğitim Ödülü (+$bonusAdd dk)",
                detail = "$sourceTitle üzerinde ${totalStudyMinutesNow} dk çalışma tamamlandı (+10 dk / 30 dk)",
                riskLevel = RiskLevel.SAFE
            )
            if (_state.value.role == DeviceRole.CHILD) {
                relayClient.sendJson(JSONObject().apply {
                    put("type", "ACTIVITY_LOG")
                    put("activityType", ActivityType.SYSTEM.name)
                    put("title", "Otomatik Eğitim Ödülü (+$bonusAdd dk)")
                    put("detail", "${_state.value.childName}: $sourceTitle üzerinde 30 dk tamamladı (+$bonusAdd dk)")
                    put("riskLevel", RiskLevel.SAFE.name)
                    put("sourcePackage", appContext.packageName)
                })
                sendChildSnapshot()
            }
        }
        persistConfig()
        if (_state.value.eduRedirectGateActive) {
            recordEduRedirectSecondTick(seconds, sourceTitle)
        }
    }

    // --- v1.0.0: Akıllı Eğitim Yönlendirmesi & 30 Dk Otomatik / Veli Onaylı Görev Motoru ---

    fun updateEducationTaskConfig(config: EducationTaskConfig): Pair<Boolean, String> {
        var currentState = _state.value
        if (currentState.role == DeviceRole.PARENT && currentState.childId.isBlank() && currentState.children.isNotEmpty()) {
            selectChildProfile(currentState.children.first().childId)
            currentState = _state.value
        }
        if (currentState.role == DeviceRole.PARENT && currentState.childId.isBlank()) {
            val errMsg = "Önce Karekod (+) ile bir çocuk cihazı bağlayın veya çocuk ekleyin."
            _state.update { it.copy(statusBanner = "⚠️ $errMsg") }
            return false to errMsg
        }

        val validation = EducationTaskValidation.normalizeAndValidate(config)
        if (!validation.ok) {
            _state.update { it.copy(statusBanner = "⚠️ ${validation.message}") }
            return false to validation.message
        }

        val clean = validation.normalized
        val successMsg = if (currentState.serverConnected) {
            "Görev kaydedildi ve çocuk cihazına tanımlandı"
        } else {
            "Görev yerel hafızaya kaydedildi; bağlanınca çocuk cihazına aktarılacak"
        }
        _state.update { st ->
            syncActiveIntoChildren(
                st.copy(
                    educationTask = clean,
                    statusBanner = "✅ $successMsg"
                )
            )
        }
        persistConfig(immediate = true)
        pushPolicyToChild()
        return true to successMsg
    }

    fun saveStudyModeSettings(
        studyEnabled: Boolean,
        taskConfig: EducationTaskConfig,
        endMessage: String
    ): Pair<Boolean, String> {
        var cur = _state.value
        if (cur.role == DeviceRole.PARENT && cur.childId.isBlank() && cur.children.isNotEmpty()) {
            selectChildProfile(cur.children.first().childId)
            cur = _state.value
        }
        if (cur.role == DeviceRole.PARENT && cur.childId.isBlank()) {
            val errMsg = "Önce bir çocuk profili seçin veya ekleyin."
            _state.update { it.copy(statusBanner = "⚠️ $errMsg") }
            return false to errMsg
        }
        val validation = EducationTaskValidation.normalizeAndValidate(taskConfig)
        if (!validation.ok) {
            _state.update { it.copy(statusBanner = "⚠️ ${validation.message}") }
            return false to validation.message
        }
        val cleanTask = validation.normalized.copy(
            studyRewardEntertainmentMinutes = taskConfig.studyRewardEntertainmentMinutes.coerceIn(0, 120),
            studyRewardSocialMinutes = taskConfig.studyRewardSocialMinutes.coerceIn(0, 120),
            studyRewardGameMinutes = taskConfig.studyRewardGameMinutes.coerceIn(0, 120),
            voiceEndMessageEnabled = taskConfig.voiceEndMessageEnabled
        )
        val cleanEndMsg = endMessage.trim().ifBlank { cur.countdownEndMessage.ifBlank { "Ekran molası zamanı" } }
        val okMsg = if (studyEnabled) {
            "Ders Modu kaydedildi ve çocuk cihazında başlatıldı"
        } else {
            "Ders Modu kapatıldı ve çocuk cihazı anında serbest bırakıldı"
        }
        val now = System.currentTimeMillis()
        val today = todayDateKey()
        _state.update { st ->
            syncActiveIntoChildren(
                st.copy(
                    studyModeActive = studyEnabled,
                    studyModeOverrideDateKey = if (studyEnabled) "" else today,
                    studyModeUpdatedAt = now,
                    activeSchoolRoutine = if (studyEnabled) st.activeSchoolRoutine else false,
                    eduRedirectGateActive = if (studyEnabled) st.eduRedirectGateActive else false,
                    webFilter = st.webFilter.copy(studyModeWhitelistOnly = studyEnabled),
                    educationTask = cleanTask,
                    countdownEndMessage = cleanEndMsg,
                    statusBanner = "✅ $okMsg"
                )
            )
        }
        if (!studyEnabled && _state.value.role == DeviceRole.CHILD) {
            OverlayLockManager.hideSmartAppWarning(appContext)
        }
        persistConfig(immediate = true)
        pushPolicyToChild()
        return true to okMsg
    }

    fun triggerEducationRedirectForChild(targetChildId: String = _state.value.childId) {
        val resolvedChild = targetChildId.ifBlank { _state.value.childId }
        if (resolvedChild.isBlank()) return
        if (_state.value.childId != resolvedChild) {
            selectChildProfile(resolvedChild)
        }
        val stNow = _state.value
        val nowTs = System.currentTimeMillis()
        if (stNow.role == DeviceRole.PARENT) {
            val targets = resolveTargetDevices(stNow, resolvedChild, stNow.selectedDeviceId).map { it.deviceId }
            targets.forEach { devId ->
                lwwTimestamps["$resolvedChild|$devId|LOCK_STATE"] = nowTs
                relayClient.sendJson(JSONObject().apply {
                    put("type", "COMMAND")
                    put("command", "START_EDU_REDIRECT")
                    put("targetChildId", resolvedChild)
                    put("targetDeviceId", devId)
                    put("childName", stNow.childName)
                    put("actorTitle", stNow.parentTitle)
                    put("updatedAt", nowTs)
                })
            }
        }
        _state.update { st ->
            val updatedChildren = st.children.map { cp ->
                if (cp.childId != resolvedChild) cp else cp.copy(
                    eduRedirectGateActive = true,
                    eduRedirectProgressSeconds = 0,
                    isDeviceLocked = false
                )
            }
            val next = if (st.childId == resolvedChild) {
                st.copy(
                    children = updatedChildren,
                    eduRedirectGateActive = true,
                    eduRedirectProgressSeconds = 0,
                    isDeviceLocked = false,
                    statusBanner = "🎓 Eğitim yönlendirmesi başlatıldı (${st.childName})"
                )
            } else {
                st.copy(children = updatedChildren, statusBanner = "🎓 Eğitim yönlendirmesi başlatıldı")
            }
            syncActiveIntoChildren(next)
        }
        persistConfig()
    }

    fun approveEducationTaskForChild(targetChildId: String = _state.value.childId) {
        val current = _state.value
        val resolvedChild = targetChildId.ifBlank { current.childId }
        if (resolvedChild.isBlank()) return
        if (current.childId != resolvedChild) {
            selectChildProfile(resolvedChild)
        }
        val stNow = _state.value
        val nowTs = System.currentTimeMillis()
        val today = todayDateKey()
        if (stNow.role == DeviceRole.PARENT) {
            val targets = resolveTargetDevices(stNow, resolvedChild, stNow.selectedDeviceId).map { it.deviceId }
            targets.forEach { devId ->
                lwwTimestamps["$resolvedChild|$devId|LOCK_STATE"] = nowTs
                relayClient.sendJson(JSONObject().apply {
                    put("type", "COMMAND")
                    put("command", "APPROVE_EDU_TASK")
                    put("targetChildId", resolvedChild)
                    put("targetDeviceId", devId)
                    put("childName", stNow.childName)
                    put("actorTitle", stNow.parentTitle)
                    put("updatedAt", nowTs)
                })
            }
        }
        _state.update { st ->
            val updatedChildren = st.children.map { cp ->
                if (cp.childId != resolvedChild) cp else cp.copy(
                    eduRedirectGateActive = false,
                    eduRedirectProgressSeconds = 0,
                    eduRedirectCompletedDateKey = today,
                    physicalTaskCompletedRequested = false,
                    isDeviceLocked = false,
                    lockReason = "",
                    devices = cp.devices.map { d -> d.copy(isLocked = false) }
                )
            }
            val next = if (st.childId == resolvedChild) {
                st.copy(
                    children = updatedChildren,
                    eduRedirectGateActive = false,
                    eduRedirectProgressSeconds = 0,
                    eduRedirectCompletedDateKey = today,
                    physicalTaskCompletedRequested = false,
                    isDeviceLocked = false,
                    lockReason = "",
                    childDevices = st.childDevices.map { d -> d.copy(isLocked = false) },
                    statusBanner = "✅ Görev onaylandı! ${st.childName} normal kullanımına dönebilir."
                )
            } else {
                st.copy(children = updatedChildren, statusBanner = "✅ Görev onaylandı!")
            }
            syncActiveIntoChildren(next)
        }
        persistConfig()
    }

    fun requestPhysicalTaskApproval() {
        val st = _state.value
        val taskLabel = st.educationTask.physicalTaskTitle.ifBlank { "Eğitim / Aile İçi Görev" }
        _state.update {
            syncActiveIntoChildren(
                it.copy(
                    physicalTaskCompletedRequested = true,
                    statusBanner = "Görev tamamlama bildirimi velinize gönderildi!"
                )
            )
        }
        if (st.role == DeviceRole.CHILD) {
            relayClient.sendJson(JSONObject().apply {
                put("type", "PHYSICAL_TASK_REQUEST")
                put("childId", st.childId)
                put("childName", st.childName)
                put("taskTitle", taskLabel)
                put("timestamp", System.currentTimeMillis())
            })
            sendChildSnapshot(force = true)
        }
        persistConfig()
    }

    fun isEducationWhitelistedPackage(packageName: String): Boolean {
        if (isEssentialSystemPackage(packageName)) return true
        val st = _state.value
        val task = st.educationTask
        if (packageName in task.allowedEduPackages) return true
        val presetPkgs = STANDARD_EDU_PLATFORMS
            .filter { it.id in task.selectedPlatformIds }
            .flatMap { it.knownPackages }
        if (packageName in presetPkgs) return true
        return st.appRules.any { it.packageName == packageName && it.category == AppCategory.EDUCATION && packageName in task.allowedEduPackages }
    }

    /**
     * Okul / Ders saatinde yalnızca beyaz listedeki eğitim uygulamalarına
     * (MEBİ, EBA, Derslig, Okulistik, Morpa Kampüs, sözlük/hesap makinesi ve velinin izin verdiği eğitim uygulamaları)
     * izin verir; sosyal medya, video/eğlence ve oyunları engeller.
     */
    fun isSchoolAllowedPackage(packageName: String): Boolean {
        if (packageName.isBlank()) return false
        if (isEssentialSystemPackage(packageName) || packageName == appContext.packageName) return true
        if (isEducationWhitelistedPackage(packageName)) return true

        val lower = packageName.lowercase()
        val builtInEduTokens = listOf(
            "mebi", "tr.gov.eba", "derslig", "okulistik", "morpa",
            "khanacademy", "duolingo", "vitaminegitim", "vitamin",
            "sozluk", "tdk", "dictionary", "calculator", "hesapmakinesi",
            "popupcalculator", "android.calculator"
        )
        if (builtInEduTokens.any { lower.contains(it) }) return true

        val rule = _state.value.appRules.find { it.packageName == packageName }
        return rule != null && !rule.isBlocked && rule.category == AppCategory.EDUCATION
    }

    fun recordEduRedirectSecondTick(seconds: Int = 1, sourceTitle: String = "Eğitim Platformu") {
        if (seconds <= 0) return
        val st = _state.value
        if (!st.eduRedirectGateActive) return
        val targetSec = (st.educationTask.requiredEduMinutes.coerceAtLeast(5)) * 60
        var justCompleted = false
        val today = todayDateKey()
        var currentProgressSec = 0
        _state.update { s ->
            val nextProg = (s.eduRedirectProgressSeconds + seconds).coerceAtLeast(0)
            currentProgressSec = nextProg
            if (nextProg >= targetSec) {
                justCompleted = true
                syncActiveIntoChildren(
                    s.copy(
                        eduRedirectGateActive = false,
                        eduRedirectProgressSeconds = targetSec,
                        eduRedirectCompletedDateKey = today,
                        physicalTaskCompletedRequested = false,
                        isDeviceLocked = false,
                        lockReason = "",
                        totalStars = s.totalStars + 10,
                        bonusMinutesToday = s.bonusMinutesToday + 15,
                        latestCoachMessage = "Tebrikler! ${s.educationTask.requiredEduMinutes} dakikalık $sourceTitle görevini tamamladın; ekranın açıldı!",
                        statusBanner = "🎉 ${s.educationTask.requiredEduMinutes} dk eğitim görevi tamamlandı! Normal ekran açıldı (+15 dk, +10 ⭐)"
                    )
                )
            } else {
                syncActiveIntoChildren(s.copy(eduRedirectProgressSeconds = nextProg))
            }
        }
        if (justCompleted) {
            OverlayLockManager.hide(appContext)
            OverlayLockManager.hideSmartAppWarning(appContext)
            GuardianVoiceService.speakAnnouncement(
                appContext,
                "Tebrikler! Otuz dakikalık eğitim görevini tamamladın. Normal ekranın açıldı."
            )
            appendActivityLog(
                type = ActivityType.SYSTEM,
                title = "30 Dk Eğitim Görevi Tamamlandı",
                detail = "$sourceTitle üzerinde kesintisiz çalışma doğrulandı, kilit kaldırıldı.",
                riskLevel = RiskLevel.SAFE
            )
            persistConfig()
            sendChildSnapshot(force = true)
        } else if (currentProgressSec % 15 == 0) {
            persistConfig()
            sendChildSnapshot()
        }
    }

    fun isTamperProtectedNow(): Boolean {
        val s = _state.value
        val sealed = readSealedDeviceRole()
        if (sealed == DeviceRole.PARENT) return false
        val corePermActive = s.initialSetupPermissionsCompleted || run {
            val perms = PermissionHelper.collectSummary(appContext)
            perms.deviceAdminEnabled || perms.accessibilityEnabled
        }
        return s.role == DeviceRole.CHILD &&
            s.childActivated &&
            !isOtaInstallBypassActive() &&
            !s.pendingPermissionWizard &&
            corePermActive &&
            s.tamperProtectionEnabled &&
            System.currentTimeMillis() > s.tamperBypassUntilMs
    }

    fun unlockTamperWithPin(enteredPin: String): Boolean {
        val cleanEntered = enteredPin.trim()
        if (cleanEntered.isBlank()) return false
        val stNow = _state.value
        val localPin = stNow.parentPin.trim().ifBlank { "1234" }
        val persistentPin = runCatching { identityPrefs.getString("persistent_parent_pin", "")?.trim().orEmpty() }.getOrDefault("")
        val emergencyCode = computeEmergencyRecoveryCode(stNow.familyCode)
        val matched = cleanEntered == localPin ||
            (persistentPin.isNotBlank() && cleanEntered == persistentPin) ||
            cleanEntered == emergencyCode
        if (!matched) return false
        _state.update {
            it.copy(
                tamperBypassUntilMs = System.currentTimeMillis() + 2 * 60_000L,
                statusBanner = "Veli PIN onaylandı: 2 dakika bakım/kaldırma izni verildi"
            )
        }
        OverlayLockManager.hide(appContext)
        return true
    }

    /**
     * Kilit perdesinde Veli PIN veya Çevrimdışı Kurtarma Kodu girildiğinde kilidi sunucuya ihtiyaç
     * duymadan 1 sn içinde açar ve geri sayım/zamanlayıcı kaynaklı tekrar kilitlemeyi sıfırlar.
     */
    fun unlockByParentPin(enteredPin: String): Boolean {
        val cleanEntered = enteredPin.trim()
        if (cleanEntered.isBlank()) return false
        val stNow = _state.value
        val localPin = stNow.parentPin.trim().ifBlank { "1234" }
        val persistentPin = runCatching { identityPrefs.getString("persistent_parent_pin", "")?.trim().orEmpty() }.getOrDefault("")
        val emergencyCode = computeEmergencyRecoveryCode(stNow.familyCode)
        val matched = cleanEntered == localPin ||
            (persistentPin.isNotBlank() && cleanEntered == persistentPin) ||
            cleanEntered == emergencyCode
        if (!matched) return false

        lastUsageSecondStampMs = 0L
        lastUsageElapsedStampMs = 0L
        _state.update { st ->
            val unlockedDevs = st.childDevices.map { d ->
                if (st.childId.isBlank() || d.childId == st.childId) {
                    d.copy(
                        isLocked = false,
                        isManualUnlocked = false,
                        isProtectionActive = true,
                        countdownEndMs = 0L,
                        countdownElapsedDeadlineMs = 0L
                    )
                } else d
            }
            val updatedChildren = st.children.map { cp ->
                if (cp.childId != st.childId) cp else cp.copy(
                    isDeviceLocked = false,
                    lockReason = "",
                    autoLockSuppressed = true,
                    isManualUnlocked = false,
                    isProtectionActive = true,
                    devices = cp.devices.map { d ->
                        d.copy(
                            isLocked = false,
                            isManualUnlocked = false,
                            isProtectionActive = true,
                            countdownEndMs = 0L,
                            countdownElapsedDeadlineMs = 0L
                        )
                    }
                )
            }
            syncActiveIntoChildren(
                st.copy(
                    isDeviceLocked = false,
                    lockReason = "",
                    autoLockSuppressed = true,
                    isManualUnlocked = false,
                    isProtectionActive = true,
                    maarifGateRequired = false,
                    eduRedirectGateActive = false,
                    returnHomeNonce = if (st.role == DeviceRole.CHILD) System.nanoTime() else st.returnHomeNonce,
                    countdownEndMs = 0L,
                    countdownElapsedDeadlineMs = 0L,
                    countdownRemainingSeconds = 0,
                    tamperBypassUntilMs = System.currentTimeMillis() + 5 * 60_000L,
                    childDevices = unlockedDevs,
                    children = updatedChildren,
                    statusBanner = "Veli PIN doğrulandı: Ekran kilidi açıldı"
                )
            )
        }
        OverlayLockManager.hide(appContext)
        OverlayLockManager.hideSmartAppWarning(appContext)
        OverlayLockManager.hideCountdownPill(appContext)
        runCatching { persistConfig(immediate = true) }
        runCatching { syncVpnLifecycle() }
        runCatching { sendChildSnapshot(force = true) }
        return true
    }

    fun grantTemporaryMaintenanceFromParent() {
        val s = _state.value
        if (s.role == DeviceRole.PARENT) {
            // v3.3.0: Bileşik hedef — odak cihaz tek tek; "ALL"/boş hedef sunucuda elenir.
            val targetDev = resolveActiveDevice(s, s.selectedDeviceId)
            if (targetDev != null) {
                relayClient.sendJson(JSONObject().apply {
                    put("type", "COMMAND")
                    put("command", "ALLOW_MAINTENANCE")
                    put("targetChildId", s.childId)
                    put("targetDeviceId", targetDev.deviceId)
                    put("durationMs", 120_000L)
                })
            }
        } else {
            _state.update { it.copy(tamperBypassUntilMs = System.currentTimeMillis() + 120_000L) }
        }
        _state.update {
            it.copy(statusBanner = "Seçili cihazda 2 dakikalık veli bakım/kaldırma izni açıldı")
        }
    }

    fun reportTamperAttempt(detail: String) {
        val alert = RiskAlert(
            id = UUID.randomUUID().toString().take(8),
            timestamp = System.currentTimeMillis(),
            severity = AlertSeverity.CRITICAL,
            category = "Kaldırma / Pasif Etme Girişimi",
            sourceApp = _state.value.thisDeviceName,
            title = "Koruma Kapatma Girişimi Engellendi!",
            detail = detail,
            matchedKeywords = listOf("Kaldırma Koruması")
        )
        addRiskAlert(alert)
        if (_state.value.role == DeviceRole.CHILD) {
            relayClient.sendJson(alertToJson(alert))
        }
    }

    fun resetSetupWithPin(enteredPin: String): Boolean {
        val s = _state.value
        if (s.role == DeviceRole.CHILD && enteredPin != s.parentPin) return false
        resetSetup()
        return true
    }

    fun resetSetup() {
        relayClient.disconnect()
        sealDeviceRole(DeviceRole.UNSET)
        OverlayLockManager.hide(appContext)
        speechCoach.stop()
        appContext.stopService(Intent(appContext, GuardianMonitorService::class.java))
        GuardianVpnService.stop(appContext)
        appContext.stopService(Intent(appContext, GuardianVpnService::class.java))
        lastSnapshotDigest = ""
        lastSnapshotSentMs = 0L
        lwwTimestamps.clear()
        _state.update { it.copy(role = DeviceRole.UNSET, childActivated = false) }
        persistConfig(immediate = true)
    }

    fun connectRelay() {
        val s = _state.value
        if (s.role == DeviceRole.UNSET) return
        val normalizedUrl = QrHelper.normalizeWsUrl(s.serverUrl)
        if (normalizedUrl != s.serverUrl) {
            _state.update { it.copy(serverUrl = normalizedUrl) }
            persistConfig()
        }
        val deviceName = s.thisDeviceName.ifBlank {
            if (s.role == DeviceRole.PARENT) "${s.parentTitle} (${Build.MODEL})" else "Çocuk (${Build.MODEL})"
        }
        relayClient.connect(
            url = normalizedUrl,
            role = s.role,
            familyCode = s.familyCode,
            deviceId = s.thisDeviceId,
            childId = s.childId,
            deviceName = deviceName,
            parentTitle = s.parentTitle,
            contactIdentity = s.parentContact,
            childName = s.childName,
            gradeLevel = s.gradeLevel
        )
    }

    fun sendVoiceAudio(pcmBytes: ByteArray) {
        relayClient.sendBinaryAudio(pcmBytes)
    }

    // --- Veli Kontrolleri ---

    fun toggleDeviceLockForDevice(
        targetDeviceId: String,
        lock: Boolean,
        reason: String = "Veli tarafından kilitlendi",
        turnOffScreen: Boolean = false
    ) {
        val current = _state.value
        val nowTs = System.currentTimeMillis()
        // v3.3.0: Bileşik hedef — "ALL" yayını yok; hedef cihaz tek tek gönderilir.
        val targets = if (current.role == DeviceRole.CHILD) {
            listOf(current.thisDeviceId)
        } else {
            resolveTargetDevices(current, current.childId, targetDeviceId).map { it.deviceId }
        }
        if (current.role == DeviceRole.PARENT) {
            targets.forEach { devId ->
                val cmdName = if (lock) "LOCK_DEVICE" else "UNLOCK_DEVICE"
                lwwTimestamps["${current.childId}|$devId|LOCK_STATE"] = nowTs
                relayClient.sendJson(JSONObject().apply {
                    put("type", "COMMAND")
                    put("command", cmdName)
                    put("targetChildId", current.childId)
                    put("targetDeviceId", devId)
                    put("childName", current.childName)
                    put("actorTitle", current.parentTitle)
                    put("updatedAt", nowTs)
                    put("reason", reason)
                    put("turnOffScreen", turnOffScreen)
                })
            }
        }

        _state.update { st ->
            val isChildRole = st.role == DeviceRole.CHILD
            val actor = if (!isChildRole) st.parentTitle.ifBlank { "Veli" } else st.activeActionBy
            var next = st
            targets.forEach { devId ->
                next = updateDeviceInChildren(next, next.childId, devId) { d ->
                    d.copy(
                        isLocked = lock,
                        isManualUnlocked = false,
                        isProtectionActive = true,
                        countdownEndMs = if (!lock) 0L else d.countdownEndMs,
                        countdownElapsedDeadlineMs = if (!lock) 0L else d.countdownElapsedDeadlineMs,
                        lastActionBy = actor
                    )
                }
            }
            val affectsLocal = isChildRole || targets.any { devId ->
                resolveActiveDevice(st, devId)?.deviceId == devId
            }
            val banner = if (lock) "Ekran kilitlendi: $reason" else "Ekran kilidi açıldı (Koruma aktif)"
            val focusedNext = if (isChildRole || affectsLocal) {
                next.copy(
                    isDeviceLocked = if (affectsLocal) lock else st.isDeviceLocked,
                    lockReason = if (lock && affectsLocal) reason else if (affectsLocal) "" else st.lockReason,
                    autoLockSuppressed = if (affectsLocal) !lock else st.autoLockSuppressed,
                    isManualUnlocked = if (affectsLocal) false else st.isManualUnlocked,
                    isProtectionActive = if (affectsLocal) true else st.isProtectionActive,
                    countdownEndMs = if (!lock && affectsLocal) 0L else st.countdownEndMs,
                    countdownElapsedDeadlineMs = if (!lock && affectsLocal) 0L else st.countdownElapsedDeadlineMs,
                    countdownRemainingSeconds = if (!lock && affectsLocal) 0 else st.countdownRemainingSeconds,
                    maarifGateRequired = if (!lock && affectsLocal) false else st.maarifGateRequired,
                    eduRedirectGateActive = if (!lock && affectsLocal) false else st.eduRedirectGateActive,
                    returnHomeNonce = if (!lock && isChildRole) System.nanoTime() else st.returnHomeNonce,
                    activeActionBy = if (affectsLocal) actor else st.activeActionBy,
                    statusBanner = banner
                )
            } else {
                next.copy(statusBanner = banner)
            }
            syncActiveIntoChildren(syncFocusedChildDevices(focusedNext))
        }
        appendActivityLog(
            type = ActivityType.SYSTEM,
            title = if (lock) "Cihaz Kilitlendi" else "Cihaz Kilidi Açıldı",
            detail = reason,
            riskLevel = RiskLevel.SAFE
        )
        persistConfig()

        if (current.role == DeviceRole.CHILD) {
            if (lock) {
                OverlayLockManager.showLock(appContext, reason)
                if (turnOffScreen) {
                    tryDeviceAdminLockNow()
                }
            } else {
                OverlayLockManager.hide(appContext)
                OverlayLockManager.hideSmartAppWarning(appContext)
                OverlayLockManager.hideCountdownPill(appContext)
            }
            syncVpnLifecycle()
        }
    }

    fun toggleDeviceLock(lock: Boolean, reason: String = "Veli tarafından kilitlendi", turnOffScreen: Boolean = false) {
        toggleDeviceLockForDevice(_state.value.selectedDeviceId, lock, reason, turnOffScreen)
    }

    /** Kids360 Ana Ekran kartından doğrudan çocuk seçip +5 dk veya işlem uygulama yardımcıları. */
    fun addMinutesQuickForChild(targetChildId: String, minutes: Int = 5) {
        if (_state.value.childId != targetChildId) {
            selectChildProfile(targetChildId)
        }
        adjustChildScreenMinutes(minutes)
    }

    fun toggleLockForChild(targetChildId: String, lock: Boolean) {
        val current = _state.value
        if (current.children.none { it.childId == targetChildId } && current.childId != targetChildId) return
        if (current.childId != targetChildId) selectChildProfile(targetChildId)

        val selected = _state.value
        val targetDevices = devicePoolForChild(selected, targetChildId)
        if (targetDevices.isEmpty()) {
            toggleDeviceLock(lock)
        } else {
            targetDevices.forEach { device ->
                toggleDeviceLockForDevice(device.deviceId, lock)
            }
        }
    }

    fun lockAllFamilyDevices(reason: String = "Tüm aile cihazları veli tarafından kilitlendi") {
        val s = _state.value
        if (s.role != DeviceRole.PARENT) return
        val prevChildId = s.childId
        val nowTs = System.currentTimeMillis()
        s.children.forEach { cp ->
            val pool = cp.devices.ifEmpty {
                listOf(ChildDeviceInfo(deviceId = "ALL", childId = cp.childId, deviceName = cp.name))
            }
            pool.forEach { dev ->
                lwwTimestamps["${cp.childId}|${dev.deviceId}|LOCK_STATE"] = nowTs
                relayClient.sendJson(JSONObject().apply {
                    put("type", "COMMAND")
                    put("command", "LOCK_DEVICE")
                    put("targetChildId", cp.childId)
                    put("targetDeviceId", dev.deviceId)
                    put("childName", cp.name)
                    put("actorTitle", s.parentTitle)
                    put("updatedAt", nowTs)
                    put("reason", reason)
                    put("turnOffScreen", false)
                })
            }
        }
        _state.update { st ->
            val lockedChildren = st.children.map { cp ->
                cp.copy(
                    isDeviceLocked = true,
                    lockReason = reason,
                    isManualUnlocked = false,
                    isProtectionActive = true,
                    devices = cp.devices.map { it.copy(isLocked = true, isManualUnlocked = false, isProtectionActive = true) }
                )
            }
            val next = st.copy(
                children = lockedChildren,
                isDeviceLocked = true,
                lockReason = reason,
                isManualUnlocked = false,
                isProtectionActive = true,
                statusBanner = "🔒 Ailedeki tüm çocuk cihazları kilitlendi"
            )
            val active = lockedChildren.find { it.childId == prevChildId } ?: lockedChildren.firstOrNull()
            if (active != null) applyProfileToState(next, active) else next
        }
        persistConfig(immediate = true)
    }

    fun setAutoBlockNewApps(enabled: Boolean) {
        _state.update { st ->
            syncActiveIntoChildren(
                st.copy(
                    autoBlockNewApps = enabled,
                    statusBanner = if (enabled) "🛡️ Yeni kurulan uygulamalar otomatik engellenecek" else "Yeni kurulan uygulamalar otomatik engelleme kapalı"
                )
            )
        }
        persistConfig(immediate = true)
        if (_state.value.role == DeviceRole.CHILD) sendChildSnapshot(force = true) else pushPolicyToChild()
    }

    fun setAudioDangerSensitivity(childId: String, sensitivity: AudioDangerSensitivity) {
        val now = System.currentTimeMillis()
        _state.update { st ->
            val targetId = childId.ifBlank { st.childId }
            val updatedChildren = st.children.map { cp ->
                if (cp.childId == targetId) {
                    cp.copy(audioDangerSensitivity = sensitivity, audioDangerUpdatedAt = now)
                } else cp
            }
            val withChildren = st.copy(children = updatedChildren)
            if (targetId == st.childId || st.childId.isBlank()) {
                syncActiveIntoChildren(
                    withChildren.copy(
                        audioDangerSensitivity = sensitivity,
                        audioDangerUpdatedAt = now,
                        statusBanner = "🎙️ Tehlikeli ses algılama: ${sensitivity.label}"
                    )
                )
            } else {
                withChildren.copy(statusBanner = "🎙️ Tehlikeli ses algılama: ${sensitivity.label}")
            }
        }
        persistConfig(immediate = true)
        if (_state.value.role == DeviceRole.PARENT) {
            pushPolicyToChild()
        } else {
            AudioDangerMonitorService.syncState(appContext, _state.value)
        }
    }

    fun setAllAppsBlocked(blocked: Boolean): Pair<Boolean, String> {
        val cur = _state.value
        val activeDev = resolveActiveDevice(cur)
        _state.update { st ->
            val updatedRules = st.appRules.map { rule -> rule.copy(isBlocked = blocked) }
            val withDevice = if (activeDev != null && st.childId.isNotBlank()) {
                updateDeviceInChildren(st, st.childId, activeDev.deviceId) { d ->
                    d.copy(appRules = updatedRules)
                }
            } else st
            syncActiveIntoChildren(
                withDevice.copy(
                    appRules = updatedRules,
                    statusBanner = if (blocked) "🔒 Tüm uygulamalar kilitlendi" else "🔓 Tüm uygulamalar kullanıma açıldı"
                )
            )
        }
        persistConfig(immediate = true)
        if (_state.value.role == DeviceRole.CHILD) {
            sendChildSnapshot(force = true)
        } else {
            pushPolicyToChild(activeDev?.deviceId)
        }
        val msg = if (blocked) "Tüm uygulamalar kapatıldı ve cihaza gönderildi" else "Tüm uygulamalar açıldı ve cihaza gönderildi"
        return true to msg
    }

    fun blockAllNonEducationalApps(): Pair<Boolean, String> {
        val activeDev = resolveActiveDevice(_state.value)
        _state.update { st ->
            val updatedRules = st.appRules.map { rule ->
                if (rule.category == AppCategory.EDUCATION) rule else rule.copy(isBlocked = true)
            }
            val withDevice = if (activeDev != null && st.childId.isNotBlank()) {
                updateDeviceInChildren(st, st.childId, activeDev.deviceId) { d ->
                    d.copy(appRules = updatedRules)
                }
            } else st
            syncActiveIntoChildren(
                withDevice.copy(
                    appRules = updatedRules,
                    statusBanner = "🔒 Eğitim dışındaki tüm uygulamalar kilitlendi"
                )
            )
        }
        persistConfig(immediate = true)
        if (_state.value.role == DeviceRole.CHILD) {
            sendChildSnapshot(force = true)
        } else {
            pushPolicyToChild(activeDev?.deviceId)
        }
        return true to "Eğitim dışındaki tüm uygulamalar kilitlendi ve cihaza gönderildi"
    }

    fun commitAppChangesToChild(): Pair<Boolean, String> {
        persistConfig(immediate = true)
        val activeDev = resolveActiveDevice(_state.value)
        if (_state.value.role == DeviceRole.CHILD) {
            sendChildSnapshot(force = true)
        } else {
            pushPolicyToChild(activeDev?.deviceId)
        }
        val msg = "Uygulama izinleri kaydedildi ve çocuk cihazına gönderildi"
        _state.update { it.copy(statusBanner = "✅ $msg") }
        return true to msg
    }

    fun startVoiceOrSignalForChild(targetChildId: String, loudSignal: Boolean) {
        if (_state.value.childId != targetChildId) {
            selectChildProfile(targetChildId)
        }
        if (loudSignal) {
            sendLoudSignal()
        } else {
            if (_state.value.voiceState.active) stopVoiceCall() else startParentVoiceCall()
        }
    }

    fun adjustChildScreenMinutesForDevice(targetDeviceId: String, deltaMinutes: Int) {
        val s = _state.value
        val nowTs = System.currentTimeMillis()
        if (s.role == DeviceRole.PARENT && s.childId.isBlank()) return
        // v3.3.0: Bileşik hedef — gönderim hedef cihazla sınırlıdır (yayın yok).
        val targets = if (s.role == DeviceRole.CHILD) {
            listOf(s.thisDeviceId)
        } else {
            resolveTargetDevices(s, s.childId, targetDeviceId).map { it.deviceId }
        }
        val activeTargetDev = resolveActiveDevice(s, targetDeviceId)
        val forCountdown = (activeTargetDev?.countdownEndMs ?: s.countdownEndMs) > 0L
        if (s.role == DeviceRole.PARENT) {
            targets.forEach { devId ->
                lwwTimestamps["${s.childId}|$devId|ADJUST_MINUTES"] = nowTs
                relayClient.sendJson(JSONObject().apply {
                    put("type", "COMMAND")
                    put("command", "ADJUST_MINUTES")
                    put("targetChildId", s.childId)
                    put("targetDeviceId", devId)
                    put("childName", s.childName)
                    put("actorTitle", s.parentTitle)
                    put("updatedAt", nowTs)
                    put("deltaMinutes", deltaMinutes)
                    put("forCountdown", forCountdown)
                })
            }
        }
        val affectsLocal = s.role == DeviceRole.CHILD || targets.any { devId -> resolveActiveDevice(s, devId)?.deviceId == devId }
        applyMinuteAdjustmentLocally(
            deltaMinutes = deltaMinutes,
            targetChildId = s.childId,
            targetDeviceIds = targets,
            affectsLocal = affectsLocal
        )
    }

    fun adjustChildScreenMinutes(deltaMinutes: Int) {
        adjustChildScreenMinutesForDevice(_state.value.selectedDeviceId, deltaMinutes)
    }

    private fun applyMinuteAdjustmentLocally(
        deltaMinutes: Int,
        targetChildId: String = _state.value.childId,
        targetDeviceIds: List<String> = listOf(_state.value.thisDeviceId),
        affectsLocal: Boolean = true
    ) {
        val now = System.currentTimeMillis()
        var expiredCountdownOnChild = false
        _state.update { state ->
            val effectiveChildId = targetChildId.ifBlank { state.childId }
            var next = state
            next = next.copy(
                children = next.children.map { cp ->
                    if (cp.childId == effectiveChildId) {
                        val nb = cp.bonusMinutesToday + deltaMinutes
                        cp.copy(bonusMinutesToday = nb)
                    } else cp
                }
            )
            targetDeviceIds.forEach { devId ->
                next = updateDeviceInChildren(next, effectiveChildId, devId) { d ->
                    if (d.countdownEndMs > 0L) {
                        val newEnd = d.countdownEndMs + deltaMinutes * 60_000L
                        val remSec = ((newEnd - now) / 1000L).toInt().coerceAtLeast(0)
                        val newElapsed = if (remSec > 0) MonotonicClock.elapsedRealtimeMs() + remSec * 1000L else 0L
                        if (remSec <= 0) {
                            d.copy(countdownEndMs = 0L, countdownElapsedDeadlineMs = 0L, remainingSecondsToday = 0, isLocked = true, isProtectionActive = true, isManualUnlocked = false)
                        } else {
                            d.copy(countdownEndMs = newEnd, countdownElapsedDeadlineMs = newElapsed, remainingSecondsToday = remSec, isLocked = if (deltaMinutes > 0) false else d.isLocked)
                        }
                    } else {
                        val cp = next.children.find { it.childId == effectiveChildId }
                        val limitMin = cp?.dailyLimitMinutes ?: next.dailyLimitMinutes
                        val bonusMin = cp?.bonusMinutesToday ?: (next.bonusMinutesToday + deltaMinutes)
                        val usedMin = d.usedMinutesToday
                        val maxSec = ((limitMin + bonusMin) - usedMin).coerceAtLeast(0) * 60
                        val curSec = if (d.remainingSecondsToday >= 0) d.remainingSecondsToday else maxSec
                        val remSec = (curSec + deltaMinutes * 60).coerceIn(0, maxSec)
                        val lockNow = remSec <= 0 && d.isProtectionActive && !d.isManualUnlocked
                        d.copy(
                            remainingSecondsToday = remSec,
                            isLocked = if (deltaMinutes > 0 && remSec > 0) false else lockNow
                        )
                    }
                }
            }

            if (affectsLocal) {
                if (next.countdownEndMs > 0L) {
                    val newEnd = next.countdownEndMs + deltaMinutes * 60_000L
                    val remSec = ((newEnd - now) / 1000L).toInt()
                    if (remSec <= 0) {
                        if (next.role == DeviceRole.CHILD) expiredCountdownOnChild = true
                        next = next.copy(
                            countdownEndMs = 0L,
                            countdownElapsedDeadlineMs = 0L,
                            countdownRemainingSeconds = 0,
                            remainingSecondsToday = 0,
                            isDeviceLocked = next.isProtectionActive && !next.isManualUnlocked,
                            lockReason = "Ekran süresi doldu",
                            statusBanner = "$deltaMinutes dk düşüldü: süre doldu"
                        )
                    } else {
                        val unlockedByBonus = deltaMinutes > 0 && next.isDeviceLocked
                        val newElapsed = MonotonicClock.elapsedRealtimeMs() + remSec * 1000L
                        next = next.copy(
                            countdownEndMs = newEnd,
                            countdownElapsedDeadlineMs = newElapsed,
                            countdownRemainingSeconds = remSec,
                            remainingSecondsToday = remSec,
                            isDeviceLocked = if (unlockedByBonus) false else next.isDeviceLocked,
                            lockReason = if (unlockedByBonus) "" else next.lockReason,
                            statusBanner = if (deltaMinutes >= 0) "+$deltaMinutes dk eklendi" else "$deltaMinutes dk düşüldü"
                        )
                    }
                } else {
                    val newBonus = next.bonusMinutesToday + deltaMinutes
                    val newParentBonus = next.parentBonusMinutesToday + deltaMinutes
                    val baseSec = (((next.dailyLimitMinutes + newBonus) - next.usedMinutesToday).coerceAtLeast(0)) * 60
                    val elapsedSec = if (next.role == DeviceRole.CHILD && lastUsageSecondStampMs > 0L) {
                        ((now - lastUsageSecondStampMs) / 1000L).toInt().coerceIn(0, 59)
                    } else 0
                    val newLiveSec = if (deltaMinutes < 0) {
                        val curBase = if (next.remainingSecondsToday >= 0) next.remainingSecondsToday else baseSec
                        (curBase + deltaMinutes * 60).coerceIn(0, baseSec)
                    } else {
                        (baseSec - elapsedSec).coerceAtLeast(0)
                    }
                    val shouldClearLock = deltaMinutes > 0 && next.isDeviceLocked && newLiveSec > 0
                    val shouldLockNow = deltaMinutes < 0 && newLiveSec <= 0 && next.isProtectionActive && !next.isManualUnlocked
                    next = next.copy(
                        bonusMinutesToday = newBonus,
                        parentBonusMinutesToday = newParentBonus,
                        remainingSecondsToday = newLiveSec,
                        isDeviceLocked = when {
                            shouldClearLock -> false
                            shouldLockNow -> true
                            else -> next.isDeviceLocked
                        },
                        lockReason = if (shouldClearLock) "" else if (shouldLockNow) next.countdownEndMessage.ifBlank { "Günlük ekran süresi doldu" } else next.lockReason,
                        autoLockSuppressed = if (shouldClearLock) true else if (shouldLockNow) false else next.autoLockSuppressed,
                        statusBanner = if (deltaMinutes >= 0) "+$deltaMinutes dk ekran süresi eklendi" else "$deltaMinutes dk ekran süresi düşüldü"
                    )
                }
            }
            syncActiveIntoChildren(syncFocusedChildDevices(next))
        }
        val after = _state.value
        if (after.role == DeviceRole.CHILD) {
            if (expiredCountdownOnChild) {
                onCountdownExpired()
                return
            }
            if (!after.isDeviceLocked) {
                OverlayLockManager.hide(appContext)
            } else {
                OverlayLockManager.hideCountdownPill(appContext)
                OverlayLockManager.showLock(appContext, after.lockReason.ifBlank { "Günlük ekran süresi doldu" })
            }
            sendChildSnapshot()
        }
        persistConfig()
    }

    fun adjustChildStars(deltaStars: Int, note: String = "", targetDeviceId: String? = null) {
        val s = _state.value
        if (s.role == DeviceRole.PARENT && s.childId.isBlank()) return
        val resolvedNote = note.ifBlank {
            if (deltaStars >= 0) "Veli Puan Ödülü" else "Veli Puan Düşümü"
        }
        // v3.3.0: Bileşik hedef — gönderim odak cihazla sınırlıdır (yayın yok).
        val targets = if (s.role == DeviceRole.CHILD) {
            listOf(s.thisDeviceId)
        } else {
            resolveTargetDevices(s, s.childId, targetDeviceId ?: s.selectedDeviceId).map { it.deviceId }
        }
        if (s.role == DeviceRole.PARENT) {
            targets.forEach { devId ->
                relayClient.sendJson(JSONObject().apply {
                    put("type", "COMMAND")
                    put("command", "ADJUST_STARS")
                    put("targetChildId", s.childId)
                    put("targetDeviceId", devId)
                    put("deltaStars", deltaStars)
                    put("note", resolvedNote)
                })
            }
        }
        val affectsLocal = targets.any { devId -> resolveActiveDevice(s, devId)?.deviceId == devId }
        if (s.role == DeviceRole.CHILD || affectsLocal) {
            applyStarAdjustmentLocally(deltaStars, resolvedNote)
        }
    }

    private fun applyStarAdjustmentLocally(deltaStars: Int, note: String) {
        _state.update { state ->
            val nextStars = (state.totalStars + deltaStars).coerceAtLeast(0)
            val ev = HabitEvent(
                id = UUID.randomUUID().toString().take(8),
                timestamp = System.currentTimeMillis(),
                category = if (deltaStars >= 0) "Puan Ödülü" else "Puan Düşümü",
                title = "${if (deltaStars >= 0) "+$deltaStars" else "$deltaStars"} ⭐ ($note)",
                coachFeedback = if (deltaStars >= 0) "Güzel davranışın için +$deltaStars puan kazandın!" else "Veli tarafından $deltaStars puan düşüldü ($note).",
                minutesDelta = 0,
                isPositive = deltaStars >= 0
            )
            syncActiveIntoChildren(
                state.copy(
                    totalStars = nextStars,
                    habitEvents = (listOf(ev) + state.habitEvents).take(40),
                    statusBanner = "$note: ${if (deltaStars >= 0) "+$deltaStars" else "$deltaStars"} ⭐"
                )
            )
        }
        appendActivityLog(
            type = ActivityType.SYSTEM,
            title = if (deltaStars >= 0) "Puan Eklendi (+$deltaStars ⭐)" else "Puan Düşüldü ($deltaStars ⭐)",
            detail = note,
            riskLevel = if (deltaStars >= 0) RiskLevel.SAFE else RiskLevel.CAUTION
        )
        persistConfig()
    }

    fun tryDeviceAdminLockNow(): Boolean {
        return try {
            val dpm = appContext.getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
            val admin = ComponentName(appContext, GuardianDeviceAdminReceiver::class.java)
            if (dpm.isAdminActive(admin)) {
                dpm.lockNow()
                true
            } else {
                false
            }
        } catch (_: Exception) {
            false
        }
    }

    fun setDailyScreenLimit(minutes: Int) {
        val clamped = minutes.coerceIn(15, 600)
        val nowTs = System.currentTimeMillis()
        _state.update { s ->
            val remSec = ((clamped + s.bonusMinutesToday) * 60 - (s.localUsedSecondsToday + s.otherDevicesUsedSecondsToday)).coerceAtLeast(0)
            syncActiveIntoChildren(
                s.copy(
                    dailyLimitMinutes = clamped,
                    dailyLimitUpdatedAt = nowTs,
                    remainingSecondsToday = if (s.countdownEndMs > 0L) s.remainingSecondsToday else remSec,
                    statusBanner = "Günlük ekran süresi limiti $clamped dk olarak güncellendi"
                )
            )
        }
        persistConfig(immediate = true)
        if (_state.value.role == DeviceRole.CHILD) {
            sendChildSnapshot(force = true)
        } else {
            pushPolicyToChild()
        }
    }

    fun setStudyMode(enabled: Boolean) {
        val now = System.currentTimeMillis()
        val today = todayDateKey()
        _state.update { st ->
            syncActiveIntoChildren(
                st.copy(
                    studyModeActive = enabled,
                    studyModeOverrideDateKey = if (enabled) "" else today,
                    studyModeUpdatedAt = now,
                    activeSchoolRoutine = if (enabled) st.activeSchoolRoutine else false,
                    eduRedirectGateActive = if (enabled) st.eduRedirectGateActive else false,
                    webFilter = st.webFilter.copy(studyModeWhitelistOnly = enabled),
                    statusBanner = if (enabled) "Ders Modu aktif: Sadece eğitim içerikleri açık" else "Ders Modu kapatıldı — kısıtlamalar anında kaldırıldı"
                )
            )
        }
        if (!enabled && _state.value.role == DeviceRole.CHILD) {
            OverlayLockManager.hideSmartAppWarning(appContext)
        }
        persistConfig(immediate = true)
        if (_state.value.role == DeviceRole.CHILD) sendChildSnapshot(force = true) else pushPolicyToChild()
    }

    fun toggleSchedule(scheduleId: String) {
        _state.update { state ->
            state.copy(
                schedules = state.schedules.map {
                    if (it.id == scheduleId) it.copy(enabled = !it.enabled) else it
                }
            )
        }
        persistConfig()
        pushPolicyToChild()
    }

    fun toggleAppBlocked(packageName: String) {
        val activeDev = resolveActiveDevice(_state.value)
        _state.update { state ->
            val updated = state.appRules.map {
                if (it.packageName == packageName) it.copy(isBlocked = !it.isBlocked) else it
            }
            val withDevice = if (activeDev != null && state.childId.isNotBlank()) {
                updateDeviceInChildren(state, state.childId, activeDev.deviceId) { d ->
                    d.copy(appRules = updated)
                }
            } else state
            syncActiveIntoChildren(withDevice.copy(appRules = updated))
        }
        persistConfig(immediate = true)
        if (_state.value.role == DeviceRole.CHILD) sendChildSnapshot(force = true) else pushPolicyToChild(activeDev?.deviceId)
    }

    fun setAppDailyLimit(packageName: String, limitMinutes: Int) {
        val activeDev = resolveActiveDevice(_state.value)
        _state.update { state ->
            val updated = state.appRules.map {
                if (it.packageName == packageName) it.copy(dailyLimitMinutes = limitMinutes.coerceAtLeast(0)) else it
            }
            val withDevice = if (activeDev != null && state.childId.isNotBlank()) {
                updateDeviceInChildren(state, state.childId, activeDev.deviceId) { d ->
                    d.copy(appRules = updated)
                }
            } else state
            syncActiveIntoChildren(withDevice.copy(appRules = updated))
        }
        persistConfig()
        pushPolicyToChild(activeDev?.deviceId)
    }

    fun updateWebFilter(transform: (WebFilterConfig) -> WebFilterConfig) {
        _state.update { it.copy(webFilter = transform(it.webFilter)) }
        persistConfig()
        syncVpnLifecycle()
        pushPolicyToChild()
    }

    fun addCustomBlockedDomain(domain: String) {
        val clean = RiskAnalyzer.normalizeDomain(domain)
        if (clean.isBlank()) return
        updateWebFilter { cfg ->
            if (clean in cfg.customBlockedDomains) cfg
            else cfg.copy(customBlockedDomains = cfg.customBlockedDomains + clean)
        }
    }

    fun removeCustomBlockedDomain(domain: String) {
        updateWebFilter { cfg ->
            cfg.copy(customBlockedDomains = cfg.customBlockedDomains.filterNot { it == domain })
        }
    }

    fun addCustomAllowedDomain(domain: String) {
        val clean = RiskAnalyzer.normalizeDomain(domain)
        if (clean.isBlank()) return
        updateWebFilter { cfg ->
            if (clean in cfg.customAllowedDomains) cfg
            else cfg.copy(customAllowedDomains = cfg.customAllowedDomains + clean)
        }
    }

    fun addSafeZone(name: String, lat: Double, lon: Double, radiusMeters: Float, isRiskyZone: Boolean = false) {
        val zone = SafeZone(
            id = UUID.randomUUID().toString().take(8),
            name = name.ifBlank { if (isRiskyZone) "Riskli Bölge" else "Yeni Güvenli Alan" },
            latitude = lat,
            longitude = lon,
            radiusMeters = radiusMeters.coerceIn(50f, 5000f),
            isRiskyZone = isRiskyZone
        )
        _state.update {
            syncActiveIntoChildren(
                it.copy(
                    safeZones = it.safeZones + zone,
                    statusBanner = if (isRiskyZone) "⚠️ Riskli bölge eklendi: ${zone.name}" else "📍 Güvenli bölge eklendi: ${zone.name}"
                )
            )
        }
        persistConfig()
        pushPolicyToChild()
    }

    fun removeSafeZone(id: String) {
        _state.update { it.copy(safeZones = it.safeZones.filterNot { z -> z.id == id }) }
        persistConfig()
        pushPolicyToChild()
    }

    // --- Ödül & Görev Yönetimi ---

    fun grantParentReward(stars: Int, bonusMinutes: Int, note: String) {
        val s = _state.value
        if (s.role == DeviceRole.PARENT) {
            // v3.3.0: Bileşik hedef — odak cihaz tek tek gönderilir (yayın yok).
            val targets = resolveTargetDevices(s, s.childId, s.selectedDeviceId).map { it.deviceId }
            targets.forEach { devId ->
                relayClient.sendJson(JSONObject().apply {
                    put("type", "COMMAND")
                    put("command", "GRANT_REWARD")
                    put("targetChildId", s.childId)
                    put("targetDeviceId", devId)
                    put("stars", stars)
                    put("bonusMinutes", bonusMinutes)
                    put("note", note)
                })
            }
            // Yerel veli panel skalerleri yalnızca odak cihazı etkileniyorsa güncellenir.
            val affectsLocal = targets.any { devId -> resolveActiveDevice(s, devId)?.deviceId == devId }
            if (affectsLocal) applyRewardLocally(stars, bonusMinutes, note)
        } else {
            applyRewardLocally(stars, bonusMinutes, note)
        }
    }

    private fun applyRewardLocally(stars: Int, bonusMinutes: Int, note: String) {
        _state.update {
            syncActiveIntoChildren(
                it.copy(
                    totalStars = (it.totalStars + stars).coerceAtLeast(0),
                    bonusMinutesToday = it.bonusMinutesToday + bonusMinutes,
                    statusBanner = "Ödül/Puan güncellendi: ${if (stars >= 0) "+$stars" else "$stars"} ⭐, ${if (bonusMinutes >= 0) "+$bonusMinutes" else "$bonusMinutes"} dk ($note)"
                )
            )
        }
        appendActivityLog(
            type = ActivityType.SYSTEM,
            title = "Puan/Süre Güncellemesi ($stars ⭐)",
            detail = "$note ($bonusMinutes dk)",
            riskLevel = if (stars >= 0) RiskLevel.SAFE else RiskLevel.CAUTION
        )
        persistConfig()
    }

    fun completeDailyTask(taskId: String) {
        var earned = 0
        var taskTitle = ""
        _state.update { state ->
            val updated = state.dailyTasks.map { t ->
                if (t.id == taskId && !t.completedToday) {
                    earned = t.stars
                    taskTitle = t.title
                    t.copy(completedToday = true)
                } else t
            }
            state.copy(
                dailyTasks = updated,
                totalStars = state.totalStars + earned
            )
        }
        if (earned > 0) {
            appendActivityLog(ActivityType.SYSTEM, "Görev Tamamlandı", "$taskTitle (+$earned ⭐)", RiskLevel.SAFE)
            persistConfig()
            sendChildSnapshot()
        }
    }

    fun requestRewardRedemption(item: RewardItem) {
        val current = _state.value
        if (current.totalStars < item.costStars) return
        val req = RewardRequest(
            id = UUID.randomUUID().toString().take(8),
            rewardId = item.id,
            rewardTitle = item.title,
            costStars = item.costStars,
            bonusMinutes = item.bonusMinutes,
            status = RewardStatus.PENDING,
            requestedAt = System.currentTimeMillis()
        )
        _state.update {
            it.copy(
                totalStars = it.totalStars - item.costStars,
                rewardRequests = listOf(req) + it.rewardRequests,
                statusBanner = "Ödül talebi veliye gönderildi: ${item.title}"
            )
        }
        persistConfig()
        if (current.role == DeviceRole.CHILD) {
            relayClient.sendJson(JSONObject().apply {
                put("type", "REWARD_REQUEST")
                put("id", req.id)
                put("rewardId", req.rewardId)
                put("rewardTitle", req.rewardTitle)
                put("costStars", req.costStars)
                put("bonusMinutes", req.bonusMinutes)
            })
        }
    }

    fun resolveRewardRequest(requestId: String, approve: Boolean) {
        var approvedBonus = 0
        var title = ""
        var refundStars = 0
        _state.update { state ->
            val updated = state.rewardRequests.map { r ->
                if (r.id == requestId && r.status == RewardStatus.PENDING) {
                    title = r.rewardTitle
                    if (approve) approvedBonus = r.bonusMinutes else refundStars = r.costStars
                    r.copy(status = if (approve) RewardStatus.APPROVED else RewardStatus.REJECTED)
                } else r
            }
            state.copy(
                rewardRequests = updated,
                bonusMinutesToday = state.bonusMinutesToday + approvedBonus,
                totalStars = state.totalStars + refundStars,
                statusBanner = if (approve) "Ödül onaylandı: $title" else "Ödül talebi reddedildi"
            )
        }
        persistConfig()
        if (_state.value.role == DeviceRole.PARENT) {
            relayClient.sendJson(JSONObject().apply {
                put("type", "COMMAND")
                put("command", "RESOLVE_REWARD")
                put("targetChildId", _state.value.childId)
                put("targetDeviceId", _state.value.selectedDeviceId)
                put("requestId", requestId)
                put("approve", approve)
            })
        }
    }

    fun requestExtraTimeFromChild(minutes: Int = 15, reason: String = "Çalışma / okuma için ek süre") {
        val cur = _state.value
        if (cur.role != DeviceRole.CHILD) return
        val req = ExtraTimeRequest(
            id = UUID.randomUUID().toString().take(8),
            childId = cur.childId,
            childName = cur.childName.ifBlank { "Çocuk" },
            deviceId = cur.thisDeviceId,
            requestedMinutes = minutes.coerceIn(5, 60),
            reason = reason.ifBlank { "Ek süre talebi" },
            status = RewardStatus.PENDING,
            requestedAt = System.currentTimeMillis()
        )
        _state.update {
            it.copy(
                extraTimeRequests = (listOf(req) + it.extraTimeRequests).take(30),
                statusBanner = "⏳ +${req.requestedMinutes} dk ek süre talebi veliye gönderildi"
            )
        }
        relayClient.sendJson(JSONObject().apply {
            put("type", "EXTRA_TIME_REQUEST")
            put("id", req.id)
            put("childId", req.childId)
            put("childName", req.childName)
            put("deviceId", req.deviceId)
            put("requestedMinutes", req.requestedMinutes)
            put("reason", req.reason)
            put("requestedAt", req.requestedAt)
        })
    }

    fun resolveExtraTimeRequest(requestId: String, approve: Boolean) {
        val cur = _state.value
        val targetReq = cur.extraTimeRequests.find { it.id == requestId } ?: return
        if (targetReq.status != RewardStatus.PENDING) return
        val addMins = if (approve) targetReq.requestedMinutes else 0
        _state.update { st ->
            val updatedReqs = st.extraTimeRequests.map { r ->
                if (r.id == requestId) r.copy(status = if (approve) RewardStatus.APPROVED else RewardStatus.REJECTED) else r
            }
            st.copy(
                extraTimeRequests = updatedReqs,
                statusBanner = if (approve) "✅ ${targetReq.childName} için +$addMins dk onaylandı" else "❌ Süre talebi reddedildi"
            )
        }
        if (cur.role == DeviceRole.PARENT) {
            if (approve && targetReq.childId.isNotBlank()) {
                addMinutesQuickForChild(targetReq.childId, addMins)
            }
            relayClient.sendJson(JSONObject().apply {
                put("type", "COMMAND")
                put("command", "RESOLVE_EXTRA_TIME")
                put("targetChildId", targetReq.childId.ifBlank { cur.childId })
                put("targetDeviceId", targetReq.deviceId.ifBlank { "ALL" })
                put("requestId", requestId)
                put("approve", approve)
                put("minutes", addMins)
            })
        } else if (approve) {
            applyMinuteAdjustmentLocally(addMins, targetReq.childId, listOf(cur.thisDeviceId), true)
        }
        persistConfig(immediate = true)
    }

    fun awardEducationalStars(site: EduPortalSite) {
        _state.update {
            it.copy(
                totalStars = it.totalStars + site.bonusStars,
                statusBanner = "${site.title} çalışması için +${site.bonusStars} Yıldız kazandın!"
            )
        }
        appendActivityLog(
            type = ActivityType.WEBSITE,
            title = "Gelişim Portalı: ${site.title}",
            detail = "${site.url} (+${site.bonusStars} ⭐ gelişim ödülü)",
            riskLevel = RiskLevel.SAFE
        )
        persistConfig()
        sendChildSnapshot()
    }

    // --- Canlı Sesli Ulaşım & Sesli Mesaj ---

    fun startParentVoiceCall() {
        // Madde 14: Mikrofon izni yoksa servisi başlatma — kullanıcıya bildir
        val hasMic = ContextCompat.checkSelfPermission(
            appContext, Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasMic) {
            _state.update {
                it.copy(statusBanner = "Sesli görüşme için mikrofon izni gerekli. Koruma sekmesinden izin verin.")
            }
            return
        }
        _state.update {
            it.copy(
                voiceState = it.voiceState.copy(active = true, parentTalking = true),
                statusBanner = "Çocuk cihazına canlı sesli bağlantı başlatıldı"
            )
        }
        if (_state.value.role == DeviceRole.PARENT) {
            // v3.3.0: Bileşik hedef — odak cihaz çözülür; "ALL"/boş hedef yayını sunucuda elenir.
            val targetDev = resolveActiveDevice(_state.value, _state.value.selectedDeviceId)
            if (targetDev != null) {
                relayClient.sendJson(JSONObject().apply {
                    put("type", "COMMAND")
                    put("command", "VOICE_CALL_START")
                    put("senderParentId", _state.value.thisDeviceId)
                    put("cmdSeq", nextCommandSequence())
                    put("targetChildId", _state.value.childId)
                    put("targetDeviceId", targetDev.deviceId)
                })
            }
        }
        GuardianVoiceService.start(appContext, isParentTalking = true)
    }

    fun stopVoiceCall() {
        _state.update {
            it.copy(
                voiceState = it.voiceState.copy(active = false, parentTalking = false, childTalking = false),
                statusBanner = "Sesli bağlantı sonlandırıldı"
            )
        }
        // v3.3.0: Bileşik hedef — odak cihaz çözülür; sunucu ses durumunu STOP ile ayrıca temizler.
        val stopTargetDev = resolveActiveDevice(_state.value, _state.value.selectedDeviceId)
        if (stopTargetDev != null) {
            relayClient.sendJson(JSONObject().apply {
                put("type", "COMMAND")
                put("command", "VOICE_CALL_STOP")
                put("senderParentId", _state.value.thisDeviceId)
                put("cmdSeq", nextCommandSequence())
                put("targetChildId", _state.value.childId)
                put("targetDeviceId", stopTargetDev.deviceId)
            })
        }
        GuardianVoiceService.stop(appContext)
    }

    fun sendVoiceAnnouncement(messageText: String) {
        if (messageText.isBlank()) return
        _state.update {
            it.copy(
                voiceState = it.voiceState.copy(lastAnnouncement = messageText),
                statusBanner = "Sesli mesaj gönderildi: $messageText"
            )
        }
        if (_state.value.role == DeviceRole.PARENT) {
            // v3.3.0: Bileşik hedef — odak cihaz çözülür; "ALL"/boş hedef yayını sunucuda elenir.
            val targetDev = resolveActiveDevice(_state.value, _state.value.selectedDeviceId)
            if (targetDev != null) {
                relayClient.sendJson(JSONObject().apply {
                    put("type", "COMMAND")
                    put("command", "TTS_ANNOUNCEMENT")
                    put("targetChildId", _state.value.childId)
                    put("targetDeviceId", targetDev.deviceId)
                    put("text", messageText)
                })
            }
        }
        if (_state.value.role == DeviceRole.CHILD) {
            GuardianVoiceService.speakAnnouncement(appContext, messageText)
        }
    }

    fun sendLoudSignal(targetDeviceId: String? = null) {
        val s = _state.value
        val nowTs = System.currentTimeMillis()
        if (s.role != DeviceRole.PARENT || s.childId.isBlank()) return
        val targets = resolveTargetDevices(s, s.childId, targetDeviceId ?: s.selectedDeviceId).map { it.deviceId }
        targets.forEach { devId ->
            relayClient.sendJson(JSONObject().apply {
                put("type", "COMMAND")
                put("command", "LOUD_SIGNAL")
                put("targetChildId", s.childId)
                put("targetDeviceId", devId)
                put("childName", s.childName)
                put("actorTitle", s.parentTitle)
                put("updatedAt", nowTs)
            })
        }
        _state.update {
            it.copy(statusBanner = "📢 Süper Sinyal gönderildi (${s.childName.ifBlank { "Çocuk" }} cihazı maksimum sesle çalıyor)")
        }
    }

    fun stopSosAudio() {
        stopSosVoicePlayback()
        _state.update { it.copy(sosAudioActive = false, voiceState = it.voiceState.copy(active = false, parentTalking = false, childTalking = false)) }
        GuardianVoiceService.stop(appContext)
    }

    fun sendChildSos() {
        val now = System.currentTimeMillis()
        val st = _state.value
        if (st.role != DeviceRole.CHILD) return
        if (isSosCooldownActive(st.sosCooldownUntilMs, now)) {
            val leftSec = ((st.sosCooldownUntilMs - now) / 1000L).toInt().coerceAtLeast(1)
            _state.update { it.copy(statusBanner = "⏳ SOS bekleme süresi aktif ($leftSec sn kaldı)") }
            return
        }
        val cooldownUntil = now + 180_000L
        val loc = st.currentLocation
        val hasMic = ContextCompat.checkSelfPermission(appContext, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        _state.update {
            it.copy(
                sosAudioActive = false,
                sosCooldownUntilMs = cooldownUntil,
                sosRecordingActive = hasMic,
                statusBanner = if (hasMic) "🎙️ Acil sesli mesaj kaydediliyor (10 sn)..." else "🆘 Acil durum mesajı velinize iletiliyor..."
            )
        }
        persistConfig()

        if (!hasMic) {
            dispatchSosVoicePayload("", 0, loc)
            return
        }

        recordTenSecondAudioAsync("sos_voice") { encodedAudio, recordedSec ->
            _state.update {
                it.copy(
                    sosRecordingActive = false,
                    statusBanner = if (encodedAudio.isNotBlank()) "🆘 Sesli acil durum mesajı velinize gönderildi" else "🆘 Acil durum sinyali velinize gönderildi"
                )
            }
            dispatchSosVoicePayload(encodedAudio, recordedSec, loc)
        }
    }

    fun onAmbientAudioDangerConfirmed() {
        val now = System.currentTimeMillis()
        val st = _state.value
        if (st.role != DeviceRole.CHILD || !st.childActivated || st.audioDangerSensitivity == AudioDangerSensitivity.OFF) return
        if (isAudioDangerCooldownActive(st.audioDangerCooldownUntilMs, now)) return

        val cooldownUntil = now + AudioDangerAnalyzer.DANGER_COOLDOWN_MS
        val loc = st.currentLocation
        val hasMic = ContextCompat.checkSelfPermission(appContext, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        _state.update {
            it.copy(
                audioDangerCooldownUntilMs = cooldownUntil,
                sosRecordingActive = hasMic,
                statusBanner = "⚠️ Acil Ortam Sesi Algılandı — Veliye ses kaydı hazırlanıyor"
            )
        }
        persistConfig(immediate = true)

        if (!hasMic) {
            dispatchAmbientDangerPayload("", 0, loc)
            return
        }

        recordTenSecondAudioAsync("ambient_danger") { encodedAudio, recordedSec ->
            _state.update {
                it.copy(
                    sosRecordingActive = false,
                    statusBanner = "⚠️ Acil Ortam Sesi Algılandı — Veliye iletildi"
                )
            }
            dispatchAmbientDangerPayload(encodedAudio, recordedSec, loc)
        }
    }

    private fun recordTenSecondAudioAsync(
        filePrefix: String,
        onFinished: (encodedAudio: String, durationSec: Int) -> Unit
    ) {
        voiceExecutor.execute {
            val audioFile = File(appContext.cacheDir, "${filePrefix}_${System.currentTimeMillis()}.m4a")
            var encodedAudio = ""
            var recordedSec = 0
            var recorder: MediaRecorder? = null
            try {
                @Suppress("DEPRECATION")
                recorder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    MediaRecorder(appContext)
                } else {
                    MediaRecorder()
                }
                recorder.apply {
                    setAudioSource(MediaRecorder.AudioSource.MIC)
                    setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                    setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                    setAudioEncodingBitRate(24_000)
                    setAudioSamplingRate(16_000)
                    setMaxDuration(10_500)
                    setOutputFile(audioFile.absolutePath)
                    prepare()
                    start()
                }
                val startWait = System.currentTimeMillis()
                while (System.currentTimeMillis() - startWait < 10_000L) {
                    Thread.sleep(250L)
                }
                runCatching { recorder.stop() }
                recordedSec = 10
                if (audioFile.exists() && audioFile.length() in 128L..400_000L) {
                    encodedAudio = Base64.encodeToString(audioFile.readBytes(), Base64.NO_WRAP)
                }
            } catch (_: Exception) {
                encodedAudio = ""
                recordedSec = 0
            } finally {
                runCatching { recorder?.release() }
                runCatching { audioFile.delete() }
            }
            mainHandler.post {
                onFinished(encodedAudio, recordedSec)
            }
        }
    }

    private fun dispatchAmbientDangerPayload(audioBase64: String, durationSeconds: Int, loc: LocationPoint) {
        val st = _state.value
        val cName = st.childName.ifBlank { "Çocuk" }
        val alertId = UUID.randomUUID().toString().take(8)
        val detailText = buildString {
            append("$cName cihazında 4 katmanlı akustik analiz ile yüksek şiddetli çığlık/kavga veya yardım çağrısı paterni algılandı")
            if (durationSeconds > 0 && audioBase64.isNotBlank()) {
                append(" ($durationSeconds sn ortam kaydı eklendi). ")
            } else {
                append(". ")
            }
            append("Konum: ${loc.addressLabel} (${String.format(Locale.US, "%.4f", loc.latitude)}, ${String.format(Locale.US, "%.4f", loc.longitude)})")
        }
        val alert = RiskAlert(
            id = alertId,
            timestamp = System.currentTimeMillis(),
            severity = AlertSeverity.CRITICAL,
            category = "Acil Ortam Sesi Algılandı",
            sourceApp = st.thisDeviceName.ifBlank { "EvlatGüvende" },
            title = "⚠️ $cName: Acil Ortam Sesi Algılandı!",
            detail = detailText,
            matchedKeywords = listOf("SES_TEHLİKE", st.audioDangerSensitivity.shortLabel),
            latitude = loc.latitude,
            longitude = loc.longitude,
            voiceAudioBase64 = audioBase64,
            voiceDurationSec = durationSeconds,
            deviceId = st.thisDeviceId,
            deviceName = st.thisDeviceName
        )
        addRiskAlert(alert)
        relayClient.sendJson(JSONObject().apply {
            put("type", "SOS_VOICE_MESSAGE")
            put("alertKind", "AMBIENT_DANGER")
            put("category", alert.category)
            put("title", alert.title)
            put("id", alert.id)
            put("timestamp", alert.timestamp)
            put("childId", st.childId)
            put("childName", cName)
            put("deviceId", st.thisDeviceId)
            put("deviceName", st.thisDeviceName)
            put("audioBase64", audioBase64)
            put("durationSeconds", durationSeconds)
            put("latitude", loc.latitude)
            put("longitude", loc.longitude)
            put("addressLabel", loc.addressLabel)
        })
    }

    private fun dispatchSosVoicePayload(audioBase64: String, durationSeconds: Int, loc: LocationPoint) {
        val st = _state.value
        val cName = st.childName.ifBlank { "Çocuk" }
        val alertId = UUID.randomUUID().toString().take(8)
        val detailText = buildString {
            if (durationSeconds > 0 && audioBase64.isNotBlank()) {
                append("$cName ($durationSeconds sn sesli acil mesaj gönderdi). ")
            } else {
                append("$cName acil durum bildirimine bastı. ")
            }
            append("Konum: ${loc.addressLabel} (${String.format(Locale.US, "%.4f", loc.latitude)}, ${String.format(Locale.US, "%.4f", loc.longitude)})")
        }
        val alert = RiskAlert(
            id = alertId,
            timestamp = System.currentTimeMillis(),
            severity = AlertSeverity.CRITICAL,
            category = "Acil Durum / SOS",
            sourceApp = st.thisDeviceName.ifBlank { "EvlatGüvende" },
            title = "🆘 $cName Acil Sesli Mesaj Gönderdi!",
            detail = detailText,
            matchedKeywords = listOf("SOS"),
            latitude = loc.latitude,
            longitude = loc.longitude,
            voiceAudioBase64 = audioBase64,
            voiceDurationSec = durationSeconds,
            deviceId = st.thisDeviceId,
            deviceName = st.thisDeviceName
        )
        addRiskAlert(alert)
        relayClient.sendJson(JSONObject().apply {
            put("type", "SOS_VOICE_MESSAGE")
            put("id", alert.id)
            put("timestamp", alert.timestamp)
            put("childId", st.childId)
            put("childName", cName)
            put("deviceId", st.thisDeviceId)
            put("deviceName", st.thisDeviceName)
            put("audioBase64", audioBase64)
            put("durationSeconds", durationSeconds)
            put("latitude", loc.latitude)
            put("longitude", loc.longitude)
            put("addressLabel", loc.addressLabel)
        })
    }

    fun playSosVoiceMessage(alertId: String, base64Audio: String) {
        if (base64Audio.isBlank()) return
        if (_playingSosAlertId.value == alertId) {
            stopSosVoicePlayback()
            return
        }
        stopSosVoicePlayback()
        _playingSosAlertId.value = alertId
        voiceExecutor.execute {
            val tmp = File(appContext.cacheDir, "sos_play_${alertId}.m4a")
            runCatching {
                val bytes = Base64.decode(base64Audio, Base64.DEFAULT)
                tmp.writeBytes(bytes)
                val player = MediaPlayer().apply {
                    setDataSource(tmp.absolutePath)
                    setOnCompletionListener {
                        mainHandler.post { stopSosVoicePlayback() }
                        runCatching { tmp.delete() }
                    }
                    setOnErrorListener { _, _, _ ->
                        mainHandler.post { stopSosVoicePlayback() }
                        runCatching { tmp.delete() }
                        true
                    }
                    prepare()
                    start()
                }
                sosMediaPlayer = player
            }.onFailure {
                runCatching { tmp.delete() }
                mainHandler.post { stopSosVoicePlayback() }
            }
        }
    }

    fun stopSosVoicePlayback() {
        runCatching { sosMediaPlayer?.stop() }
        runCatching { sosMediaPlayer?.release() }
        sosMediaPlayer = null
        _playingSosAlertId.value = null
    }

    // --- Çocuk Cihazından Gelen Telemetri & Risk Analizi ---

    fun recordObservedContent(
        type: ActivityType,
        title: String,
        contentText: String,
        sourcePackage: String = "",
        fromForegroundUser: Boolean = true
    ) {
        val stNow = _state.value
        if (stNow.role == DeviceRole.CHILD) {
            val allowed = StudyModeAlertFilter.shouldAllowParentAlert(
                screenInteractive = isScreenInteractiveRaw(),
                keyguardLocked = isKeyguardLockedRaw(),
                packageName = sourcePackage,
                isEssentialSystem = isEssentialSystemPackage(sourcePackage),
                studyModeActive = isStudyOrSchoolModeActive(stNow),
                passiveBackgroundSignal = !fromForegroundUser
            )
            if (!allowed) return
        }
        val assessment = RiskAnalyzer.analyzeText("$title $contentText", type.label)
        appendActivityLog(
            type = type,
            title = title,
            detail = contentText.take(160),
            riskLevel = assessment.riskLevel,
            sourcePackage = sourcePackage
        )

        if (assessment.riskLevel != RiskLevel.SAFE && assessment.severity != null) {
            val alert = RiskAlert(
                id = UUID.randomUUID().toString().take(8),
                timestamp = System.currentTimeMillis(),
                severity = assessment.severity,
                category = assessment.category,
                sourceApp = resolveAppLabel(sourcePackage),
                title = "Sıkıntılı ${type.label}: ${assessment.category}",
                detail = "${assessment.summary}\nİçerik: ${contentText.take(140)}",
                matchedKeywords = assessment.matchedKeywords
            )
            addRiskAlert(alert)
            if (_state.value.role == DeviceRole.CHILD) {
                relayClient.sendJson(alertToJson(alert))
            }
        } else if (_state.value.role == DeviceRole.CHILD) {
            relayClient.sendJson(JSONObject().apply {
                put("type", "ACTIVITY_LOG")
                put("activityType", type.name)
                put("title", title)
                put("detail", contentText.take(160))
                put("riskLevel", assessment.riskLevel.name)
                put("sourcePackage", sourcePackage)
            })
        }
    }

    fun recordBlockedDomain(domain: String, reason: String, fromForegroundUser: Boolean = true) {
        val stNow = _state.value
        if (stNow.role == DeviceRole.CHILD) {
            val allowed = StudyModeAlertFilter.shouldAllowParentAlert(
                screenInteractive = isScreenInteractiveRaw(),
                keyguardLocked = isKeyguardLockedRaw(),
                packageName = currentForegroundPackageHint,
                isEssentialSystem = isEssentialSystemPackage(currentForegroundPackageHint),
                studyModeActive = isStudyOrSchoolModeActive(stNow),
                passiveBackgroundSignal = !fromForegroundUser
            )
            if (!allowed) return
        }
        val title = "Engellenen Site: $domain"
        appendActivityLog(ActivityType.WEBSITE, title, reason, RiskLevel.HIGH)
        val alert = RiskAlert(
            id = UUID.randomUUID().toString().take(8),
            timestamp = System.currentTimeMillis(),
            severity = AlertSeverity.HIGH,
            category = "Zararlı Web Girişimi",
            sourceApp = "Güvenli İnternet VPN",
            title = "Engellenen Site Girişimi: $domain",
            detail = "Sebep: $reason",
            matchedKeywords = listOf(domain)
        )
        addRiskAlert(alert)
        if (_state.value.role == DeviceRole.CHILD) {
            relayClient.sendJson(alertToJson(alert))
        }
    }

    fun updateLocation(
        lat: Double,
        lon: Double,
        accuracy: Float,
        label: String,
        fromRemote: Boolean = false,
        remoteChildId: String = ""
    ) {
        val now = System.currentTimeMillis()
        val allZones = _state.value.safeZones.filter { it.enabled }
        val safeZones = allZones.filter { !it.isRiskyZone }
        val riskyZones = allZones.filter { it.isRiskyZone }

        val matchedSafeZones = safeZones.filter { z ->
            GeofenceMath.distanceMeters(lat, lon, z.latitude, z.longitude) <= z.radiusMeters
        }
        val activeZone = matchedSafeZones.firstOrNull()
        val zoneLabel = activeZone?.name ?: ""
        val point = LocationPoint(lat, lon, accuracy, if (zoneLabel.isNotBlank()) zoneLabel else label, now, zoneLabel)

        if (fromRemote && _state.value.role == DeviceRole.PARENT) {
            val cid = remoteChildId.ifBlank { _state.value.childId }
            _state.update { state ->
                val updatedChildren = state.children.map { cp ->
                    if (cp.childId != cid) cp
                    else {
                        val lastPt = cp.locationHistory.firstOrNull()
                        val shouldAppend = lastPt == null ||
                            GeofenceMath.distanceMeters(lastPt.latitude, lastPt.longitude, lat, lon) >= 25f ||
                            (now - lastPt.timestamp) >= 120_000L
                        val nextHist = if (shouldAppend) (listOf(point) + cp.locationHistory).take(60) else cp.locationHistory
                        val nextPlace = zoneLabel.ifBlank { label }
                        val nextEnteredAt = if (cp.currentPlaceLabel == nextPlace && cp.placeEnteredAtMs > 0L) cp.placeEnteredAtMs else now
                        cp.copy(
                            currentLocation = point,
                            locationHistory = nextHist,
                            currentPlaceLabel = nextPlace,
                            placeEnteredAtMs = nextEnteredAt
                        )
                    }
                }
                if (state.childId == cid || state.childId.isBlank()) {
                    val lastPt = state.locationHistory.firstOrNull()
                    val shouldAppend = lastPt == null ||
                        GeofenceMath.distanceMeters(lastPt.latitude, lastPt.longitude, lat, lon) >= 25f ||
                        (now - lastPt.timestamp) >= 120_000L
                    val nextHist = if (shouldAppend) (listOf(point) + state.locationHistory).take(60) else state.locationHistory
                    val nextPlace = zoneLabel.ifBlank { label }
                    val nextEnteredAt = if (state.currentPlaceLabel == nextPlace && state.placeEnteredAtMs > 0L) state.placeEnteredAtMs else now
                    state.copy(
                        children = updatedChildren,
                        currentLocation = point,
                        locationHistory = nextHist,
                        currentPlaceLabel = nextPlace,
                        placeEnteredAtMs = nextEnteredAt
                    )
                } else {
                    state.copy(children = updatedChildren)
                }
            }
            persistConfig()
            return
        }

        val prevInsideIds = _state.value.insideSafeZoneIds.toSet()
        val nowInsideIds = matchedSafeZones.map { it.id }.toSet()
        val enteredZones = matchedSafeZones.filter { it.id !in prevInsideIds }
        val exitedZones = safeZones.filter { it.id in prevInsideIds && it.id !in nowInsideIds }

        _state.update { state ->
            val lastPt = state.locationHistory.firstOrNull()
            val shouldAppend = lastPt == null ||
                GeofenceMath.distanceMeters(lastPt.latitude, lastPt.longitude, lat, lon) >= 25f ||
                (now - lastPt.timestamp) >= 120_000L
            val nextHist = if (shouldAppend) (listOf(point) + state.locationHistory).take(60) else state.locationHistory
            val nextPlace = zoneLabel.ifBlank { label }
            val nextEnteredAt = if (state.currentPlaceLabel == nextPlace && state.placeEnteredAtMs > 0L) state.placeEnteredAtMs else now
            syncActiveIntoChildren(
                state.copy(
                    currentLocation = point,
                    locationHistory = nextHist,
                    currentPlaceLabel = nextPlace,
                    placeEnteredAtMs = nextEnteredAt,
                    insideSafeZoneIds = nowInsideIds.toList()
                )
            )
        }

        // Güvenli Alan Giriş / Çıkış anlık bildirimleri
        enteredZones.forEach { z ->
            val alert = RiskAlert(
                id = UUID.randomUUID().toString().take(8),
                timestamp = now,
                severity = AlertSeverity.MEDIUM,
                category = "Güvenli Alan Girişi",
                sourceApp = "Konum Takibi",
                title = "📍 ${_state.value.childName.ifBlank { "Çocuk" }} '${z.name}' Alanına Girdi",
                detail = "Çocuk belirlenen '${z.name}' güvenli bölgesine ulaştı.",
                matchedKeywords = listOf(z.name, "Geofence Giriş"),
                latitude = lat,
                longitude = lon
            )
            addRiskAlert(alert)
            if (_state.value.role == DeviceRole.CHILD) relayClient.sendJson(alertToJson(alert))
        }
        exitedZones.forEach { z ->
            val alert = RiskAlert(
                id = UUID.randomUUID().toString().take(8),
                timestamp = now,
                severity = AlertSeverity.HIGH,
                category = "Güvenli Alan Çıkışı",
                sourceApp = "Konum Takibi",
                title = "🚶 ${_state.value.childName.ifBlank { "Çocuk" }} '${z.name}' Alanından Ayrıldı",
                detail = "Çocuk '${z.name}' güvenli bölgesinden çıktı. Konum: $label",
                matchedKeywords = listOf(z.name, "Geofence Çıkış"),
                latitude = lat,
                longitude = lon
            )
            addRiskAlert(alert)
            if (_state.value.role == DeviceRole.CHILD) relayClient.sendJson(alertToJson(alert))
        }

        // v3.6.0: Riskli Bölgeye Giriş Uyarısı (Acil Sesli Yüksek Öncelik + Zorunlu Veli Onayı)
        if (riskyZones.isNotEmpty()) {
            val enteredRisky = riskyZones.firstOrNull { z ->
                GeofenceMath.distanceMeters(lat, lon, z.latitude, z.longitude) <= z.radiusMeters
            }
            if (enteredRisky != null) {
                if (now - lastRiskyZoneAlertMs > 3 * 60_000L) {
                    lastRiskyZoneAlertMs = now
                    val alert = RiskAlert(
                        id = UUID.randomUUID().toString().take(8),
                        timestamp = now,
                        severity = AlertSeverity.CRITICAL,
                        category = "Riskli Bölge Girişi",
                        sourceApp = "Konum Takibi",
                        title = "🚨 ${_state.value.childName.ifBlank { "Çocuk" }} Riskli Bölgeye Girdi: ${enteredRisky.name}",
                        detail = "Çocuk cihazı belirlenen riskli bölge sınırına (${enteredRisky.name}) girdi. Konum: $label (${String.format(Locale.US, "%.4f", lat)}, ${String.format(Locale.US, "%.4f", lon)})",
                        matchedKeywords = listOf(enteredRisky.name, "Riskli Konum"),
                        latitude = lat,
                        longitude = lon
                    )
                    addRiskAlert(alert)
                    if (_state.value.role == DeviceRole.CHILD) {
                        relayClient.sendJson(alertToJson(alert))
                    }
                }
            }
        }

        if (safeZones.isNotEmpty() && exitedZones.isEmpty() && matchedSafeZones.isEmpty()) {
            val recentSame = _state.value.riskAlerts.firstOrNull {
                (it.category == "Güvenli Bölge Dışı" || it.category == "Güvenli Alan Çıkışı") &&
                    now - it.timestamp < 5 * 60_000L
            }
            if (recentSame == null) {
                val alert = RiskAlert(
                    id = UUID.randomUUID().toString().take(8),
                    timestamp = now,
                    severity = AlertSeverity.HIGH,
                    category = "Güvenli Bölge Dışı",
                    sourceApp = "Konum Takibi",
                    title = "${_state.value.childName.ifBlank { "Çocuk" }} Güvenli Bölge Dışında",
                    detail = "Güncel konum: $label (${String.format(Locale.US, "%.4f", lat)}, ${String.format(Locale.US, "%.4f", lon)})",
                    matchedKeywords = listOf("Geofence"),
                    latitude = lat,
                    longitude = lon
                )
                addRiskAlert(alert)
                if (_state.value.role == DeviceRole.CHILD) {
                    relayClient.sendJson(alertToJson(alert))
                }
            }
        }

        if (_state.value.role == DeviceRole.CHILD) {
            val movedEnough = lastLocationSentLat.isNaN() ||
                GeofenceMath.distanceMeters(lastLocationSentLat, lastLocationSentLon, lat, lon) >= 15f
            val zoneChanged = enteredZones.isNotEmpty() || exitedZones.isNotEmpty()
            val staleSend = (now - lastLocationSentMs) >= 60_000L
            if (movedEnough || zoneChanged || staleSend) {
                lastLocationSentMs = now
                lastLocationSentLat = lat
                lastLocationSentLon = lon
                relayClient.sendJson(JSONObject().apply {
                    put("type", "LOCATION_UPDATE")
                    put("childId", _state.value.childId)
                    put("lat", lat)
                    put("lon", lon)
                    put("accuracy", accuracy.toDouble())
                    put("label", point.addressLabel)
                    put("zoneName", zoneLabel)
                })
            }
        }
        persistConfig()
    }

    /** v3.7.0: UsageStatsManager'dan gelen günlük uygulama kullanım dakikalarını günceller. */
    fun syncDeviceAppUsageStats(usageMinutesMap: Map<String, Int>) {
        if (usageMinutesMap.isEmpty() || _state.value.role != DeviceRole.CHILD) return
        var changed = false
        _state.update { st ->
            val updatedRules = st.appRules.map { rule ->
                val realMin = usageMinutesMap[rule.packageName]
                if (realMin != null && realMin > rule.usedMinutesToday) {
                    changed = true
                    rule.copy(usedMinutesToday = realMin)
                } else rule
            }
            if (!changed) st else syncActiveIntoChildren(st.copy(appRules = updatedRules))
        }
        if (changed) {
            persistConfig()
            sendChildSnapshot()
        }
    }

    /** v3.6.0: Harici VPN bağlantısı tespit edildiğinde veliye yüksek öncelikli sesli uyarı gönderir. */
    fun reportExternalVpnDetected() {
        val s = _state.value
        if (s.role != DeviceRole.CHILD || !s.childActivated || !s.isProtectionActive || s.isManualUnlocked) return
        if (!isScreenActivelyInUse() || isStudyOrSchoolModeActive(s)) return
        val now = System.currentTimeMillis()
        if (now - lastExternalVpnAlertMs < 3 * 60_000L) return
        lastExternalVpnAlertMs = now
        val alert = RiskAlert(
            id = UUID.randomUUID().toString().take(8),
            timestamp = now,
            severity = AlertSeverity.CRITICAL,
            category = "Harici VPN Tespiti",
            sourceApp = s.thisDeviceName,
            title = "🛡️ ${s.childName.ifBlank { "Çocuk" }} Cihazında Aktif VPN Tespit Edildi!",
            detail = "Çocuk cihazında EvlatGüvende dışında harici bir VPN bağlantısı (TRANSPORT_VPN) etkinleştirildi. İnternet filtresi atlatılıyor olabilir.",
            matchedKeywords = listOf("VPN", "TRANSPORT_VPN")
        )
        addRiskAlert(alert)
        relayClient.sendJson(alertToJson(alert))
    }

    /** v3.6.0 & v1.2.3: Yalnızca ekran aktifken gerçek kullanıcı ön plan girişimlerini bildirir. */
    fun reportBlockedAppAttempt(packageName: String, reason: String) {
        val s = _state.value
        if (s.role != DeviceRole.CHILD || !s.childActivated) return
        if (!isScreenActivelyInUse() || isEssentialSystemPackage(packageName) || isStudyOrSchoolModeActive(s)) return
        val now = System.currentTimeMillis()
        val prev = blockedAppAlertThrottle[packageName] ?: 0L
        if (now - prev < 60_000L) return
        blockedAppAlertThrottle[packageName] = now
        val appLabel = resolveAppLabel(packageName)
        val alert = RiskAlert(
            id = UUID.randomUUID().toString().take(8),
            timestamp = now,
            severity = AlertSeverity.HIGH,
            category = "Yasaklı Uygulama Girişimi",
            sourceApp = appLabel,
            title = "🚫 Yasaklı Uygulama Açma Girişimi: $appLabel",
            detail = "${s.childName.ifBlank { "Çocuk" }} engellenmiş uygulamayı açmaya çalıştı ($reason).",
            matchedKeywords = listOf(appLabel, packageName)
        )
        addRiskAlert(alert)
        relayClient.sendJson(alertToJson(alert))
    }

    fun incrementUsageMinute(activePackage: String?) {
        var eduAppLabel: String? = null
        val today = todayDateKey()
        lastUsageSecondStampMs = System.currentTimeMillis()
        val activeSlotActivity = resolveCurrentScheduleActivity(_state.value)
        val countTowardsFreeQuota = activeSlotActivity == ScheduleActivityType.FREE_TIME
        _state.update { state ->
            val poolSec = state.localUsedSecondsToday + state.otherDevicesUsedSecondsToday
            val newUsed = if (!countTowardsFreeQuota) {
                state.usedMinutesToday
            } else if (poolSec > 0) {
                maxOf(state.usedMinutesToday, poolSec / 60)
            } else {
                state.usedMinutesToday + 1
            }
            var activeCat = AppCategory.OTHER
            val updatedApps = if (activePackage != null) {
                state.appRules.map { rule ->
                    if (rule.packageName == activePackage) {
                        activeCat = rule.category
                        if (rule.category == AppCategory.EDUCATION) {
                            eduAppLabel = rule.appName
                        }
                        rule.copy(usedMinutesToday = rule.usedMinutesToday + 1)
                    } else rule
                }
            } else state.appRules

            val entertainmentBrowsers = setOf(
                "com.android.chrome", "org.mozilla.firefox", "com.sec.android.app.sbrowser",
                "com.microsoft.emmx", "com.opera.browser", "com.brave.browser"
            )
            val isBrowserUsage = activePackage != null && activePackage in entertainmentBrowsers && !activeInAppEduPortal
            val existingDay = state.dailyCategoryUsage[today] ?: CategoryUsageRecord("Bugün")
            val updatedDay = when {
                activeCat == AppCategory.EDUCATION -> existingDay.copy(educationMinutes = existingDay.educationMinutes + 1)
                activeCat == AppCategory.GAME -> existingDay.copy(gameMinutes = existingDay.gameMinutes + 1)
                activeCat == AppCategory.SOCIAL -> existingDay.copy(socialMinutes = existingDay.socialMinutes + 1)
                activeCat == AppCategory.VIDEO -> existingDay.copy(videoMinutes = existingDay.videoMinutes + 1)
                isBrowserUsage -> existingDay.copy(videoMinutes = existingDay.videoMinutes + 1)
                else -> existingDay.copy(otherMinutes = existingDay.otherMinutes + 1)
            }
            val newUsageMap = state.dailyCategoryUsage + (today to updatedDay)
            val showEyeRest = state.eyeRestReminderVisible || (newUsed > 0 && newUsed % 20 == 0)

            syncActiveIntoChildren(
                state.copy(
                    usedMinutesToday = newUsed,
                    appRules = updatedApps,
                    dailyCategoryUsage = newUsageMap,
                    eyeRestReminderVisible = showEyeRest
                )
            )
        }
        eduAppLabel?.let { label ->
            recordEducationalStudySeconds(60, label)
        }
        persistConfig()
        sendChildSnapshot()
    }

    @Volatile
    var currentForegroundPackageHint: String = ""
        private set

    @Volatile
    private var cachedLauncherPkg: String? = null
    private var cachedLauncherCheckedAtMs: Long = 0L

    fun updateForegroundAppHint(packageName: String) {
        if (packageName.isNotBlank() && !isEssentialSystemPackage(packageName)) {
            currentForegroundPackageHint = packageName
        }
    }

    fun isBrowserPackage(packageName: String): Boolean {
        if (packageName.isBlank()) return false
        val lower = packageName.lowercase()
        return lower == "com.android.chrome" ||
            lower == "org.mozilla.firefox" ||
            lower == "com.sec.android.app.sbrowser" ||
            lower == "com.microsoft.emmx" ||
            lower == "com.opera.browser" ||
            lower == "com.brave.browser" ||
            lower.contains("browser")
    }

    private fun isScreenInteractiveRaw(): Boolean {
        return runCatching {
            val pm = appContext.getSystemService(Context.POWER_SERVICE) as? PowerManager
            pm?.isInteractive ?: true
        }.getOrDefault(true)
    }

    private fun isKeyguardLockedRaw(): Boolean {
        return runCatching {
            val km = appContext.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
            km?.isKeyguardLocked ?: false
        }.getOrDefault(false)
    }

    fun isScreenActivelyInUse(): Boolean = isScreenInteractiveRaw() && !isKeyguardLockedRaw()

    fun isStudyOrSchoolModeActive(state: GuardianUiState = _state.value): Boolean {
        if (isCountdownOverrideActive(state)) return false
        val slotActivity = resolveCurrentScheduleActivity(state)
        if (slotActivity != ScheduleActivityType.FREE_TIME) return true
        val overrideOff = !state.studyModeActive && state.studyModeOverrideDateKey == todayDateKey()
        return state.studyModeActive ||
            state.webFilter.studyModeWhitelistOnly ||
            (!overrideOff && (
                isScheduleBlockingNow(state.schedules, ScheduleMode.STUDY_MODE) ||
                    isWeeklyScheduleBlockingNow(state.weeklySchedules, ScheduleMode.STUDY_MODE) ||
                    state.activeSchoolRoutine
                ))
    }

    private fun resolveDefaultLauncherPackage(): String {
        val now = System.currentTimeMillis()
        val existing = cachedLauncherPkg
        if (existing != null && now - cachedLauncherCheckedAtMs < 60_000L) return existing
        val resolved = runCatching {
            val homeIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
            appContext.packageManager.resolveActivity(homeIntent, PackageManager.MATCH_DEFAULT_ONLY)
                ?.activityInfo?.packageName.orEmpty()
        }.getOrDefault("")
        val safe = if (resolved == appContext.packageName || resolved == "android") "" else resolved
        cachedLauncherPkg = safe
        cachedLauncherCheckedAtMs = now
        return safe
    }

    fun isEssentialSystemPackage(packageName: String): Boolean {
        if (packageName.isBlank()) return false
        if (StudyModeAlertFilter.isSystemOrBackgroundPackage(packageName, appContext.packageName)) return true
        val lower = packageName.lowercase()
        if (lower.contains("deskclock") || lower.contains("clockpackage") || lower == "com.android.clock") {
            return true
        }
        val launcher = resolveDefaultLauncherPackage()
        return launcher.isNotBlank() && packageName == launcher
    }

    fun isAppCurrentlyBlocked(packageName: String): Pair<Boolean, String?> {
        val s = _state.value
        if (!isStrictChildExecutionTarget()) {
            return false to null
        }

        val isOtaAllowed = isOtaInstallBypassActive() && (
            packageName.contains("packageinstaller") ||
                packageName == "com.android.vending" ||
                packageName == "com.android.settings" ||
                packageName == "com.miui.securitycenter" ||
                packageName == "com.samsung.android.lool" ||
                isBrowserPackage(packageName)
            )
        val rule = s.appRules.find { it.packageName == packageName }
        val isNewInstalled = if (rule == null && s.autoBlockNewApps && !isSchoolAllowedPackage(packageName) && !isBrowserPackage(packageName)) {
            runCatching {
                val ai = appContext.packageManager.getApplicationInfo(packageName, 0)
                val isUserThirdParty = (ai.flags and android.content.pm.ApplicationInfo.FLAG_SYSTEM) == 0 &&
                    (ai.flags and android.content.pm.ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) == 0
                if (!isUserThirdParty) false else {
                    val installMs = runCatching {
                        appContext.packageManager.getPackageInfo(packageName, 0).firstInstallTime
                    }.getOrDefault(0L)
                    s.appSetupTimestamp > 0L && installMs > s.appSetupTimestamp
                }
            }.getOrDefault(false)
        } else false

        val studyOverrideOff = !s.studyModeActive && s.studyModeOverrideDateKey == todayDateKey()
        val currentActivity = resolveCurrentScheduleActivity(s)
        val eval = PolicyEvaluator.evaluateAppAccess(
            state = s,
            rule = rule,
            packageName = packageName,
            isEssentialSystem = isEssentialSystemPackage(packageName),
            isOtaAllowed = isOtaAllowed,
            isSchoolWhitelisted = isSchoolAllowedPackage(packageName),
            isBrowser = isBrowserPackage(packageName),
            isNewThirdPartyInstalledAfterSetup = isNewInstalled,
            scheduleBlockingBedtime = isScheduleBlockingNow(s.schedules, ScheduleMode.BEDTIME_LOCK) ||
                isWeeklyScheduleBlockingNow(s.weeklySchedules, ScheduleMode.BEDTIME_LOCK),
            scheduleBlockingSchool = isScheduleBlockingNow(s.schedules, ScheduleMode.STUDY_MODE) ||
                isWeeklyScheduleBlockingNow(s.weeklySchedules, ScheduleMode.STUDY_MODE),
            studyScheduleOverrideActive = studyOverrideOff,
            currentSlotActivity = currentActivity
        )
        return eval.blocked to eval.reason
    }

    fun acknowledgeAlert(alertId: String) {
        val current = _state.value
        val ackBy = current.parentTitle.ifBlank { "Veli" }
        val ackAt = System.currentTimeMillis()
        val targetAlert = current.riskAlerts.find { it.id == alertId }
        _state.update { state ->
            state.copy(
                riskAlerts = state.riskAlerts.map {
                    if (it.id == alertId) it.copy(isAcknowledged = true, acknowledgedByTitle = ackBy, acknowledgedAt = ackAt) else it
                },
                statusBanner = targetAlert?.let { "✅ Uyarı onaylandı: ${it.title}" } ?: state.statusBanner
            )
        }
        if (current.role == DeviceRole.PARENT) {
            relayClient.sendJson(JSONObject().apply {
                put("type", "ALERT_ACKNOWLEDGED")
                put("alertId", alertId)
                put("alertTitle", targetAlert?.title ?: "Risk Uyarısı")
                put("acknowledgedByTitle", ackBy)
                put("acknowledgedAt", ackAt)
                put("senderParentId", current.thisDeviceId)
            })
            if (targetAlert?.category == "Acil Durum / SOS" && current.sosAudioActive) {
                stopSosAudio()
            }
        }
        persistConfig()
    }

    fun deleteRiskAlert(alertId: String) {
        if (_playingSosAlertId.value == alertId) {
            stopSosVoicePlayback()
        }
        runCatching {
            val nm = appContext.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            nm?.cancel(alertId.hashCode())
        }
        _state.update { state ->
            val updatedDeleted = (state.deletedAlertIds + alertId).distinct().takeLast(200)
            syncActiveIntoChildren(
                state.copy(
                    riskAlerts = state.riskAlerts.filterNot { it.id == alertId },
                    deletedAlertIds = updatedDeleted,
                    statusBanner = "Bildirim kaydı temizlendi"
                )
            )
        }
        persistConfig(immediate = true)
    }

    fun clearAllRiskAlerts() {
        stopSosVoicePlayback()
        val clearTs = System.currentTimeMillis()
        runCatching {
            val nm = appContext.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            nm?.cancelAll()
        }
        _state.update { state ->
            syncActiveIntoChildren(
                state.copy(
                    riskAlerts = emptyList(),
                    clearedAlertTimestampMs = maxOf(state.clearedAlertTimestampMs, clearTs),
                    deletedAlertIds = emptyList(),
                    statusBanner = "Tüm bildirimler ve sistem uyarı çubuğu temizlendi"
                )
            )
        }
        persistConfig(immediate = true)
    }

    fun clearAcknowledgedAlerts() {
        val currentPlaying = _playingSosAlertId.value
        val ackIds = _state.value.riskAlerts.filter { it.isAcknowledged }.map { it.id }
        if (currentPlaying != null && currentPlaying in ackIds) {
            stopSosVoicePlayback()
        }
        runCatching {
            val nm = appContext.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            ackIds.forEach { nm?.cancel(it.hashCode()) }
        }
        _state.update { state ->
            val updatedDeleted = (state.deletedAlertIds + ackIds).distinct().takeLast(200)
            syncActiveIntoChildren(
                state.copy(
                    riskAlerts = state.riskAlerts.filterNot { it.isAcknowledged },
                    deletedAlertIds = updatedDeleted,
                    statusBanner = "Onaylanan uyarılar temizlendi"
                )
            )
        }
        persistConfig(immediate = true)
    }

    private fun extractAppIconBase64(packageName: String): String {
        appIconCache[packageName]?.let { return it }
        val encoded = runCatching {
            val drawable = appContext.packageManager.getApplicationIcon(packageName)
            val size = 40
            val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bmp)
            drawable.setBounds(0, 0, size, size)
            drawable.draw(canvas)
            val out = ByteArrayOutputStream()
            @Suppress("DEPRECATION")
            val format = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                Bitmap.CompressFormat.WEBP_LOSSY
            } else {
                Bitmap.CompressFormat.WEBP
            }
            bmp.compress(format, 55, out)
            bmp.recycle()
            Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
        }.getOrDefault("")
        if (encoded.isNotBlank()) {
            appIconCache[packageName] = encoded
        }
        return encoded
    }

    fun scanInstalledApps() {
        val current = _state.value
        // Madde 7: Veli cihazında asla yerel PackageManager uygulama taraması yapılmaz
        if (current.role != DeviceRole.CHILD) return
        val pm = appContext.packageManager
        var setupTs = current.appSetupTimestamp
        if (setupTs <= 0L) {
            setupTs = System.currentTimeMillis()
        }
        val installed = try {
            val launcherPkgs = runCatching {
                val launchIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
                pm.queryIntentActivities(launchIntent, 0).mapNotNull { it.activityInfo?.packageName }.toSet()
            }.getOrDefault(emptySet())

            val candidateApps = LinkedHashMap<String, ApplicationInfo>()
            pm.getInstalledApplications(PackageManager.GET_META_DATA).forEach { app ->
                if (app.packageName != appContext.packageName) {
                    val isLauncher = app.packageName in launcherPkgs
                    val isUserApp = (app.flags and ApplicationInfo.FLAG_SYSTEM) == 0 ||
                        (app.flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0
                    if (isLauncher || isUserApp || isNotableApp(app.packageName)) {
                        candidateApps[app.packageName] = app
                    }
                }
            }

            candidateApps.values
                .map { app ->
                    val label = runCatching { pm.getApplicationLabel(app).toString() }.getOrDefault(app.packageName)
                    val firstInstall = runCatching { pm.getPackageInfo(app.packageName, 0).firstInstallTime }.getOrDefault(0L)
                    val iconB64 = extractAppIconBase64(app.packageName)
                    val existing = current.appRules.find { it.packageName == app.packageName }
                    if (existing != null) {
                        existing.copy(
                            appName = label.ifBlank { existing.appName },
                            firstInstallTime = if (firstInstall > 0L) firstInstall else existing.firstInstallTime,
                            iconBase64 = iconB64.ifBlank { existing.iconBase64 }
                        )
                    } else {
                        val cat = guessCategory(app.packageName, label)
                        val isAllowedSchool = cat == AppCategory.EDUCATION || isSchoolAllowedPackage(app.packageName)
                        val initialBlocked = isBaselineOrNewAppBlocked(
                            appSetupTimestamp = setupTs,
                            firstInstallTime = firstInstall,
                            autoBlockNewApps = current.autoBlockNewApps,
                            isEducationOrAllowed = isAllowedSchool,
                            existingBlocked = null
                        )
                        AppRule(
                            packageName = app.packageName,
                            appName = label,
                            category = cat,
                            isBlocked = initialBlocked,
                            dailyLimitMinutes = 0,
                            usedMinutesToday = 0,
                            firstInstallTime = firstInstall,
                            iconBase64 = iconB64
                        )
                    }
                }
                .sortedBy { it.appName.lowercase(Locale("tr", "TR")) }
        } catch (_: Exception) {
            emptyList()
        }

        if (installed.isNotEmpty() || current.appSetupTimestamp <= 0L) {
            _state.update { st ->
                val targetList = if (installed.isNotEmpty()) installed else st.appRules
                val withDevice = if (st.childId.isNotBlank() && st.thisDeviceId.isNotBlank()) {
                    updateDeviceInChildren(st, st.childId, st.thisDeviceId) { d ->
                        d.copy(appRules = targetList, appSetupTimestamp = setupTs)
                    }
                } else st
                syncActiveIntoChildren(withDevice.copy(appRules = targetList, appSetupTimestamp = setupTs))
            }
            persistConfig()
            sendChildSnapshot()
        }
    }

    private fun isNotableApp(pkg: String): Boolean {
        return pkg.contains("youtube") || pkg.contains("chrome") || pkg.contains("browser") ||
            pkg.contains("whatsapp") || pkg.contains("instagram") || pkg.contains("tiktok")
    }

    private fun guessCategory(pkg: String, label: String): AppCategory {
        val low = "$pkg $label".lowercase()
        return when {
            low.contains("eba") || low.contains("khan") || low.contains("duolingo") || low.contains("school") -> AppCategory.EDUCATION
            low.contains("youtube") || low.contains("netflix") || low.contains("twitch") -> AppCategory.VIDEO
            low.contains("instagram") || low.contains("tiktok") || low.contains("facebook") || low.contains("snapchat") -> AppCategory.SOCIAL
            low.contains("whatsapp") || low.contains("telegram") || low.contains("discord") || low.contains("message") -> AppCategory.COMMUNICATION
            low.contains("game") || low.contains("roblox") || low.contains("brawl") || low.contains("minecraft") -> AppCategory.GAME
            else -> AppCategory.OTHER
        }
    }

    private fun resolveAppLabel(pkg: String): String {
        if (pkg.isBlank()) return "Sistem"
        return _state.value.appRules.find { it.packageName == pkg }?.appName ?: pkg.substringAfterLast('.')
    }

    private fun isScheduleBlockingNow(schedules: List<ScheduleRule>, mode: ScheduleMode): Boolean {
        val cal = Calendar.getInstance()
        val nowMinutes = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
        return schedules.any { rule ->
            if (!rule.enabled || rule.mode != mode) return@any false
            val start = rule.startHour * 60 + rule.startMinute
            val end = rule.endHour * 60 + rule.endMinute
            if (start <= end) {
                nowMinutes in start..end
            } else {
                nowMinutes >= start || nowMinutes <= end
            }
        }
    }

    private fun isWeeklyScheduleBlockingNow(weekly: List<WeeklyDaySchedule>, mode: ScheduleMode): Boolean {
        if (weekly.isEmpty()) return false
        val cal = Calendar.getInstance()
        val dow = when (cal.get(Calendar.DAY_OF_WEEK)) {
            Calendar.MONDAY -> 1
            Calendar.TUESDAY -> 2
            Calendar.WEDNESDAY -> 3
            Calendar.THURSDAY -> 4
            Calendar.FRIDAY -> 5
            Calendar.SATURDAY -> 6
            else -> 7
        }
        val nowMinutes = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
        val rule = weekly.find { it.dayOfWeek == dow } ?: return false
        if (!rule.enabled || rule.mode != mode) return false
        val start = rule.startHour * 60 + rule.startMinute
        val end = rule.endHour * 60 + rule.endMinute
        return if (start <= end) nowMinutes in start..end else (nowMinutes >= start || nowMinutes <= end)
    }

    private fun appendActivityLog(
        type: ActivityType,
        title: String,
        detail: String,
        riskLevel: RiskLevel,
        sourcePackage: String = ""
    ) {
        val entry = ActivityLog(
            id = UUID.randomUUID().toString().take(8),
            timestamp = System.currentTimeMillis(),
            type = type,
            title = title,
            detail = detail,
            riskLevel = riskLevel,
            sourcePackage = sourcePackage
        )
        _state.update { state ->
            state.copy(activityLogs = (listOf(entry) + state.activityLogs).take(60))
        }
    }

    private fun addRiskAlert(alert: RiskAlert) {
        val stNow = _state.value
        if (alert.id in stNow.deletedAlertIds || alert.timestamp <= stNow.clearedAlertTimestampMs) {
            return
        }
        _state.update { state ->
            if (alert.id in state.deletedAlertIds || alert.timestamp <= state.clearedAlertTimestampMs) {
                state
            } else {
                state.copy(riskAlerts = (listOf(alert) + state.riskAlerts.filterNot { it.id == alert.id }).take(40))
            }
        }
        persistConfig()
        if (_state.value.role == DeviceRole.PARENT) {
            if (alert.severity == AlertSeverity.CRITICAL || alert.severity == AlertSeverity.HIGH) {
                NotificationHelper.showUrgentRiskAlert(
                    appContext,
                    alert.id.hashCode(),
                    "🚨 ${alert.title}",
                    "${alert.sourceApp}: ${alert.detail}"
                )
                GuardianVoiceService.speakAnnouncement(
                    appContext,
                    "Acil Uyarı! ${alert.title}. ${alert.detail.take(100)}"
                )
            } else {
                NotificationHelper.showParentAlert(
                    appContext,
                    alert.id.hashCode(),
                    "⚠️ ${alert.title}",
                    "${alert.sourceApp}: ${alert.detail}"
                )
            }
        }
    }

    // --- WebSocket Senkronizasyon ---

    @Volatile
    private var commandSequence: Long = 0L

    private fun nextCommandSequence(): Long {
        commandSequence += 1L
        return commandSequence
    }

    private fun pushPolicyToChild(explicitDeviceId: String? = null) {
        val s = _state.value
        val nowTs = System.currentTimeMillis()
        if (s.role != DeviceRole.PARENT || s.childId.isBlank()) return

        val pool = devicePoolForChild(s, s.childId)
        val singleTarget = if (!explicitDeviceId.isNullOrBlank() && explicitDeviceId != "ALL") {
            resolveActiveDevice(s, explicitDeviceId)?.deviceId
        } else if (pool.isNotEmpty()) {
            resolveActiveDevice(s, s.selectedDeviceId)?.deviceId
        } else {
            null
        }
        val targets: List<String> = if (singleTarget != null) listOf(singleTarget) else listOf("")
        targets.forEach { targetDevId ->
            val lwwDevKey = targetDevId.ifBlank { "ALL" }
            lwwTimestamps["${s.childId}|$lwwDevKey|POLICY_UPDATE"] = nowTs
            relayClient.sendJson(JSONObject().apply {
                put("type", "POLICY_UPDATE")
                put("senderParentId", s.thisDeviceId)
                put("actorTitle", s.parentTitle)
                put("childName", s.childName)
                put("updatedAt", nowTs)
                put("targetChildId", s.childId)
                put("targetDeviceId", targetDevId)
                put("dailyLimitMinutes", s.dailyLimitMinutes)
                put("dailyLimitUpdatedAt", s.dailyLimitUpdatedAt)
                put("studyModeActive", s.studyModeActive)
                put("studyModeOverrideDateKey", s.studyModeOverrideDateKey)
                put("studyModeUpdatedAt", s.studyModeUpdatedAt)
                put("gradeLevel", s.gradeLevel)
                put("maarifRewardMinutes", s.maarifRewardMinutes)
                put("countdownEndMessage", s.countdownEndMessage)
                put("securityLevel", s.securityLevel.name)
                put("parentPin", s.parentPin)
                put("cmdSeq", nextCommandSequence())
                put("dailyRoutine", dailyRoutineToJson(s.dailyRoutine))
                put("weeklyGrid", weeklyGridToJson(s.weeklyGrid))
                put("activeScheduleActivity", s.activeScheduleActivity.name)
                put("routineOverrideDateKey", s.routineOverrideDateKey)
                put("activeBedtimeRoutine", s.activeBedtimeRoutine)
                put("activeSchoolRoutine", s.activeSchoolRoutine)
                put("webFilter", webFilterToJson(s.webFilter))
                put("appRules", appRulesToJson(s.appRules, includeIcons = false))
                put("safeZones", safeZonesToJson(s.safeZones))
                put("weeklySchedules", weeklySchedulesToJson(s.weeklySchedules))
                put("schoolTimetable", schoolTimetableToJson(s.schoolTimetable))
                put("rewardApps", rewardAppsToJson(s.rewardApps))
                put("educationTask", educationTaskToJson(s.educationTask))
                put("autoBlockNewApps", s.autoBlockNewApps)
                put("audioDangerSensitivity", s.audioDangerSensitivity.name)
                put("audioDangerUpdatedAt", s.audioDangerUpdatedAt)
            })
        }
    }

    fun sendChildSnapshot(force: Boolean = false) {
        val s = _state.value
        if (s.role != DeviceRole.CHILD || s.childId.isBlank()) return
        val battery = readBatteryPercent()
        val sound = readSoundMode()
        val liveRemSec = rememberLiveRemainingSeconds(s)
        val now = System.currentTimeMillis()
        val digest = "${s.childId}|${s.gradeLevel}|${s.securityLevel}|$battery|$sound|" +
            "${s.isDeviceLocked}|${s.isProtectionActive}|${s.isManualUnlocked}|${s.countdownEndMs}|" +
            "${s.usedMinutesToday}|${s.dailyLimitMinutes}|${s.dailyLimitUpdatedAt}|${s.bonusMinutesToday}|$liveRemSec|" +
            "${s.weeklyGrid.updatedAt}|${s.activeScheduleActivity.name}|" +
            "${s.totalStars}|${s.currentPlaceLabel}|${s.appRules.sumOf { it.usedMinutesToday }}"
        if (!force && digest == lastSnapshotDigest && (now - lastSnapshotSentMs) < 45_000L) {
            return
        }
        lastSnapshotDigest = digest
        lastSnapshotSentMs = now
        val permsNow = PermissionHelper.collectSummary(appContext)
        val batteryOptOkNow = PermissionHelper.isIgnoringBatteryOptimizations(appContext)
        relayClient.sendJson(JSONObject().apply {
            put("type", "CHILD_SNAPSHOT")
            put("deviceId", s.thisDeviceId)
            put("childId", s.childId)
            put("deviceName", s.thisDeviceName)
            put("childName", s.childName)
            put("ageGroup", s.childAgeGroup.name)
            put("gradeLevel", s.gradeLevel)
            put("securityLevel", s.securityLevel.name)
            put("batteryPercent", battery)
            put("accessibilityOk", permsNow.accessibilityEnabled)
            put("locationOk", permsNow.locationGranted)
            put("batteryOptOk", batteryOptOkNow)
            put("soundMode", sound.name)
            put("isDeviceLocked", s.isDeviceLocked)
            put("isProtectionActive", s.isProtectionActive)
            put("isManualUnlocked", s.isManualUnlocked)
            put("countdownEndMs", s.countdownEndMs)
            put("lockReason", s.lockReason)
            put("usedMinutesToday", s.usedMinutesToday)
            put("dailyLimitMinutes", s.dailyLimitMinutes)
            put("dailyLimitUpdatedAt", s.dailyLimitUpdatedAt)
            put("bonusMinutesToday", s.bonusMinutesToday)
            put("weeklyGrid", weeklyGridToJson(s.weeklyGrid))
            put("activeScheduleActivity", s.activeScheduleActivity.name)
            put("dateKey", todayDateKey())
            put("localUsedSecondsToday", s.localUsedSecondsToday)
            put("localEarnedBonusMinutes", s.localEarnedBonusMinutesToday)
            put("avatarEmoji", s.avatarEmoji)
            put("countdownEndMessage", s.countdownEndMessage)
            // Madde 1+15: Saniyelik canlı geri sayım ve çevrimiçi damgası
            put("remainingSecondsToday", liveRemSec)
            put("lastSeenOnlineMs", System.currentTimeMillis())
            // Madde 9: Cihaz görsel türü snapshot içinde
            put("formFactor", detectFormFactor(Build.MODEL).name)
            put("eduStudySecondsToday", s.eduStudySecondsToday)
            put("autoRewardsEarnedToday", s.autoRewardsEarnedToday)
            put("totalStars", s.totalStars)
            put("eduRedirectGateActive", s.eduRedirectGateActive)
            put("eduRedirectProgressSeconds", s.eduRedirectProgressSeconds)
            put("eduRedirectCompletedDateKey", s.eduRedirectCompletedDateKey)
            put("physicalTaskCompletedRequested", s.physicalTaskCompletedRequested)
            put("entertainmentMinutesToday", s.entertainmentMinutesToday)
            put("autoBlockNewApps", s.autoBlockNewApps)
            put("audioDangerSensitivity", s.audioDangerSensitivity.name)
            put("audioDangerUpdatedAt", s.audioDangerUpdatedAt)
            put("audioDangerCooldownUntilMs", s.audioDangerCooldownUntilMs)
            put("appSetupTimestamp", s.appSetupTimestamp)
            put("sosCooldownUntilMs", s.sosCooldownUntilMs)
            put("appRules", appRulesToJson(s.appRules))
            put("childGoals", childGoalsToJson(s.childGoals))
            put("lat", s.currentLocation.latitude)
            put("lon", s.currentLocation.longitude)
            put("locationLabel", s.currentLocation.addressLabel)
            put("currentPlaceLabel", s.currentPlaceLabel)
            put("placeEnteredAtMs", s.placeEnteredAtMs)
            put("locationHistory", locationHistoryToJson(s.locationHistory.take(25)))
        })
    }

    private fun handleIncomingMessage(msg: JSONObject) {
        when (msg.optString("type")) {
            "REGISTERED" -> {
                val lv = msg.optJSONObject("latestVersion")
                if (lv != null) {
                    val info = OtaUpdateManager.extractUpdateInfo(
                        lv,
                        OtaUpdateManager.currentVersionCode(appContext),
                        _state.value.serverUrl,
                        OtaUpdateManager.currentVersionName(appContext)
                    )
                    handleDiscoveredUpdate(info, notifyIfAvailable = true, forceManual = false)
                }
                val curState = _state.value
                if (curState.role == DeviceRole.CHILD && curState.childActivated) {
                    sendChildSnapshot(force = true)
                } else if (curState.role == DeviceRole.PARENT) {
                    relayClient.sendJson(JSONObject().apply {
                        put("type", "REQUEST_SYNC")
                    })
                    syncLocalChildrenProfilesToServer()
                }
                val activeLic = licenseManager.status()
                if (activeLic is LicenseStatus.Licensed) {
                    val existingKey = appContext.getSharedPreferences("kalkan_license_prefs", Context.MODE_PRIVATE)
                        .getString("license_key", "").orEmpty()
                    if (existingKey.isNotBlank()) {
                        broadcastFamilyLicenseSync(existingKey, activeLic.expiresUtcMs)
                    }
                }
            }
            "FAMILY_LICENSE_SYNC" -> {
                val licKey = msg.optString("licenseKey", "").trim()
                val expiresAtMs = msg.optLong("expiresAtMs", 0L)
                if (licKey.isNotBlank()) {
                    val saved = licenseManager.saveVerifiedActivation(licKey, "", expiresAtMs)
                    if (saved) {
                        val label = msg.optString("planLabel", "Pro")
                        _state.update { it.copy(statusBanner = "✅ Aile lisansı aktifleştirildi: $label") }
                    }
                }
            }
            "REQUEST_SNAPSHOT" -> {
                val curState = _state.value
                if (curState.role == DeviceRole.CHILD && curState.childActivated) {
                    sendChildSnapshot(force = true)
                }
            }
            "APP_UPDATE_AVAILABLE" -> {
                val info = OtaUpdateManager.extractUpdateInfo(
                    msg,
                    OtaUpdateManager.currentVersionCode(appContext),
                    _state.value.serverUrl,
                    OtaUpdateManager.currentVersionName(appContext)
                )
                handleDiscoveredUpdate(info, notifyIfAvailable = true, forceManual = true)
            }
            "PARENT_LIST" -> {
                val arr = msg.optJSONArray("parents") ?: return
                val parents = mutableListOf<ConnectedParentInfo>()
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    parents.add(
                        ConnectedParentInfo(
                            deviceId = o.optString("deviceId"),
                            deviceName = o.optString("deviceName", "Veli Cihazı"),
                            parentTitle = o.optString("parentTitle", "Veli"),
                            contactIdentity = o.optString("contactIdentity", ""),
                            online = o.optBoolean("online", true),
                            avatarEmoji = o.optString("avatarEmoji", "👤"),
                            avatarImageUri = o.optString("avatarImageUri", "")
                        )
                    )
                }
                val prevParentsCount = _state.value.connectedParents.size
                _state.update { it.copy(connectedParents = parents) }
                if (_state.value.role == DeviceRole.PARENT && parents.size > prevParentsCount) {
                    syncLocalChildrenProfilesToServer()
                }
            }
            "PROFILE_AVATAR_SYNC" -> {
                val targetRole = msg.optString("targetRole", "CHILD")
                val incomingTs = msg.optLong("updatedAt", 0L)
                val emoji = msg.optString("emoji", if (targetRole == "PARENT") "👤" else "🧒")
                val imageUri = msg.optString("imageUri", "")
                if (targetRole == "PARENT") {
                    val pId = msg.optString("targetParentId", "")
                    if (pId.isBlank()) return
                    if (!shouldAcceptLww("AVATAR_PARENT|$pId", incomingTs)) return
                    _state.update { st ->
                        val updatedParents = st.connectedParents.map { p ->
                            if (p.deviceId == pId) p.copy(avatarEmoji = emoji, avatarImageUri = imageUri) else p
                        }
                        if (pId == st.thisDeviceId) {
                            st.copy(
                                connectedParents = updatedParents,
                                parentAvatarEmoji = emoji,
                                parentAvatarImageUri = imageUri
                            )
                        } else {
                            st.copy(connectedParents = updatedParents)
                        }
                    }
                    persistConfig()
                } else {
                    val cid = msg.optString("targetChildId", "")
                    if (cid.isBlank()) return
                    if (!shouldAcceptLww("AVATAR_CHILD|$cid", incomingTs)) return
                    _state.update { st ->
                        val updatedChildren = st.children.map { cp ->
                            if (cp.childId == cid) cp.copy(avatarEmoji = emoji, avatarImageUri = imageUri, updatedAt = incomingTs) else cp
                        }
                        if (st.childId == cid) {
                            st.copy(
                                children = updatedChildren,
                                avatarEmoji = emoji,
                                avatarImageUri = imageUri
                            )
                        } else {
                            st.copy(children = updatedChildren)
                        }
                    }
                    persistConfig()
                }
            }
            "PARENT_CHAT" -> {
                if (_state.value.role != DeviceRole.PARENT) return
                val senderId = msg.optString("senderId")
                if (senderId == _state.value.thisDeviceId) return
                val chat = ParentChatMessage(
                    id = msg.optString("id", UUID.randomUUID().toString().take(8)),
                    senderId = senderId,
                    senderTitle = msg.optString("senderTitle", "Diğer Veli"),
                    text = msg.optString("text", ""),
                    timestamp = msg.optLong("timestamp", System.currentTimeMillis()),
                    isVoice = msg.optBoolean("isVoice", false)
                )
                if (chat.text.isNotBlank()) {
                    _state.update { it.copy(parentChatMessages = (it.parentChatMessages + chat).takeLast(60)) }
                    NotificationHelper.showParentAlert(appContext, chat.id.hashCode(), "💬 ${chat.senderTitle}", chat.text)
                    persistConfig()
                }
            }
            "PARENT_LOCATION" -> {
                val devId = msg.optString("deviceId")
                if (devId.isBlank()) return
                val info = ParentLocationInfo(
                    deviceId = devId,
                    parentTitle = msg.optString("parentTitle", "Veli"),
                    latitude = msg.optDouble("lat", 41.0082),
                    longitude = msg.optDouble("lon", 28.9784),
                    addressLabel = msg.optString("label", "Ebeveyn Konumu"),
                    timestamp = msg.optLong("timestamp", System.currentTimeMillis())
                )
                _state.update { st ->
                    val rest = st.parentLocations.filterNot { it.deviceId == devId }
                    st.copy(parentLocations = listOf(info) + rest)
                }
            }
            "PARENT_VOICE" -> {
                if (_state.value.role != DeviceRole.PARENT) return
                if (msg.optString("senderId") == _state.value.thisDeviceId) return
                when (msg.optString("action")) {
                    "START" -> {
                        val title = msg.optString("senderTitle", "Diğer Veli")
                        _state.update {
                            it.copy(
                                voiceState = it.voiceState.copy(active = true, childTalking = true),
                                statusBanner = "$title canlı sesli görüşme başlattı"
                            )
                        }
                        GuardianVoiceService.start(appContext, isParentTalking = false)
                    }
                    "STOP" -> {
                        _state.update {
                            it.copy(voiceState = it.voiceState.copy(active = false, parentTalking = false, childTalking = false))
                        }
                        GuardianVoiceService.stop(appContext)
                    }
                }
            }
            "GOAL_COMPLETED" -> {
                if (_state.value.role != DeviceRole.PARENT) return
                val goal = ChildGoal(
                    id = msg.optString("id", UUID.randomUUID().toString().take(8)),
                    category = msg.optString("category", "Hedef"),
                    title = msg.optString("title", "Kişisel Hedef"),
                    requestedRewardMinutes = msg.optInt("requestedRewardMinutes", 10),
                    status = RewardStatus.PENDING,
                    completedAt = System.currentTimeMillis()
                )
                val cName = msg.optString("childName", _state.value.childName.ifBlank { "Çocuğunuz" })
                val cid = msg.optString("childId", _state.value.childId)
                _state.update { s ->
                    val updatedChildren = s.children.map { cp ->
                        if (cp.childId != cid) cp else {
                            val rest = cp.childGoals.filterNot { it.id == goal.id }
                            cp.copy(childGoals = listOf(goal) + rest)
                        }
                    }
                    if (s.childId == cid) {
                        val rest = s.childGoals.filterNot { it.id == goal.id }
                        s.copy(children = updatedChildren, childGoals = listOf(goal) + rest)
                    } else {
                        s.copy(children = updatedChildren)
                    }
                }
                NotificationHelper.showParentAlert(appContext, goal.id.hashCode(), "🎯 Hedef Tamamlandı!", "$cName '${goal.title}' hedefini tamamladı (+${goal.requestedRewardMinutes} dk onay bekliyor)")
                persistConfig()
            }
            "CHILD_REMOVED" -> {
                if (_state.value.role != DeviceRole.PARENT) return
                if (msg.optString("senderParentId") == _state.value.thisDeviceId) return
                val removedId = msg.optString("childId")
                if (removedId.isBlank()) return
                _state.update { state ->
                    val remaining = state.children.filterNot { it.childId == removedId }
                    if (remaining.isEmpty()) {
                        state.copy(children = emptyList(), childId = "", childName = "", childDevices = emptyList(), selectedDeviceId = "ALL")
                    } else if (state.childId == removedId) {
                        applyProfileToState(state.copy(children = remaining), remaining.first()).copy(selectedDeviceId = "ALL")
                    } else {
                        state.copy(children = remaining)
                    }
                }
                persistConfig()
            }
            "CHILD_PROFILE_SYNC" -> {
                if (_state.value.role != DeviceRole.PARENT) return
                if (msg.optString("senderParentId") == _state.value.thisDeviceId) return
                val cid = msg.optString("childId").trim()
                val cname = msg.optString("childName").trim()
                if (cid.isBlank() || cname.isBlank()) return
                val parsedGrade = msg.optInt("gradeLevel", 5).coerceIn(1, 12)
                val sec = runCatching { SecurityLevel.valueOf(msg.optString("securityLevel")) }.getOrDefault(SecurityLevel.BALANCED)
                val avatarEmoji = msg.optString("avatarEmoji", "🧒").ifBlank { "🧒" }
                val avatarUri = msg.optString("avatarImageUri", "")
                _state.update { st ->
                    val existing = st.children.find { it.childId == cid }
                    val profile = (existing ?: ChildProfile(
                        childId = cid,
                        name = cname,
                        ageGroup = MaarifCurriculumEngine.ageGroupFromGrade(parsedGrade),
                        gradeLevel = parsedGrade,
                        securityLevel = sec,
                        dailyLimitMinutes = sec.defaultDailyLimit,
                        webFilter = WebFilterConfig(
                            blockAdult = sec.blockAdult,
                            blockGambling = sec.blockGambling,
                            blockViolence = sec.blockViolence,
                            blockSocialDistractions = sec.blockSocial
                        ),
                        rewardedDomains = EducationalCatalog.allSites.map { it.domain }
                    )).copy(
                        name = cname,
                        gradeLevel = parsedGrade,
                        ageGroup = MaarifCurriculumEngine.ageGroupFromGrade(parsedGrade),
                        securityLevel = sec,
                        avatarEmoji = avatarEmoji,
                        avatarImageUri = avatarUri.ifBlank { existing?.avatarImageUri.orEmpty() }
                    )
                    val updatedChildren = if (existing != null) {
                        st.children.map { if (it.childId == cid) profile else it }
                    } else {
                        st.children + profile
                    }
                    if (st.childId.isBlank() || st.children.none { it.childId == st.childId }) {
                        applyProfileToState(st.copy(children = updatedChildren), profile)
                    } else {
                        st.copy(children = updatedChildren)
                    }
                }
                persistConfig(immediate = true)
            }
            "DEVICE_LIST" -> {
                val arr = msg.optJSONArray("devices") ?: return
                // v3.3.0 + v1.1.4: Çevrimiçi durumu günceller ve henüz panelde olmayan yeni eşleşmiş çocuk/cihazları ekler.
                val onlineKeys = mutableSetOf<String>()
                val remoteDevices = mutableListOf<RemoteDevEntry>()
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val did = o.optString("deviceId", "").trim()
                    if (did.isBlank()) continue
                    val cid = o.optString("childId", "").trim()
                    val isOnline = o.optBoolean("online", false)
                    if (isOnline) onlineKeys.add("$cid|$did")
                    remoteDevices.add(
                        RemoteDevEntry(
                            childId = cid,
                            deviceId = did,
                            childName = o.optString("childName", "").trim(),
                            deviceName = o.optString("deviceName", "Çocuk Cihazı").trim().ifBlank { "Çocuk Cihazı" },
                            gradeLevel = o.optInt("gradeLevel", 5).coerceIn(1, 12),
                            online = isOnline,
                            lastSeen = o.optLong("lastSeen", System.currentTimeMillis())
                        )
                    )
                }
                var addedOrDiscoveredChild = false
                _state.update { s ->
                    var nextChildren = s.children.map { cp ->
                        cp.copy(devices = cp.devices.map { d -> d.copy(online = (d.childId + "|" + d.deviceId) in onlineKeys) })
                    }
                    if (s.role == DeviceRole.PARENT) {
                        for (rd in remoteDevices) {
                            val resolvedRemoteCid = rd.childId.ifBlank { "c-dev-${rd.deviceId.take(8)}" }
                            val existingById = nextChildren.find { it.childId == resolvedRemoteCid }
                            val existingByName = if (existingById == null && rd.childName.isNotBlank()) {
                                nextChildren.find { it.name.equals(rd.childName, ignoreCase = true) }
                            } else null
                            val matchedChild = existingById ?: existingByName
                            val effectiveChildId = matchedChild?.childId ?: resolvedRemoteCid
                            val hasDevice = matchedChild?.devices?.any { it.deviceId == rd.deviceId } == true
                            if (!hasDevice) {
                                addedOrDiscoveredChild = true
                                val newDev = ChildDeviceInfo(
                                    deviceId = rd.deviceId,
                                    childId = effectiveChildId,
                                    deviceName = rd.deviceName,
                                    online = rd.online,
                                    isLocked = false,
                                    isProtectionActive = true,
                                    lastSeen = rd.lastSeen,
                                    lastSeenOnlineMs = rd.lastSeen
                                )
                                if (matchedChild != null) {
                                    nextChildren = nextChildren.map { cp ->
                                        if (cp.childId != matchedChild.childId) cp
                                        else cp.copy(devices = upsertDevice(cp.devices, newDev))
                                    }
                                } else {
                                    val resolvedName = rd.childName.ifBlank {
                                        rd.deviceName.substringBefore(" - ").ifBlank { "Öğrenci" }
                                    }
                                    val sec = SecurityLevel.BALANCED
                                    val newProfile = ChildProfile(
                                        childId = effectiveChildId,
                                        name = resolvedName,
                                        ageGroup = MaarifCurriculumEngine.ageGroupFromGrade(rd.gradeLevel),
                                        gradeLevel = rd.gradeLevel,
                                        securityLevel = sec,
                                        dailyLimitMinutes = sec.defaultDailyLimit,
                                        webFilter = WebFilterConfig(
                                            blockAdult = sec.blockAdult,
                                            blockGambling = sec.blockGambling,
                                            blockViolence = sec.blockViolence,
                                            blockSocialDistractions = sec.blockSocial
                                        ),
                                        devices = listOf(newDev),
                                        rewardedDomains = EducationalCatalog.allSites.map { it.domain }
                                    )
                                    nextChildren = nextChildren + newProfile
                                }
                            }
                        }
                    }
                    val needsSelection = s.role == DeviceRole.PARENT &&
                        nextChildren.isNotEmpty() &&
                        (s.childId.isBlank() || nextChildren.none { it.childId == s.childId })
                    val baseState = if (needsSelection) {
                        val firstChild = nextChildren.first()
                        applyProfileToState(s.copy(children = nextChildren), firstChild).copy(
                            statusBanner = if (addedOrDiscoveredChild) "${firstChild.name} cihazı eşleştirildi" else s.statusBanner
                        )
                    } else {
                        val updatedTopDevs = if (s.childId.isNotBlank()) {
                            devicePoolForChild(s.copy(children = nextChildren), s.childId).map { d ->
                                d.copy(online = (d.childId + "|" + d.deviceId) in onlineKeys)
                            }
                        } else {
                            s.childDevices.map { d -> d.copy(online = (d.childId + "|" + d.deviceId) in onlineKeys) }
                        }
                        s.copy(children = nextChildren, childDevices = updatedTopDevs)
                    }
                    syncFocusedChildDevices(baseState)
                }
                if (addedOrDiscoveredChild) {
                    persistConfig(immediate = true)
                }
            }
            "COMMAND", "LOCK", "UNLOCK", "PIN_UNLOCK", "REMOTE_UNLOCK" -> handleCommandFromParent(msg)
            "PHYSICAL_TASK_REQUEST" -> {
                if (_state.value.role != DeviceRole.PARENT) return
                val cid = msg.optString("childId", _state.value.childId)
                val cname = msg.optString("childName", _state.value.childName.ifBlank { "Çocuk" })
                val taskTitle = msg.optString("taskTitle", "Eğitim / Aile İçi Görev")
                _state.update { s ->
                    val updatedChildren = s.children.map { cp ->
                        if (cp.childId == cid) cp.copy(physicalTaskCompletedRequested = true, eduRedirectGateActive = true) else cp
                    }
                    if (s.childId == cid) {
                        s.copy(
                            children = updatedChildren,
                            physicalTaskCompletedRequested = true,
                            statusBanner = "📚 $cname '$taskTitle' görevini tamamladığını bildirdi! Onay bekliyor."
                        )
                    } else {
                        s.copy(children = updatedChildren, statusBanner = "📚 $cname '$taskTitle' görevini tamamladığını bildirdi!")
                    }
                }
                NotificationHelper.showParentAlert(
                    appContext,
                    ("ptask_$cid").hashCode(),
                    "📚 Görev Onayı Bekleniyor",
                    "$cname '$taskTitle' görevini tamamladı. Ekranı açmak için onaylayın."
                )
                persistConfig()
            }
            "POLICY_UPDATE" -> handlePolicyFromParent(msg)
            "CHILD_SNAPSHOT" -> handleSnapshotFromChild(msg)
            "RISK_ALERT" -> handleRiskAlertFromChild(msg)
            "SOS_VOICE_MESSAGE" -> handleSosVoiceMessageFromChild(msg)
            "PARENT_COMMAND_CONFLICT" -> {
                if (_state.value.role != DeviceRole.PARENT) return
                val conflictMsg = msg.optString("conflictMessage", "").trim()
                if (conflictMsg.isNotBlank()) {
                    _state.update { it.copy(statusBanner = "🔔 $conflictMsg") }
                    NotificationHelper.showParentAlert(
                        appContext,
                        ("conflict_${msg.optString("targetDeviceId")}").hashCode(),
                        "👨‍👩‍👧 Eş Zamanlı Veli Komutu",
                        conflictMsg
                    )
                }
            }
            "CHILD_POOL_SYNC" -> handleChildPoolSync(msg)
            "ALERT_ACKNOWLEDGED" -> handleAlertAcknowledgedFromParent(msg)
            "LOCATION_UPDATE" -> {
                updateLocation(
                    lat = msg.optDouble("lat", 41.0082),
                    lon = msg.optDouble("lon", 28.9784),
                    accuracy = msg.optDouble("accuracy", 15.0).toFloat(),
                    label = msg.optString("label", "Çocuk Konumu"),
                    fromRemote = true,
                    remoteChildId = msg.optString("childId", "")
                )
            }
            "ACTIVITY_LOG" -> {
                val t = runCatching { ActivityType.valueOf(msg.optString("activityType")) }.getOrDefault(ActivityType.SYSTEM)
                val r = runCatching { RiskLevel.valueOf(msg.optString("riskLevel")) }.getOrDefault(RiskLevel.SAFE)
                appendActivityLog(
                    type = t,
                    title = msg.optString("title"),
                    detail = msg.optString("detail"),
                    riskLevel = r,
                    sourcePackage = msg.optString("sourcePackage")
                )
            }
            "REWARD_REQUEST" -> {
                val req = RewardRequest(
                    id = msg.optString("id"),
                    rewardId = msg.optString("rewardId"),
                    rewardTitle = msg.optString("rewardTitle"),
                    costStars = msg.optInt("costStars"),
                    bonusMinutes = msg.optInt("bonusMinutes"),
                    status = RewardStatus.PENDING,
                    requestedAt = System.currentTimeMillis()
                )
                _state.update { it.copy(rewardRequests = listOf(req) + it.rewardRequests) }
                NotificationHelper.showParentAlert(
                    appContext,
                    req.id.hashCode(),
                    "🎁 Yeni Ödül Talebi",
                    "${_state.value.childName}: ${req.rewardTitle} (${req.costStars} ⭐)"
                )
            }
            "EXTRA_TIME_REQUEST" -> {
                val reqId = msg.optString("id", UUID.randomUUID().toString().take(8))
                val cId = msg.optString("childId", _state.value.childId)
                val cName = msg.optString("childName", _state.value.childName).ifBlank { "Çocuk" }
                val reqMins = msg.optInt("requestedMinutes", 15).coerceIn(5, 60)
                val req = ExtraTimeRequest(
                    id = reqId,
                    childId = cId,
                    childName = cName,
                    deviceId = msg.optString("deviceId", ""),
                    requestedMinutes = reqMins,
                    reason = msg.optString("reason", "Ek süre talebi"),
                    status = RewardStatus.PENDING,
                    requestedAt = msg.optLong("requestedAt", System.currentTimeMillis())
                )
                _state.update { st ->
                    if (st.extraTimeRequests.any { it.id == req.id }) st
                    else st.copy(
                        extraTimeRequests = (listOf(req) + st.extraTimeRequests).take(30),
                        statusBanner = "⏳ $cName +$reqMins dk ek süre istedi"
                    )
                }
                NotificationHelper.showParentAlert(
                    appContext,
                    req.id.hashCode(),
                    "⏳ Süre İsteği: $cName",
                    "$cName +$reqMins dk ek süre istiyor (${req.reason})."
                )
            }
            "HOMEWORK_SCAN" -> {
                val rec = HomeworkScanRecord(
                    id = msg.optString("id", UUID.randomUUID().toString().take(8)),
                    timestamp = msg.optLong("timestamp", System.currentTimeMillis()),
                    subject = msg.optString("subject", "Ödev"),
                    rawText = msg.optString("rawText", ""),
                    items = emptyList(),
                    netMinutesDelta = msg.optInt("netMinutesDelta", 0),
                    coachMessage = msg.optString("coachMessage", "")
                )
                _state.update { s ->
                    syncActiveIntoChildren(
                        s.copy(
                            homeworkScans = (listOf(rec) + s.homeworkScans).take(25),
                            latestCoachMessage = rec.coachMessage
                        )
                    )
                }
                appendActivityLog(ActivityType.SYSTEM, "Ödev Taraması (${rec.subject})", rec.coachMessage, RiskLevel.SAFE)
            }
            "SPEECH_BEHAVIOR" -> {
                val isPos = msg.optBoolean("isPositive", true)
                val delta = msg.optInt("minutesDelta", 0)
                val ev = SpeechBehaviorEvent(
                    id = msg.optString("id", UUID.randomUUID().toString().take(8)),
                    timestamp = msg.optLong("timestamp", System.currentTimeMillis()),
                    spokenText = msg.optString("spokenText", ""),
                    isPositive = isPos,
                    matchedPhrases = emptyList(),
                    minutesDelta = delta,
                    feedbackMessage = msg.optString("feedbackMessage", "")
                )
                _state.update { s ->
                    syncActiveIntoChildren(
                        s.copy(
                            speechEvents = (listOf(ev) + s.speechEvents).take(40),
                            latestCoachMessage = ev.feedbackMessage
                        )
                    )
                }
            }
            "HABIT_EVENT" -> {
                val ev = HabitEvent(
                    id = msg.optString("id", UUID.randomUUID().toString().take(8)),
                    timestamp = msg.optLong("timestamp", System.currentTimeMillis()),
                    category = msg.optString("category", "Alışkanlık"),
                    title = msg.optString("title", ""),
                    coachFeedback = msg.optString("coachFeedback", ""),
                    minutesDelta = msg.optInt("minutesDelta", 0),
                    isPositive = msg.optBoolean("isPositive", true)
                )
                _state.update { s ->
                    syncActiveIntoChildren(s.copy(habitEvents = (listOf(ev) + s.habitEvents).take(40)))
                }
            }
        }
    }

    // --- Fiziki Ödev Değerlendirme, Sesli Davranış Koçu ve Yaşayan Alışkanlıklar ---

    fun submitScannedHomework(rawText: String, subjectHint: String = "Matematik"): HomeworkScanRecord {
        val record = HomeworkEvaluator.evaluateScannedText(rawText, subjectHint)
        val correctCount = record.items.count { it.isCorrect }

        _state.update { state ->
            val newBonus = state.bonusMinutesToday + record.netMinutesDelta
            val newStars = (state.totalStars + correctCount * 5).coerceAtLeast(0)
            val habitEv = HabitEvent(
                id = UUID.randomUUID().toString().take(8),
                timestamp = System.currentTimeMillis(),
                category = "Ödev",
                title = "${record.subject} Ödev Değerlendirmesi (${correctCount}/${record.items.size} doğru)",
                coachFeedback = record.coachMessage,
                minutesDelta = record.netMinutesDelta,
                isPositive = record.netMinutesDelta >= 0
            )
            val updated = state.copy(
                bonusMinutesToday = newBonus,
                totalStars = newStars,
                homeworkScans = (listOf(record) + state.homeworkScans).take(25),
                habitEvents = (listOf(habitEv) + state.habitEvents).take(40),
                latestCoachMessage = record.coachMessage,
                statusBanner = record.coachMessage
            )
            syncActiveIntoChildren(refreshHabitBadges(updated))
        }

        appendActivityLog(
            type = ActivityType.SYSTEM,
            title = "Fiziki Ödev Tarandı (${record.subject})",
            detail = record.coachMessage,
            riskLevel = if (record.netMinutesDelta >= 0) RiskLevel.SAFE else RiskLevel.CAUTION
        )

        if (_state.value.role == DeviceRole.CHILD) {
            relayClient.sendJson(JSONObject().apply {
                put("type", "HOMEWORK_SCAN")
                put("id", record.id)
                put("timestamp", record.timestamp)
                put("subject", record.subject)
                put("rawText", record.rawText.take(300))
                put("netMinutesDelta", record.netMinutesDelta)
                put("coachMessage", record.coachMessage)
            })
            sendChildSnapshot()
        }
        persistConfig()
        return record
    }

    fun fixHomeworkQuestion(scanId: String, questionId: String, correctedAnswer: String): Boolean {
        val targetScan = _state.value.homeworkScans.find { it.id == scanId } ?: return false
        val targetItem = targetScan.items.find { it.id == questionId } ?: return false
        if (targetItem.isCorrect || targetItem.wasFixed) return false

        val nowCorrect = HomeworkEvaluator.checkCorrectedAnswer(targetItem, correctedAnswer)
        if (!nowCorrect) {
            _state.update {
                it.copy(
                    latestCoachMessage = "Henüz tam doğru değil 🤔 İpucu: ${targetItem.explanation}",
                    statusBanner = "Tekrar dene! ${targetItem.explanation}"
                )
            }
            return false
        }

        val coachMsg = "Harika! Yanlışını bulup düzelttiğin için +5 dk ekran süresi ve +5 ⭐ kazandın 🌟"
        _state.update { state ->
            val updatedScans = state.homeworkScans.map { scan ->
                if (scan.id != scanId) scan else {
                    val newItems = scan.items.map { item ->
                        if (item.id == questionId) {
                            item.copy(
                                studentAnswer = correctedAnswer,
                                isCorrect = true,
                                wasFixed = true,
                                minutesDelta = item.minutesDelta + 5
                            )
                        } else item
                    }
                    scan.copy(
                        items = newItems,
                        netMinutesDelta = newItems.sumOf { it.minutesDelta },
                        coachMessage = coachMsg
                    )
                }
            }
            val habitEv = HabitEvent(
                id = UUID.randomUUID().toString().take(8),
                timestamp = System.currentTimeMillis(),
                category = "Ödev Düzeltme",
                title = "Hata Düzeltildi: ${targetItem.questionText} = ${targetItem.correctAnswer}",
                coachFeedback = coachMsg,
                minutesDelta = 5,
                isPositive = true
            )
            syncActiveIntoChildren(
                refreshHabitBadges(
                    state.copy(
                        bonusMinutesToday = state.bonusMinutesToday + 5,
                        totalStars = state.totalStars + 5,
                        homeworkScans = updatedScans,
                        habitEvents = (listOf(habitEv) + state.habitEvents).take(40),
                        latestCoachMessage = coachMsg,
                        statusBanner = coachMsg
                    )
                )
            )
        }
        appendActivityLog(ActivityType.SYSTEM, "Ödev Hatası Düzeltildi (+5 dk)", coachMsg, RiskLevel.SAFE)
        if (_state.value.role == DeviceRole.CHILD) {
            relayClient.sendJson(JSONObject().apply {
                put("type", "HABIT_EVENT")
                put("category", "Ödev Düzeltme")
                put("title", "Ödev sorusu düzeltildi (+5 dk)")
                put("coachFeedback", coachMsg)
                put("minutesDelta", 5)
                put("isPositive", true)
            })
            sendChildSnapshot()
        }
        persistConfig()
        return true
    }

    fun startSpeechBehaviorCoach() {
        speechCoach.start()
    }

    fun stopSpeechBehaviorCoach(enteredPin: String? = null): Boolean {
        val s = _state.value
        if (s.role == DeviceRole.CHILD && s.speechCoachListening && enteredPin != s.parentPin) {
            return false
        }
        speechCoach.stop()
        return true
    }

    fun processSpokenBehavior(spokenText: String) {
        val assessment = BehaviorAnalyzer.analyzeSpokenPhrase(spokenText)
        if (!assessment.hasPositive && !assessment.hasNegative) {
            _state.update { it.copy(statusBanner = "Duyulan: \"$spokenText\"") }
            return
        }

        val ev = SpeechBehaviorEvent(
            id = UUID.randomUUID().toString().take(8),
            timestamp = System.currentTimeMillis(),
            spokenText = spokenText,
            isPositive = assessment.hasPositive,
            matchedPhrases = assessment.matchedPhrases,
            minutesDelta = assessment.minutesDelta,
            feedbackMessage = assessment.feedbackMessage
        )
        val habitEv = HabitEvent(
            id = UUID.randomUUID().toString().take(8),
            timestamp = System.currentTimeMillis(),
            category = if (assessment.hasPositive) "Güzel Söz" else "Kaba Söz",
            title = "\"$spokenText\"",
            coachFeedback = assessment.feedbackMessage,
            minutesDelta = assessment.minutesDelta,
            isPositive = assessment.hasPositive
        )

        _state.update { state ->
            val updated = state.copy(
                bonusMinutesToday = state.bonusMinutesToday + assessment.minutesDelta,
                totalStars = (state.totalStars + if (assessment.hasPositive) 5 else 0).coerceAtLeast(0),
                speechEvents = (listOf(ev) + state.speechEvents).take(40),
                habitEvents = (listOf(habitEv) + state.habitEvents).take(40),
                latestCoachMessage = assessment.feedbackMessage,
                statusBanner = assessment.feedbackMessage
            )
            syncActiveIntoChildren(refreshHabitBadges(updated))
        }

        if (assessment.hasNegative) {
            val alert = RiskAlert(
                id = UUID.randomUUID().toString().take(8),
                timestamp = System.currentTimeMillis(),
                severity = AlertSeverity.HIGH,
                category = "Sesli Konuşmada Kötü Söz (-5 dk)",
                sourceApp = "Sesli Davranış Koçu",
                title = "${_state.value.childName}: Kaba/Kötü Söz Tespit Edildi (-5 dk)",
                detail = "Duyulan ifade: \"$spokenText\"\nEşleşen: ${assessment.matchedPhrases.joinToString(", ")}",
                matchedKeywords = assessment.matchedPhrases
            )
            addRiskAlert(alert)
            if (_state.value.role == DeviceRole.CHILD) {
                relayClient.sendJson(alertToJson(alert))
            }
        } else {
            appendActivityLog(ActivityType.CONVERSATION, "Güzel Söz (+5 dk)", spokenText, RiskLevel.SAFE)
        }

        if (_state.value.role == DeviceRole.CHILD) {
            relayClient.sendJson(JSONObject().apply {
                put("type", "SPEECH_BEHAVIOR")
                put("id", ev.id)
                put("timestamp", ev.timestamp)
                put("spokenText", ev.spokenText)
                put("isPositive", ev.isPositive)
                put("minutesDelta", ev.minutesDelta)
                put("feedbackMessage", ev.feedbackMessage)
            })
            sendChildSnapshot()
        }
        persistConfig()
    }

    fun logHealthyHabit(category: String) {
        val (title, feedback, bonusDelta) = when (category) {
            "WATER" -> {
                val nextCount = _state.value.waterGlassesToday + 1
                val bonus = if (nextCount == 6) 5 else 0
                Triple(
                    "Su İçildi ($nextCount/6 Bardak 💧)",
                    if (bonus > 0) "Harika! Günde 6 bardak su hedefine ulaştın (+5 dk ve Su Kahramanı rozeti!)" else "Aferin! Sağlıklı kalmak için su içmeye devam et ($nextCount/6).",
                    bonus
                )
            }
            "READING" -> Triple(
                "15 Dk Kitap Okuma Tamamlandı 📖",
                "Kitap okumak hayal gücünü ve kelime hazineni güçlendirir! +5 dk kazandın 🌟",
                5
            )
            else -> Triple(
                "Düzenli Uyku Hazırlığı 🌙",
                "Zamanında uyumak ertesi gün okulda daha dinç olmanı sağlar! +5 ⭐ kazandın.",
                0
            )
        }

        val ev = HabitEvent(
            id = UUID.randomUUID().toString().take(8),
            timestamp = System.currentTimeMillis(),
            category = "Sağlıklı Alışkanlık",
            title = title,
            coachFeedback = feedback,
            minutesDelta = bonusDelta,
            isPositive = true
        )

        _state.update { state ->
            val updated = state.copy(
                waterGlassesToday = if (category == "WATER") state.waterGlassesToday + 1 else state.waterGlassesToday,
                readingMinutesToday = if (category == "READING") state.readingMinutesToday + 15 else state.readingMinutesToday,
                bonusMinutesToday = state.bonusMinutesToday + bonusDelta,
                totalStars = state.totalStars + 5,
                habitEvents = (listOf(ev) + state.habitEvents).take(40),
                latestCoachMessage = feedback,
                statusBanner = feedback
            )
            syncActiveIntoChildren(refreshHabitBadges(updated))
        }

        if (_state.value.role == DeviceRole.CHILD) {
            relayClient.sendJson(JSONObject().apply {
                put("type", "HABIT_EVENT")
                put("category", ev.category)
                put("title", ev.title)
                put("coachFeedback", ev.coachFeedback)
                put("minutesDelta", ev.minutesDelta)
                put("isPositive", true)
            })
            sendChildSnapshot()
        }
        persistConfig()
    }

    private fun refreshHabitBadges(state: GuardianUiState): GuardianUiState {
        val goodSpeechCount = state.speechEvents.count { it.isPositive }
        val hwCorrectCount = state.homeworkScans.sumOf { s -> s.items.count { it.isCorrect } }
        val badges = listOf(
            HabitBadge("b_hw", "Ödev Şampiyonu", "Fiziki ödevde en az 3 doğru cevap", "📝", hwCorrectCount >= 3, "${hwCorrectCount.coerceAtMost(3)}/3"),
            HabitBadge("b_kind", "Nezaket Elçisi", "3 güzel / nazik söz söyle", "💬", goodSpeechCount >= 3, "${goodSpeechCount.coerceAtMost(3)}/3"),
            HabitBadge("b_water", "Su Kahramanı", "Günde 6 bardak su iç", "💧", state.waterGlassesToday >= 6, "${state.waterGlassesToday.coerceAtMost(6)}/6"),
            HabitBadge("b_read", "Kitap Kurdu", "15 dk kitap okuma tamamla", "📖", state.readingMinutesToday >= 15, "${state.readingMinutesToday.coerceAtMost(15)}/15 dk")
        )
        return state.copy(habitBadges = badges)
    }

    private fun handleCommandFromParent(msg: JSONObject) {
        val current = _state.value
        val tgtChild = msg.optString("targetChildId", "")
        val tgtDev = msg.optString("targetDeviceId", "")
        val rawCmd = msg.optString("command", msg.optString("type", "")).trim().uppercase(Locale.US)
        val cmdName = when (rawCmd) {
            "LOCK" -> "LOCK_DEVICE"
            "UNLOCK", "PIN_UNLOCK", "REMOTE_UNLOCK" -> "UNLOCK_DEVICE"
            else -> rawCmd
        }
        val rawIncomingUpdatedAt = msg.optLong("updatedAt", 0L)
        val isLockBucket = cmdName == "LOCK_DEVICE" || cmdName == "UNLOCK_DEVICE" || cmdName == "SET_MANUAL_UNLOCK"
        val lwwBucket = if (isLockBucket) "LOCK_STATE" else cmdName
        // Eski sürümler (updatedAt == 0L) geriye dönük uyumluluk gereği daima geçerli sayılır
        val incomingUpdatedAt = if (rawIncomingUpdatedAt <= 0L && isLockBucket) System.currentTimeMillis() else rawIncomingUpdatedAt
        val lwwKey = "${tgtChild.ifBlank { current.childId }}|${tgtDev.ifBlank { "ALL" }}|$lwwBucket"

        // Çoklu veli senkronizasyonu: Başka bir veli (Parent A) bir çocuğa komut gönderdiyse Parent B Last-Write-Wins ile işler ve bildirim alır
        if (current.role == DeviceRole.PARENT) {
            if (msg.optString("senderParentId", "") == current.thisDeviceId || tgtChild.isBlank()) return
            if (!shouldAcceptLww(lwwKey, incomingUpdatedAt)) return
            val actionSummary = msg.optString("actionSummary", "")
            if (actionSummary.isNotBlank()) {
                NotificationHelper.showParentAlert(
                    appContext,
                    ("pact_${tgtChild}_$cmdName").hashCode(),
                    "👨‍👩‍👧 Diğer Ebeveyn İşlemi",
                    actionSummary
                )
                _state.update { it.copy(statusBanner = actionSummary) }
            }
            when (cmdName) {
                "LOCK_DEVICE", "UNLOCK_DEVICE" -> {
                    val lock = cmdName == "LOCK_DEVICE"
                    val actor = msg.optString("actorTitle", "Diğer Veli").ifBlank { "Diğer Veli" }
                    val reason = msg.optString("reason", "Diğer veli tarafından güncellendi")
                    _state.update { st ->
                        // v3.3.0: Önce hedef cihaza bileşik yazım; top-level yalnızca odak cihazıysa değişir.
                        val targets = resolveTargetDevices(st, tgtChild, tgtDev)
                        var next = st
                        targets.forEach { dev ->
                            next = updateChildProfileDevice(next, tgtChild, dev.deviceId) { d ->
                                d.copy(
                                    isLocked = lock,
                                    isManualUnlocked = !lock,
                                    isProtectionActive = lock,
                                    countdownEndMs = if (!lock) 0L else d.countdownEndMs,
                                    countdownElapsedDeadlineMs = if (!lock) 0L else d.countdownElapsedDeadlineMs,
                                    lastActionBy = actor
                                )
                            }
                        }
                        val isFocusedTarget = st.childId == tgtChild && targets.any { dev ->
                            resolveActiveDevice(st, dev.deviceId)?.deviceId == dev.deviceId
                        }
                        if (isFocusedTarget) {
                            next = next.copy(
                                isDeviceLocked = lock,
                                lockReason = if (lock) reason else "",
                                autoLockSuppressed = !lock,
                                isManualUnlocked = !lock,
                                isProtectionActive = lock,
                                activeActionBy = actor
                            )
                        }
                        // Profil düzeyi kilit alanı yalnızca hedef tek cihazsa güncellenir (çok cihazlıda profil genellemesi yok).
                        if (targets.size == 1) {
                            next = next.copy(children = next.children.map { cp ->
                                if (cp.childId == tgtChild) {
                                    cp.copy(
                                        isDeviceLocked = lock,
                                        lockReason = if (lock) reason else "",
                                        autoLockSuppressed = !lock,
                                        isManualUnlocked = !lock,
                                        isProtectionActive = lock
                                    )
                                } else cp
                            })
                        }
                        syncFocusedChildDevices(next)
                    }
                    persistConfig()
                }
                "SET_MANUAL_UNLOCK" -> {
                    val unlocked = msg.optBoolean("unlocked", true)
                    val actor = msg.optString("actorTitle", "Diğer Veli").ifBlank { "Diğer Veli" }
                    _state.update { st ->
                        val targets = resolveTargetDevices(st, tgtChild, tgtDev)
                        var next = st
                        targets.forEach { dev ->
                            next = updateChildProfileDevice(next, tgtChild, dev.deviceId) { d ->
                                d.copy(
                                    isManualUnlocked = unlocked,
                                    isProtectionActive = !unlocked,
                                    isLocked = if (unlocked) false else d.isLocked,
                                    lastActionBy = actor
                                )
                            }
                        }
                        val isFocusedTarget = st.childId == tgtChild && targets.any { dev ->
                            resolveActiveDevice(st, dev.deviceId)?.deviceId == dev.deviceId
                        }
                        if (isFocusedTarget) {
                            next = next.copy(
                                isManualUnlocked = unlocked,
                                isProtectionActive = !unlocked,
                                isDeviceLocked = if (unlocked) false else st.isDeviceLocked,
                                activeActionBy = actor
                            )
                        }
                        if (targets.size == 1) {
                            next = next.copy(children = next.children.map { cp ->
                                if (cp.childId == tgtChild) cp.copy(isManualUnlocked = unlocked, isProtectionActive = !unlocked, isDeviceLocked = if (unlocked) false else cp.isDeviceLocked) else cp
                            })
                        }
                        syncFocusedChildDevices(next)
                    }
                    persistConfig()
                }
                "SET_PROTECTION_ACTIVE" -> {
                    val active = msg.optBoolean("active", true)
                    _state.update { st ->
                        val targets = resolveTargetDevices(st, tgtChild, tgtDev)
                        var next = st
                        targets.forEach { dev ->
                            next = updateChildProfileDevice(next, tgtChild, dev.deviceId) { d ->
                                d.copy(isProtectionActive = active, isManualUnlocked = !active)
                            }
                        }
                        val isFocusedTarget = st.childId == tgtChild && targets.any { dev ->
                            resolveActiveDevice(st, dev.deviceId)?.deviceId == dev.deviceId
                        }
                        if (isFocusedTarget) {
                            next = next.copy(isProtectionActive = active, isManualUnlocked = !active)
                        }
                        if (targets.size == 1) {
                            next = next.copy(children = next.children.map { cp ->
                                if (cp.childId == tgtChild) cp.copy(isProtectionActive = active, isManualUnlocked = !active) else cp
                            })
                        }
                        syncFocusedChildDevices(next)
                    }
                    persistConfig()
                }
                "START_COUNTDOWN" -> {
                    val mins = msg.optInt("minutes", 0)
                    val actor = msg.optString("actorTitle", "Diğer Veli").ifBlank { "Diğer Veli" }
                    val rawEndMs = msg.optLong("timerEndTime", msg.optLong("countdownEndMs", 0L))
                    val endMs = if (mins > 0) System.currentTimeMillis() + mins * 60_000L else rawEndMs
                    val secLeft = ((endMs - System.currentTimeMillis()) / 1000L).toInt().coerceAtLeast(0)
                    val elapsedDeadline = if (secLeft > 0) MonotonicClock.elapsedRealtimeMs() + secLeft * 1000L else 0L
                    val endMsg = msg.optString("endMessage", "").ifBlank { _state.value.countdownEndMessage }
                    _state.update { st ->
                        val targets = resolveTargetDevices(st, tgtChild, tgtDev)
                        var next = st
                        targets.forEach { dev ->
                            next = updateDeviceInChildren(next, tgtChild, dev.deviceId) { d ->
                                d.copy(
                                    countdownEndMs = endMs,
                                    countdownElapsedDeadlineMs = elapsedDeadline,
                                    countdownEndMessage = endMsg,
                                    remainingSecondsToday = secLeft,
                                    isLocked = false,
                                    lastActionBy = actor
                                )
                            }
                        }
                        val isFocusedTarget = st.childId == tgtChild && targets.any { dev ->
                            resolveActiveDevice(st, dev.deviceId)?.deviceId == dev.deviceId
                        }
                        if (isFocusedTarget) {
                            next = next.copy(
                                countdownEndMs = endMs,
                                countdownElapsedDeadlineMs = elapsedDeadline,
                                countdownRemainingSeconds = secLeft,
                                countdownEndMessage = endMsg,
                                remainingSecondsToday = secLeft,
                                activeBedtimeRoutine = false,
                                activeSchoolRoutine = false,
                                isDeviceLocked = false,
                                activeActionBy = actor
                            )
                        }
                        syncFocusedChildDevices(next).copy(
                            countdownEndMs = if (isFocusedTarget) endMs else next.countdownEndMs,
                            countdownElapsedDeadlineMs = if (isFocusedTarget) elapsedDeadline else next.countdownElapsedDeadlineMs,
                            countdownRemainingSeconds = if (isFocusedTarget) secLeft else next.countdownRemainingSeconds
                        )
                    }
                    persistConfig()
                }
                // Madde 10: Tek kumanda — süre/yıldız/ödül/davranış komutları diğer veliye yansır
                "ADJUST_MINUTES" -> {
                    val delta = msg.optInt("deltaMinutes", 0)
                    val targets = resolveTargetDevices(_state.value, tgtChild, tgtDev).map { it.deviceId }
                    val isFocusedTarget = _state.value.childId == tgtChild && targets.any { devId ->
                        resolveActiveDevice(_state.value, devId)?.deviceId == devId
                    }
                    applyMinuteAdjustmentLocally(
                        deltaMinutes = delta,
                        targetChildId = tgtChild,
                        targetDeviceIds = targets,
                        affectsLocal = isFocusedTarget
                    )
                }
                "ADJUST_STARS" -> {
                    val delta = msg.optInt("deltaStars", 0)
                    _state.update { st ->
                        // v3.3.0: Profil her zaman hedef çocuğa; top-level yalnızca odak cihaz aynıysa.
                        val updatedChildren = st.children.map { cp ->
                            if (cp.childId == tgtChild) cp.copy(totalStars = (cp.totalStars + delta).coerceAtLeast(0)) else cp
                        }
                        val isFocusedTarget = st.childId == tgtChild && resolveTargetDevices(st, tgtChild, tgtDev).any { dev ->
                            resolveActiveDevice(st, dev.deviceId)?.deviceId == dev.deviceId
                        }
                        if (isFocusedTarget) {
                            st.copy(children = updatedChildren, totalStars = (st.totalStars + delta).coerceAtLeast(0))
                        } else st.copy(children = updatedChildren)
                    }
                    persistConfig()
                }
                "GRANT_REWARD" -> {
                    val stars = msg.optInt("stars", 0)
                    val bonus = msg.optInt("bonusMinutes", 0)
                    _state.update { st ->
                        // v3.3.0: Profil her zaman hedef çocuğa; top-level yalnızca odak cihaz aynıysa.
                        val updatedChildren = st.children.map { cp ->
                            if (cp.childId == tgtChild) cp.copy(
                                totalStars = (cp.totalStars + stars).coerceAtLeast(0),
                                bonusMinutesToday = cp.bonusMinutesToday + bonus
                            ) else cp
                        }
                        val isFocusedTarget = st.childId == tgtChild && resolveTargetDevices(st, tgtChild, tgtDev).any { dev ->
                            resolveActiveDevice(st, dev.deviceId)?.deviceId == dev.deviceId
                        }
                        if (isFocusedTarget) {
                            st.copy(
                                children = updatedChildren,
                                totalStars = (st.totalStars + stars).coerceAtLeast(0),
                                bonusMinutesToday = st.bonusMinutesToday + bonus
                            )
                        } else st.copy(children = updatedChildren)
                    }
                    persistConfig()
                }
                "BEHAVIOR_FEEDBACK" -> {
                    val deltaMin = msg.optInt("deltaMinutes", 0)
                    val deltaStars = msg.optInt("deltaStars", 0)
                    _state.update { st ->
                        // v3.3.0: Profil her zaman hedef çocuğa; top-level yalnızca odak cihaz aynıysa.
                        val updatedChildren = st.children.map { cp ->
                            if (cp.childId == tgtChild) cp.copy(
                                bonusMinutesToday = cp.bonusMinutesToday + deltaMin,
                                totalStars = (cp.totalStars + deltaStars).coerceAtLeast(0)
                            ) else cp
                        }
                        val isFocusedTarget = st.childId == tgtChild && resolveTargetDevices(st, tgtChild, tgtDev).any { dev ->
                            resolveActiveDevice(st, dev.deviceId)?.deviceId == dev.deviceId
                        }
                        if (isFocusedTarget) {
                            st.copy(
                                children = updatedChildren,
                                bonusMinutesToday = st.bonusMinutesToday + deltaMin,
                                totalStars = (st.totalStars + deltaStars).coerceAtLeast(0)
                            )
                        } else st.copy(children = updatedChildren)
                    }
                    persistConfig()
                }
                "APPROVE_EDU_TASK" -> {
                    val today = todayDateKey()
                    _state.update { st ->
                        val updatedChildren = st.children.map { cp ->
                            if (cp.childId != tgtChild) cp else cp.copy(
                                eduRedirectGateActive = false,
                                eduRedirectProgressSeconds = 0,
                                eduRedirectCompletedDateKey = today,
                                physicalTaskCompletedRequested = false,
                                isDeviceLocked = false,
                                lockReason = "",
                                devices = cp.devices.map { d -> d.copy(isLocked = false) }
                            )
                        }
                        if (st.childId == tgtChild) {
                            syncFocusedChildDevices(
                                st.copy(
                                    children = updatedChildren,
                                    eduRedirectGateActive = false,
                                    eduRedirectProgressSeconds = 0,
                                    eduRedirectCompletedDateKey = today,
                                    physicalTaskCompletedRequested = false,
                                    isDeviceLocked = false,
                                    lockReason = ""
                                )
                            )
                        } else {
                            st.copy(children = updatedChildren)
                        }
                    }
                    persistConfig()
                }
                "START_EDU_REDIRECT" -> {
                    _state.update { st ->
                        val updatedChildren = st.children.map { cp ->
                            if (cp.childId != tgtChild) cp else cp.copy(
                                eduRedirectGateActive = true,
                                eduRedirectProgressSeconds = 0,
                                isDeviceLocked = false
                            )
                        }
                        if (st.childId == tgtChild) {
                            st.copy(
                                children = updatedChildren,
                                eduRedirectGateActive = true,
                                eduRedirectProgressSeconds = 0,
                                isDeviceLocked = false
                            )
                        } else {
                            st.copy(children = updatedChildren)
                        }
                    }
                    persistConfig()
                }
            }
            return
        }

        // Çocuk cihazı oturum izolasyonu: Çift kilit — rol kesinlikle CHILD ve hedef bu cihaz olmalı.
        if (!isStrictChildExecutionTarget(tgtChild, tgtDev)) return
        if (!shouldAcceptLww(lwwKey, incomingUpdatedAt)) return

        when (cmdName) {
            "SET_MANUAL_UNLOCK" -> {
                setManualUnlock(msg.optBoolean("unlocked", true), current.thisDeviceId)
            }
            "SET_PROTECTION_ACTIVE" -> {
                setChildProtectionActive(msg.optBoolean("active", true))
            }
            "START_COUNTDOWN" -> {
                val mins = msg.optInt("minutes", 0)
                val rawEndMs = msg.optLong("timerEndTime", msg.optLong("countdownEndMs", 0L))
                val endMs = if (mins > 0) System.currentTimeMillis() + mins * 60_000L else rawEndMs
                val secLeft = ((endMs - System.currentTimeMillis()) / 1000L).toInt().coerceAtLeast(0)
                val elapsedDeadline = if (secLeft > 0) MonotonicClock.elapsedRealtimeMs() + secLeft * 1000L else 0L
                val endMsg = msg.optString("endMessage", "").ifBlank { _state.value.countdownEndMessage }
                _state.update { st ->
                    val withDev = if (st.thisDeviceId.isNotBlank() && st.childId.isNotBlank()) {
                        updateDeviceInChildren(st, st.childId, st.thisDeviceId) { d ->
                            d.copy(
                                countdownEndMs = endMs,
                                countdownElapsedDeadlineMs = elapsedDeadline,
                                countdownEndMessage = endMsg,
                                remainingSecondsToday = secLeft,
                                isLocked = false
                            )
                        }
                    } else st
                    syncActiveIntoChildren(
                        syncFocusedChildDevices(
                            withDev.copy(
                                countdownEndMs = endMs,
                                countdownElapsedDeadlineMs = elapsedDeadline,
                                countdownRemainingSeconds = secLeft,
                                countdownEndMessage = endMsg,
                                remainingSecondsToday = secLeft,
                                activeBedtimeRoutine = false,
                                activeSchoolRoutine = false,
                                isDeviceLocked = false,
                                lockReason = "",
                                autoLockSuppressed = false,
                                statusBanner = "Veli tarafından geri sayım başlatıldı: ${(secLeft / 60).coerceAtLeast(1)} dk (Rutinler geçici olarak durduruldu)"
                            )
                        )
                    )
                }
                OverlayLockManager.hide(appContext)
                GuardianMonitorService.start(appContext)
                evaluateDailyRoutines()
                persistConfig()
                syncVpnLifecycle()
                sendChildSnapshot()
            }
            "BEHAVIOR_FEEDBACK" -> {
                logBehaviorScore(
                    title = msg.optString("title", "Veli Değerlendirmesi"),
                    deltaMinutes = msg.optInt("deltaMinutes", 0),
                    deltaStars = msg.optInt("deltaStars", 0),
                    category = msg.optString("category", "Davranış")
                )
            }
            "RESOLVE_GOAL" -> {
                resolveChildGoal(msg.optString("goalId"), msg.optBoolean("approve", false))
            }
            "LOCK_DEVICE" -> {
                val reason = msg.optString("reason", "Veli cihazı kilitledi")
                val turnOff = msg.optBoolean("turnOffScreen", false)
                _state.update {
                    syncActiveIntoChildren(
                        it.copy(
                            isDeviceLocked = true,
                            lockReason = reason,
                            autoLockSuppressed = false,
                            isManualUnlocked = false,
                            isProtectionActive = true
                        )
                    )
                }
                OverlayLockManager.showLock(appContext, reason)
                if (turnOff) tryDeviceAdminLockNow()
                syncVpnLifecycle()
            }
            "UNLOCK_DEVICE" -> {
                lastUsageSecondStampMs = 0L
                lastUsageElapsedStampMs = 0L
                _state.update { st ->
                    val withDev = if (st.thisDeviceId.isNotBlank() && st.childId.isNotBlank()) {
                        updateDeviceInChildren(st, st.childId, st.thisDeviceId) { d ->
                            d.copy(
                                isLocked = false,
                                isManualUnlocked = false,
                                isProtectionActive = true,
                                countdownEndMs = 0L,
                                countdownElapsedDeadlineMs = 0L
                            )
                        }
                    } else st
                    syncActiveIntoChildren(
                        syncFocusedChildDevices(
                            withDev.copy(
                                isDeviceLocked = false,
                                lockReason = "",
                                autoLockSuppressed = true,
                                isManualUnlocked = false,
                                isProtectionActive = true,
                                maarifGateRequired = false,
                                eduRedirectGateActive = false,
                                returnHomeNonce = System.nanoTime(),
                                countdownEndMs = 0L,
                                countdownElapsedDeadlineMs = 0L,
                                countdownRemainingSeconds = 0
                            )
                        )
                    )
                }
                OverlayLockManager.hide(appContext)
                OverlayLockManager.hideSmartAppWarning(appContext)
                OverlayLockManager.hideCountdownPill(appContext)
                persistConfig()
                syncVpnLifecycle()
                sendChildSnapshot(force = true)
            }
            "ADJUST_MINUTES" -> {
                applyMinuteAdjustmentLocally(msg.optInt("deltaMinutes", 0))
            }
            "ADJUST_STARS" -> {
                applyStarAdjustmentLocally(msg.optInt("deltaStars", 0), msg.optString("note", "Veli Güncellemesi"))
            }
            "GRANT_REWARD" -> {
                applyRewardLocally(
                    msg.optInt("stars", 5),
                    msg.optInt("bonusMinutes", 15),
                    msg.optString("note", "Veli Ödülü")
                )
            }
            "RESOLVE_REWARD" -> {
                resolveRewardRequest(msg.optString("requestId"), msg.optBoolean("approve", false))
            }
            "RESOLVE_EXTRA_TIME" -> {
                resolveExtraTimeRequest(msg.optString("requestId"), msg.optBoolean("approve", false))
            }
            "VOICE_CALL_START" -> {
                _state.update {
                    it.copy(voiceState = it.voiceState.copy(active = true, parentTalking = true))
                }
                GuardianVoiceService.start(appContext, isParentTalking = false)
            }
            "VOICE_CALL_STOP" -> {
                _state.update {
                    it.copy(voiceState = it.voiceState.copy(active = false, parentTalking = false, childTalking = false))
                }
                GuardianVoiceService.stop(appContext)
            }
            "TTS_ANNOUNCEMENT" -> {
                val text = msg.optString("text")
                if (text.isNotBlank()) {
                    _state.update { it.copy(voiceState = it.voiceState.copy(lastAnnouncement = text)) }
                    GuardianVoiceService.speakAnnouncement(appContext, text)
                }
            }
            "LOUD_SIGNAL" -> {
                GuardianVoiceService.playLoudSignal(appContext)
                _state.update { it.copy(statusBanner = "📢 Veli Süper Sinyal gönderdi!") }
                NotificationHelper.showParentAlert(
                    appContext,
                    2005,
                    "📢 Veli Süper Sinyal",
                    "Veliniz telefonunuza yüksek sesli çağrı sinyali gönderdi."
                )
                appendActivityLog(ActivityType.SYSTEM, "Süper Sinyal Çalındı", "Veli uzaktan maksimum sesli sinyal gönderdi", RiskLevel.SAFE)
            }
            "ALLOW_MAINTENANCE" -> {
                val duration = msg.optLong("durationMs", 120_000L)
                _state.update {
                    it.copy(
                        tamperBypassUntilMs = System.currentTimeMillis() + duration,
                        statusBanner = "Veli geçici kaldırma / ayar izni verdi"
                    )
                }
                OverlayLockManager.hide(appContext)
            }
            "APPROVE_EDU_TASK" -> {
                val today = todayDateKey()
                _state.update { st ->
                    syncActiveIntoChildren(
                        syncFocusedChildDevices(
                            st.copy(
                                eduRedirectGateActive = false,
                                eduRedirectProgressSeconds = 0,
                                eduRedirectCompletedDateKey = today,
                                physicalTaskCompletedRequested = false,
                                isDeviceLocked = false,
                                lockReason = "",
                                returnHomeNonce = System.nanoTime(),
                                statusBanner = "✅ Veliniz görevinizi onayladı! Normal kullanıma dönebilirsiniz."
                            )
                        )
                    )
                }
                OverlayLockManager.hide(appContext)
                OverlayLockManager.hideSmartAppWarning(appContext)
                GuardianVoiceService.speakAnnouncement(appContext, "Veliniz görevinizi onayladı. Ekranınız açıldı.")
                sendChildSnapshot(force = true)
            }
            "START_EDU_REDIRECT" -> {
                _state.update { st ->
                    syncActiveIntoChildren(
                        syncFocusedChildDevices(
                            st.copy(
                                eduRedirectGateActive = true,
                                eduRedirectProgressSeconds = 0,
                                isDeviceLocked = false,
                                isManualUnlocked = false,
                                isProtectionActive = true,
                                statusBanner = "🎓 Veli eğitim ve görev yönlendirmesini başlattı."
                            )
                        )
                    )
                }
                OverlayLockManager.hide(appContext)
                GuardianVoiceService.speakAnnouncement(appContext, "Eğitim ve görev zamanı başladı.")
                sendChildSnapshot(force = true)
            }
            "UNPAIR_DEVICE" -> {
                // v3.3.0: Bileşik kontrol — yalnızca bu cihaz hedeflenmişse ayrıl; "ALL" yayını yok sayılır.
                val targetId = msg.optString("targetDeviceId", "")
                val targetChild = msg.optString("targetChildId", "")
                val ownerMatches = targetChild.isBlank() || targetChild == _state.value.childId
                if (ownerMatches && targetId == _state.value.thisDeviceId) {
                    resetSetup()
                    return
                }
            }
        }
        persistConfig()
    }

    private fun handlePolicyFromParent(msg: JSONObject) {
        val current = _state.value
        val tgtChild = msg.optString("targetChildId", "")
        val tgtDev = msg.optString("targetDeviceId", "")
        val incomingTs = msg.optLong("updatedAt", 0L)
        val policyLwwKey = "${tgtChild.ifBlank { current.childId }}|${tgtDev.ifBlank { "ALL" }}|POLICY_UPDATE"

        if (current.role == DeviceRole.PARENT) {
            if (msg.optString("senderParentId", "") == current.thisDeviceId || tgtChild.isBlank()) return
            if (!shouldAcceptLww(policyLwwKey, incomingTs)) return
            val actionSummary = msg.optString("actionSummary", "")
            if (actionSummary.isNotBlank()) {
                NotificationHelper.showParentAlert(
                    appContext,
                    ("ppol_$tgtChild").hashCode(),
                    "👨‍👩‍👧 Diğer Ebeveyn Ayarı",
                    actionSummary
                )
            }
            val sec = runCatching { SecurityLevel.valueOf(msg.optString("securityLevel")) }.getOrNull()
            val incomingAudioSens = runCatching {
                AudioDangerSensitivity.valueOf(msg.optString("audioDangerSensitivity", ""))
            }.getOrNull()
            val incomingAudioTs = msg.optLong("audioDangerUpdatedAt", incomingTs)
            _state.update { st ->
                val incomingRulesRaw = msg.optJSONArray("appRules")?.let { jsonToAppRules(it) }
                val updatedChildren = st.children.map { cp ->
                    if (cp.childId != tgtChild) cp else {
                        val existingDev = cp.devices.find { it.deviceId == tgtDev }
                        val existingRules = existingDev?.appRules?.ifEmpty { cp.appRules } ?: cp.appRules
                        val mergedRules = mergeIncomingAppRules(existingRules, incomingRulesRaw)
                        val updatedDevs = if (tgtDev.isNotBlank() && tgtDev != "ALL") {
                            cp.devices.map { d ->
                                if (d.deviceId == tgtDev) d.copy(appRules = mergedRules) else d
                            }
                        } else cp.devices
                        val acceptAudioLww = incomingAudioSens != null &&
                            LwwConflictResolver.shouldAccept(cp.audioDangerUpdatedAt, incomingAudioTs)
                        val incomingStudyActive = msg.optBoolean("studyModeActive", cp.studyModeActive)
                        val incomingStudyTs = msg.optLong("studyModeUpdatedAt", incomingTs)
                        val acceptStudyLww = LwwConflictResolver.shouldAccept(cp.studyModeUpdatedAt, incomingStudyTs)
                        val incomingStudyOverride = if (msg.has("studyModeOverrideDateKey")) {
                            msg.optString("studyModeOverrideDateKey", cp.studyModeOverrideDateKey)
                        } else if (!incomingStudyActive) todayDateKey() else ""
                        val incomingLimitTs = msg.optLong("dailyLimitUpdatedAt", incomingTs)
                        val acceptLimitLww = LwwConflictResolver.shouldAccept(cp.dailyLimitUpdatedAt, incomingLimitTs)
                        val incomingGrid = msg.optJSONObject("weeklyGrid")?.let { jsonToWeeklyGrid(it) }
                        val acceptGridLww = incomingGrid != null && LwwConflictResolver.shouldAccept(cp.weeklyGrid.updatedAt, incomingGrid.updatedAt)
                        cp.copy(
                            securityLevel = sec ?: cp.securityLevel,
                            dailyLimitMinutes = if (acceptLimitLww) msg.optInt("dailyLimitMinutes", cp.dailyLimitMinutes) else cp.dailyLimitMinutes,
                            dailyLimitUpdatedAt = if (acceptLimitLww) incomingLimitTs else cp.dailyLimitUpdatedAt,
                            studyModeActive = if (acceptStudyLww) incomingStudyActive else cp.studyModeActive,
                            studyModeOverrideDateKey = if (acceptStudyLww) incomingStudyOverride else cp.studyModeOverrideDateKey,
                            studyModeUpdatedAt = if (acceptStudyLww) incomingStudyTs else cp.studyModeUpdatedAt,
                            gradeLevel = msg.optInt("gradeLevel", cp.gradeLevel).coerceIn(1, 12),
                            maarifRewardMinutes = msg.optInt("maarifRewardMinutes", cp.maarifRewardMinutes),
                            countdownEndMessage = msg.optString("countdownEndMessage", cp.countdownEndMessage).ifBlank { cp.countdownEndMessage },
                            dailyRoutine = msg.optJSONObject("dailyRoutine")?.let { jsonToDailyRoutine(it) } ?: cp.dailyRoutine,
                            weeklyGrid = if (acceptGridLww) incomingGrid!! else cp.weeklyGrid,
                            activeScheduleActivity = msg.optString("activeScheduleActivity", "").let { act ->
                                runCatching { ScheduleActivityType.valueOf(act) }.getOrNull() ?: cp.activeScheduleActivity
                            },
                            webFilter = msg.optJSONObject("webFilter")?.let { jsonToWebFilter(it) } ?: cp.webFilter,
                            appRules = if (tgtDev.isBlank() || resolveActiveDevice(st)?.deviceId == tgtDev) mergedRules else cp.appRules,
                            devices = updatedDevs,
                            safeZones = msg.optJSONArray("safeZones")?.let { jsonToSafeZones(it) } ?: cp.safeZones,
                            weeklySchedules = msg.optJSONArray("weeklySchedules")?.let { jsonToWeeklySchedules(it) } ?: cp.weeklySchedules,
                            schoolTimetable = msg.optJSONArray("schoolTimetable")?.let { jsonToSchoolTimetable(it) } ?: cp.schoolTimetable,
                            rewardApps = msg.optJSONArray("rewardApps")?.let { jsonToRewardApps(it) } ?: cp.rewardApps,
                            educationTask = msg.optJSONObject("educationTask")?.let { jsonToEducationTask(it) } ?: cp.educationTask,
                            autoBlockNewApps = if (msg.has("autoBlockNewApps")) msg.optBoolean("autoBlockNewApps", cp.autoBlockNewApps) else cp.autoBlockNewApps,
                            audioDangerSensitivity = if (acceptAudioLww) incomingAudioSens!! else cp.audioDangerSensitivity,
                            audioDangerUpdatedAt = if (acceptAudioLww) incomingAudioTs else cp.audioDangerUpdatedAt
                        )
                    }
                }
                if (st.childId == tgtChild) {
                    val active = updatedChildren.find { it.childId == tgtChild }
                    if (active != null) syncFocusedChildDevices(applyProfileToState(st.copy(children = updatedChildren), active)) else st.copy(children = updatedChildren)
                } else {
                    st.copy(children = updatedChildren)
                }
            }
            persistConfig()
            return
        }

        if (!isStrictChildExecutionTarget(tgtChild, tgtDev)) return
        if (!shouldAcceptLww(policyLwwKey, incomingTs)) return

        val incomingAudioSens = runCatching {
            AudioDangerSensitivity.valueOf(msg.optString("audioDangerSensitivity", ""))
        }.getOrNull()
        val incomingAudioTs = msg.optLong("audioDangerUpdatedAt", incomingTs)
        _state.update { state ->
            val sec = runCatching { SecurityLevel.valueOf(msg.optString("securityLevel")) }.getOrNull()
                ?: state.securityLevel
            val syncedPin = msg.optString("parentPin", state.parentPin).ifBlank { state.parentPin }
            val newGrade = msg.optInt("gradeLevel", state.gradeLevel).coerceIn(1, 12)
            val newAgeGroup = MaarifCurriculumEngine.ageGroupFromGrade(newGrade)
            val incomingRulesRaw = msg.optJSONArray("appRules")?.let { jsonToAppRules(it) }
            val mergedRules = mergeIncomingAppRules(state.appRules, incomingRulesRaw)
            val acceptAudioLww = incomingAudioSens != null &&
                LwwConflictResolver.shouldAccept(state.audioDangerUpdatedAt, incomingAudioTs)
            val incomingStudyActive = msg.optBoolean("studyModeActive", state.studyModeActive)
            val incomingStudyTs = msg.optLong("studyModeUpdatedAt", incomingTs)
            val acceptStudyLww = LwwConflictResolver.shouldAccept(state.studyModeUpdatedAt, incomingStudyTs)
            val resolvedStudyActive = if (acceptStudyLww) incomingStudyActive else state.studyModeActive
            val resolvedStudyOverride = if (acceptStudyLww) {
                if (msg.has("studyModeOverrideDateKey")) msg.optString("studyModeOverrideDateKey", state.studyModeOverrideDateKey)
                else if (!incomingStudyActive) todayDateKey() else ""
            } else state.studyModeOverrideDateKey
            val incomingLimitTs = msg.optLong("dailyLimitUpdatedAt", incomingTs)
            val acceptLimitLww = LwwConflictResolver.shouldAccept(state.dailyLimitUpdatedAt, incomingLimitTs)
            val incomingGrid = msg.optJSONObject("weeklyGrid")?.let { jsonToWeeklyGrid(it) }
            val acceptGridLww = incomingGrid != null && LwwConflictResolver.shouldAccept(state.weeklyGrid.updatedAt, incomingGrid.updatedAt)
            syncActiveIntoChildren(
                state.copy(
                    parentPin = syncedPin,
                    securityLevel = sec,
                    gradeLevel = newGrade,
                    childAgeGroup = newAgeGroup,
                    maarifRewardMinutes = msg.optInt("maarifRewardMinutes", state.maarifRewardMinutes),
                    countdownEndMessage = msg.optString("countdownEndMessage", state.countdownEndMessage).ifBlank { state.countdownEndMessage },
                    dailyLimitMinutes = if (acceptLimitLww) msg.optInt("dailyLimitMinutes", state.dailyLimitMinutes) else state.dailyLimitMinutes,
                    dailyLimitUpdatedAt = if (acceptLimitLww) incomingLimitTs else state.dailyLimitUpdatedAt,
                    studyModeActive = resolvedStudyActive,
                    studyModeOverrideDateKey = resolvedStudyOverride,
                    studyModeUpdatedAt = if (acceptStudyLww) incomingStudyTs else state.studyModeUpdatedAt,
                    activeSchoolRoutine = if (acceptStudyLww && !resolvedStudyActive) false else state.activeSchoolRoutine,
                    eduRedirectGateActive = if (acceptStudyLww && !resolvedStudyActive) false else state.eduRedirectGateActive,
                    dailyRoutine = msg.optJSONObject("dailyRoutine")?.let { jsonToDailyRoutine(it) } ?: state.dailyRoutine,
                    weeklyGrid = if (acceptGridLww) incomingGrid!! else state.weeklyGrid,
                    webFilter = msg.optJSONObject("webFilter")?.let { jsonToWebFilter(it) } ?: state.webFilter,
                    appRules = mergedRules,
                    safeZones = msg.optJSONArray("safeZones")?.let { jsonToSafeZones(it) } ?: state.safeZones,
                    weeklySchedules = msg.optJSONArray("weeklySchedules")?.let { jsonToWeeklySchedules(it) } ?: state.weeklySchedules,
                    schoolTimetable = msg.optJSONArray("schoolTimetable")?.let { jsonToSchoolTimetable(it) } ?: state.schoolTimetable,
                    rewardApps = msg.optJSONArray("rewardApps")?.let { jsonToRewardApps(it) } ?: state.rewardApps,
                    educationTask = msg.optJSONObject("educationTask")?.let { jsonToEducationTask(it) } ?: state.educationTask,
                    autoBlockNewApps = if (msg.has("autoBlockNewApps")) msg.optBoolean("autoBlockNewApps", state.autoBlockNewApps) else state.autoBlockNewApps,
                    audioDangerSensitivity = if (acceptAudioLww) incomingAudioSens!! else state.audioDangerSensitivity,
                    audioDangerUpdatedAt = if (acceptAudioLww) incomingAudioTs else state.audioDangerUpdatedAt
                )
            )
        }
        persistConfig(immediate = true)
        if (!_state.value.studyModeActive) {
            OverlayLockManager.hideSmartAppWarning(appContext)
        }
        evaluateDailyRoutines()
        AudioDangerMonitorService.syncState(appContext, _state.value)
    }

    private fun handleSnapshotFromChild(msg: JSONObject) {
        val devId = msg.optString("deviceId", "").ifBlank { return }
        val devName = msg.optString("deviceName", "Çocuk Cihazı")
        val cName = msg.optString("childName", "").trim().ifBlank { "Öğrenci" }
        val cId = msg.optString("childId", "").ifBlank {
            "c-${cName.lowercase(Locale("tr", "TR")).filter { it.isLetterOrDigit() }.take(12).ifBlank { "cocuk" }}"
        }
        val ageGrp = runCatching { AgeGroup.valueOf(msg.optString("ageGroup")) }.getOrNull()
        val secLvl = runCatching { SecurityLevel.valueOf(msg.optString("securityLevel")) }.getOrNull()
        val locked = msg.optBoolean("isDeviceLocked", false)
        val manualUnlocked = msg.optBoolean("isManualUnlocked", false)
        val protActive = if (manualUnlocked) false else msg.optBoolean("isProtectionActive", true)
        val cdEndMs = msg.optLong("countdownEndMs", 0L)
        val used = msg.optInt("usedMinutesToday", 0)
        val battery = msg.optInt("batteryPercent", 85)
        // Madde 1+15: Canlı kalan saniye + çevrimiçi damgası + cihaz türü
        val liveRemainingSec = if (msg.has("remainingSecondsToday")) msg.optInt("remainingSecondsToday", -1) else -1
        val snapshotSeenMs = if (msg.has("lastSeenOnlineMs")) msg.optLong("lastSeenOnlineMs", System.currentTimeMillis()) else System.currentTimeMillis()
        val snapshotFormFactor = runCatching { DeviceFormFactor.valueOf(msg.optString("formFactor", "PHONE")) }.getOrDefault(DeviceFormFactor.PHONE)
        val snapshotEndMsg = msg.optString("countdownEndMessage", "").trim()
        val snapshotSoundMode = runCatching { SoundProfileMode.valueOf(msg.optString("soundMode", "NORMAL")) }.getOrDefault(SoundProfileMode.NORMAL)
        val snapshotPlaceLabel = msg.optString("currentPlaceLabel", "")
        val snapshotPlaceEnteredAt = msg.optLong("placeEnteredAtMs", 0L)
        val snapshotHistory = msg.optJSONArray("locationHistory")?.let { jsonToLocationHistory(it) }
        val batteryKey = "$cId|$devId"
        val prevAlerted = lowBatteryAlertedMap[batteryKey]
            ?: _state.value.children.find { it.childId == cId }?.devices?.find { it.deviceId == devId }?.lowBatteryAlerted
            ?: false
        val nextBatteryAlerted = when {
            battery <= 20 -> {
                if (!prevAlerted && _state.value.role == DeviceRole.PARENT) {
                    addRiskAlert(
                        RiskAlert(
                            id = UUID.randomUUID().toString().take(8),
                            timestamp = System.currentTimeMillis(),
                            severity = AlertSeverity.MEDIUM,
                            category = "Düşük Pil Uyarısı",
                            sourceApp = devName,
                            title = "🔋 $cName ($devName) Şarjı %$battery",
                            detail = "Pil %20 ve altına düştü. Şarj %25 üzerine çıkana kadar tekrar bildirim atılmayacaktır."
                        )
                    )
                }
                true
            }
            battery > 25 -> false
            else -> prevAlerted
        }
        lowBatteryAlertedMap[batteryKey] = nextBatteryAlerted

        val incomingAppRules = msg.optJSONArray("appRules")?.let { jsonToAppRules(it) }
        val existingDevAppRules = _state.value.children
            .find { it.childId == cId }?.devices
            ?.find { it.deviceId == devId }?.appRules
            ?: emptyList()
        val devAppRules = mergeIncomingAppRules(existingDevAppRules, incomingAppRules)

        val devInfo = ChildDeviceInfo(
            deviceId = devId,
            childId = cId,
            deviceName = devName,
            online = true,
            isLocked = locked,
            isProtectionActive = protActive,
            isManualUnlocked = manualUnlocked,
            usedMinutesToday = used,
            batteryPercent = battery,
            lowBatteryAlerted = nextBatteryAlerted,
            soundMode = snapshotSoundMode,
            countdownEndMs = cdEndMs,
            countdownEndMessage = snapshotEndMsg.ifBlank { "Ekran molası zamanı" },
            lastSeen = System.currentTimeMillis(),
            formFactor = snapshotFormFactor,
            remainingSecondsToday = liveRemainingSec,
            lastSeenOnlineMs = snapshotSeenMs,
            accessibilityOk = msg.optBoolean("accessibilityOk", true),
            locationOk = msg.optBoolean("locationOk", true),
            batteryOptOk = msg.optBoolean("batteryOptOk", true),
            appRules = devAppRules
        )

        _state.update { state ->
            // v3.3.0: Önce bileşik kimlik (childId) eşleşir; isim eşleşmesi yalnızca childId bilinmiyorken fallback'tir.
            val existingChild = state.children.find { it.childId == cId }
                ?: state.children.find { it.name.equals(cName, ignoreCase = true) }
            val resolvedAge = ageGrp ?: existingChild?.ageGroup ?: AgeGroup.MIDDLE_11_14
            val resolvedSec = secLvl ?: existingChild?.securityLevel ?: SecurityLevel.BALANCED
            val resolvedId = existingChild?.childId ?: cId

            val updatedChild = (existingChild ?: ChildProfile(
                childId = resolvedId,
                name = cName,
                ageGroup = resolvedAge,
                securityLevel = resolvedSec,
                dailyLimitMinutes = resolvedSec.defaultDailyLimit,
                webFilter = WebFilterConfig(
                    blockAdult = resolvedSec.blockAdult,
                    blockGambling = resolvedSec.blockGambling,
                    blockViolence = resolvedSec.blockViolence,
                    blockSocialDistractions = resolvedSec.blockSocial
                ),
                rewardedDomains = EducationalCatalog.allSites.map { it.domain }
            )).let { cp ->
                val parsedGrade = msg.optInt("gradeLevel", cp.gradeLevel).coerceIn(1, 12)
                val incomingLimitTs = msg.optLong("dailyLimitUpdatedAt", 0L)
                val acceptSnapLimit = incomingLimitTs > 0L && LwwConflictResolver.shouldAccept(cp.dailyLimitUpdatedAt, incomingLimitTs)
                val incomingSnapGrid = msg.optJSONObject("weeklyGrid")?.let { jsonToWeeklyGrid(it) }
                val acceptSnapGrid = incomingSnapGrid != null && incomingSnapGrid.updatedAt > 0L &&
                    LwwConflictResolver.shouldAccept(cp.weeklyGrid.updatedAt, incomingSnapGrid.updatedAt)
                val snapActivity = runCatching { ScheduleActivityType.valueOf(msg.optString("activeScheduleActivity", "")) }.getOrNull()
                cp.copy(
                    name = cName,
                    avatarEmoji = msg.optString("avatarEmoji", cp.avatarEmoji).ifBlank { cp.avatarEmoji },
                    ageGroup = MaarifCurriculumEngine.ageGroupFromGrade(parsedGrade),
                    gradeLevel = parsedGrade,
                    securityLevel = resolvedSec,
                    isDeviceLocked = locked,
                    isProtectionActive = protActive,
                    isManualUnlocked = manualUnlocked,
                    lockReason = msg.optString("lockReason", cp.lockReason),
                    countdownEndMessage = snapshotEndMsg.ifBlank { cp.countdownEndMessage },
                    usedMinutesToday = used,
                    dailyLimitMinutes = if (acceptSnapLimit) msg.optInt("dailyLimitMinutes", cp.dailyLimitMinutes) else cp.dailyLimitMinutes,
                    dailyLimitUpdatedAt = if (acceptSnapLimit) incomingLimitTs else cp.dailyLimitUpdatedAt,
                    weeklyGrid = if (acceptSnapGrid) incomingSnapGrid!! else cp.weeklyGrid,
                    activeScheduleActivity = snapActivity ?: cp.activeScheduleActivity,
                    bonusMinutesToday = msg.optInt("bonusMinutesToday", cp.bonusMinutesToday),
                    remainingSecondsToday = liveRemainingSec,
                    eduStudySecondsToday = msg.optInt("eduStudySecondsToday", cp.eduStudySecondsToday),
                    autoRewardsEarnedToday = msg.optInt("autoRewardsEarnedToday", cp.autoRewardsEarnedToday),
                    totalStars = msg.optInt("totalStars", cp.totalStars),
                    eduRedirectGateActive = if (msg.has("eduRedirectGateActive")) msg.optBoolean("eduRedirectGateActive", cp.eduRedirectGateActive) else cp.eduRedirectGateActive,
                    eduRedirectProgressSeconds = msg.optInt("eduRedirectProgressSeconds", cp.eduRedirectProgressSeconds),
                    eduRedirectCompletedDateKey = msg.optString("eduRedirectCompletedDateKey", cp.eduRedirectCompletedDateKey).ifBlank { cp.eduRedirectCompletedDateKey },
                    physicalTaskCompletedRequested = if (msg.has("physicalTaskCompletedRequested")) msg.optBoolean("physicalTaskCompletedRequested", cp.physicalTaskCompletedRequested) else cp.physicalTaskCompletedRequested,
                    entertainmentMinutesToday = msg.optInt("entertainmentMinutesToday", cp.entertainmentMinutesToday),
                    devices = upsertDevice(cp.devices, devInfo.copy(childId = resolvedId)),
                    appRules = if (resolveActiveDevice(state.copy(childId = resolvedId, children = state.children))?.deviceId == devId) {
                        devAppRules.ifEmpty { cp.appRules }
                    } else cp.appRules,
                    childGoals = msg.optJSONArray("childGoals")?.let { jsonToChildGoals(it) } ?: cp.childGoals,
                    soundMode = snapshotSoundMode,
                    currentPlaceLabel = snapshotPlaceLabel.ifBlank { cp.currentPlaceLabel },
                    placeEnteredAtMs = if (snapshotPlaceEnteredAt > 0L) snapshotPlaceEnteredAt else cp.placeEnteredAtMs,
                    locationHistory = snapshotHistory?.ifEmpty { cp.locationHistory } ?: cp.locationHistory,
                    currentLocation = LocationPoint(
                        latitude = msg.optDouble("lat", cp.currentLocation.latitude),
                        longitude = msg.optDouble("lon", cp.currentLocation.longitude),
                        addressLabel = msg.optString("locationLabel", cp.currentLocation.addressLabel),
                        zoneName = snapshotPlaceLabel
                    )
                )
            }

            // Başka çocuk kaydında aynı deviceId kalmışsa temizle (çapraz cihaz sızıntısını önler)
            val updatedChildren = if (existingChild != null) {
                state.children.map { cp ->
                    if (cp.childId == existingChild.childId) {
                        updatedChild
                    } else {
                        val cleaned = cp.devices.filterNot { it.deviceId == devId }
                        if (cleaned.size != cp.devices.size) cp.copy(devices = cleaned) else cp
                    }
                }
            } else {
                state.children.map { cp ->
                    val cleaned = cp.devices.filterNot { it.deviceId == devId }
                    if (cleaned.size != cp.devices.size) cp.copy(devices = cleaned) else cp
                } + updatedChild
            }

            // v3.3.0: Pasif çocuğun snapshot'ı YALNIZCA kendi profiline yazılır; top-level sayaç/kilit/cihaz
            // alanları yalnızca aktif çocuğun ODAK cihazı için güncellenir (global ezme yok).
            val syncedChildren = updatedChildren
            val isActiveChild = state.childId.isBlank() ||
                state.children.none { it.childId == state.childId } ||
                state.childId == updatedChild.childId
            val focusedDevice = resolveActiveDevice(
                state.copy(children = syncedChildren, childId = updatedChild.childId),
                devId
            )
            val isFocusedDevice = focusedDevice != null && focusedDevice.deviceId == devId
            if (isActiveChild && isFocusedDevice) {
                val withProfile = applyProfileToState(
                    state.copy(children = syncedChildren),
                    updatedChild
                ).copy(
                    statusBanner = "$cName ($devName) bağlandı",
                    remainingSecondsToday = liveRemainingSec,
                    lastSeenOnlineMs = snapshotSeenMs,
                    countdownRemainingSeconds = cdEndMs.takeIf { it > 0 }?.let {
                        ((it - System.currentTimeMillis()) / 1000L).toInt().coerceAtLeast(0)
                    } ?: state.countdownRemainingSeconds
                )
                syncFocusedChildDevices(withProfile).copy(
                    remainingSecondsToday = liveRemainingSec,
                    lastSeenOnlineMs = snapshotSeenMs
                )
            } else {
                // Pasif çocuk/cihaz: profiler güncellendi, top-level aktif çocuğun havuzuyla korunur.
                syncFocusedChildDevices(state.copy(children = syncedChildren))
            }
        }
        persistConfig(immediate = true)
    }

    private fun handleRiskAlertFromChild(msg: JSONObject) {
        val sev = runCatching { AlertSeverity.valueOf(msg.optString("severity")) }.getOrDefault(AlertSeverity.HIGH)
        val kw = mutableListOf<String>()
        msg.optJSONArray("matchedKeywords")?.let { arr ->
            for (i in 0 until arr.length()) kw.add(arr.optString(i))
        }
        val alert = RiskAlert(
            id = msg.optString("id", UUID.randomUUID().toString().take(8)),
            timestamp = msg.optLong("timestamp", System.currentTimeMillis()),
            severity = sev,
            category = msg.optString("category", "Risk"),
            sourceApp = msg.optString("sourceApp", "Bilinmeyen"),
            title = msg.optString("title", "Uyarı"),
            detail = msg.optString("detail", ""),
            matchedKeywords = kw,
            latitude = if (msg.has("latitude")) msg.optDouble("latitude") else null,
            longitude = if (msg.has("longitude")) msg.optDouble("longitude") else null,
            deviceId = msg.optString("deviceId", ""),
            deviceName = msg.optString("deviceName", "")
        )
        addRiskAlert(alert)
    }

    private fun handleSosVoiceMessageFromChild(msg: JSONObject) {
        if (_state.value.role != DeviceRole.PARENT) return
        val childName = msg.optString("childName", _state.value.childName.ifBlank { "Çocuk" })
        val devName = msg.optString("deviceName", msg.optString("sourceApp", "Cihaz"))
        val devId = msg.optString("deviceId", "")
        val audioB64 = msg.optString("audioBase64", "")
        val durSec = msg.optInt("durationSeconds", 0)
        val address = msg.optString("addressLabel", "")
        val lat = if (msg.has("latitude")) msg.optDouble("latitude") else null
        val lon = if (msg.has("longitude")) msg.optDouble("longitude") else null
        val isAmbientDanger = msg.optString("alertKind", "").equals("AMBIENT_DANGER", ignoreCase = true)
        val detail = buildString {
            if (isAmbientDanger) {
                append("$childName ($devName) ortamında yüksek şiddetli çığlık/kavga tehlike sesi algılandı")
                if (durSec > 0 && audioB64.isNotBlank()) {
                    append(" ($durSec saniyelik ortam kaydı eklendi). ")
                } else {
                    append(". ")
                }
            } else if (durSec > 0 && audioB64.isNotBlank()) {
                append("$childName ($devName) $durSec saniyelik sesli acil mesaj gönderdi. ")
            } else {
                append("$childName ($devName) acil durum SOS bildirimine bastı. ")
            }
            if (address.isNotBlank()) append("Konum: $address")
            if (lat != null && lon != null) append(" (${String.format(Locale.US, "%.4f", lat)}, ${String.format(Locale.US, "%.4f", lon)})")
        }
        val alert = RiskAlert(
            id = msg.optString("id", UUID.randomUUID().toString().take(8)),
            timestamp = msg.optLong("timestamp", System.currentTimeMillis()),
            severity = AlertSeverity.CRITICAL,
            category = msg.optString("category", if (isAmbientDanger) "Acil Ortam Sesi Algılandı" else "Acil Durum / SOS"),
            sourceApp = devName,
            title = msg.optString("title", if (isAmbientDanger) "⚠️ $childName: Acil Ortam Sesi Algılandı!" else "🆘 $childName Acil Sesli Mesaj Gönderdi!"),
            detail = detail,
            matchedKeywords = listOf(if (isAmbientDanger) "SES_TEHLİKE" else "SOS"),
            latitude = lat,
            longitude = lon,
            voiceAudioBase64 = audioB64,
            voiceDurationSec = durSec,
            deviceId = devId,
            deviceName = devName
        )
        addRiskAlert(alert)
    }

    /** v3.6.0: Çocuk bazlı ortak günlük ekran süresi havuzunu sunucudan eşler. */
    private fun handleChildPoolSync(msg: JSONObject) {
        val cid = msg.optString("childId", "")
        if (cid.isBlank()) return
        val serverTotalUsedSec = msg.optInt("totalUsedSeconds", 0).coerceAtLeast(0)
        val serverLimitMin = msg.optInt("dailyLimitMinutes", DEFAULT_DAILY_LIMIT_MINUTES).coerceAtLeast(15)
        val serverParentBonus = msg.optInt("parentBonusMinutes", 0)
        val serverTotalBonus = msg.optInt("totalBonusMinutes", 0)
        val serverTotalUsedMin = msg.optInt("totalUsedMinutes", serverTotalUsedSec / 60)
        val serverRemainingSec = msg.optInt("remainingSeconds", 0).coerceAtLeast(0)

        val current = _state.value
        if (current.role == DeviceRole.CHILD) {
            if (cid != current.childId) return
            var shouldLockOnPoolExhausted = false
            _state.update { st ->
                val otherUsedSec = (serverTotalUsedSec - st.localUsedSecondsToday).coerceAtLeast(0)
                val effectiveUsedSec = st.localUsedSecondsToday + otherUsedSec
                val otherEarnedBonus = (serverTotalBonus - serverParentBonus - st.localEarnedBonusMinutesToday).coerceAtLeast(0)
                val effectiveBonusMin = st.localEarnedBonusMinutesToday + serverParentBonus + otherEarnedBonus
                val totalAllowedSec = ((serverLimitMin + effectiveBonusMin) * 60).coerceAtLeast(0)
                val effectiveRemSec = (totalAllowedSec - effectiveUsedSec).coerceAtLeast(0)
                val lockNow = effectiveRemSec <= 0 &&
                    st.countdownEndMs <= 0L &&
                    st.isProtectionActive &&
                    !st.isManualUnlocked &&
                    !st.autoLockSuppressed &&
                    !st.isDeviceLocked
                if (lockNow) shouldLockOnPoolExhausted = true
                val endReason = st.countdownEndMessage.ifBlank { "Günlük ekran süresi doldu" }
                syncActiveIntoChildren(
                    st.copy(
                        dailyLimitMinutes = serverLimitMin,
                        otherDevicesUsedSecondsToday = otherUsedSec,
                        parentBonusMinutesToday = serverParentBonus,
                        otherDevicesBonusMinutesToday = otherEarnedBonus,
                        bonusMinutesToday = effectiveBonusMin,
                        usedMinutesToday = effectiveUsedSec / 60,
                        remainingSecondsToday = if (st.countdownEndMs > 0L) st.remainingSecondsToday else effectiveRemSec,
                        isDeviceLocked = if (lockNow) true else st.isDeviceLocked,
                        lockReason = if (lockNow) endReason else st.lockReason
                    )
                )
            }
            if (shouldLockOnPoolExhausted) {
                val endReason = _state.value.countdownEndMessage.ifBlank { "Günlük ekran süresi doldu" }
                OverlayLockManager.hideCountdownPill(appContext)
                OverlayLockManager.showLock(appContext, endReason)
                GuardianVoiceService.speakAnnouncement(appContext, endReason)
                sendChildSnapshot()
            }
            persistConfig()
        } else if (current.role == DeviceRole.PARENT) {
            _state.update { st ->
                val updatedChildren = st.children.map { cp ->
                    if (cp.childId != cid) cp
                    else cp.copy(
                        dailyLimitMinutes = serverLimitMin,
                        bonusMinutesToday = serverTotalBonus,
                        usedMinutesToday = serverTotalUsedMin,
                        remainingSecondsToday = serverRemainingSec
                    )
                }
                if (st.childId == cid && st.countdownEndMs <= 0L) {
                    st.copy(
                        children = updatedChildren,
                        dailyLimitMinutes = serverLimitMin,
                        bonusMinutesToday = serverTotalBonus,
                        usedMinutesToday = serverTotalUsedMin,
                        remainingSecondsToday = serverRemainingSec
                    )
                } else {
                    st.copy(children = updatedChildren)
                }
            }
            persistConfig()
        }
    }

    /** v3.6.0: Diğer veli bir risk uyarısını onayladığında bu veliye bilgi verir ve tam ekran uyarıyı kapatır. */
    private fun handleAlertAcknowledgedFromParent(msg: JSONObject) {
        if (_state.value.role != DeviceRole.PARENT) return
        if (msg.optString("senderParentId") == _state.value.thisDeviceId) return
        val alertId = msg.optString("alertId", "")
        val ackBy = msg.optString("acknowledgedByTitle", "Diğer Veli").ifBlank { "Diğer Veli" }
        val ackAt = msg.optLong("acknowledgedAt", System.currentTimeMillis())
        val alertTitle = msg.optString("alertTitle", "Risk Uyarısı")
        val infoMsg = "✅ $ackBy bu uyarıyı onayladı ($alertTitle)"
        _state.update { st ->
            val updatedAlerts = st.riskAlerts.map { a ->
                if (a.id == alertId) a.copy(isAcknowledged = true, acknowledgedByTitle = ackBy, acknowledgedAt = ackAt) else a
            }
            val sysChat = ParentChatMessage(
                id = "ack_${alertId}_${ackAt}",
                senderId = msg.optString("senderParentId", "parent"),
                senderTitle = ackBy,
                text = "$ackBy bu uyarıyı onayladı: $alertTitle",
                timestamp = ackAt,
                isVoice = false
            )
            st.copy(
                riskAlerts = updatedAlerts,
                parentChatMessages = (st.parentChatMessages + sysChat).takeLast(60),
                statusBanner = infoMsg
            )
        }
        NotificationHelper.showParentAlert(appContext, (alertId + ackBy).hashCode(), "✅ Uyarı Onaylandı", "$ackBy bu uyarıyı onayladı: $alertTitle")
        persistConfig()
    }

    // --- JSON Kalıcılık Yardımcıları ---

    /** Madde 1: Çocuk cihazı snapshot'ındaki canlı kalan saniyeyi hesaplar (çevrimdışı elapsedRealtime destekli). */
    private fun rememberLiveRemainingSeconds(s: GuardianUiState): Int {
        if (s.countdownElapsedDeadlineMs > 0L) {
            return MonotonicClock.remainingSecondsFromElapsed(s.countdownElapsedDeadlineMs)
        }
        val now = System.currentTimeMillis()
        if (s.countdownEndMs > 0L) {
            return ((s.countdownEndMs - now) / 1000L).toInt().coerceAtLeast(0)
        }
        val totalAllowedSec = ((s.dailyLimitMinutes + s.bonusMinutesToday).coerceAtLeast(0)) * 60
        val poolUsedSec = s.localUsedSecondsToday + s.otherDevicesUsedSecondsToday
        if (poolUsedSec > 0) {
            return (totalAllowedSec - poolUsedSec).coerceAtLeast(0)
        }
        val baseMinutes = ((s.dailyLimitMinutes + s.bonusMinutesToday) - s.usedMinutesToday).coerceAtLeast(0)
        val baseSec = baseMinutes * 60
        if (lastUsageSecondStampMs <= 0L) return baseSec
        val elapsedSec = ((now - lastUsageSecondStampMs) / 1000L).toInt().coerceIn(0, 59)
        return (baseSec - elapsedSec).coerceAtLeast(0)
    }

    private fun persistConfig(immediate: Boolean = false) {
        // v3.2.1 + v1.1.4: Persist hatası hiçbir çağrı zincirini düşürmemeli; kritik kayıtlar immediate=true ile commit() edilir.
        runCatching { persistConfigInternal(immediate) }
    }

    private fun persistConfigInternal(immediate: Boolean = false) {
        val s = _state.value
        val obj = JSONObject().apply {
            put("role", s.role.name)
            put("childId", s.childId)
            put("childName", s.childName)
            put("childAgeGroup", s.childAgeGroup.name)
            put("gradeLevel", s.gradeLevel)
            put("securityLevel", s.securityLevel.name)
            put("thisDeviceId", s.thisDeviceId)
            put("thisDeviceName", s.thisDeviceName)
            put("parentTitle", s.parentTitle)
            put("parentContact", s.parentContact)
            put("parentAvatarEmoji", s.parentAvatarEmoji)
            put("parentAvatarImageUri", s.parentAvatarImageUri)
            put("childActivated", s.childActivated)
            put("isProtectionActive", s.isProtectionActive)
            put("isManualUnlocked", s.isManualUnlocked)
            put("tamperProtectionEnabled", s.tamperProtectionEnabled)
            put("initialSetupPermissionsCompleted", s.initialSetupPermissionsCompleted)
            put("familyCode", s.familyCode)
            put("parentPin", s.parentPin)
            put("serverUrl", s.serverUrl)
            put("lastResetDateKey", s.lastResetDateKey)
            put("maarifRewardMinutes", s.maarifRewardMinutes)
            put("maarifCompletedDateKey", s.maarifCompletedDateKey)
            put("readingCompletedDateKey", s.readingCompletedDateKey)
            put("isDeviceLocked", s.isDeviceLocked)
            put("lockReason", s.lockReason)
            put("autoLockSuppressed", s.autoLockSuppressed)
            put("countdownEndMs", s.countdownEndMs)
            put("countdownEndMessage", s.countdownEndMessage)
            put("dailyLimitMinutes", s.dailyLimitMinutes)
            put("dailyLimitUpdatedAt", s.dailyLimitUpdatedAt)
            put("usedMinutesToday", s.usedMinutesToday)
            put("clearedAlertTimestampMs", s.clearedAlertTimestampMs)
            put("deletedAlertIds", JSONArray(s.deletedAlertIds))
            put("weeklyGrid", weeklyGridToJson(s.weeklyGrid))
            put("activeScheduleActivity", s.activeScheduleActivity.name)
            put("bonusMinutesToday", s.bonusMinutesToday)
            put("localUsedSecondsToday", s.localUsedSecondsToday)
            put("otherDevicesUsedSecondsToday", s.otherDevicesUsedSecondsToday)
            put("localEarnedBonusMinutesToday", s.localEarnedBonusMinutesToday)
            put("parentBonusMinutesToday", s.parentBonusMinutesToday)
            put("otherDevicesBonusMinutesToday", s.otherDevicesBonusMinutesToday)
            put("ayahRewardDateKey", s.ayahRewardDateKey)
            put("rewardedQuestionIdsToday", JSONArray(s.rewardedQuestionIdsToday))
            put("remainingSecondsToday", s.remainingSecondsToday)
            put("lastSeenOnlineMs", s.lastSeenOnlineMs)
            put("avatarEmoji", s.avatarEmoji)
            put("avatarImageUri", s.avatarImageUri)
            put("selectedChildId", s.selectedChildId)
            put("selectedDeviceId", s.selectedDeviceId)
            put("selectedDevicePanelId", s.selectedDevicePanelId)
            put("dailyAphorismText", s.dailyAphorismText)
            put("dailyAphorismAuthor", s.dailyAphorismAuthor)
            put("dailyAyahRef", s.dailyAyahRef)
            put("dailyAyahArabic", s.dailyAyahArabic)
            put("dailyAyahTurkish", s.dailyAyahTurkish)
            put("dailyAyahAudioUrl", s.dailyAyahAudio.audioUrl)
            put("dailyAyahAudioReciter", s.dailyAyahAudio.reciterName)
            put("dailyAyahSurahNumber", s.dailyAyahAudio.surahNumber)
            put("dailyAyahAyahNumber", s.dailyAyahAudio.ayahNumber)
            put("dailyAyahGlobalNumber", s.dailyAyahAudio.globalAyahNumber)
            put("dailyAyahAudioTimings", JSONArray(s.dailyAyahAudio.wordTimingsSec))
            put("homeworkCloudProvider", s.homeworkCloudProvider)
            put("homeworkCloudApiKey", s.homeworkCloudApiKey)
            put("educationTask", educationTaskToJson(s.educationTask))
            put("eduRedirectGateActive", s.eduRedirectGateActive)
            put("eduRedirectProgressSeconds", s.eduRedirectProgressSeconds)
            put("eduRedirectCompletedDateKey", s.eduRedirectCompletedDateKey)
            put("physicalTaskCompletedRequested", s.physicalTaskCompletedRequested)
            put("entertainmentMinutesToday", s.entertainmentMinutesToday)
            put("autoBlockNewApps", s.autoBlockNewApps)
            put("audioDangerSensitivity", s.audioDangerSensitivity.name)
            put("audioDangerUpdatedAt", s.audioDangerUpdatedAt)
            put("audioDangerCooldownUntilMs", s.audioDangerCooldownUntilMs)
            put("appSetupTimestamp", s.appSetupTimestamp)
            put("sosCooldownUntilMs", s.sosCooldownUntilMs)
            put("eduStudySecondsToday", s.eduStudySecondsToday)
            put("autoRewardsEarnedToday", s.autoRewardsEarnedToday)
            put("studyModeActive", s.studyModeActive)
            put("studyModeOverrideDateKey", s.studyModeOverrideDateKey)
            put("studyModeUpdatedAt", s.studyModeUpdatedAt)
            put("dailyRoutine", dailyRoutineToJson(s.dailyRoutine))
            put("totalStars", s.totalStars)
            put("waterGlassesToday", s.waterGlassesToday)
            put("readingMinutesToday", s.readingMinutesToday)
            put("homeworkStreakDays", s.homeworkStreakDays)
            put("webFilter", webFilterToJson(s.webFilter))
            put("appRules", appRulesToJson(s.appRules))
            put("safeZones", safeZonesToJson(s.safeZones))
            put("riskAlerts", riskAlertsToJson(s.riskAlerts))
            put("locationHistory", locationHistoryToJson(s.locationHistory))
            put("currentPlaceLabel", s.currentPlaceLabel)
            put("placeEnteredAtMs", s.placeEnteredAtMs)
            put("insideSafeZoneIds", JSONArray(s.insideSafeZoneIds))
            put("soundMode", s.soundMode.name)
            put("weeklySchedules", weeklySchedulesToJson(s.weeklySchedules))
            put("schoolTimetable", schoolTimetableToJson(s.schoolTimetable))
            put("rewardApps", rewardAppsToJson(s.rewardApps))
            put("childGoals", childGoalsToJson(s.childGoals))
            put("parentChatMessages", parentChatsToJson(s.parentChatMessages))
            put("childDevices", childDevicesToJson(s.childDevices))
            put("children", childrenToJson(s.children))
            put("rewardedDomains", JSONArray(s.rewardedDomains))
        }
        val editor = prefs.edit().putString("state_json", obj.toString())
        if (immediate) editor.commit() else editor.apply()
        runCatching {
            if (s.parentPin.isNotBlank()) {
                identityPrefs.edit().putString("persistent_parent_pin", s.parentPin.trim()).apply()
            }
        }
    }

    private fun loadInitialState(): GuardianUiState {
        // v3.2.1: defaultSeedState() + resolvePersistentDeviceId() zinciri try-catch
        // DIŞINDA olabilir; eski cihaz/şema çakışmasında uygulama açılışta ölmesin.
        val defaults = runCatching { defaultSeedState() }.getOrElse {
            GuardianUiState(
                thisDeviceId = "dev-recovered-${System.currentTimeMillis()}",
                thisDeviceName = "Android Cihaz",
                familyCode = "FAM-RECOVERED",
                lastResetDateKey = todayDateKey()
            )
        }
        val raw = runCatching { prefs.getString("state_json", null) }.getOrNull() ?: return defaults
        return try {
            val obj = JSONObject(raw)
            val loadedRewarded = mutableListOf<String>()
            obj.optJSONArray("rewardedDomains")?.let { arr ->
                for (i in 0 until arr.length()) loadedRewarded.add(arr.optString(i))
            }
            val sealedRole = readSealedDeviceRole()
            val parsedRoleRaw = runCatching { DeviceRole.valueOf(obj.optString("role")) }.getOrDefault(DeviceRole.UNSET)
            val parsedRole = if (sealedRole != DeviceRole.UNSET) sealedRole else parsedRoleRaw
            if (sealedRole == DeviceRole.UNSET && parsedRoleRaw != DeviceRole.UNSET) {
                sealDeviceRole(parsedRoleRaw)
            }
            val loadedChildren = obj.optJSONArray("children")?.let { jsonToChildren(it) } ?: emptyList()
            val rawChildId = obj.optString("childId", "")
            val rawChildName = obj.optString("childName", "")
            // Eski sürümden kalan örnek (Elif/Ahmet) seed verisini temizle
            val isLegacySeed = !obj.has("children") && (rawChildId == "elif-1" || rawChildId == "ahmet-2")
            val resolvedChildId = if (isLegacySeed) "" else rawChildId
            val resolvedChildName = if (isLegacySeed) "" else rawChildName

            val parsedGrade = obj.optInt("gradeLevel", 5).coerceIn(1, 12)
            val parsedManualUnlocked = obj.optBoolean("isManualUnlocked", false)
            val parsedProt = if (parsedManualUnlocked) false else obj.optBoolean("isProtectionActive", true)
            val maarifDate = obj.optString("maarifCompletedDateKey", "")
            val readingDate = obj.optString("readingCompletedDateKey", "")
            val today = todayDateKey()
            val savedCountdownEnd = obj.optLong("countdownEndMs", 0L)
            val activeCountdownEnd = if (savedCountdownEnd > System.currentTimeMillis()) savedCountdownEnd else 0L
            val activeCountdownSec = if (activeCountdownEnd > 0L) ((activeCountdownEnd - System.currentTimeMillis()) / 1000L).toInt().coerceAtLeast(0) else 0
            val loaded = defaults.copy(
                role = parsedRole,
                childId = resolvedChildId,
                childName = resolvedChildName,
                childAgeGroup = MaarifCurriculumEngine.ageGroupFromGrade(parsedGrade),
                gradeLevel = parsedGrade,
                securityLevel = runCatching { SecurityLevel.valueOf(obj.optString("securityLevel")) }.getOrDefault(SecurityLevel.BALANCED),
                thisDeviceId = defaults.thisDeviceId,
                thisDeviceName = obj.optString("thisDeviceName", defaults.thisDeviceName),
                parentTitle = obj.optString("parentTitle", "Veli"),
                parentContact = obj.optString("parentContact", ""),
                parentAvatarEmoji = obj.optString("parentAvatarEmoji", "👤"),
                parentAvatarImageUri = obj.optString("parentAvatarImageUri", ""),
                childActivated = obj.optBoolean("childActivated", false),
                isProtectionActive = parsedProt,
                isManualUnlocked = parsedManualUnlocked,
                tamperProtectionEnabled = obj.optBoolean("tamperProtectionEnabled", true),
                initialSetupPermissionsCompleted = obj.optBoolean("initialSetupPermissionsCompleted", parsedRole != DeviceRole.CHILD || !obj.optBoolean("pendingPermissionWizard", false)),
                familyCode = obj.optString("familyCode", defaults.familyCode),
                parentPin = obj.optString("parentPin", "").ifBlank {
                    runCatching { identityPrefs.getString("persistent_parent_pin", null) }.getOrNull().orEmpty()
                }.ifBlank { defaults.parentPin },
                serverUrl = QrHelper.normalizeWsUrl(obj.optString("serverUrl", defaults.serverUrl)),
                lastResetDateKey = obj.optString("lastResetDateKey", ""),
                maarifRewardMinutes = obj.optInt("maarifRewardMinutes", 15),
                maarifCompletedDateKey = maarifDate,
                readingCompletedDateKey = readingDate,
                maarifGateRequired = false,
                children = loadedChildren,
                isDeviceLocked = if (parsedRole == DeviceRole.PARENT) false else obj.optBoolean("isDeviceLocked", false),
                lockReason = if (parsedRole == DeviceRole.PARENT) "" else obj.optString("lockReason", ""),
                autoLockSuppressed = obj.optBoolean("autoLockSuppressed", false),
                countdownEndMs = activeCountdownEnd,
                countdownElapsedDeadlineMs = if (activeCountdownSec > 0) MonotonicClock.elapsedRealtimeMs() + activeCountdownSec * 1000L else 0L,
                countdownRemainingSeconds = activeCountdownSec,
                countdownEndMessage = obj.optString("countdownEndMessage", "Ekran molası zamanı").ifBlank { "Ekran molası zamanı" },
                dailyLimitMinutes = obj.optInt("dailyLimitMinutes", DEFAULT_DAILY_LIMIT_MINUTES),
                dailyLimitUpdatedAt = obj.optLong("dailyLimitUpdatedAt", 0L),
                clearedAlertTimestampMs = obj.optLong("clearedAlertTimestampMs", 0L),
                deletedAlertIds = obj.optJSONArray("deletedAlertIds")?.let { arr ->
                    (0 until arr.length()).mapNotNull { arr.optString(it).takeIf { id -> id.isNotBlank() } }
                } ?: emptyList(),
                weeklyGrid = obj.optJSONObject("weeklyGrid")?.let { jsonToWeeklyGrid(it) } ?: defaults.weeklyGrid,
                activeScheduleActivity = runCatching {
                    ScheduleActivityType.valueOf(obj.optString("activeScheduleActivity", "FREE_TIME"))
                }.getOrDefault(ScheduleActivityType.FREE_TIME),
                dailyRoutine = obj.optJSONObject("dailyRoutine")?.let { jsonToDailyRoutine(it) } ?: defaults.dailyRoutine,
                routineOverrideDateKey = obj.optString("routineOverrideDateKey", ""),
                activeBedtimeRoutine = if (parsedRole == DeviceRole.PARENT) false else obj.optBoolean("activeBedtimeRoutine", false),
                activeSchoolRoutine = if (parsedRole == DeviceRole.PARENT) false else obj.optBoolean("activeSchoolRoutine", false),
                usedMinutesToday = obj.optInt("usedMinutesToday", 0),
                bonusMinutesToday = obj.optInt("bonusMinutesToday", 0),
                localUsedSecondsToday = obj.optInt("localUsedSecondsToday", obj.optInt("usedMinutesToday", 0) * 60),
                otherDevicesUsedSecondsToday = obj.optInt("otherDevicesUsedSecondsToday", 0),
                localEarnedBonusMinutesToday = obj.optInt("localEarnedBonusMinutesToday", 0),
                parentBonusMinutesToday = obj.optInt("parentBonusMinutesToday", 0),
                otherDevicesBonusMinutesToday = obj.optInt("otherDevicesBonusMinutesToday", 0),
                ayahRewardDateKey = obj.optString("ayahRewardDateKey", ""),
                rewardedQuestionIdsToday = obj.optJSONArray("rewardedQuestionIdsToday")?.let { arr ->
                    (0 until arr.length()).mapNotNull { arr.optString(it).takeIf { q -> q.isNotBlank() } }
                } ?: emptyList(),
                remainingSecondsToday = obj.optInt("remainingSecondsToday", -1),
                lastSeenOnlineMs = obj.optLong("lastSeenOnlineMs", 0L),
                selectedChildId = obj.optString("selectedChildId", ""),
                selectedDevicePanelId = obj.optString("selectedDevicePanelId", ""),
                avatarEmoji = obj.optString("avatarEmoji", "🧒"),
                avatarImageUri = obj.optString("avatarImageUri", ""),
                dailyAphorismText = obj.optString("dailyAphorismText", ""),
                dailyAphorismAuthor = obj.optString("dailyAphorismAuthor", ""),
                dailyAyahRef = obj.optString("dailyAyahRef", ""),
                dailyAyahArabic = obj.optString("dailyAyahArabic", ""),
                dailyAyahTurkish = obj.optString("dailyAyahTurkish", ""),
                dailyAyahAudio = AyahAudioInfo(
                    reciterName = obj.optString("dailyAyahAudioReciter", "Mişari Raşid el-Afasi"),
                    audioUrl = obj.optString("dailyAyahAudioUrl", ""),
                    surahNumber = obj.optInt("dailyAyahSurahNumber", 2),
                    ayahNumber = obj.optInt("dailyAyahAyahNumber", 152),
                    globalAyahNumber = obj.optInt("dailyAyahGlobalNumber", 159),
                    wordTimingsSec = obj.optJSONArray("dailyAyahAudioTimings")?.let { arr ->
                        (0 until arr.length()).map { arr.optDouble(it) }
                    } ?: emptyList()
                ),
                homeworkCloudProvider = obj.optString("homeworkCloudProvider", "").ifBlank {
                    runCatching { identityPrefs.getString("persistent_hw_provider", "none") }.getOrNull().orEmpty()
                }.ifBlank { "none" },
                homeworkCloudApiKey = obj.optString("homeworkCloudApiKey", "").ifBlank {
                    runCatching { identityPrefs.getString("persistent_hw_key", "") }.getOrNull().orEmpty()
                },
                educationTask = obj.optJSONObject("educationTask")?.let { jsonToEducationTask(it) } ?: EducationTaskConfig(),
                eduRedirectGateActive = obj.optBoolean("eduRedirectGateActive", false),
                eduRedirectProgressSeconds = obj.optInt("eduRedirectProgressSeconds", 0),
                eduRedirectCompletedDateKey = obj.optString("eduRedirectCompletedDateKey", ""),
                physicalTaskCompletedRequested = obj.optBoolean("physicalTaskCompletedRequested", false),
                entertainmentMinutesToday = obj.optInt("entertainmentMinutesToday", 0),
                autoBlockNewApps = obj.optBoolean("autoBlockNewApps", true),
                audioDangerSensitivity = runCatching { AudioDangerSensitivity.valueOf(obj.optString("audioDangerSensitivity", "BALANCED")) }.getOrDefault(AudioDangerSensitivity.BALANCED),
                audioDangerUpdatedAt = obj.optLong("audioDangerUpdatedAt", 0L),
                audioDangerCooldownUntilMs = obj.optLong("audioDangerCooldownUntilMs", 0L),
                appSetupTimestamp = obj.optLong("appSetupTimestamp", 0L),
                sosCooldownUntilMs = obj.optLong("sosCooldownUntilMs", 0L),
                eduStudySecondsToday = obj.optInt("eduStudySecondsToday", 0),
                autoRewardsEarnedToday = obj.optInt("autoRewardsEarnedToday", 0),
                studyModeActive = obj.optBoolean("studyModeActive", false),
                studyModeOverrideDateKey = obj.optString("studyModeOverrideDateKey", ""),
                studyModeUpdatedAt = obj.optLong("studyModeUpdatedAt", 0L),
                totalStars = obj.optInt("totalStars", 0),
                waterGlassesToday = obj.optInt("waterGlassesToday", 0),
                readingMinutesToday = obj.optInt("readingMinutesToday", 0),
                homeworkStreakDays = obj.optInt("homeworkStreakDays", 1),
                webFilter = obj.optJSONObject("webFilter")?.let { jsonToWebFilter(it) } ?: defaults.webFilter,
                appRules = if (isLegacySeed) emptyList() else obj.optJSONArray("appRules")?.let { jsonToAppRules(it) } ?: emptyList(),
                safeZones = obj.optJSONArray("safeZones")?.let { jsonToSafeZones(it) } ?: defaults.safeZones,
                riskAlerts = obj.optJSONArray("riskAlerts")?.let { jsonToRiskAlerts(it) } ?: emptyList(),
                locationHistory = obj.optJSONArray("locationHistory")?.let { jsonToLocationHistory(it) } ?: emptyList(),
                currentPlaceLabel = obj.optString("currentPlaceLabel", ""),
                placeEnteredAtMs = obj.optLong("placeEnteredAtMs", 0L),
                insideSafeZoneIds = obj.optJSONArray("insideSafeZoneIds")?.let { arr ->
                    (0 until arr.length()).mapNotNull { arr.optString(it).takeIf { id -> id.isNotBlank() } }
                } ?: emptyList(),
                soundMode = runCatching { SoundProfileMode.valueOf(obj.optString("soundMode", "NORMAL")) }.getOrDefault(SoundProfileMode.NORMAL),
                weeklySchedules = obj.optJSONArray("weeklySchedules")?.let { jsonToWeeklySchedules(it) }?.ifEmpty { defaults.weeklySchedules } ?: defaults.weeklySchedules,
                schoolTimetable = obj.optJSONArray("schoolTimetable")?.let { jsonToSchoolTimetable(it) } ?: emptyList(),
                rewardApps = obj.optJSONArray("rewardApps")?.let { jsonToRewardApps(it) } ?: emptyList(),
                childGoals = obj.optJSONArray("childGoals")?.let { jsonToChildGoals(it) } ?: emptyList(),
                parentChatMessages = obj.optJSONArray("parentChatMessages")?.let { jsonToParentChats(it) } ?: emptyList(),
                childDevices = if (isLegacySeed) emptyList() else obj.optJSONArray("childDevices")?.let { jsonToChildDevices(it) } ?: emptyList(),
                rewardedDomains = loadedRewarded.ifEmpty { defaults.rewardedDomains }
            )
            val synced = dailyContentFor(syncActiveIntoChildren(loaded))
            if (parsedRole == DeviceRole.PARENT &&
                synced.children.isNotEmpty() &&
                (synced.childId.isBlank() || synced.children.none { it.childId == synced.childId })
            ) {
                applyProfileToState(synced, synced.children.first())
            } else {
                val restoredDevId = obj.optString("selectedDeviceId", "").takeIf { it.isNotBlank() }
                syncFocusedChildDevices(
                    if (restoredDevId != null) synced.copy(selectedDeviceId = restoredDevId) else synced
                )
            }
        } catch (_: Exception) {
            defaults
        }
    }

    private fun resolvePersistentDeviceId(): String {
        // v3.2.1: SharedPreferences erişimi (örn. bozuk prefs dosyası) açılışta
        // asla fırlatmamalıdır; her adım runCatching ile korunur.
        val existing = runCatching {
            identityPrefs.getString("persistent_device_id", null)
        }.getOrNull()
        if (!existing.isNullOrBlank()) return existing

        val androidId = runCatching {
            Settings.Secure.getString(appContext.contentResolver, Settings.Secure.ANDROID_ID)
        }.getOrNull().orEmpty().trim()

        val validHardwareId = androidId.isNotBlank() &&
            !androidId.equals("9774d56d682e549c", ignoreCase = true)

        val generated = if (validHardwareId) {
            "dev-${androidId.lowercase(Locale.US).take(16)}"
        } else {
            "dev-${UUID.randomUUID().toString().replace("-", "").take(12)}"
        }
        runCatching { identityPrefs.edit().putString("persistent_device_id", generated).apply() }
        return generated
    }

    private fun defaultSeedState(): GuardianUiState {
        val devId = resolvePersistentDeviceId()
        val eduDomains = EducationalCatalog.allSites.map { it.domain }
        val generatedFamilyCode = "FAM-${UUID.randomUUID().toString().take(8).uppercase()}"

        return GuardianUiState(
            thisDeviceId = devId,
            thisDeviceName = Build.MODEL ?: "Android Cihaz",
            familyCode = generatedFamilyCode,
            lastResetDateKey = todayDateKey(),
            childId = "",
            childName = "",
            children = emptyList(),
            childDevices = emptyList(),
            eduStudySecondsToday = 0,
            totalStars = 0,
            usedMinutesToday = 0,
            rewardedDomains = eduDomains,
            dailyCategoryUsage = emptyMap(),
            habitBadges = listOf(
                HabitBadge("b_hw", "Ödev Şampiyonu", "Fiziki ödevde en az 3 doğru cevap", "📝", false, "0/3"),
                HabitBadge("b_kind", "Nezaket Elçisi", "3 güzel / nazik söz söyle", "💬", false, "0/3"),
                HabitBadge("b_water", "Su Kahramanı", "Günde 6 bardak su iç", "💧", false, "0/6"),
                HabitBadge("b_read", "Kitap Kurdu", "15 dk kitap okuma tamamla", "📖", false, "0/15 dk")
            ),
            schedules = listOf(
                ScheduleRule("bedtime", "Uyku Zamanı Kilidi", 21, 30, 7, 30, ScheduleMode.BEDTIME_LOCK, false),
                ScheduleRule("study", "Akşam Ödev & Ders Modu", 17, 0, 18, 30, ScheduleMode.STUDY_MODE, false)
            ),
            weeklySchedules = (1..7).map { WeeklyDaySchedule(dayOfWeek = it, enabled = false) },
            appRules = emptyList(),
            safeZones = emptyList(),
            activityLogs = emptyList(),
            riskAlerts = emptyList(),
            rewardItems = listOf(
                RewardItem("r1", "+15 Dk Ekstra Ekran Süresi", "Günlük ekran sürene 15 dakika ekler", 15, 15),
                RewardItem("r2", "+30 Dk Hafta Sonu Oyun", "Hafta sonu ekstra 30 dakika oyun hakkı", 30, 30),
                RewardItem("r3", "Aileyle Bisiklet / Sinema", "Veli ile ortak karar verilen gerçek ödül", 60, 0)
            )
        )
    }

    private fun syncActiveIntoChildren(state: GuardianUiState): GuardianUiState {
        if (state.childId.isBlank() || state.childName.isBlank()) return state
        val activeProfile = ChildProfile(
            childId = state.childId,
            name = state.childName,
            avatarImageUri = state.avatarImageUri,
            avatarEmoji = state.avatarEmoji,
            ageGroup = state.childAgeGroup,
            gradeLevel = state.gradeLevel,
            securityLevel = state.securityLevel,
            isDeviceLocked = state.isDeviceLocked,
            lockReason = state.lockReason,
            autoLockSuppressed = state.autoLockSuppressed,
            isProtectionActive = state.isProtectionActive,
            isManualUnlocked = state.isManualUnlocked,
            dailyLimitMinutes = state.dailyLimitMinutes,
            dailyLimitUpdatedAt = state.dailyLimitUpdatedAt,
            usedMinutesToday = state.usedMinutesToday,
            bonusMinutesToday = state.bonusMinutesToday,
            countdownEndMessage = state.countdownEndMessage,
            remainingSecondsToday = state.remainingSecondsToday,
            eduStudySecondsToday = state.eduStudySecondsToday,
            autoRewardsEarnedToday = state.autoRewardsEarnedToday,
            totalStars = state.totalStars,
            studyModeActive = state.studyModeActive,
            studyModeOverrideDateKey = state.studyModeOverrideDateKey,
            studyModeUpdatedAt = state.studyModeUpdatedAt,
            dailyRoutine = state.dailyRoutine,
            weeklyGrid = state.weeklyGrid,
            activeScheduleActivity = state.activeScheduleActivity,
            activeBedtimeRoutine = state.activeBedtimeRoutine,
            activeSchoolRoutine = state.activeSchoolRoutine,
            routineOverrideDateKey = state.routineOverrideDateKey,
            // v3.3.0: Çocuk rolünde profil yalnızca kendi cihazını taşır; veli rolünde aktif çocuğun havuzu yazılır.
            devices = if (state.role == DeviceRole.CHILD) {
                val own = state.childDevices.firstOrNull { it.deviceId == state.thisDeviceId }
                listOfNotNull(own?.copy(appRules = state.appRules, appSetupTimestamp = state.appSetupTimestamp))
            } else {
                val focusedDev = resolveActiveDevice(state)
                devicePoolForChild(state, state.childId).map { d ->
                    if (focusedDev != null && d.deviceId == focusedDev.deviceId && state.appRules.isNotEmpty()) {
                        d.copy(appRules = state.appRules)
                    } else d
                }
            },
            appRules = state.appRules,
            webFilter = state.webFilter,
            schedules = state.schedules,
            weeklySchedules = state.weeklySchedules,
            schoolTimetable = state.schoolTimetable,
            rewardApps = state.rewardApps,
            childGoals = state.childGoals,
            maarifRewardMinutes = state.maarifRewardMinutes,
            maarifCompletedDateKey = state.maarifCompletedDateKey,
            readingCompletedDateKey = state.readingCompletedDateKey,
            currentLocation = state.currentLocation,
            locationHistory = state.locationHistory,
            currentPlaceLabel = state.currentPlaceLabel,
            placeEnteredAtMs = state.placeEnteredAtMs,
            insideSafeZoneIds = state.insideSafeZoneIds,
            soundMode = state.soundMode,
            safeZones = state.safeZones,
            activityLogs = state.activityLogs,
            riskAlerts = state.riskAlerts,
            autoRewardLogs = state.autoRewardLogs,
            dailyCategoryUsage = state.dailyCategoryUsage,
            rewardedDomains = state.rewardedDomains,
            homeworkScans = state.homeworkScans,
            speechEvents = state.speechEvents,
            habitEvents = state.habitEvents,
            habitBadges = state.habitBadges,
            waterGlassesToday = state.waterGlassesToday,
            readingMinutesToday = state.readingMinutesToday,
            homeworkStreakDays = state.homeworkStreakDays,
            educationTask = state.educationTask,
            eduRedirectGateActive = state.eduRedirectGateActive,
            eduRedirectProgressSeconds = state.eduRedirectProgressSeconds,
            eduRedirectCompletedDateKey = state.eduRedirectCompletedDateKey,
            physicalTaskCompletedRequested = state.physicalTaskCompletedRequested,
            entertainmentMinutesToday = state.entertainmentMinutesToday,
            autoBlockNewApps = state.autoBlockNewApps,
            audioDangerSensitivity = state.audioDangerSensitivity,
            audioDangerUpdatedAt = state.audioDangerUpdatedAt,
            latestCoachMessage = state.latestCoachMessage
        )
        val exists = state.children.any { it.childId == state.childId }
        val updated = if (exists) {
            state.children.map { if (it.childId == state.childId) activeProfile else it }
        } else {
            state.children + activeProfile
        }
        return state.copy(children = updated)
    }

    private fun applyProfileToState(state: GuardianUiState, p: ChildProfile): GuardianUiState {
        val childDevs = p.devices
            .filter { it.childId.isBlank() || it.childId == p.childId }
            .map { if (it.childId.isBlank()) it.copy(childId = p.childId) else it }
        val activeDev = resolveActiveDevice(state.copy(childId = p.childId, childDevices = childDevs))
        val effectiveRules = activeDev?.appRules?.ifEmpty { p.appRules } ?: p.appRules
        return state.copy(
            childId = p.childId,
            childName = p.name,
            avatarImageUri = p.avatarImageUri,
            avatarEmoji = p.avatarEmoji,
            selectedChildId = p.childId,
            childAgeGroup = p.ageGroup,
            gradeLevel = p.gradeLevel,
            securityLevel = p.securityLevel,
            isDeviceLocked = p.isDeviceLocked,
            lockReason = p.lockReason,
            autoLockSuppressed = p.autoLockSuppressed,
            isProtectionActive = p.isProtectionActive,
            isManualUnlocked = p.isManualUnlocked,
            dailyLimitMinutes = p.dailyLimitMinutes,
            dailyLimitUpdatedAt = p.dailyLimitUpdatedAt,
            usedMinutesToday = p.usedMinutesToday,
            bonusMinutesToday = p.bonusMinutesToday,
            countdownEndMessage = p.countdownEndMessage,
            remainingSecondsToday = p.remainingSecondsToday,
            eduStudySecondsToday = p.eduStudySecondsToday,
            autoRewardsEarnedToday = p.autoRewardsEarnedToday,
            totalStars = p.totalStars,
            studyModeActive = p.studyModeActive,
            studyModeOverrideDateKey = p.studyModeOverrideDateKey,
            studyModeUpdatedAt = p.studyModeUpdatedAt,
            dailyRoutine = p.dailyRoutine,
            weeklyGrid = p.weeklyGrid,
            activeScheduleActivity = p.activeScheduleActivity,
            activeBedtimeRoutine = p.activeBedtimeRoutine,
            activeSchoolRoutine = p.activeSchoolRoutine,
            routineOverrideDateKey = p.routineOverrideDateKey,
            childDevices = childDevs,
            appRules = effectiveRules,
            webFilter = p.webFilter,
            schedules = p.schedules,
            weeklySchedules = p.weeklySchedules.ifEmpty { state.weeklySchedules },
            schoolTimetable = p.schoolTimetable,
            rewardApps = p.rewardApps,
            childGoals = p.childGoals,
            maarifRewardMinutes = p.maarifRewardMinutes,
            maarifCompletedDateKey = p.maarifCompletedDateKey,
            readingCompletedDateKey = p.readingCompletedDateKey,
            currentLocation = p.currentLocation,
            locationHistory = p.locationHistory,
            currentPlaceLabel = p.currentPlaceLabel,
            placeEnteredAtMs = p.placeEnteredAtMs,
            insideSafeZoneIds = p.insideSafeZoneIds,
            soundMode = p.soundMode,
            safeZones = p.safeZones,
            activityLogs = p.activityLogs,
            riskAlerts = p.riskAlerts,
            autoRewardLogs = p.autoRewardLogs,
            dailyCategoryUsage = p.dailyCategoryUsage,
            rewardedDomains = p.rewardedDomains.ifEmpty { state.rewardedDomains },
            homeworkScans = p.homeworkScans,
            speechEvents = p.speechEvents,
            habitEvents = p.habitEvents,
            habitBadges = p.habitBadges.ifEmpty { state.habitBadges },
            waterGlassesToday = p.waterGlassesToday,
            readingMinutesToday = p.readingMinutesToday,
            homeworkStreakDays = p.homeworkStreakDays,
            educationTask = p.educationTask,
            eduRedirectGateActive = p.eduRedirectGateActive,
            eduRedirectProgressSeconds = p.eduRedirectProgressSeconds,
            eduRedirectCompletedDateKey = p.eduRedirectCompletedDateKey,
            physicalTaskCompletedRequested = p.physicalTaskCompletedRequested,
            entertainmentMinutesToday = p.entertainmentMinutesToday,
            autoBlockNewApps = p.autoBlockNewApps,
            audioDangerSensitivity = p.audioDangerSensitivity,
            audioDangerUpdatedAt = p.audioDangerUpdatedAt,
            latestCoachMessage = p.latestCoachMessage
        )
    }

    private fun todayDateKey(): String {
        val sdf = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        sdf.timeZone = TimeZone.getTimeZone("GMT+03:00")
        return sdf.format(Date())
    }

    // --- v3.6.0: Günlük içerik (UTC+3 ortak deterministik havuz), avatar, cihaz türü yardımcıları ---

    private fun dailyContentFor(state: GuardianUiState): GuardianUiState {
        val today = DailyContentPool.currentDateUtcPlus3()
        val aph = DailyContentPool.aphorismForDate(today)
        val ayah = DailyContentPool.ayahForDate(today)
        val needsRefresh = state.dailyAphorismText != aph.first ||
            state.dailyAphorismAuthor != aph.second ||
            state.dailyAyahRef != ayah.ref ||
            state.dailyAyahArabic != ayah.arabic ||
            state.dailyAyahTurkish != ayah.turkish ||
            state.dailyAyahAudio.audioUrl != ayah.audioUrl ||
            state.dailyAyahAudio.surahNumber != ayah.surahNumber ||
            state.dailyAyahAudio.ayahNumber != ayah.ayahNumber
        if (!needsRefresh) return state
        return state.copy(
            dailyAphorismText = aph.first,
            dailyAphorismAuthor = aph.second,
            dailyAyahRef = ayah.ref,
            dailyAyahArabic = ayah.arabic,
            dailyAyahTurkish = ayah.turkish,
            dailyAyahAudio = ayah.toAyahAudioInfo()
        )
    }

    fun ensureDailyContent() {
        _state.update { dailyContentFor(it) }
    }

    fun setParentAvatar(emoji: String, imageUri: String) {
        val cleanEmoji = emoji.ifBlank { "👤" }
        val nowTs = System.currentTimeMillis()
        val myDevId = _state.value.thisDeviceId
        lwwTimestamps["AVATAR_PARENT|$myDevId"] = nowTs
        _state.update {
            it.copy(
                parentAvatarEmoji = cleanEmoji,
                parentAvatarImageUri = imageUri
            )
        }
        persistConfig()
        relayClient.sendJson(JSONObject().apply {
            put("type", "PROFILE_AVATAR_UPDATE")
            put("targetRole", "PARENT")
            put("targetParentId", myDevId)
            put("emoji", cleanEmoji)
            put("imageUri", imageUri)
            put("updatedAt", nowTs)
        })
    }

    /** Madde 8+9: Profil avatar ve cihaz türü yardımcıları. */
    fun detectFormFactor(model: String?): DeviceFormFactor {
        val m = (model ?: "").lowercase(Locale.US)
        return when {
            m.contains("tab") || m.contains("pad") ||
                m.contains("sm-t") || m.contains("sm-x") -> DeviceFormFactor.TABLET
            m.contains("tv") || m.contains("desktop") ||
                m.contains("pc") -> DeviceFormFactor.DESKTOP
            else -> DeviceFormFactor.PHONE
        }
    }

    fun setChildAvatarEmoji(childId: String, emoji: String) {
        val nowTs = System.currentTimeMillis()
        lwwTimestamps["AVATAR_CHILD|$childId"] = nowTs
        _state.update { st ->
            val isActive = st.childId == childId
            val updated = if (isActive) st.copy(avatarEmoji = emoji, avatarImageUri = "") else st
            val children = st.children.map { cp ->
                if (cp.childId != childId) cp else cp.copy(avatarEmoji = emoji, avatarImageUri = "", updatedAt = nowTs)
            }
            syncActiveIntoChildren(updated.copy(children = children))
        }
        persistConfig()
        relayClient.sendJson(JSONObject().apply {
            put("type", "PROFILE_AVATAR_UPDATE")
            put("targetRole", "CHILD")
            put("targetChildId", childId)
            put("emoji", emoji)
            put("imageUri", "")
            put("updatedAt", nowTs)
        })
    }

    fun setChildAvatarImageUri(childId: String, uri: String) {
        val nowTs = System.currentTimeMillis()
        lwwTimestamps["AVATAR_CHILD|$childId"] = nowTs
        _state.update { st ->
            val isActive = st.childId == childId
            val updated = if (isActive) st.copy(avatarImageUri = uri) else st
            val children = st.children.map { cp ->
                if (cp.childId != childId) cp else cp.copy(avatarImageUri = uri, updatedAt = nowTs)
            }
            syncActiveIntoChildren(updated.copy(children = children))
        }
        persistConfig()
        relayClient.sendJson(JSONObject().apply {
            put("type", "PROFILE_AVATAR_UPDATE")
            put("targetRole", "CHILD")
            put("targetChildId", childId)
            put("emoji", _state.value.children.find { it.childId == childId }?.avatarEmoji ?: "🧒")
            put("imageUri", uri)
            put("updatedAt", nowTs)
        })
    }

    fun setDeviceFormFactor(deviceId: String, ff: DeviceFormFactor, targetChildId: String? = null) {
        _state.update { st ->
            // v3.3.0: Bileşik anahtar — cihaz türü yalnızca sahibi olan çocuğun profilinde güncellenir.
            val ownerId = targetChildId?.takeIf { it.isNotBlank() }
                ?: st.children.firstOrNull { cp -> cp.devices.any { it.deviceId == deviceId } }?.childId
                ?: st.childId
            val devs = st.childDevices.map { d -> if (d.deviceId == deviceId && d.childId == ownerId) d.copy(formFactor = ff) else d }
            val children = st.children.map { cp ->
                if (cp.childId != ownerId) cp
                else cp.copy(devices = cp.devices.map { d -> if (d.deviceId == deviceId && d.childId == ownerId) d.copy(formFactor = ff) else d })
            }
            syncActiveIntoChildren(st.copy(childDevices = devs, children = children))
        }
        persistConfig()
    }

    /** Madde 2: Veli rolünü günceller ve REGISTER'ı yeniler. */
    fun updateMyParentTitle(title: String) {
        val clean = title.trim().ifBlank { "Veli" }
        _state.update { it.copy(parentTitle = clean, thisDeviceName = "$clean (${Build.MODEL})") }
        persistConfig()
        connectRelay()
    }

    fun updateMyParentContact(contact: String) {
        val clean = contact.trim()
        _state.update { it.copy(parentContact = clean) }
        persistConfig()
        connectRelay()
    }

    /** Madde 7 & v1.0.0: Ödev bulut AI ayarları (kendi ücretsiz anahtarı; kalıcı yedekli). */
    fun updateHomeworkCloudSettings(provider: String, apiKey: String) {
        val cleanKey = apiKey.trim()
        val rawLower = provider.trim().lowercase(Locale.US)
        val cleanProvider = when {
            cleanKey.isBlank() -> "none"
            rawLower == "gemini" || rawLower == "openrouter" -> rawLower
            else -> if (cleanKey.startsWith("sk-or-", ignoreCase = true)) "openrouter" else "gemini"
        }
        _state.update {
            it.copy(
                homeworkCloudProvider = cleanProvider,
                homeworkCloudApiKey = cleanKey
            )
        }
        runCatching {
            identityPrefs.edit()
                .putString("persistent_hw_provider", cleanProvider)
                .putString("persistent_hw_key", cleanKey)
                .apply()
        }
        persistConfig()
    }

    /** Madde 1: Saniye hassasiyetli canlı geri sayım tetikleyicisi. */
    @Volatile
    var lastUsageSecondStampMs: Long = 0L

    @Volatile
    var lastUsageSecondCount: Int = 0

    fun noteUsageSecondTick(tickCount: Int = 1): Int {
        if (!isStrictChildExecutionTarget()) return 0
        val st = _state.value
        val now = System.currentTimeMillis()
        val nowElapsed = MonotonicClock.elapsedRealtimeMs()
        val deltaSec = if (lastUsageElapsedStampMs > 0L) {
            ((nowElapsed - lastUsageElapsedStampMs) / 1000L).toInt().coerceIn(0, 5)
        } else 1
        lastUsageSecondStampMs = now
        lastUsageElapsedStampMs = nowElapsed
        val slotActivity = resolveCurrentScheduleActivity(st)
        if (!isCountdownOverrideActive(st) &&
            st.countdownElapsedDeadlineMs <= 0L &&
            st.isProtectionActive &&
            !st.isManualUnlocked &&
            !st.isDeviceLocked &&
            slotActivity == ScheduleActivityType.FREE_TIME
        ) {
            val nextLocalSec = st.localUsedSecondsToday + deltaSec
            val totalUsedSec = nextLocalSec + st.otherDevicesUsedSecondsToday
            val totalAllowedSec = ((st.dailyLimitMinutes + st.bonusMinutesToday).coerceAtLeast(0)) * 60
            val liveSec = (totalAllowedSec - totalUsedSec).coerceAtLeast(0)
            // Kiosk kilidi yok: süre 0'a inse bile tam ekran kilit açılmaz; PolicyEvaluator Serbest Zamanı engeller.
            _state.update { s ->
                val base = s.copy(
                    localUsedSecondsToday = nextLocalSec,
                    usedMinutesToday = totalUsedSec / 60,
                    remainingSecondsToday = liveSec,
                    lastSeenOnlineMs = now
                )
                if (s.thisDeviceId.isNotBlank() && s.childId.isNotBlank()) {
                    updateDeviceInChildren(base, s.childId, s.thisDeviceId) { d ->
                        d.copy(
                            usedMinutesToday = totalUsedSec / 60,
                            remainingSecondsToday = liveSec,
                            lastSeenOnlineMs = now
                        )
                    }
                } else base
            }
            if (liveSec <= 0) {
                OverlayLockManager.hideCountdownPill(appContext)
                persistConfig()
                sendChildSnapshot()
            } else if (tickCount > 0 && tickCount % 10 == 0) {
                sendChildSnapshot()
            }
            return liveSec
        }
        return computeRemainingCountdownSeconds(st)
    }


    private fun readBatteryPercent(): Int {
        return try {
            val bm = appContext.getSystemService(Context.BATTERY_SERVICE) as BatteryManager
            bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY).coerceIn(0, 100)
        } catch (_: Exception) {
            85
        }
    }

    private fun readSoundMode(): SoundProfileMode {
        return try {
            val am = appContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            val mode = when (am.ringerMode) {
                AudioManager.RINGER_MODE_SILENT -> SoundProfileMode.SILENT
                AudioManager.RINGER_MODE_VIBRATE -> SoundProfileMode.VIBRATE
                else -> SoundProfileMode.NORMAL
            }
            if (_state.value.soundMode != mode) {
                _state.update { it.copy(soundMode = mode) }
            }
            mode
        } catch (_: Exception) {
            SoundProfileMode.NORMAL
        }
    }

    private fun locationHistoryToJson(list: List<LocationPoint>) = JSONArray().apply {
        list.take(60).forEach { pt ->
            put(JSONObject().apply {
                put("lat", pt.latitude)
                put("lon", pt.longitude)
                put("acc", pt.accuracyMeters.toDouble())
                put("label", pt.addressLabel)
                put("ts", pt.timestamp)
                put("zone", pt.zoneName)
            })
        }
    }

    private fun jsonToLocationHistory(arr: JSONArray): List<LocationPoint> {
        val list = mutableListOf<LocationPoint>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            list.add(
                LocationPoint(
                    latitude = o.optDouble("lat", 41.0082),
                    longitude = o.optDouble("lon", 28.9784),
                    accuracyMeters = o.optDouble("acc", 15.0).toFloat(),
                    addressLabel = o.optString("label", "Konum"),
                    timestamp = o.optLong("ts", System.currentTimeMillis()),
                    zoneName = o.optString("zone", "")
                )
            )
        }
        return list
    }

    private fun alertToJson(a: RiskAlert) = JSONObject().apply {
        put("type", "RISK_ALERT")
        put("id", a.id)
        put("timestamp", a.timestamp)
        put("severity", a.severity.name)
        put("category", a.category)
        put("sourceApp", a.sourceApp)
        put("title", a.title)
        put("detail", a.detail)
        put("matchedKeywords", JSONArray(a.matchedKeywords))
        a.latitude?.let { put("latitude", it) }
        a.longitude?.let { put("longitude", it) }
    }

    private fun webFilterToJson(w: WebFilterConfig) = JSONObject().apply {
        put("vpnFilterEnabled", w.vpnFilterEnabled)
        put("blockAdult", w.blockAdult)
        put("blockGambling", w.blockGambling)
        put("blockViolence", w.blockViolence)
        put("blockSocialDistractions", w.blockSocialDistractions)
        put("studyModeWhitelistOnly", w.studyModeWhitelistOnly)
        put("customBlockedDomains", JSONArray(w.customBlockedDomains))
        put("customAllowedDomains", JSONArray(w.customAllowedDomains))
    }

    private fun jsonToWebFilter(o: JSONObject): WebFilterConfig {
        val blocked = mutableListOf<String>()
        val allowed = mutableListOf<String>()
        o.optJSONArray("customBlockedDomains")?.let { a -> for (i in 0 until a.length()) blocked.add(a.optString(i)) }
        o.optJSONArray("customAllowedDomains")?.let { a -> for (i in 0 until a.length()) allowed.add(a.optString(i)) }
        return WebFilterConfig(
            vpnFilterEnabled = o.optBoolean("vpnFilterEnabled", true),
            blockAdult = o.optBoolean("blockAdult", true),
            blockGambling = o.optBoolean("blockGambling", true),
            blockViolence = o.optBoolean("blockViolence", true),
            blockSocialDistractions = o.optBoolean("blockSocialDistractions", false),
            studyModeWhitelistOnly = o.optBoolean("studyModeWhitelistOnly", false),
            customBlockedDomains = blocked,
            customAllowedDomains = allowed
        )
    }

    private fun mergeIncomingAppRules(existing: List<AppRule>, incoming: List<AppRule>?): List<AppRule> {
        if (incoming == null) return existing
        if (incoming.isEmpty()) return existing
        val existingByPkg = existing.associateBy { it.packageName }
        return incoming.map { r ->
            val old = existingByPkg[r.packageName]
            r.copy(
                iconBase64 = r.iconBase64.ifBlank { old?.iconBase64.orEmpty() },
                firstInstallTime = if (r.firstInstallTime > 0L) r.firstInstallTime else (old?.firstInstallTime ?: 0L)
            )
        }
    }

    private fun appRulesToJson(list: List<AppRule>, includeIcons: Boolean = true) = JSONArray().apply {
        list.forEach { r ->
            put(JSONObject().apply {
                put("packageName", r.packageName)
                put("appName", r.appName)
                put("category", r.category.name)
                put("isBlocked", r.isBlocked)
                put("dailyLimitMinutes", r.dailyLimitMinutes)
                put("usedMinutesToday", r.usedMinutesToday)
                if (r.firstInstallTime > 0L) put("firstInstallTime", r.firstInstallTime)
                if (includeIcons && r.iconBase64.isNotBlank()) put("iconBase64", r.iconBase64)
            })
        }
    }

    private fun jsonToAppRules(arr: JSONArray): List<AppRule> {
        val list = mutableListOf<AppRule>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            list.add(
                AppRule(
                    packageName = o.optString("packageName"),
                    appName = o.optString("appName"),
                    category = runCatching { AppCategory.valueOf(o.optString("category")) }.getOrDefault(AppCategory.OTHER),
                    isBlocked = o.optBoolean("isBlocked", false),
                    dailyLimitMinutes = o.optInt("dailyLimitMinutes", 0),
                    usedMinutesToday = o.optInt("usedMinutesToday", 0),
                    firstInstallTime = o.optLong("firstInstallTime", 0L),
                    iconBase64 = o.optString("iconBase64", "")
                )
            )
        }
        return list
    }

    private fun safeZonesToJson(list: List<SafeZone>) = JSONArray().apply {
        list.forEach { z ->
            put(JSONObject().apply {
                put("id", z.id)
                put("name", z.name)
                put("latitude", z.latitude)
                put("longitude", z.longitude)
                put("radiusMeters", z.radiusMeters.toDouble())
                put("enabled", z.enabled)
                put("isRiskyZone", z.isRiskyZone)
            })
        }
    }

    private fun jsonToSafeZones(arr: JSONArray): List<SafeZone> {
        val list = mutableListOf<SafeZone>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            list.add(
                SafeZone(
                    id = o.optString("id"),
                    name = o.optString("name"),
                    latitude = o.optDouble("latitude"),
                    longitude = o.optDouble("longitude"),
                    radiusMeters = o.optDouble("radiusMeters", 250.0).toFloat(),
                    enabled = o.optBoolean("enabled", true),
                    isRiskyZone = o.optBoolean("isRiskyZone", false)
                )
            )
        }
        return list
    }

    private fun riskAlertsToJson(list: List<RiskAlert>) = JSONArray().apply {
        list.take(40).forEach { a ->
            put(JSONObject().apply {
                put("id", a.id)
                put("timestamp", a.timestamp)
                put("severity", a.severity.name)
                put("category", a.category)
                put("sourceApp", a.sourceApp)
                put("title", a.title)
                put("detail", a.detail)
                put("matchedKeywords", JSONArray(a.matchedKeywords))
                put("isAcknowledged", a.isAcknowledged)
                put("acknowledgedByTitle", a.acknowledgedByTitle)
                put("acknowledgedAt", a.acknowledgedAt)
                a.latitude?.let { put("latitude", it) }
                a.longitude?.let { put("longitude", it) }
                if (a.voiceAudioBase64.isNotBlank()) put("voiceAudioBase64", a.voiceAudioBase64)
                if (a.voiceDurationSec > 0) put("voiceDurationSec", a.voiceDurationSec)
                if (a.deviceId.isNotBlank()) put("deviceId", a.deviceId)
                if (a.deviceName.isNotBlank()) put("deviceName", a.deviceName)
            })
        }
    }

    private fun jsonToRiskAlerts(arr: JSONArray): List<RiskAlert> {
        val list = mutableListOf<RiskAlert>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val kw = mutableListOf<String>()
            o.optJSONArray("matchedKeywords")?.let { kArr ->
                for (k in 0 until kArr.length()) kw.add(kArr.optString(k))
            }
            list.add(
                RiskAlert(
                    id = o.optString("id"),
                    timestamp = o.optLong("timestamp", System.currentTimeMillis()),
                    severity = runCatching { AlertSeverity.valueOf(o.optString("severity")) }.getOrDefault(AlertSeverity.HIGH),
                    category = o.optString("category", "Risk"),
                    sourceApp = o.optString("sourceApp", ""),
                    title = o.optString("title", "Uyarı"),
                    detail = o.optString("detail", ""),
                    matchedKeywords = kw,
                    isAcknowledged = o.optBoolean("isAcknowledged", false),
                    acknowledgedByTitle = o.optString("acknowledgedByTitle", ""),
                    acknowledgedAt = o.optLong("acknowledgedAt", 0L),
                    latitude = if (o.has("latitude")) o.optDouble("latitude") else null,
                    longitude = if (o.has("longitude")) o.optDouble("longitude") else null,
                    voiceAudioBase64 = o.optString("voiceAudioBase64", ""),
                    voiceDurationSec = o.optInt("voiceDurationSec", 0),
                    deviceId = o.optString("deviceId", ""),
                    deviceName = o.optString("deviceName", "")
                )
            )
        }
        return list
    }

    private fun upsertDevice(list: List<ChildDeviceInfo>, item: ChildDeviceInfo): List<ChildDeviceInfo> {
        // v3.3.0: Bileşik anahtar (childId + deviceId) — aynı cihaz ID'si başka çocuğun altında ezilmez.
        val byCompound = list.any { it.deviceId == item.deviceId && it.childId == item.childId }
        if (byCompound) {
            return list.map { if (it.deviceId == item.deviceId && it.childId == item.childId) item else it }
        }
        // Güncelleme sonrası kalıcı ANDROID_ID'ye geçişte aynı adla çevrimdışı kalan eski kaydı devral (tekrar önle)
        val staleSameName = list.firstOrNull {
            it.deviceName.equals(item.deviceName, ignoreCase = true) && !it.online && it.childId == item.childId
        }
        return if (staleSameName != null) {
            list.map { if (it.deviceId == staleSameName.deviceId) item else it }
        } else {
            list + item
        }
    }

    // --- v3.3.0: childId + deviceId bileşik izolasyon yardımcıları ---
    // Top-level GuardianUiState alanları yalnızca AKTİF çocuğun odak cihazını temsil eder.
    // Diğer çocuk/cihazlara yazılan her şey ilgili ChildProfile (+ içindeki ChildDeviceInfo) içinde kalır;
    // pasif bir çocuğun snapshot'ı global sayaç/kilit alanlarını EZEmez.

    /** Aktif çocuğun cihaz havuzu: top-level [GuardianUiState.childDevices] yalnızca bu listeden türetilir. */
    private fun devicePoolForChild(state: GuardianUiState, childId: String): List<ChildDeviceInfo> {
        if (childId.isBlank()) return emptyList()
        val fromProfile = state.children.find { it.childId == childId }?.devices.orEmpty()
            .filter { it.childId.isBlank() || it.childId == childId }
            .map { if (it.childId.isBlank()) it.copy(childId = childId) else it }
        val fromTopLevel = if (state.childId == childId) {
            state.childDevices.filter { it.childId == childId }
        } else emptyList()
        val merged = LinkedHashMap<String, ChildDeviceInfo>()
        fromProfile.forEach { merged[it.childId + "|" + it.deviceId] = it }
        fromTopLevel.forEach { merged[it.childId + "|" + it.deviceId] = it }
        return merged.values.toList()
    }

    /** Tek cihaz hedefini bileşik anahtarla çözer: açık deviceId → seçili cihaz → tek cihaz/çevrimiçi cihaz. */
    private fun resolveActiveDevice(state: GuardianUiState, requestedDeviceId: String? = null): ChildDeviceInfo? {
        val pool = devicePoolForChild(state, state.childId)
        if (pool.isEmpty()) return null
        val wanted = listOfNotNull(
            requestedDeviceId?.takeIf { it.isNotBlank() && it != "ALL" },
            state.selectedDeviceId.takeIf { it.isNotBlank() && it != "ALL" }
        )
        for (w in wanted) {
            pool.firstOrNull { it.deviceId == w }?.let { return it }
        }
        return if (pool.size == 1) pool.first() else pool.firstOrNull { it.online } ?: pool.first()
    }

    /** Bileşik (childId + deviceId) hedef cihaz listesi; cihaz hedefi yoksa odak cihazı, o da yoksa boş liste (yayın yok). */
    private fun resolveTargetDevices(
        state: GuardianUiState,
        targetChildId: String,
        targetDeviceId: String
    ): List<ChildDeviceInfo> {
        val cid = targetChildId.ifBlank { state.childId }
        if (cid.isBlank()) return emptyList()
        val pool = devicePoolForChild(state, cid)
        if (targetDeviceId.isBlank() || targetDeviceId == "ALL") {
            return listOfNotNull(resolveActiveDevice(state.copy(childId = cid), targetDeviceId))
        }
        val match = pool.firstOrNull { it.deviceId == targetDeviceId && it.childId == cid }
        return if (match != null) listOf(match) else emptyList()
    }

    /** Tek cihazı hem profil listesindeki hem top-level'daki bileşik kaydında günceller (sunucu mesajı yok). */
    private fun updateDeviceInChildren(
        state: GuardianUiState,
        targetChildId: String,
        targetDeviceId: String,
        transform: (ChildDeviceInfo) -> ChildDeviceInfo
    ): GuardianUiState {
        if (targetDeviceId.isBlank() || targetDeviceId == "ALL") return state
        val updatedChildren = state.children.map { cp ->
            if (cp.childId != targetChildId) cp
            else cp.copy(devices = cp.devices.map { d ->
                if (d.deviceId == targetDeviceId && d.childId == targetChildId) transform(d) else d
            })
        }
        // v3.3.0: Top-level liste yalnızca aktif çocuğun havuzudur; cihaz kaydı her zaman senkronlanır.
        // Skaler kilit/sayaç alanları çağıran tarafta odak cihazı kontrolüyle ayrıca korunur.
        val updateTopLevel = state.childId == targetChildId
        val updatedTopLevel = if (updateTopLevel) {
            state.childDevices.map { d ->
                if (d.deviceId == targetDeviceId && d.childId == targetChildId) transform(d) else d
            }
        } else state.childDevices
        return state.copy(children = updatedChildren, childDevices = updatedTopLevel)
    }

    /** Top-level cihaz listesini ve kilit/serbest alanlarını aktif çocuğun odak cihazıyla yeniden hizalar. */
    private fun syncFocusedChildDevices(state: GuardianUiState): GuardianUiState {
        if (state.childId.isBlank()) return state
        val pool = devicePoolForChild(state, state.childId)
        val focused = resolveActiveDevice(state)
        val withPool = state.copy(childDevices = pool)
        return if (focused != null) {
            val deviceRules = focused.appRules.ifEmpty { withPool.appRules }
            withPool.copy(
                isDeviceLocked = focused.isLocked,
                isManualUnlocked = focused.isManualUnlocked,
                isProtectionActive = focused.isProtectionActive,
                countdownEndMs = focused.countdownEndMs,
                appRules = deviceRules
            )
        } else withPool
    }

    /** Pasif çocuğun profiline bileşik cihaz güncellemesi (skaler top-level alanlara dokunmaz).
     *  Aktif çocukta top-level cihaz listesi girdisi de aynı bileşik anahtarla senkronlanır;
     *  transform profil ve liste kopyalarına birer kez uygulanır (çift uygulama yok). */
    private fun updateChildProfileDevice(
        state: GuardianUiState,
        childId: String,
        deviceId: String,
        transform: (ChildDeviceInfo) -> ChildDeviceInfo
    ): GuardianUiState {
        val updatedChildren = state.children.map { cp ->
            if (cp.childId != childId) cp
            else cp.copy(devices = cp.devices.map { d ->
                if (d.deviceId == deviceId && d.childId == childId) transform(d) else d
            })
        }
        var next = state.copy(children = updatedChildren)
        if (state.childId == childId) {
            next = next.copy(childDevices = next.childDevices.map { d ->
                if (d.deviceId == deviceId && d.childId == childId) transform(d) else d
            })
        }
        return next
    }


    private fun childDevicesToJson(list: List<ChildDeviceInfo>) = JSONArray().apply {
        list.forEach { d ->
            put(JSONObject().apply {
                put("deviceId", d.deviceId)
                put("childId", d.childId)
                put("deviceName", d.deviceName)
                put("online", d.online)
                put("isLocked", d.isLocked)
                put("isProtectionActive", d.isProtectionActive)
                put("isManualUnlocked", d.isManualUnlocked)
                put("usedMinutesToday", d.usedMinutesToday)
                put("batteryPercent", d.batteryPercent)
                put("lowBatteryAlerted", d.lowBatteryAlerted)
                put("soundMode", d.soundMode.name)
                put("countdownEndMs", d.countdownEndMs)
                put("countdownEndMessage", d.countdownEndMessage)
                put("lastSeen", d.lastSeen)
                put("formFactor", d.formFactor.name)
                put("remainingSecondsToday", d.remainingSecondsToday)
                put("lastSeenOnlineMs", d.lastSeenOnlineMs)
                put("accessibilityOk", d.accessibilityOk)
                put("locationOk", d.locationOk)
                put("batteryOptOk", d.batteryOptOk)
                put("appSetupTimestamp", d.appSetupTimestamp)
                if (d.appRules.isNotEmpty()) put("appRules", appRulesToJson(d.appRules, includeIcons = true))
            })
        }
    }

    private fun jsonToChildDevices(arr: JSONArray): List<ChildDeviceInfo> {
        val list = mutableListOf<ChildDeviceInfo>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            list.add(
                ChildDeviceInfo(
                    deviceId = o.optString("deviceId"),
                    childId = o.optString("childId"),
                    deviceName = o.optString("deviceName", "Cihaz"),
                    online = o.optBoolean("online", false),
                    isLocked = o.optBoolean("isLocked", false),
                    isProtectionActive = o.optBoolean("isProtectionActive", true),
                    isManualUnlocked = o.optBoolean("isManualUnlocked", false),
                    usedMinutesToday = o.optInt("usedMinutesToday", 0),
                    batteryPercent = o.optInt("batteryPercent", 85),
                    lowBatteryAlerted = o.optBoolean("lowBatteryAlerted", false),
                    soundMode = runCatching { SoundProfileMode.valueOf(o.optString("soundMode", "NORMAL")) }.getOrDefault(SoundProfileMode.NORMAL),
                    countdownEndMs = o.optLong("countdownEndMs", 0L),
                    countdownEndMessage = o.optString("countdownEndMessage", "Ekran molası zamanı"),
                    lastSeen = o.optLong("lastSeen", System.currentTimeMillis()),
                    formFactor = runCatching { DeviceFormFactor.valueOf(o.optString("formFactor", "PHONE")) }.getOrDefault(DeviceFormFactor.PHONE),
                    remainingSecondsToday = o.optInt("remainingSecondsToday", -1),
                    lastSeenOnlineMs = o.optLong("lastSeenOnlineMs", 0L),
                    accessibilityOk = o.optBoolean("accessibilityOk", true),
                    locationOk = o.optBoolean("locationOk", true),
                    batteryOptOk = o.optBoolean("batteryOptOk", true),
                    appRules = o.optJSONArray("appRules")?.let { jsonToAppRules(it) } ?: emptyList(),
                    appSetupTimestamp = o.optLong("appSetupTimestamp", 0L)
                )
            )
        }
        return list
    }

    private fun childrenToJson(list: List<ChildProfile>) = JSONArray().apply {
        list.forEach { cp ->
            put(JSONObject().apply {
                put("childId", cp.childId)
                put("name", cp.name)
                put("avatarImageUri", cp.avatarImageUri)
                put("avatarEmoji", cp.avatarEmoji)
                put("ageGroup", cp.ageGroup.name)
                put("gradeLevel", cp.gradeLevel)
                put("securityLevel", cp.securityLevel.name)
                put("isProtectionActive", cp.isProtectionActive)
                put("isManualUnlocked", cp.isManualUnlocked)
                put("dailyLimitMinutes", cp.dailyLimitMinutes)
                put("dailyLimitUpdatedAt", cp.dailyLimitUpdatedAt)
                put("weeklyGrid", weeklyGridToJson(cp.weeklyGrid))
                put("activeScheduleActivity", cp.activeScheduleActivity.name)
                put("usedMinutesToday", cp.usedMinutesToday)
                put("bonusMinutesToday", cp.bonusMinutesToday)
                put("countdownEndMessage", cp.countdownEndMessage)
                put("remainingSecondsToday", cp.remainingSecondsToday)
                put("totalStars", cp.totalStars)
                put("studyModeActive", cp.studyModeActive)
                put("studyModeOverrideDateKey", cp.studyModeOverrideDateKey)
                put("studyModeUpdatedAt", cp.studyModeUpdatedAt)
                put("dailyRoutine", dailyRoutineToJson(cp.dailyRoutine))
                put("maarifRewardMinutes", cp.maarifRewardMinutes)
                put("devices", childDevicesToJson(cp.devices))
                put("appRules", appRulesToJson(cp.appRules))
                put("webFilter", webFilterToJson(cp.webFilter))
                put("weeklySchedules", weeklySchedulesToJson(cp.weeklySchedules))
                put("schoolTimetable", schoolTimetableToJson(cp.schoolTimetable))
                put("rewardApps", rewardAppsToJson(cp.rewardApps))
                put("childGoals", childGoalsToJson(cp.childGoals))
                put("soundMode", cp.soundMode.name)
                put("currentPlaceLabel", cp.currentPlaceLabel)
                put("placeEnteredAtMs", cp.placeEnteredAtMs)
                put("locationHistory", locationHistoryToJson(cp.locationHistory))
                put("educationTask", educationTaskToJson(cp.educationTask))
                put("eduRedirectGateActive", cp.eduRedirectGateActive)
                put("eduRedirectProgressSeconds", cp.eduRedirectProgressSeconds)
                put("eduRedirectCompletedDateKey", cp.eduRedirectCompletedDateKey)
                put("physicalTaskCompletedRequested", cp.physicalTaskCompletedRequested)
                put("entertainmentMinutesToday", cp.entertainmentMinutesToday)
                put("autoBlockNewApps", cp.autoBlockNewApps)
                put("audioDangerSensitivity", cp.audioDangerSensitivity.name)
                put("audioDangerUpdatedAt", cp.audioDangerUpdatedAt)
            })
        }
    }

    private fun jsonToChildren(arr: JSONArray): List<ChildProfile> {
        val list = mutableListOf<ChildProfile>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val cid = o.optString("childId")
            val cname = o.optString("name")
            if (cid.isBlank() || cname.isBlank()) continue
            list.add(
                ChildProfile(
                    childId = cid,
                    name = cname,
                    avatarImageUri = o.optString("avatarImageUri", ""),
                    avatarEmoji = o.optString("avatarEmoji", "🧒"),
                    ageGroup = runCatching { AgeGroup.valueOf(o.optString("ageGroup")) }.getOrDefault(AgeGroup.MIDDLE_11_14),
                    gradeLevel = o.optInt("gradeLevel", 5).coerceIn(1, 12),
                    securityLevel = runCatching { SecurityLevel.valueOf(o.optString("securityLevel")) }.getOrDefault(SecurityLevel.BALANCED),
                    isProtectionActive = o.optBoolean("isProtectionActive", true),
                    isManualUnlocked = o.optBoolean("isManualUnlocked", false),
                    dailyLimitMinutes = o.optInt("dailyLimitMinutes", DEFAULT_DAILY_LIMIT_MINUTES),
                    dailyLimitUpdatedAt = o.optLong("dailyLimitUpdatedAt", 0L),
                    weeklyGrid = o.optJSONObject("weeklyGrid")?.let { jsonToWeeklyGrid(it) } ?: WeeklyScheduleGridConfig(),
                    activeScheduleActivity = runCatching {
                        ScheduleActivityType.valueOf(o.optString("activeScheduleActivity", "FREE_TIME"))
                    }.getOrDefault(ScheduleActivityType.FREE_TIME),
                    usedMinutesToday = o.optInt("usedMinutesToday", 0),
                    bonusMinutesToday = o.optInt("bonusMinutesToday", 0),
                    countdownEndMessage = o.optString("countdownEndMessage", "Ekran molası zamanı"),
                    remainingSecondsToday = o.optInt("remainingSecondsToday", -1),
                    totalStars = o.optInt("totalStars", 0),
                    studyModeActive = o.optBoolean("studyModeActive", false),
                    studyModeOverrideDateKey = o.optString("studyModeOverrideDateKey", ""),
                    studyModeUpdatedAt = o.optLong("studyModeUpdatedAt", 0L),
                    maarifRewardMinutes = o.optInt("maarifRewardMinutes", 15),
                    dailyRoutine = o.optJSONObject("dailyRoutine")?.let { jsonToDailyRoutine(it) } ?: DailyRoutineConfig(),
                    devices = (o.optJSONArray("devices")?.let { jsonToChildDevices(it) } ?: emptyList())
                        .filter { it.childId.isBlank() || it.childId == cid }
                        .map { if (it.childId.isBlank()) it.copy(childId = cid) else it },
                    appRules = o.optJSONArray("appRules")?.let { jsonToAppRules(it) } ?: emptyList(),
                    webFilter = o.optJSONObject("webFilter")?.let { jsonToWebFilter(it) } ?: WebFilterConfig(),
                    weeklySchedules = o.optJSONArray("weeklySchedules")?.let { jsonToWeeklySchedules(it) } ?: emptyList(),
                    schoolTimetable = o.optJSONArray("schoolTimetable")?.let { jsonToSchoolTimetable(it) } ?: emptyList(),
                    rewardApps = o.optJSONArray("rewardApps")?.let { jsonToRewardApps(it) } ?: emptyList(),
                    childGoals = o.optJSONArray("childGoals")?.let { jsonToChildGoals(it) } ?: emptyList(),
                    soundMode = runCatching { SoundProfileMode.valueOf(o.optString("soundMode", "NORMAL")) }.getOrDefault(SoundProfileMode.NORMAL),
                    currentPlaceLabel = o.optString("currentPlaceLabel", ""),
                    placeEnteredAtMs = o.optLong("placeEnteredAtMs", 0L),
                    locationHistory = o.optJSONArray("locationHistory")?.let { jsonToLocationHistory(it) } ?: emptyList(),
                    educationTask = o.optJSONObject("educationTask")?.let { jsonToEducationTask(it) } ?: EducationTaskConfig(),
                    eduRedirectGateActive = o.optBoolean("eduRedirectGateActive", false),
                    eduRedirectProgressSeconds = o.optInt("eduRedirectProgressSeconds", 0),
                    eduRedirectCompletedDateKey = o.optString("eduRedirectCompletedDateKey", ""),
                    physicalTaskCompletedRequested = o.optBoolean("physicalTaskCompletedRequested", false),
                    entertainmentMinutesToday = o.optInt("entertainmentMinutesToday", 0),
                    autoBlockNewApps = o.optBoolean("autoBlockNewApps", true),
                    audioDangerSensitivity = runCatching { AudioDangerSensitivity.valueOf(o.optString("audioDangerSensitivity", "BALANCED")) }.getOrDefault(AudioDangerSensitivity.BALANCED),
                    audioDangerUpdatedAt = o.optLong("audioDangerUpdatedAt", 0L),
                    rewardedDomains = EducationalCatalog.allSites.map { it.domain }
                )
            )
        }
        return list
    }

    private fun educationTaskToJson(cfg: EducationTaskConfig) = JSONObject().apply {
        put("enabled", cfg.enabled)
        put("entertainmentThresholdMinutes", cfg.entertainmentThresholdMinutes)
        put("requiredEduMinutes", cfg.requiredEduMinutes)
        put("selectedPlatformIds", JSONArray(cfg.selectedPlatformIds))
        put("allowedEduPackages", JSONArray(cfg.allowedEduPackages))
        put("customEduUrl", cfg.customEduUrl)
        put("physicalTaskEnabled", cfg.physicalTaskEnabled)
        put("physicalTaskTitle", cfg.physicalTaskTitle)
        put("studyRewardEntertainmentMinutes", cfg.studyRewardEntertainmentMinutes)
        put("studyRewardSocialMinutes", cfg.studyRewardSocialMinutes)
        put("studyRewardGameMinutes", cfg.studyRewardGameMinutes)
        put("voiceEndMessageEnabled", cfg.voiceEndMessageEnabled)
    }

    private fun jsonToEducationTask(o: JSONObject): EducationTaskConfig {
        val platforms = mutableListOf<String>()
        o.optJSONArray("selectedPlatformIds")?.let { arr ->
            for (i in 0 until arr.length()) arr.optString(i).takeIf { it.isNotBlank() }?.let { platforms.add(it) }
        }
        val pkgs = mutableListOf<String>()
        o.optJSONArray("allowedEduPackages")?.let { arr ->
            for (i in 0 until arr.length()) arr.optString(i).takeIf { it.isNotBlank() }?.let { pkgs.add(it) }
        }
        return EducationTaskConfig(
            enabled = o.optBoolean("enabled", true),
            entertainmentThresholdMinutes = o.optInt("entertainmentThresholdMinutes", 30).coerceIn(10, 360),
            requiredEduMinutes = o.optInt("requiredEduMinutes", 30).coerceIn(5, 120),
            selectedPlatformIds = if (platforms.isEmpty()) listOf("mebi", "eba") else platforms,
            allowedEduPackages = pkgs,
            customEduUrl = o.optString("customEduUrl", ""),
            physicalTaskEnabled = o.optBoolean("physicalTaskEnabled", false),
            physicalTaskTitle = o.optString("physicalTaskTitle", "Kitap okuma (en az 20 sayfa)"),
            studyRewardEntertainmentMinutes = o.optInt("studyRewardEntertainmentMinutes", 20).coerceIn(0, 120),
            studyRewardSocialMinutes = o.optInt("studyRewardSocialMinutes", 10).coerceIn(0, 120),
            studyRewardGameMinutes = o.optInt("studyRewardGameMinutes", 15).coerceIn(0, 120),
            voiceEndMessageEnabled = o.optBoolean("voiceEndMessageEnabled", true)
        )
    }

    private fun weeklyGridToJson(g: WeeklyScheduleGridConfig) = JSONObject().apply {
        put("updatedAt", g.updatedAt)
        put("rooms", JSONArray().apply {
            g.rooms.forEach { r ->
                put(JSONObject().apply {
                    put("d", r.dayOfWeek)
                    put("i", r.roomIndex)
                    put("a", r.activity?.name ?: "")
                    put("sh", r.startHour)
                    put("sm", r.startMinute)
                    put("eh", r.endHour)
                    put("em", r.endMinute)
                })
            }
        })
        put("timeSlots", JSONArray().apply {
            g.timeSlots.forEach { sl ->
                put(JSONObject().apply {
                    put("slotId", sl.slotId)
                    put("label", sl.label)
                    put("startHour", sl.startHour)
                    put("startMinute", sl.startMinute)
                    put("endHour", sl.endHour)
                    put("endMinute", sl.endMinute)
                })
            }
        })
        put("cells", JSONArray().apply {
            g.cells.forEach { c ->
                put(JSONObject().apply {
                    put("d", c.dayOfWeek)
                    put("s", c.slotId)
                    put("a", c.activity.name)
                })
            }
        })
        put("activityPermissions", JSONArray().apply {
            g.activityPermissions.forEach { p ->
                put(JSONObject().apply {
                    put("activity", p.activity.name)
                    put("pkgs", JSONArray(p.allowedPackages))
                    put("domains", JSONArray(p.allowedDomains))
                })
            }
        })
    }

    private fun jsonToWeeklyGrid(o: JSONObject): WeeklyScheduleGridConfig {
        val rooms = mutableListOf<ScheduleRoomEntry>()
        o.optJSONArray("rooms")?.let { arr ->
            for (i in 0 until arr.length()) {
                val item = arr.optJSONObject(i) ?: continue
                val actStr = item.optString("a", "")
                val act = if (actStr.isBlank()) null else runCatching { ScheduleActivityType.valueOf(actStr) }.getOrNull()
                if (act != null) {
                    rooms.add(
                        ScheduleRoomEntry(
                            dayOfWeek = item.optInt("d", 1).coerceIn(1, 7),
                            roomIndex = item.optInt("i", 0).coerceIn(0, MAX_WEEKLY_ROOMS_PER_DAY - 1),
                            activity = act,
                            startHour = item.optInt("sh", 9).coerceIn(0, 23),
                            startMinute = item.optInt("sm", 0).coerceIn(0, 59),
                            endHour = item.optInt("eh", 10).coerceIn(0, 23),
                            endMinute = item.optInt("em", 0).coerceIn(0, 59)
                        )
                    )
                }
            }
        }
        val slots = mutableListOf<ScheduleTimeSlot>()
        o.optJSONArray("timeSlots")?.let { arr ->
            for (i in 0 until arr.length()) {
                val item = arr.optJSONObject(i) ?: continue
                slots.add(
                    ScheduleTimeSlot(
                        slotId = item.optString("slotId", "s${i + 1}"),
                        label = item.optString("label", "00-24"),
                        startHour = item.optInt("startHour", 0).coerceIn(0, 23),
                        startMinute = item.optInt("startMinute", 0).coerceIn(0, 59),
                        endHour = item.optInt("endHour", 0).coerceIn(0, 23),
                        endMinute = item.optInt("endMinute", 0).coerceIn(0, 59)
                    )
                )
            }
        }
        val cells = mutableListOf<WeeklyTimeSlotCell>()
        o.optJSONArray("cells")?.let { arr ->
            for (i in 0 until arr.length()) {
                val item = arr.optJSONObject(i) ?: continue
                val act = runCatching { ScheduleActivityType.valueOf(item.optString("a", "FREE_TIME")) }
                    .getOrDefault(ScheduleActivityType.FREE_TIME)
                cells.add(
                    WeeklyTimeSlotCell(
                        dayOfWeek = item.optInt("d", 1).coerceIn(1, 7),
                        slotId = item.optString("s", "s1"),
                        activity = act
                    )
                )
            }
        }
        val perms = mutableListOf<ActivityPermissionConfig>()
        o.optJSONArray("activityPermissions")?.let { arr ->
            for (i in 0 until arr.length()) {
                val item = arr.optJSONObject(i) ?: continue
                val act = runCatching { ScheduleActivityType.valueOf(item.optString("activity", "")) }.getOrNull() ?: continue
                val pkgs = mutableListOf<String>()
                item.optJSONArray("pkgs")?.let { pa -> for (j in 0 until pa.length()) pa.optString(j).takeIf { it.isNotBlank() }?.let { pkgs.add(it) } }
                val domains = mutableListOf<String>()
                item.optJSONArray("domains")?.let { da -> for (j in 0 until da.length()) da.optString(j).takeIf { it.isNotBlank() }?.let { domains.add(it) } }
                perms.add(ActivityPermissionConfig(act, pkgs.distinct(), domains.distinct()))
            }
        }
        return WeeklyScheduleGridConfig(
            rooms = rooms,
            timeSlots = slots.ifEmpty { DEFAULT_WEEKLY_TIME_SLOTS },
            cells = cells.ifEmpty { DEFAULT_WEEKLY_GRID_CELLS },
            activityPermissions = perms.ifEmpty { DEFAULT_ACTIVITY_PERMISSIONS },
            updatedAt = o.optLong("updatedAt", 0L)
        )
    }

    private fun dailyRoutineToJson(cfg: DailyRoutineConfig) = JSONObject().apply {
        put("bedtimeEnabled", cfg.bedtimeEnabled)
        put("weekdayBedStartHour", cfg.weekdayBedStartHour)
        put("weekdayBedStartMinute", cfg.weekdayBedStartMinute)
        put("weekdayBedEndHour", cfg.weekdayBedEndHour)
        put("weekdayBedEndMinute", cfg.weekdayBedEndMinute)
        put("weekendBedStartHour", cfg.weekendBedStartHour)
        put("weekendBedStartMinute", cfg.weekendBedStartMinute)
        put("weekendBedEndHour", cfg.weekendBedEndHour)
        put("weekendBedEndMinute", cfg.weekendBedEndMinute)
        put("schoolEnabled", cfg.schoolEnabled)
        put("weekdaySchoolStartHour", cfg.weekdaySchoolStartHour)
        put("weekdaySchoolStartMinute", cfg.weekdaySchoolStartMinute)
        put("weekdaySchoolEndHour", cfg.weekdaySchoolEndHour)
        put("weekdaySchoolEndMinute", cfg.weekdaySchoolEndMinute)
        put("updatedAt", cfg.updatedAt)
    }

    private fun jsonToDailyRoutine(o: JSONObject) = DailyRoutineConfig(
        bedtimeEnabled = o.optBoolean("bedtimeEnabled", false),
        weekdayBedStartHour = o.optInt("weekdayBedStartHour", 22).coerceIn(0, 23),
        weekdayBedStartMinute = o.optInt("weekdayBedStartMinute", 0).coerceIn(0, 59),
        weekdayBedEndHour = o.optInt("weekdayBedEndHour", 7).coerceIn(0, 23),
        weekdayBedEndMinute = o.optInt("weekdayBedEndMinute", 0).coerceIn(0, 59),
        weekendBedStartHour = o.optInt("weekendBedStartHour", 23).coerceIn(0, 23),
        weekendBedStartMinute = o.optInt("weekendBedStartMinute", 30).coerceIn(0, 59),
        weekendBedEndHour = o.optInt("weekendBedEndHour", 8).coerceIn(0, 23),
        weekendBedEndMinute = o.optInt("weekendBedEndMinute", 30).coerceIn(0, 59),
        schoolEnabled = o.optBoolean("schoolEnabled", false),
        weekdaySchoolStartHour = o.optInt("weekdaySchoolStartHour", 8).coerceIn(0, 23),
        weekdaySchoolStartMinute = o.optInt("weekdaySchoolStartMinute", 30).coerceIn(0, 59),
        weekdaySchoolEndHour = o.optInt("weekdaySchoolEndHour", 15).coerceIn(0, 23),
        weekdaySchoolEndMinute = o.optInt("weekdaySchoolEndMinute", 30).coerceIn(0, 59),
        updatedAt = o.optLong("updatedAt", 0L)
    )

    private fun weeklySchedulesToJson(list: List<WeeklyDaySchedule>) = JSONArray().apply {
        list.forEach { w ->
            put(JSONObject().apply {
                put("dayOfWeek", w.dayOfWeek)
                put("enabled", w.enabled)
                put("startHour", w.startHour)
                put("startMinute", w.startMinute)
                put("endHour", w.endHour)
                put("endMinute", w.endMinute)
                put("mode", w.mode.name)
                if (w.updatedAt > 0L) put("updatedAt", w.updatedAt)
            })
        }
    }

    private fun jsonToWeeklySchedules(arr: JSONArray): List<WeeklyDaySchedule> {
        val list = mutableListOf<WeeklyDaySchedule>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            list.add(
                WeeklyDaySchedule(
                    dayOfWeek = o.optInt("dayOfWeek", 1),
                    enabled = o.optBoolean("enabled", false),
                    startHour = o.optInt("startHour", 21),
                    startMinute = o.optInt("startMinute", 30),
                    endHour = o.optInt("endHour", 7),
                    endMinute = o.optInt("endMinute", 30),
                    mode = runCatching { ScheduleMode.valueOf(o.optString("mode")) }.getOrDefault(ScheduleMode.BEDTIME_LOCK),
                    updatedAt = o.optLong("updatedAt", 0L)
                )
            )
        }
        return list
    }

    private fun schoolTimetableToJson(list: List<SchoolClassEntry>) = JSONArray().apply {
        list.forEach { c ->
            put(JSONObject().apply {
                put("id", c.id)
                put("dayOfWeek", c.dayOfWeek)
                put("timeRange", c.timeRange)
                put("subject", c.subject)
                put("notes", c.notes)
                if (c.updatedAt > 0L) put("updatedAt", c.updatedAt)
            })
        }
    }

    private fun jsonToSchoolTimetable(arr: JSONArray): List<SchoolClassEntry> {
        val list = mutableListOf<SchoolClassEntry>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            list.add(
                SchoolClassEntry(
                    id = o.optString("id"),
                    dayOfWeek = o.optInt("dayOfWeek", 1),
                    timeRange = o.optString("timeRange"),
                    subject = o.optString("subject"),
                    notes = o.optString("notes", ""),
                    updatedAt = o.optLong("updatedAt", 0L)
                )
            )
        }
        return list
    }

    private fun rewardAppsToJson(list: List<RewardAppRule>) = JSONArray().apply {
        list.forEach { r ->
            put(JSONObject().apply {
                put("packageName", r.packageName)
                put("appName", r.appName)
                put("requiredMinutes", r.requiredMinutes)
                put("bonusMinutes", r.bonusMinutes)
                put("accumulatedSecondsToday", r.accumulatedSecondsToday)
            })
        }
    }

    private fun jsonToRewardApps(arr: JSONArray): List<RewardAppRule> {
        val list = mutableListOf<RewardAppRule>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            list.add(
                RewardAppRule(
                    packageName = o.optString("packageName"),
                    appName = o.optString("appName"),
                    requiredMinutes = o.optInt("requiredMinutes", 30),
                    bonusMinutes = o.optInt("bonusMinutes", 10),
                    accumulatedSecondsToday = o.optInt("accumulatedSecondsToday", 0)
                )
            )
        }
        return list
    }

    private fun childGoalsToJson(list: List<ChildGoal>) = JSONArray().apply {
        list.forEach { g ->
            put(JSONObject().apply {
                put("id", g.id)
                put("category", g.category)
                put("title", g.title)
                put("targetMinutes", g.targetMinutes)
                put("requestedRewardMinutes", g.requestedRewardMinutes)
                put("status", g.status.name)
                put("completedAt", g.completedAt)
            })
        }
    }

    private fun jsonToChildGoals(arr: JSONArray): List<ChildGoal> {
        val list = mutableListOf<ChildGoal>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            list.add(
                ChildGoal(
                    id = o.optString("id"),
                    category = o.optString("category", "Hedef"),
                    title = o.optString("title"),
                    targetMinutes = o.optInt("targetMinutes", 30),
                    requestedRewardMinutes = o.optInt("requestedRewardMinutes", 10),
                    status = runCatching { RewardStatus.valueOf(o.optString("status")) }.getOrDefault(RewardStatus.PENDING),
                    completedAt = o.optLong("completedAt", 0L)
                )
            )
        }
        return list
    }

    private fun parentChatsToJson(list: List<ParentChatMessage>) = JSONArray().apply {
        list.forEach { m ->
            put(JSONObject().apply {
                put("id", m.id)
                put("senderId", m.senderId)
                put("senderTitle", m.senderTitle)
                put("text", m.text)
                put("timestamp", m.timestamp)
                put("isVoice", m.isVoice)
            })
        }
    }

    private fun jsonToParentChats(arr: JSONArray): List<ParentChatMessage> {
        val list = mutableListOf<ParentChatMessage>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            list.add(
                ParentChatMessage(
                    id = o.optString("id"),
                    senderId = o.optString("senderId"),
                    senderTitle = o.optString("senderTitle", "Veli"),
                    text = o.optString("text"),
                    timestamp = o.optLong("timestamp", 0L),
                    isVoice = o.optBoolean("isVoice", false)
                )
            )
        }
        return list
    }

    companion object {
        @Volatile
        private var instance: GuardianRepository? = null

        fun isBaselineOrNewAppBlocked(
            appSetupTimestamp: Long,
            firstInstallTime: Long,
            autoBlockNewApps: Boolean,
            isEducationOrAllowed: Boolean,
            existingBlocked: Boolean?
        ): Boolean {
            if (existingBlocked != null) return existingBlocked
            if (!autoBlockNewApps || isEducationOrAllowed) return false
            return appSetupTimestamp > 0L && firstInstallTime > appSetupTimestamp
        }

        fun isCountdownOverridingRoutines(
            countdownEndMs: Long,
            nowMs: Long = System.currentTimeMillis()
        ): Boolean = countdownEndMs > nowMs

        fun isSosCooldownActive(
            sosCooldownUntilMs: Long,
            nowMs: Long = System.currentTimeMillis()
        ): Boolean = sosCooldownUntilMs > nowMs

        fun isAudioDangerCooldownActive(
            audioDangerCooldownUntilMs: Long,
            nowMs: Long = System.currentTimeMillis()
        ): Boolean = audioDangerCooldownUntilMs > nowMs

        fun describeDeviceAction(
            child: ChildProfile?,
            dev: ChildDeviceInfo?,
            state: GuardianUiState,
            nowMs: Long = System.currentTimeMillis()
        ): Triple<String, String, String> {
            val isLocked = dev?.isLocked ?: child?.isDeviceLocked ?: state.isDeviceLocked
            val cdEnd = dev?.countdownEndMs ?: state.countdownEndMs
            val cdLeftSec = if (cdEnd > nowMs) ((cdEnd - nowMs) / 1000L).toInt().coerceAtLeast(0) else 0
            val manualUnlocked = dev?.isManualUnlocked ?: child?.isManualUnlocked ?: state.isManualUnlocked
            val slotActivity = child?.activeScheduleActivity ?: state.activeScheduleActivity
            val actor = dev?.lastActionBy?.takeIf { it.isNotBlank() }
                ?: state.activeActionBy.takeIf { it.isNotBlank() }
                ?: state.parentTitle.ifBlank { "Veli" }

            return when {
                isLocked -> Triple(
                    "🔒 Cihaz Kilitli",
                    "Son işlem: $actor",
                    "Cihaz şu an kapalı. Açmak için 'AÇ' butonuna, süreli kullanım için 'SAYAÇ' butonuna basın."
                )
                cdLeftSec > 0 -> Triple(
                    "⏱ Sayaç Aktif (%02d:%02d)".format(cdLeftSec / 60, cdLeftSec % 60),
                    "Başlatan: $actor · Program dilimleri geçici pasif",
                    "Süre bitince yalnızca bu cihaz otomatik kilitlenir. Erken durdurmak için 'KİLİTLE' veya 'SAYAÇ' kullanın."
                )
                slotActivity != ScheduleActivityType.FREE_TIME -> Triple(
                    "🕒 ${slotActivity.label} Aktif",
                    "Haftalık Çalışma Programı · Yalnızca izinli uygulamalar açık",
                    "İzin verilen uygulama ve siteleri düzenlemek için '📅 Program' butonuna dokunun."
                )
                manualUnlocked -> Triple(
                    "🔓 Serbest Mod (Veli İzni)",
                    "Açan: $actor",
                    "Kısıtlamalar geçici olarak kapalıdır. Korumayı açmak için 'KİLİTLE' veya 'SAYAÇ' başlatın."
                )
                else -> Triple(
                    "🛡️ Serbest Zaman Aktif (${state.dailyLimitMinutes} dk hak)",
                    "Son durum: $actor",
                    "Kalıcı yasaklı olmayan uygulamalar açık, 90 dk ortak sayaç 00:00'da yenilenir. Planlama için '📅 Program' açın."
                )
            }
        }

        fun get(context: Context): GuardianRepository {
            return instance ?: synchronized(this) {
                instance ?: GuardianRepository(context.applicationContext).also { instance = it }
            }
        }
    }
}

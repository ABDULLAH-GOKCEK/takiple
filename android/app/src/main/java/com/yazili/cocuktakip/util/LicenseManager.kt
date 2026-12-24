package com.yazili.cocuktakip.util

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * Cihaz bazlı çevrimdışı lisans durumu yöneticisi.
 *
 * - Hiç anahtar yoksa: ilk açılışta 7 günlük ücretsiz Pro denemesi başlatılır.
 * - Geçerli bir anahtar girilirse: anahtarın planına göre belirtilen süreye kadar lisanslı kabul edilir.
 * - Deneme veya anahtar süresi dolarsa: paywall (LisansGate) gösterilir.
 *
 * Tüm doğrulama [LicenseGenerator] üzerinden çevrimdışı (HMAC-SHA256) yapılır.
 */
class LicenseManager private constructor(
    private val context: Context,
    private val prefs: SharedPreferences,
) {

    /** Canlı durumu akış olarak yayınlar; Compose tarafında collectAsState ile takip edilebilir. */
    val statusFlow = MutableStateFlow<LicenseStatus>(LicenseStatus.NoLicense)

    /** Şu anki durumu döndürür (akışı da günceller). */
    fun status(nowMs: Long = System.currentTimeMillis()): LicenseStatus {
        val key = prefs.getString(PREF_KEY, "") ?: ""
        if (key.isNotBlank()) {
            val storedExpiresAt = prefs.getLong(PREF_EXPIRES_AT_MS, 0L)
            val res = LicenseGenerator.verifyLicenseKey(key, nowMs, storedExpiresAt)
            if (res.valid && res.expiresUtcMs > nowMs) {
                val s = LicenseStatus.Licensed(res.plan, res.planLabel, res.expiresUtcMs)
                statusFlow.value = s
                return s
            }
            // Anahtar geçersiz veya süresi dolmuş -> deneme de bitmiş sayılır.
            val s = LicenseStatus.TrialExpired
            statusFlow.value = s
            return s
        }
        // Anahtar yok -> ücretsiz deneme.
        val trialStart = prefs.getLong(PREF_TRIAL_START, 0L)
        val start = if (trialStart > 0L) trialStart else nowMs
        val trialExpires = start + TRIAL_DAYS.toLong() * ONE_DAY_MS
        val s = if (nowMs < trialExpires) {
            LicenseStatus.TrialActive(trialExpires)
        } else {
            LicenseStatus.TrialExpired
        }
        statusFlow.value = s
        return s
    }

    /** Uygulamada lisanslı (anahtar veya aktif deneme) mı? */
    fun isLicensed(nowMs: Long = System.currentTimeMillis()): Boolean {
        val s = status(nowMs)
        return s is LicenseStatus.Licensed || s is LicenseStatus.TrialActive
    }

    /** Yerel hafızadaki aktif lisans veya deneme bitiş zamanını (ms) döndürür. */
    fun currentExpiresAtMs(nowMs: Long = System.currentTimeMillis()): Long {
        val storedExp = prefs.getLong(PREF_EXPIRES_AT_MS, 0L)
        return when (val s = status(nowMs)) {
            is LicenseStatus.Licensed -> maxOf(s.expiresUtcMs, storedExp)
            is LicenseStatus.TrialActive -> s.expiresMs
            else -> 0L
        }
    }

    fun getRenewalWarning(nowMs: Long = System.currentTimeMillis()): LicenseRenewalWarning? {
        val exp = currentExpiresAtMs(nowMs)
        return computeRenewalWarning(exp, nowMs)
    }

    /** Kalan süre <= 3 gün iken günde en fazla 1 kez yerel bildirim tetiklemek için tarih kontrolü yapar. */
    fun consumeDailyRenewalNotificationIfDue(dateKey: String, nowMs: Long = System.currentTimeMillis()): LicenseRenewalWarning? {
        val warning = getRenewalWarning(nowMs) ?: return null
        val lastSentDate = prefs.getString(PREF_RENEWAL_NOTIF_DATE, "") ?: ""
        if (lastSentDate == dateKey) return null
        prefs.edit().putString(PREF_RENEWAL_NOTIF_DATE, dateKey).apply()
        return warning
    }

    /**
     * Kullanıcı tarafından girilen anahtarı (veya sunucudan çözümlenen EG-GIFT kodunu)
     * doğrular ve kalıcı olarak kaydeder. Sunucu kümülatif bitiş tarihi (serverExpiresAtMs)
     * veya önceki aktif yerel lisans varsa kalan günleri kaybetmeden üzerine ekler.
     */
    fun saveKey(key: String): Boolean = saveVerifiedActivation(key, "", 0L)

    fun saveVerifiedActivation(
        hmacLicenseKey: String,
        activationCode: String = "",
        serverExpiresAtMs: Long = 0L,
        nowMs: Long = System.currentTimeMillis()
    ): Boolean {
        val cleanKey = hmacLicenseKey.trim().uppercase()
        val oldKey = prefs.getString(PREF_KEY, "") ?: ""
        val currentExpiry = currentExpiresAtMs(nowMs)
        val res = LicenseGenerator.verifyLicenseKey(cleanKey, nowMs, serverExpiresAtMs)
        if (!res.valid) return false

        val addedMs = res.durationDays.toLong() * ONE_DAY_MS
        val effectiveExpiresAt = when {
            serverExpiresAtMs > 0L -> maxOf(res.expiresUtcMs, serverExpiresAtMs)
            oldKey.isNotBlank() && oldKey != cleanKey && currentExpiry > nowMs -> currentExpiry + addedMs
            oldKey.isBlank() && currentExpiry > nowMs -> currentExpiry + addedMs
            else -> res.expiresUtcMs
        }

        prefs.edit().apply {
            putString(PREF_KEY, cleanKey)
            putLong(PREF_EXPIRES_AT_MS, effectiveExpiresAt)
            if (activationCode.isNotBlank()) {
                putString(PREF_ACTIVATION_CODE, activationCode.trim().uppercase())
            }
        }.apply()
        status(nowMs)
        return true
    }

    fun savedActivationCode(): String = prefs.getString(PREF_ACTIVATION_CODE, "") ?: ""

    /** Kaydedilmiş anahtarı temizler (denemeye döner). */
    fun clearKey() {
        prefs.edit()
            .remove(PREF_KEY)
            .remove(PREF_ACTIVATION_CODE)
            .remove(PREF_EXPIRES_AT_MS)
            .remove(PREF_RENEWAL_NOTIF_DATE)
            .apply()
        status(System.currentTimeMillis())
    }

    /**
     * Ücretsiz deneme başlangıç zamanını kaydeder (zaten kaydedildiyse hareket etmez).
     * Kurulum tamamlandığında çağrılmalıdır.
     */
    fun ensureTrialStarted(nowMs: Long = System.currentTimeMillis()) {
        val trialStart = prefs.getLong(PREF_TRIAL_START, 0L)
        if (trialStart == 0L) {
            prefs.edit()
                .putLong(PREF_TRIAL_START, nowMs)
                .apply()
        }
        status(nowMs)
    }

    /** Deneme başlangıç zamanını sıfırlar (test / geliştirme amaçlı). */
    fun restartTrial() {
        prefs.edit().remove(PREF_TRIAL_START).remove(PREF_RENEWAL_NOTIF_DATE).apply()
        status(System.currentTimeMillis())
    }

    /** Denemenin kalan süresi (ms). Trial yoksa 0. */
    fun trialRemainingMs(nowMs: Long = System.currentTimeMillis()): Long {
        val s = status(nowMs)
        return if (s is LicenseStatus.TrialActive) s.expiresMs - nowMs else 0L
    }

    companion object {
        private const val PREF_KEY = "license_key"
        private const val PREF_ACTIVATION_CODE = "license_activation_code"
        private const val PREF_EXPIRES_AT_MS = "license_expires_at_ms"
        private const val PREF_RENEWAL_NOTIF_DATE = "license_renewal_notified_date"
        private const val PREF_TRIAL_START = "license_trial_start_ms"
        private const val TRIAL_DAYS = 7
        const val ONE_DAY_MS = 24L * 60L * 60L * 1000L
        const val THREE_DAYS_MS = 3L * ONE_DAY_MS

        fun computeRenewalWarning(expiresAtMs: Long, nowMs: Long = System.currentTimeMillis()): LicenseRenewalWarning? {
            if (expiresAtMs <= 0L) return null
            val kalanMs = expiresAtMs - nowMs
            if (kalanMs <= 0L || kalanMs > THREE_DAYS_MS) return null
            val isUrgent24h = kalanMs <= ONE_DAY_MS
            val remainingDays = if (isUrgent24h) {
                1
            } else {
                ((kalanMs + ONE_DAY_MS - 1L) / ONE_DAY_MS).toInt().coerceIn(2, 3)
            }
            return LicenseRenewalWarning(
                remainingMs = kalanMs,
                remainingDays = remainingDays,
                isUrgent24h = isUrgent24h,
                expiresAtMs = expiresAtMs
            )
        }

        @Volatile private var instance: LicenseManager? = null

        fun get(context: Context): LicenseManager {
            return instance ?: synchronized(this) {
                val prefs = context.getSharedPreferences("kalkan_license_prefs", Context.MODE_PRIVATE)
                LicenseManager(context, prefs).also { instance = it }
            }
        }
    }
}

/** Lisans süresi bitimine <= 3 gün kala gösterilen yenileme uyarı bilgisi. */
data class LicenseRenewalWarning(
    val remainingMs: Long,
    val remainingDays: Int,
    val isUrgent24h: Boolean,
    val expiresAtMs: Long,
)

/** Lisans durumu türleri. */
sealed class LicenseStatus {
    /** Hiç anahtar / deneme yok. */
    object NoLicense : LicenseStatus()
    /** Ücretsiz deneme aktif. */
    data class TrialActive(val expiresMs: Long) : LicenseStatus()
    /** Deneme/anahtar süresi dolmuş. */
    object TrialExpired : LicenseStatus()
    /** Geçerli anahtar ile lisanslı. */
    data class Licensed(val plan: String, val planLabel: String, val expiresUtcMs: Long) : LicenseStatus()
}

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
            val res = LicenseGenerator.verifyLicenseKey(key, nowMs)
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
        val trialExpires = start + TRIAL_DAYS.toLong() * 24 * 60 * 60 * 1000L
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

    /**
     * Kullanıcı tarafından girilen anahtarı (veya sunucudan çözümlenen EG-GIFT kodunu)
     * doğrular ve kalıcı olarak kaydeder.
     */
    fun saveKey(key: String): Boolean = saveVerifiedActivation(key, "")

    fun saveVerifiedActivation(hmacLicenseKey: String, activationCode: String = ""): Boolean {
        val res = LicenseGenerator.verifyLicenseKey(hmacLicenseKey)
        if (!res.valid) return false
        prefs.edit().apply {
            putString(PREF_KEY, hmacLicenseKey.trim().uppercase())
            if (activationCode.isNotBlank()) {
                putString(PREF_ACTIVATION_CODE, activationCode.trim().uppercase())
            }
        }.apply()
        status(System.currentTimeMillis())
        return true
    }

    fun savedActivationCode(): String = prefs.getString(PREF_ACTIVATION_CODE, "") ?: ""

    /** Kaydedilmiş anahtarı temizler (denemeye döner). */
    fun clearKey() {
        prefs.edit().remove(PREF_KEY).remove(PREF_ACTIVATION_CODE).apply()
        status(System.currentTimeMillis())
    }

    /**
     * Ücretsiz deneme başlangıç zamanını kaydeder (zaten kaydedildiyse hareket etmez).
     * Kurulum tamamlandığında çağrılmalıdır.
     */
    fun ensureTrialStarted(nowMs: Long = System.currentTimeMillis()) {
        val trialStart = prefs.getLong(PREF_TRIAL_START, 0L)
        if (trialStart == 0L) {
            prefs.edit().putLong(PREF_TRIAL_START, nowMs).apply()
        }
        status(nowMs)
    }

    /** Deneme başlangıç zamanını sıfırlar (test / geliştirme amaçlı). */
    fun restartTrial() {
        prefs.edit().remove(PREF_TRIAL_START).apply()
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
        private const val PREF_TRIAL_START = "license_trial_start_ms"
        private const val TRIAL_DAYS = 7

        @Volatile private var instance: LicenseManager? = null

        fun get(context: Context): LicenseManager {
            return instance ?: synchronized(this) {
                val prefs = context.getSharedPreferences("kalkan_license_prefs", Context.MODE_PRIVATE)
                LicenseManager(context, prefs).also { instance = it }
            }
        }
    }
}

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

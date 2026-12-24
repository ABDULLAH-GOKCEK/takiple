package com.yazili.cocuktakip.util

import java.security.InvalidKeyException
import java.security.NoSuchAlgorithmException
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * Çevrimdışı HMAC-SHA256 lisans anahtarı üretme / doğrulama mantığı.
 *
 * Bu mantık sunucu (server/server.js) ile AYNIdır ve aynı [LICENSE_SECRET] üzerinden
 * imza üretilir. Bu sayede sunucu tarafından üretilen bir anahtar Android cihazında
 * (ve tersi) çevrimdışı olarak doğrulanabilir; ağ isteğine ihtiyaç yoktur.
 *
 * Biçim: EG-<PLAN>-<YYYYMMDD>-<12 hane imza>
 *   İMZA = hex(HMAC-SHA256(LICENSE_SECRET, PLAN + "|" + YYYYMMDD)).büyükHarf().take(12)
 *   Tarih, Türkiye (UTC+3) yerel gününe göre hesaplanır.
 *
 * Planlar ve vade (gün) sunucu ile senkron tutulmalıdır:
 *   FREE=30, PRO_MONTHLY=30, PRO_YEARLY=365, SCHOOL=365
 */
object LicenseGenerator {

    /** Sunucu ile aynı gizli anahtar (Render LICENSE_SECRET ortam değişkeni). */
    const val LICENSE_SECRET = "c28da1d9aac0e7e5313c0f1881e859f501e4c367a9f756c929c3647cecc25630"

    const val PREFIX = "EG"

    /** Plan -> süre (gün). Sunucu tarafındaki LICENSE_PLAN_DURATIONS_DAYS ile birebir aynı. */
    val PLAN_DURATION_DAYS: Map<String, Int> = mapOf(
        "FREE" to 30,
        "PRO_MONTHLY" to 30,
        "PRO_YEARLY" to 365,
        "SCHOOL" to 365,
        "GIFT_7D" to 7,
        "GIFT_1M" to 30,
        "GIFT_1Y" to 365,
        "VIP_FAMILY" to 3650,
        "LIFETIME" to 36500,
    )

    private val planLabelMap: Map<String, String> = mapOf(
        "FREE" to "Ücretsiz / Temel",
        "PRO_MONTHLY" to "Pro Aylık",
        "PRO_YEARLY" to "Pro Yıllık",
        "SCHOOL" to "Okul Toplu Lisans",
        "GIFT_7D" to "Hediye (7 Gün)",
        "GIFT_1M" to "Hediye (30 Gün)",
        "GIFT_1Y" to "Hediye (365 Gün)",
        "VIP_FAMILY" to "VIP Aile Hediyesi",
        "LIFETIME" to "Ömür Boyu VIP",
    )

    /** İleride Google Play Store yayını için hazır modüler Faturalandırma köprüsü. */
    object PlayBillingConfig {
        const val PLAY_BILLING_ENABLED = false
        const val SKU_PRO_MONTHLY = "evlatguvende_pro_monthly"
        const val SKU_PRO_YEARLY = "evlatguvende_pro_yearly"
        const val SKU_SCHOOL = "evlatguvende_school"
    }

    private fun hmacSha256(secret: String, data: String): ByteArray {
        return try {
            val mac = Mac.getInstance("HmacSHA256")
            mac.init(SecretKeySpec(secret.toByteArray(Charsets.UTF_8), "HmacSHA256"))
            mac.doFinal(data.toByteArray(Charsets.UTF_8))
        } catch (e: NoSuchAlgorithmException) {
            throw RuntimeException("HmacSHA256 kullanılamıyor", e)
        } catch (e: InvalidKeyException) {
            throw RuntimeException("Geçersiz lisans gizli anahtarı", e)
        }
    }

    private fun encodeHex(bytes: ByteArray): String = bytes.joinToString("") { "%02x".format(it) }

    private fun normalizeToken(value: String): String =
        value.trim().uppercase().replace(Regex("[\\s._]"), "")

    /**
     * Imzalı lisans anahtarı üretir: EG-PLAN-YYYYMMDD-SIG12
     *
     * @param plan PLAN sabiti (FREE, PRO_MONTHLY, PRO_YEARLY, SCHOOL)
     * @param dateKey YYYYMMDD (boşsa Türkiye'deki bugünün tarihi kullanılır)
     */
    fun generateLicenseKey(plan: String, dateKey: String = ""): String {
        val cleanPlan = normalizeToken(plan)
        if (cleanPlan.isEmpty()) throw IllegalArgumentException("Plan boş olamaz")
        val cleanDate = if (dateKey.isNotBlank() && Regex("^\\d{8}\$").matches(normalizeToken(dateKey))) {
            normalizeToken(dateKey)
        } else {
            turkeyTodayKey()
        }
        val sig = encodeHex(hmacSha256(LICENSE_SECRET, "$cleanPlan|$cleanDate"))
            .uppercase()
            .take(12)
        return "$PREFIX-$cleanPlan-$cleanDate-$sig"
    }

    /** Türkiye (UTC+3) yereline göre bugünün YYYYMMDD anahtarını döndürür. */
    fun turkeyTodayKey(): String {
        val cal = java.util.Calendar.getInstance(java.util.TimeZone.getTimeZone("Europe/Istanbul"))
        val y = cal.get(java.util.Calendar.YEAR)
        val m = cal.get(java.util.Calendar.MONTH) + 1
        val d = cal.get(java.util.Calendar.DAY_OF_MONTH)
        return "%04d%02d%02d".format(y, m, d)
    }

    /** Doğrulama sonucu. */
    data class LicenseResult(
        val valid: Boolean = false,
        val reason: String = "",
        val plan: String = "",
        val dateKey: String = "",
        val signature: String = "",
        val planLabel: String = "",
        val durationDays: Int = 0,
        val expiresUtcMs: Long = 0,
    )

    /**
     * Lisans anahtarını doğrular.
     *
     * Sunucu ile kilit adım: başlangıç, dateKey gününü "YYYY-MM-DDT21:00:00Z" UTC olarak yorumlar
     * (bu, Türkiye 00:00'ın yaklaşık bir gün sonrasına denk gelir ve sunucu ile birebir aynıdır).
     *
     * @param nowMs karşılaştırma zamanı (varsayılan şimdi; testlerde sabitlenebilir)
     */
    fun verifyLicenseKey(
        rawKey: String,
        nowMs: Long = System.currentTimeMillis(),
        extendedExpiryMs: Long = 0L
    ): LicenseResult {
        val key = normalizeToken(rawKey)
        val parts = key.split("-")
        if (parts.size != 4 || parts[0] != "EG") {
            return LicenseResult(
                valid = false,
                reason = "Geçersiz lisans formatı (EG-PLAN-YYYYMMDD-IMZA bekleniyor)."
            )
        }
        val plan = parts[1]
        val dateKey = parts[2]
        val sig = parts[3]
        if (!Regex("^\\d{8}\$").matches(dateKey)) {
            return LicenseResult(valid = false, reason = "Geçersiz tarih alanı: $dateKey")
        }
        val expected = encodeHex(hmacSha256(LICENSE_SECRET, "$plan|$dateKey"))
            .uppercase()
            .take(12)
        if (sig.lowercase() != expected.lowercase()) {
            return LicenseResult(valid = false, reason = "İmza doğrulanamadı (değiştirilmiş veya hatalı anahtar).")
        }
        val canonicalPlan = when (plan) {
            "PROMONTHLY" -> "PRO_MONTHLY"
            "PROYEARLY" -> "PRO_YEARLY"
            "GIFT7D" -> "GIFT_7D"
            "GIFT1M" -> "GIFT_1M"
            "GIFT1Y" -> "GIFT_1Y"
            "VIPFAMILY" -> "VIP_FAMILY"
            else -> plan
        }
        val days = PLAN_DURATION_DAYS[canonicalPlan] ?: 30
        // Sunucuyle birebir aynı: dateKey'yi "YYYY-MM-DDT21:00:00Z" UTC olarak yorumla.
        val startUtc = try {
            val sdf = java.text.SimpleDateFormat(
                "yyyy-MM-dd'T'HH:mm:ss'Z'",
                java.util.Locale.US
            )
            sdf.timeZone = java.util.TimeZone.getTimeZone("UTC")
            val parsed = sdf.parse(
                "${dateKey.substring(0, 4)}-${dateKey.substring(4, 6)}-${dateKey.substring(6, 8)}T21:00:00Z"
            )
            if (parsed == null) return LicenseResult(valid = false, reason = "Tarih çözümlenemedi: $dateKey")
            parsed.time
        } catch (e: Exception) {
            return LicenseResult(valid = false, reason = "Tarih çözümlenemedi: $dateKey")
        }
        val baseExpiryUtc = startUtc + days.toLong() * 24 * 60 * 60 * 1000L
        val effectiveExpiryUtc = maxOf(baseExpiryUtc, extendedExpiryMs)
        val expired = nowMs >= effectiveExpiryUtc
        val inFuture = startUtc > nowMs + 24 * 60 * 60 * 1000L
        if (inFuture) {
            return LicenseResult(
                valid = false,
                reason = "Lisans başlangıç tarihi gelecekte (henüz aktif değil).",
                plan = canonicalPlan,
                dateKey = dateKey,
                signature = expected,
                planLabel = planLabelMap[canonicalPlan] ?: canonicalPlan,
                durationDays = days,
                expiresUtcMs = effectiveExpiryUtc,
            )
        }
        if (expired) {
            return LicenseResult(
                valid = false,
                reason = "Lisans süresi dolmuş ($days gün).",
                plan = canonicalPlan,
                dateKey = dateKey,
                signature = expected,
                planLabel = planLabelMap[canonicalPlan] ?: canonicalPlan,
                durationDays = days,
                expiresUtcMs = effectiveExpiryUtc,
            )
        }
        return LicenseResult(
            valid = true,
            plan = canonicalPlan,
            dateKey = dateKey,
            signature = expected,
            planLabel = planLabelMap[canonicalPlan] ?: canonicalPlan,
            durationDays = days,
            expiresUtcMs = effectiveExpiryUtc,
        )
    }
}

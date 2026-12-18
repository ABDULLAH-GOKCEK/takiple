package com.yazili.cocuktakip.data

import com.yazili.cocuktakip.model.AlertSeverity
import com.yazili.cocuktakip.model.RiskLevel
import com.yazili.cocuktakip.model.WebFilterConfig
import java.util.Locale

data class RiskAssessment(
    val riskLevel: RiskLevel,
    val severity: AlertSeverity?,
    val category: String,
    val matchedKeywords: List<String>,
    val summary: String
)

/**
 * Türkçe ve İngilizce zararlı web alan adı, video başlığı, arama sorgusu ve mesaj içeriği analiz motoru.
 * Çocuğun izlediği video, girdiği site veya yaptığı konuşmadaki sıkıntılı kalıpları tespit eder.
 */
object RiskAnalyzer {

    private val adultDomains = setOf(
        "pornhub.com", "xvideos.com", "xnxx.com", "xhamster.com", "onlyfans.com",
        "redtube.com", "youporn.com", "chaturbate.com", "omegle.com", "chatroulette.com"
    )

    private val gamblingDomains = setOf(
        "bet365.com", "1xbet.com", "bets10.com", "tipobet.com", "casinometropol.com",
        "tempobet.com", "sahabet.com", "bahis.com", "kumar.com"
    )

    private val violenceDomains = setOf(
        "bestgore.com", "liveleak.com", "goregrish.com", "kaotic.com"
    )

    private val socialDistractionDomains = setOf(
        "tiktok.com", "instagram.com", "snapchat.com", "twitch.tv", "kick.com"
    )

    private val criticalKeywords = mapOf(
        "Kendine Zarar / Tehlike" to listOf(
            "intihar", "kendime zarar", "ölmek istiyorum", "bileğimi", "yaşamak istemiyorum",
            "self harm", "suicide", "kill myself"
        ),
        "Yabancı ile Buluşma / Mahremiyet" to listOf(
            "adresini ver", "evde kimse yok", "gizli buluş", "ailene söyleme", "kimseye söyleme",
            "fotoğrafını at", "özel foto", "konumunu at", "tek başına gel", "numaranı ver",
            "kaç yaşındasın", "nerede oturuyorsun", "özele gel", "whatsapp ver", "instagram ver",
            "discord gel", "sesli gel", "hesabını ver", "şifreni ver",
            "meet alone", "don't tell your parents", "send pic", "give me your address"
        ),
        "Şiddet / Tehdit / Zorbalık" to listOf(
            "seni döverim", "öldürürüm", "bıçak", "silah", "kanlı", "tehdit", "okulda görürsün",
            "ezik", "aptal", "senden nefret", "zorba", "şiddet", "kavga videosu"
        )
    )

    private val highRiskKeywords = mapOf(
        "Müstehcen / +18 İçerik" to listOf(
            "porn", "porno", "sex", "seks", "çıplak", "erotik", "nude", "onlyfans", "adult", "+18", "xxx"
        ),
        "Kumar / Bahis / Yasa Dışı" to listOf(
            "bahis", "kumar", "casino", "slot oyna", "deneme bonusu", "yasal olmayan", "kaçak bahis",
            "madde", "uyuşturucu", "sigara al", "alkol al"
        ),
        "Küfür / Uygunsuz Dil" to listOf(
            "amk", "aq", "oç", "siktir", "piç", "orospu", "göt", "yarak", "fuck", "bitch", "shit"
        )
    )

    private val cautionKeywords = listOf(
        "korku", "dehşet", "korkunç", "cinayet", "kavga", "yasaklı", "şifre", "kredi kartı", "kart numarası",
        "vpn indir", "engeli kaldır", "bedava robux", "hile indir"
    )

    private val turkishLocale = Locale("tr", "TR")

    fun normalizeDomain(rawUrlOrDomain: String): String {
        val cleaned = rawUrlOrDomain
            .trim()
            .lowercase(Locale.ROOT)
            .removePrefix("https://")
            .removePrefix("http://")
            .substringBefore("/")
            .substringBefore("?")
            .substringBefore(":")
            .removePrefix("www.")
        return cleaned
    }

    fun isDomainBlocked(rawDomain: String, config: WebFilterConfig): Pair<Boolean, String?> {
        val domain = normalizeDomain(rawDomain)
        if (domain.isBlank()) return false to null

        // Whitelist her zaman önceliklidir
        if (config.customAllowedDomains.any { allowed ->
                val cleanAllowed = normalizeDomain(allowed)
                domain == cleanAllowed || domain.endsWith(".$cleanAllowed")
            }
        ) {
            return false to null
        }

        // Ders modu aktifse sadece beyaz listedeki eğitim sitelerine izin ver
        if (config.studyModeWhitelistOnly) {
            return true to "Ders Modu (Sadece onaylı eğitim siteleri açık)"
        }

        if (config.customBlockedDomains.any { blocked ->
                val cleanBlocked = normalizeDomain(blocked)
                domain == cleanBlocked || domain.endsWith(".$cleanBlocked")
            }
        ) {
            return true to "Veli Özel Kara Listesi"
        }

        if (config.blockAdult && matchesDomainList(domain, adultDomains)) {
            return true to "Yetişkin / +18 İçerik"
        }
        if (config.blockAdult && (domain.contains("porn") || domain.contains("xxx") || domain.contains("erotik"))) {
            return true to "Yetişkin / +18 İçerik"
        }
        if (config.blockGambling && (matchesDomainList(domain, gamblingDomains) || domain.contains("casino") || domain.contains("bahis"))) {
            return true to "Bahis / Kumar"
        }
        if (config.blockViolence && matchesDomainList(domain, violenceDomains)) {
            return true to "Şiddet / Korku İçeriği"
        }
        if (config.blockSocialDistractions && matchesDomainList(domain, socialDistractionDomains)) {
            return true to "Dikkat Dağıtıcı Sosyal Medya"
        }

        return false to null
    }

    private fun matchesDomainList(domain: String, set: Set<String>): Boolean {
        return set.any { target -> domain == target || domain.endsWith(".$target") }
    }

    fun analyzeText(text: String, sourceLabel: String = "İçerik"): RiskAssessment {
        val lower = text.lowercase(turkishLocale)
        if (lower.isBlank()) {
            return RiskAssessment(RiskLevel.SAFE, null, "Güvenli", emptyList(), "")
        }

        for ((category, words) in criticalKeywords) {
            val matched = words.filter { containsTokenOrPhrase(lower, it) }
            if (matched.isNotEmpty()) {
                return RiskAssessment(
                    riskLevel = RiskLevel.HIGH,
                    severity = AlertSeverity.CRITICAL,
                    category = category,
                    matchedKeywords = matched,
                    summary = "$sourceLabel içinde kritik ifade tespit edildi: ${matched.joinToString(", ")}"
                )
            }
        }

        for ((category, words) in highRiskKeywords) {
            val matched = words.filter { containsTokenOrPhrase(lower, it) }
            if (matched.isNotEmpty()) {
                return RiskAssessment(
                    riskLevel = RiskLevel.HIGH,
                    severity = AlertSeverity.HIGH,
                    category = category,
                    matchedKeywords = matched,
                    summary = "$sourceLabel içinde yüksek riskli içerik: ${matched.joinToString(", ")}"
                )
            }
        }

        val cautionMatched = cautionKeywords.filter { containsTokenOrPhrase(lower, it) }
        if (cautionMatched.isNotEmpty()) {
            return RiskAssessment(
                riskLevel = RiskLevel.CAUTION,
                severity = AlertSeverity.MEDIUM,
                category = "Dikkat Gerektiren İçerik",
                matchedKeywords = cautionMatched,
                summary = "$sourceLabel içinde dikkat gerektiren anahtar kelime: ${cautionMatched.joinToString(", ")}"
            )
        }

        return RiskAssessment(RiskLevel.SAFE, null, "Güvenli", emptyList(), "")
    }

    private fun containsTokenOrPhrase(haystack: String, needle: String): Boolean {
        val pattern = "(?<![\\p{L}\\p{N}])${Regex.escape(needle)}(?![\\p{L}\\p{N}])"
        return Regex(pattern, RegexOption.IGNORE_CASE).containsMatchIn(haystack)
    }
}

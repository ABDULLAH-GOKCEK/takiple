package com.yazili.cocuktakip.data

import java.util.Locale

data class SpeechBehaviorAssessment(
    val hasPositive: Boolean,
    val hasNegative: Boolean,
    val matchedPhrases: List<String>,
    val minutesDelta: Int,
    val feedbackMessage: String
)

/**
 * Çocuğun konuşmalarındaki güzel/nazik sözleri (+5 dk) ve kötü/kaba sözleri (-5 dk)
 * analiz ederek motive edici veya düzeltici geri bildirim üretir.
 */
object BehaviorAnalyzer {

    private val trLocale = Locale("tr", "TR")

    private val positivePhrases = listOf(
        "teşekkür ederim", "teşekkürler", "sağ ol", "sağol", "lütfen",
        "özür dilerim", "kusura bakma", "affedersin", "ellerine sağlık",
        "rica ederim", "günaydın", "iyi geceler", "iyi akşamlar",
        "yardım edeyim", "anneciğim", "babacığım", "merhaba",
        "kolay gelsin", "afiyet olsun", "hoş geldin", "çok güzel", "başardım"
    )

    private val negativePhrases = listOf(
        "aptal", "salak", "gerizekalı", "mal", "kes sesini", "sus be",
        "nefret ediyorum", "defol", "lan", "eşek", "pislik",
        "amk", "aq", "oç", "siktir", "piç", "orospu", "seni döverim"
    )

    fun analyzeSpokenPhrase(rawText: String): SpeechBehaviorAssessment {
        val lower = rawText.trim().lowercase(trLocale)
        if (lower.isBlank()) {
            return SpeechBehaviorAssessment(false, false, emptyList(), 0, "")
        }

        val badMatches = negativePhrases.filter { containsWholePhrase(lower, it) }
        if (badMatches.isNotEmpty()) {
            return SpeechBehaviorAssessment(
                hasPositive = false,
                hasNegative = true,
                matchedPhrases = badMatches,
                minutesDelta = -5,
                feedbackMessage = "Kırıcı veya kaba ifade algılandı (${badMatches.joinToString(", ")}). Sakinleşip daha nazik kelimeler kullanabilirsin (-5 dk)."
            )
        }

        val goodMatches = positivePhrases.filter { containsWholePhrase(lower, it) }
        if (goodMatches.isNotEmpty()) {
            return SpeechBehaviorAssessment(
                hasPositive = true,
                hasNegative = false,
                matchedPhrases = goodMatches,
                minutesDelta = 5,
                feedbackMessage = "Harika ve nazik bir ifade kullandın (${goodMatches.joinToString(", ")})! Nezaket puanı olarak +5 dk kazandın 🌟"
            )
        }

        return SpeechBehaviorAssessment(false, false, emptyList(), 0, "")
    }

    private fun containsWholePhrase(haystack: String, needle: String): Boolean {
        val pattern = "(?<![\\p{L}\\p{N}])${Regex.escape(needle)}(?![\\p{L}\\p{N}])"
        return Regex(pattern, RegexOption.IGNORE_CASE).containsMatchIn(haystack)
    }
}

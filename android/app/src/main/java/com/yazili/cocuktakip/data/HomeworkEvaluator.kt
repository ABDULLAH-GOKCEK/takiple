package com.yazili.cocuktakip.data

import android.content.Context
import android.net.Uri
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.yazili.cocuktakip.model.HomeworkQuestionResult
import com.yazili.cocuktakip.model.HomeworkScanRecord
import java.util.Locale
import java.util.UUID
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.pow

/**
 * Fiziki ödev kağıdını ML Kit OCR ile okuyup geometrik satır birleştirme ve
 * çok dersli değerlendirme motoruyla analiz eder.
 * - Doğru cevaplara +5 dk, yanlış cevaplara -5 dk uygular.
 * - Boş bırakılan veya otomatik kapsam dışındaki metinlere haksız ceza uygulamaz.
 * - Her soru için adım adım yapıcı geri bildirim ve doğru çözümü üretir.
 */
/**
 * Madde 7 (v3.2.0): Bulut tabanlı açık uçlu cevap değerlendirmesi.
 * Kullanıcı kendi ücretsiz API anahtarını girerse Gemini Flash veya OpenRouter
 * üzerinden adım adım geri bildirim alınır; anahtar yoksa yerel motor çalışır.
 * Donanım kısıtı: yerel model yok, tüm AI bulut API ile yapılır.
 */
object CloudHomeworkAnalyzer {

    data class CloudFeedback(
        val isCorrect: Boolean,
        val stepByStepExplanation: String,
        val correctAnswerHint: String
    )

    fun buildPrompt(subjectHint: String, questionText: String, studentAnswer: String): String {
        return """
            Sen ilkokul/ortaokul öğrencileri için ödev koçusun. Konu: $subjectHint
            Soru: $questionText
            Öğrenci cevabı: $studentAnswer
            Adım adım çözüm yolunu açıkla, hatayı nazikçe göster, doğru cevaba ipucu ver.
            Yanıtı kısa maddeler halinde Türkçe yaz.
        """.trimIndent()
    }

    /** Gemini veya OpenRouter çağrısı için istek gövdesi üretir (test edilebilir, ağsız). */
    fun buildRequestBody(provider: String, apiKey: String, prompt: String): Pair<String, String>? {
        return when (provider.lowercase()) {
            "gemini" -> "https://generativelanguage.googleapis.com/v1beta/models/gemini-2.0-flash:generateContent?key=$apiKey" to
                """{"contents":[{"parts":[{"text":"${escapeJson(prompt)}"}]}]}"""
            "openrouter" -> "https://openrouter.ai/api/v1/chat/completions" to
                """{"model":"openai/gpt-4o-mini","messages":[{"role":"user","content":"${escapeJson(prompt)}"}],"temperature":0.3}"""
            else -> null
        }
    }

    private fun escapeJson(s: String): String {
        return s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n")
    }

    /** Yerel motorun ürettiği açıklamayı bulut geri bildirimiyle birleştirir. */
    fun mergeLocalAndCloud(localExplanation: String, cloud: CloudFeedback?): String {
        if (cloud == null) return localExplanation
        return "$localExplanation\n\nBulut Koç Analizi: ${cloud.stepByStepExplanation}"
    }
}

object HomeworkEvaluator {

    private val trLocale = Locale("tr", "TR")

    private val knowledgeBank = listOf(
        Triple(listOf("türkiye", "başkent"), "ankara", "Türkiye Cumhuriyeti'nin başkenti Ankara'dır."),
        Triple(listOf("suyun", "kaynama"), "100", "Normal basınçta saf su 100 °C'de kaynar."),
        Triple(listOf("suyun", "donma"), "0", "Normal basınçta saf su 0 °C'de donar."),
        Triple(listOf("fotosentez", "organel"), "kloroplast", "Bitkilerde fotosentez kloroplast organelinde gerçekleşir."),
        Triple(listOf("hücre", "yönetim"), "çekirdek", "Ökaryot hücrelerde yönetim ve kalıtım merkezi çekirdektir."),
        Triple(listOf("enerji", "organel"), "mitokondri", "Hücrede enerji üretimi mitokondri organelinde yapılır."),
        Triple(listOf("üçgen", "iç açılar"), "180", "Bir üçgenin iç açılarının toplamı 180 derecedir."),
        Triple(listOf("dörtgen", "iç açılar"), "360", "Bir dörtgenin iç açılarının toplamı 360 derecedir."),
        Triple(listOf("kare", "çevre"), "4", "Karenin çevresi 4 kenar uzunluğunun toplamıdır."),
        Triple(listOf("siyah", "eş anlam"), "kara", "'Siyah' kelimesinin eş anlamlısı 'kara'dır."),
        Triple(listOf("beyaz", "eş anlam"), "ak", "'Beyaz' kelimesinin eş anlamlısı 'ak'tır."),
        Triple(listOf("kırmızı", "eş anlam"), "al", "'Kırmızı' kelimesinin eş anlamlısı 'al'dır."),
        Triple(listOf("okul", "eş anlam"), "mektep", "'Okul' kelimesinin eş anlamlısı 'mektep'tir."),
        Triple(listOf("öğretmen", "eş anlam"), "muallim", "'Öğretmen' kelimesinin eş anlamlısı 'muallim'dir."),
        Triple(listOf("öğrenci", "eş anlam"), "talebe", "'Öğrenci' kelimesinin eş anlamlısı 'talebe'dir."),
        Triple(listOf("büyük", "zıt anlam"), "küçük", "'Büyük' kelimesinin zıt anlamlısı 'küçük'tür."),
        Triple(listOf("uzun", "zıt anlam"), "kısa", "'Uzun' kelimesinin zıt anlamlısı 'kısa'dır."),
        Triple(listOf("sıcak", "zıt anlam"), "soğuk", "'Sıcak' kelimesinin zıt anlamlısı 'soğuk'tur."),
        Triple(listOf("gece", "zıt anlam"), "gündüz", "'Gece' kelimesinin zıt anlamlısı 'gündüz'dür."),
        Triple(listOf("dünya", "uydu"), "ay", "Dünya'nın tek doğal uydusu Ay'dır."),
        Triple(listOf("güneş", "gezegen"), "8", "Güneş sisteminde 8 gezegen vardır."),
        Triple(listOf("cumhuriyet", "ilan"), "1923", "Cumhuriyet 29 Ekim 1923'te ilan edilmiştir."),
        Triple(listOf("tbmm", "açıl"), "1920", "TBMM 23 Nisan 1920'de açılmıştır."),
        Triple(listOf("apple", "türkçe"), "elma", "'Apple' kelimesinin Türkçe karşılığı 'elma'dır."),
        Triple(listOf("book", "türkçe"), "kitap", "'Book' kelimesinin Türkçe karşılığı 'kitap'tır."),
        Triple(listOf("school", "türkçe"), "okul", "'School' kelimesinin Türkçe karşılığı 'okul'dur."),
        Triple(listOf("water", "türkçe"), "su", "'Water' kelimesinin Türkçe karşılığı 'su'dur.")
    )

    private val unitSuffixRegex = Regex("\\s*(cm|mm|km|m|kg|gr|g|lt|l|ml|tl|dk|sn|saat|derece|adet|tane)\\.?$", RegexOption.IGNORE_CASE)

    fun recognizeTextFromUri(
        context: Context,
        imageUri: Uri,
        onSuccess: (String) -> Unit,
        onError: (String) -> Unit
    ) {
        try {
            val image = InputImage.fromFilePath(context, imageUri)
            val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
            recognizer.process(image)
                .addOnSuccessListener { visionText ->
                    val reconstructed = reconstructLinesFromVisionText(visionText)
                    val text = reconstructed.ifBlank { visionText.text.trim() }
                    if (text.isBlank()) {
                        onError("Fotoğrafta okunabilir yazı bulunamadı. Kağıdı düz tutup iyi ışıkta tekrar çekin.")
                    } else {
                        onSuccess(text)
                    }
                }
                .addOnFailureListener { e ->
                    onError("Metin okuma hatası: ${e.localizedMessage ?: "Bilinmeyen hata"}")
                }
        } catch (e: Exception) {
            onError("Görsel açılamadı: ${e.localizedMessage ?: "Hata"}")
        }
    }

    /**
     * ML Kit'in aynı satırda parçaladığı (ör. "7 x 6 =" ve "42") blokları dikey koordinatlarına
     * göre tekrar aynı fiziksel satırda birleştirir.
     */
    fun reconstructLinesFromVisionText(visionText: Text): String {
        val rawLines = visionText.textBlocks.flatMap { it.lines }
        if (rawLines.isEmpty()) return visionText.text.trim()

        data class PositionedLine(val text: String, val top: Int, val bottom: Int, val left: Int) {
            val centerY: Float get() = (top + bottom) / 2f
            val height: Int get() = (bottom - top).coerceAtLeast(12)
        }

        val items = rawLines.mapNotNull { line ->
            val box = line.boundingBox ?: return@mapNotNull null
            val txt = line.text.trim()
            if (txt.isBlank()) return@mapNotNull null
            PositionedLine(txt, box.top, box.bottom, box.left)
        }.sortedBy { it.centerY }

        if (items.isEmpty()) return visionText.text.trim()

        val rows = mutableListOf<MutableList<PositionedLine>>()
        for (item in items) {
            val matchingRow = rows.lastOrNull()?.let { lastRow ->
                val ref = lastRow.first()
                val threshold = max(ref.height, item.height) * 0.65f
                if (abs(item.centerY - ref.centerY) <= threshold) lastRow else null
            }
            if (matchingRow != null) {
                matchingRow.add(item)
            } else {
                rows.add(mutableListOf(item))
            }
        }

        return rows.joinToString("\n") { row ->
            row.sortedBy { it.left }.joinToString(" ") { it.text }
        }.trim()
    }

    fun evaluateScannedText(rawText: String, subjectHint: String = "Ödev"): HomeworkScanRecord {
        val lines = rawText.lines()
            .map { it.trim() }
            .filter { it.isNotBlank() && it.length >= 2 }

        val results = mutableListOf<HomeworkQuestionResult>()

        for (line in lines) {
            val mathItem = tryEvaluateMathLine(line)
            if (mathItem != null) {
                results.add(mathItem)
                continue
            }
            val knowledgeItem = tryEvaluateKnowledgeLine(line)
            if (knowledgeItem != null) {
                results.add(knowledgeItem)
            }
        }

        val netDelta = results.sumOf { it.minutesDelta }
        val correctCount = results.count { it.isCorrect }
        val wrongCount = results.count { !it.isCorrect && !it.isUnanswered }
        val unansweredCount = results.count { it.isUnanswered }
        val detectedSubject = detectSubject(rawText, results, subjectHint)

        val coachMsg = when {
            results.isEmpty() ->
                "$detectedSubject metni okundu (${lines.size} satır). Otomatik hesaplama sorusu bulunamadığı için süre değişikliği yapılmadı; ödevin velinle paylaşıldı."
            wrongCount == 0 && unansweredCount == 0 ->
                "Harikasın! $correctCount sorunun tamamı doğru (+${netDelta} dk ekran süresi kazandın) 🌟"
            wrongCount == 0 && unansweredCount > 0 ->
                "$correctCount doğru (+${netDelta} dk), $unansweredCount boş soru var. Boş soruları aşağıdaki alana yazıp tamamlayabilirsin!"
            correctCount == 0 && wrongCount > 0 ->
                "$wrongCount soruda hata tespit edildi (${netDelta} dk). İpuçlarına bakarak doğrusunu yazarsan her düzeltme için +5 dk geri kazanırsın!"
            else ->
                "$correctCount doğru, $wrongCount yanlış (Net: ${if (netDelta >= 0) "+$netDelta" else "$netDelta"} dk). Hatalı soruları düzeltirsen +5 dk kazanabilirsin!"
        }

        return HomeworkScanRecord(
            id = UUID.randomUUID().toString().take(8),
            timestamp = System.currentTimeMillis(),
            subject = detectedSubject,
            rawText = rawText,
            items = results,
            netMinutesDelta = netDelta,
            coachMessage = coachMsg
        )
    }

    fun checkCorrectedAnswer(item: HomeworkQuestionResult, newAnswer: String): Boolean {
        val expectedNorm = normalizeAnswerToken(item.correctAnswer)
        val actualNorm = normalizeAnswerToken(newAnswer)
        if (expectedNorm.isBlank() || actualNorm.isBlank()) return false
        if (expectedNorm == actualNorm) return true

        val expectedNum = expectedNorm.toDoubleOrNull()
        val actualNum = actualNorm.toDoubleOrNull()
        return expectedNum != null && actualNum != null && abs(expectedNum - actualNum) < 0.01
    }

    private fun normalizeAnswerToken(raw: String): String {
        val stripped = raw.trim()
            .replace(unitSuffixRegex, "")
            .trimEnd('.', ',', ';', '!', '?')
            .lowercase(trLocale)
            .replace(",", ".")
            .removePrefix("x=")
            .removePrefix("x =")
            .trim()
        return stripped
    }

    private fun normalizeMathExpression(raw: String): String {
        // Sadece sayı/parantez arasındaki x veya X karakterini çarpma (*) yap; denklem değişkeni olan x'i bozma
        return raw
            .replace("×", "*")
            .replace("·", "*")
            .replace("•", "*")
            .replace(Regex("(?<=[0-9)])\\s*[xX]\\s*(?=[0-9(])"), " * ")
            .replace("÷", "/")
            .replace(":", "/")
            .replace("−", "-")
            .replace("–", "-")
            .replace(",", ".")
            .trim()
    }

    private fun tryEvaluateMathLine(line: String): HomeworkQuestionResult? {
        val withoutPrefix = line
            .replace(Regex("^([sS]oru\\s*)?\\d+[).:-]\\s*"), "")
            .replace(Regex("^[a-dA-D][).]\\s*"), "")
            .trim()

        // Karşılaştırma sorusu kontrolü (ör. 18 > 12, 4 + 5 < 10)
        val compMatch = Regex("^([0-9.+\\-*/^()\\s]+?)\\s*(<=|>=|<|>)\\s*([0-9.+\\-*/^()\\s]+)$")
            .find(normalizeMathExpression(withoutPrefix))
        if (compMatch != null) {
            val lVal = evaluateArithmetic(compMatch.groupValues[1])
            val op = compMatch.groupValues[2]
            val rVal = evaluateArithmetic(compMatch.groupValues[3])
            if (lVal != null && rVal != null) {
                val ok = when (op) {
                    "<" -> lVal < rVal
                    ">" -> lVal > rVal
                    "<=" -> lVal <= rVal
                    ">=" -> lVal >= rVal
                    else -> false
                }
                val lStr = formatNumber(lVal)
                val rStr = formatNumber(rVal)
                val correctSym = when {
                    abs(lVal - rVal) < 0.001 -> "="
                    lVal > rVal -> ">"
                    else -> "<"
                }
                return HomeworkQuestionResult(
                    id = UUID.randomUUID().toString().take(8),
                    questionText = "$lStr ? $rStr",
                    studentAnswer = op,
                    correctAnswer = correctSym,
                    isCorrect = ok,
                    explanation = if (ok) "Doğru karşılaştırma! $lStr $op $rStr" else "$lStr ile $rStr karşılaştırmasında doğru işaret '$correctSym' olmalıdır.",
                    minutesDelta = if (ok) 5 else -5
                )
            }
        }

        val cleaned = normalizeMathExpression(withoutPrefix)
        val eqIdx = cleaned.indexOf('=')
        if (eqIdx <= 0) return null

        val lhs = cleaned.substring(0, eqIdx).trim()
        val rawRhs = cleaned.substring(eqIdx + 1).trim()

        // Yüzde sorusu (ör: "100 %20 = 20" veya "%25 * 80 = 20")
        val pctExpr = parsePercentageExpression(lhs)
        val expected: Double? = pctExpr ?: evaluateArithmetic(lhs)
        expected ?: return null

        val expectedFormatted = formatNumber(expected)

        // Boş bırakılmış veya "?" yazılmış soru -> haksız ceza verme, çözüm rehberi ver!
        if (rawRhs.isBlank() || rawRhs == "?" || rawRhs.startsWith("...") || rawRhs == "_") {
            return HomeworkQuestionResult(
                id = UUID.randomUUID().toString().take(8),
                questionText = lhs,
                studentAnswer = "Boş",
                correctAnswer = expectedFormatted,
                isCorrect = false,
                isUnanswered = true,
                explanation = "Bu soru boş bırakılmış. İşlemi yapıp cevabı yazarsan +5 dk kazanırsın!",
                minutesDelta = 0
            )
        }

        val rhsNumberToken = normalizeAnswerToken(rawRhs).split(Regex("\\s+")).firstOrNull().orEmpty()
        val studentNum = rhsNumberToken.toDoubleOrNull() ?: return null
        val isCorrect = abs(expected - studentNum) < 0.01
        val studentFormatted = formatNumber(studentNum)

        val explanation = if (isCorrect) {
            "Doğru çözdün! $lhs = $expectedFormatted"
        } else {
            buildStepByStepMathExplanation(lhs, studentFormatted, expectedFormatted)
        }

        return HomeworkQuestionResult(
            id = UUID.randomUUID().toString().take(8),
            questionText = lhs,
            studentAnswer = studentFormatted,
            correctAnswer = expectedFormatted,
            isCorrect = isCorrect,
            explanation = explanation,
            wasFixed = false,
            minutesDelta = if (isCorrect) 5 else -5
        )
    }

    private fun parsePercentageExpression(lhs: String): Double? {
        val m1 = Regex("^([0-9.]+)\\s*%\\s*([0-9.]+)$").find(lhs)
        if (m1 != null) {
            val base = m1.groupValues[1].toDoubleOrNull() ?: return null
            val pct = m1.groupValues[2].toDoubleOrNull() ?: return null
            return base * pct / 100.0
        }
        val m2 = Regex("^%\\s*([0-9.]+)\\s*[*]\\s*([0-9.]+)$").find(lhs)
        if (m2 != null) {
            val pct = m2.groupValues[1].toDoubleOrNull() ?: return null
            val base = m2.groupValues[2].toDoubleOrNull() ?: return null
            return base * pct / 100.0
        }
        return null
    }

    private fun tryEvaluateKnowledgeLine(line: String): HomeworkQuestionResult? {
        val low = line.lowercase(trLocale)
        val sepIdx = low.indexOf('=').takeIf { it > 0 }
            ?: low.indexOf("->").takeIf { it > 0 }
            ?: low.indexOf(':').takeIf { it > 0 }
            ?: low.indexOf('?').takeIf { it > 0 && it < low.length - 1 }
            ?: return null

        val qPart = low.substring(0, sepIdx).trim()
        val rawAnswer = line.substring(sepIdx + if (low.startsWith("->", sepIdx)) 2 else 1).trim()
        val aPart = rawAnswer.lowercase(trLocale)
        if (qPart.length < 4 || aPart.isBlank()) return null

        for ((keywords, expected, explanation) in knowledgeBank) {
            if (keywords.all { containsTurkishStem(qPart, it) }) {
                val hasNegation = aPart.contains("değil") || aPart.contains("yok") || aPart.contains("yanlış")
                val isCorrect = !hasNegation && containsWholeWord(aPart, expected)
                return HomeworkQuestionResult(
                    id = UUID.randomUUID().toString().take(8),
                    questionText = line.substring(0, sepIdx).trim(),
                    studentAnswer = rawAnswer,
                    correctAnswer = expected.replaceFirstChar { it.uppercase(trLocale) },
                    isCorrect = isCorrect,
                    explanation = if (isCorrect) {
                        "Harika! $explanation"
                    } else {
                        "Adım 1: Sorudaki temel kavramı hatırlayalım (Neden: '$rawAnswer' yerine istenen kavram farklı).\nDoğru Çözüm: $explanation"
                    },
                    wasFixed = false,
                    minutesDelta = if (isCorrect) 5 else -5
                )
            }
        }
        return null
    }

    private fun buildStepByStepMathExplanation(lhs: String, studentAnswer: String, correctAnswer: String): String {
        val opHint = when {
            lhs.contains('%') -> "Yüzde hesabında önce sayıyı yüzde değeriyle çarpıp 100'e bölmeliyiz."
            lhs.contains('*') && (lhs.contains('+') || lhs.contains('-')) -> "İşlem önceliği gereği önce çarpma (*) yapılır, ardından toplama/çıkarma uygulanır."
            lhs.contains('/') && (lhs.contains('+') || lhs.contains('-')) -> "İşlem önceliği gereği önce bölme (/) yapılır, ardından toplama/çıkarma uygulanır."
            lhs.contains('(') -> "Önce parantez içi hesaplanır, sonra dışarıdaki işleme geçilir."
            lhs.contains('*') -> "İki çarpanı basamak değerine göre dikkatle çarpmalısın."
            lhs.contains('/') -> "Bölünen sayıyı bölen sayıya eşit parçalara bölmelisin."
            lhs.contains('+') -> "Basamakları alt alta getirerek toplama yapmalısın."
            lhs.contains('-') -> "Büyük sayıdan küçük sayıyı onluk bozma kurallarına dikkat ederek çıkarmalısın."
            else -> "Adım adım hesaplama yaparak kontrol etmelisin."
        }
        return "Adım 1 (Hata Nedeni): Sen '$studentAnswer' yazmışsın.\nAdım 2 (Çözüm Yolu): $opHint\nAdım 3 (Doğru Sonuç): $lhs = $correctAnswer"
    }

    private fun containsTurkishStem(haystack: String, stem: String): Boolean {
        val pattern = "(?<![\\p{L}\\p{N}])${Regex.escape(stem)}"
        return Regex(pattern, RegexOption.IGNORE_CASE).containsMatchIn(haystack)
    }

    private fun containsWholeWord(haystack: String, word: String): Boolean {
        val pattern = "(?<![\\p{L}\\p{N}])${Regex.escape(word)}(?![\\p{L}\\p{N}])"
        return Regex(pattern, RegexOption.IGNORE_CASE).containsMatchIn(haystack)
    }

    private fun detectSubject(rawText: String, results: List<HomeworkQuestionResult>, fallback: String): String {
        val low = rawText.lowercase(trLocale)
        return when {
            results.any { it.questionText.contains(Regex("[+\\-*/^?]|%")) } ||
                low.contains("matematik") || low.contains("toplam") || low.contains("çarp") -> "Matematik"
            low.contains("fotosentez") || low.contains("hücre") || low.contains("suyun") || low.contains("fen") -> "Fen Bilimleri"
            low.contains("eş anlam") || low.contains("zıt anlam") || low.contains("türkçe") -> "Türkçe"
            low.contains("cumhuriyet") || low.contains("tbmm") || low.contains("başkent") -> "Sosyal Bilgiler"
            low.contains("english") || low.contains("apple") || low.contains("book") -> "İngilizce"
            else -> fallback
        }
    }

    fun evaluateArithmetic(expr: String): Double? {
        val tokens = tokenize(expr) ?: return null
        if (tokens.isEmpty()) return null
        val parser = ExprParser(tokens)
        val value = parser.parseExpression() ?: return null
        return if (parser.hasMore()) null else value
    }

    private fun tokenize(expr: String): List<String>? {
        val out = mutableListOf<String>()
        var i = 0
        while (i < expr.length) {
            val c = expr[i]
            when {
                c.isWhitespace() -> i++
                c.isDigit() || c == '.' -> {
                    val start = i
                    while (i < expr.length && (expr[i].isDigit() || expr[i] == '.')) i++
                    out.add(expr.substring(start, i))
                }
                c in listOf('+', '-', '*', '/', '^', '(', ')') -> {
                    out.add(c.toString())
                    i++
                }
                else -> return null
            }
        }
        return out
    }

    private class ExprParser(private val tokens: List<String>) {
        private var pos = 0

        fun hasMore() = pos < tokens.size

        fun parseExpression(): Double? {
            var left = parseTerm() ?: return null
            while (pos < tokens.size && (tokens[pos] == "+" || tokens[pos] == "-")) {
                val op = tokens[pos++]
                val right = parseTerm() ?: return null
                left = if (op == "+") left + right else left - right
            }
            return left
        }

        private fun parseTerm(): Double? {
            var left = parsePower() ?: return null
            while (pos < tokens.size && (tokens[pos] == "*" || tokens[pos] == "/")) {
                val op = tokens[pos++]
                val right = parsePower() ?: return null
                if (op == "/" && abs(right) < 1e-9) return null
                left = if (op == "*") left * right else left / right
            }
            return left
        }

        private fun parsePower(): Double? {
            val base = parseFactor() ?: return null
            if (pos < tokens.size && tokens[pos] == "^") {
                pos++
                val exp = parsePower() ?: return null
                return base.pow(exp)
            }
            return base
        }

        private fun parseFactor(): Double? {
            if (pos >= tokens.size) return null
            val tok = tokens[pos]
            if (tok == "-") {
                pos++
                return parseFactor()?.let { -it }
            }
            if (tok == "(") {
                pos++
                val v = parseExpression() ?: return null
                if (pos >= tokens.size || tokens[pos] != ")") return null
                pos++
                return v
            }
            pos++
            return tok.toDoubleOrNull()
        }
    }

    private fun formatNumber(num: Double): String {
        val asLong = num.toLong()
        return if (abs(num - asLong.toDouble()) < 1e-6) {
            asLong.toString()
        } else {
            String.format(Locale.US, "%.2f", num).trimEnd('0').trimEnd('.')
        }
    }
}
